package com.mju.campus.feature.study

import com.mju.campus.data.AppRepository
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.SecureStore
import com.mju.campus.data.ai.AiSolverClient
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.campus.data.ai.CampusRagClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AnswerFeature(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val aiConfig: StateFlow<AiSolverConfig> =
        repo.aiConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), AiSolverConfig())

    fun saveAiConfig(
        config: AiSolverConfig,
        plainApiKey: String?,
        clearKey: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        scope.launch {
            val enc: String? = when {
                clearKey -> ""
                !plainApiKey.isNullOrBlank() -> withContext(Dispatchers.IO) {
                    SecureStore.encrypt(plainApiKey.trim())
                }
                else -> null
            }
            repo.saveAiConfig(config, enc)
            onDone?.invoke()
        }
    }

    fun testAiConnection(
        config: AiSolverConfig,
        plainApiKey: String?,
        onDone: (Boolean, String) -> Unit
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val key = plainApiKey?.trim()?.takeIf { it.isNotBlank() }
                        ?: SecureStore.decrypt(repo.aiApiKeyEnc.first())
                    AiSolverClient().testConnection(config.normalized(), key)
                }
            }
            val msg = result.getOrNull()
            if (msg != null) onDone(true, msg)
            else onDone(false, result.exceptionOrNull()?.message ?: "连接测试失败")
        }
    }

    fun solveQuestionWithAi(question: CxQuestion, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = repo.aiConfig.first()
                    // 第一层：若已配置本校 RAG 后端地址，优先查本校 pgvector 共享题库（0 Token 秒答）
                    if (cfg.isCampusRagReady) {
                        val hit = CampusRagClient.queryCampusBank(cfg.campusRagBaseUrl, question)
                        if (hit != null) {
                            val pct = (hit.similarity * 100).toInt().coerceIn(0, 100)
                            val tag = "本校题库(0消耗 · $pct%)"
                            repo.saveQuestionAiAnswer(question.id, hit.answerText, tag)
                            return@runCatching Triple(tag, hit.elapsedMs, true)
                        }
                    }

                    // 第二层：未命中本校题库时，走用户自配大模型 API 精解
                    val key = SecureStore.decrypt(repo.aiApiKeyEnc.first())
                    if (key.isBlank() || cfg.baseUrl.isBlank() || cfg.model.isBlank()) {
                        error(
                            if (cfg.isCampusRagReady) "本校题库暂未收录此题，请先点击「AI 配置」填写模型与 API Key"
                            else "请先点击「AI 配置」填写接口地址、模型和 API Key"
                        )
                    }
                    val solved = AiSolverClient().solveQuestion(cfg, key, question)
                    repo.saveQuestionAiAnswer(question.id, solved.answerText, solved.modelUsed)
                    if (cfg.contributeToCampusBank && cfg.campusRagBaseUrl.isNotBlank()) {
                        CampusRagClient.contributeSilently(cfg.campusRagBaseUrl, question, solved.answerText)
                    }
                    Triple(solved.modelUsed, solved.elapsedMs, false)
                }
            }
            val r = result.getOrNull()
            if (r != null) {
                val (modelTag, ms, fromBank) = r
                val msg = if (fromBank) {
                    "本校题库秒答完成（$modelTag · ${ms}ms）"
                } else {
                    "AI 解答完成（$modelTag · ${ms / 1000.0}s）"
                }
                onDone(true, msg)
            } else {
                onDone(false, result.exceptionOrNull()?.message ?: "AI 解答失败")
            }
        }
    }

    /** 批量并发（2 路）两级瀑布流解答：先查本校 RAG 0 Token 秒答，未命中再调自配 AI 并可选匿名回流题库。 */
    fun batchSolveQuestionsWithAi(
        targets: List<CxQuestion>,
        onProgress: (done: Int, total: Int, okCount: Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ): kotlinx.coroutines.Job = scope.launch {
        if (targets.isEmpty()) {
            onDone(false, "当前没有需要 AI 补答的题目")
            return@launch
        }
        val cfg = repo.aiConfig.first()
        val key = withContext(Dispatchers.IO) { SecureStore.decrypt(repo.aiApiKeyEnc.first()) }
        val hasLocalAi = key.isNotBlank() && cfg.baseUrl.isNotBlank() && cfg.model.isNotBlank()
        if (!hasLocalAi && !cfg.isCampusRagReady) {
            onDone(false, "请先点击「AI 配置」填写接口地址、模型和 API Key")
            return@launch
        }

        val total = targets.size
        val doneCount = java.util.concurrent.atomic.AtomicInteger(0)
        val okCount = java.util.concurrent.atomic.AtomicInteger(0)
        val bankHitCount = java.util.concurrent.atomic.AtomicInteger(0)
        val lastErr = java.util.concurrent.atomic.AtomicReference("")
        val client = AiSolverClient()
        onProgress(0, total, 0)

        try {
            withContext(Dispatchers.IO) {
                targets.chunked(2).forEach { pair ->
                    coroutineScope {
                        pair.map { q ->
                            async {
                                runCatching {
                                    var handledByBank = false
                                    if (cfg.isCampusRagReady) {
                                        val hit = CampusRagClient.queryCampusBank(cfg.campusRagBaseUrl, q)
                                        if (hit != null) {
                                            val pct = (hit.similarity * 100).toInt().coerceIn(0, 100)
                                            repo.saveQuestionAiAnswer(q.id, hit.answerText, "本校题库(0消耗 · $pct%)")
                                            bankHitCount.incrementAndGet()
                                            okCount.incrementAndGet()
                                            handledByBank = true
                                        }
                                    }
                                    if (!handledByBank) {
                                        if (!hasLocalAi) {
                                            error("未命中本校题库且未配置 API Key")
                                        }
                                        val solved = client.solveQuestion(cfg, key, q)
                                        repo.saveQuestionAiAnswer(q.id, solved.answerText, solved.modelUsed)
                                        if (cfg.contributeToCampusBank && cfg.campusRagBaseUrl.isNotBlank()) {
                                            CampusRagClient.contributeSilently(cfg.campusRagBaseUrl, q, solved.answerText)
                                        }
                                        okCount.incrementAndGet()
                                    }
                                }.onFailure { e ->
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    lastErr.set(e.message.orEmpty())
                                }
                                val d = doneCount.incrementAndGet()
                                val o = okCount.get()
                                withContext(Dispatchers.Main) { onProgress(d, total, o) }
                            }
                        }.awaitAll()
                    }
                }
            }
            val okNum = okCount.get()
            val bankNum = bankHitCount.get()
            val failNum = total - okNum
            val bankNote = if (bankNum > 0) "（本校题库免费秒答 $bankNum 题）" else ""
            val msg = if (failNum == 0) {
                "批量解答完成：共 $okNum 题$bankNote"
            } else {
                val tail = lastErr.get().takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                "批量解答结束：成功 $okNum 题，失败 $failNum 题$bankNote$tail"
            }
            onDone(okNum > 0, msg)
        } catch (_: kotlinx.coroutines.CancellationException) {
            onDone(okCount.get() > 0, "已停止批量解答（已保存 ${okCount.get()} 题）")
        }
    }
}
