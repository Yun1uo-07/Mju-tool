package com.mju.sdk.ai

import com.mju.sdk.chaoxing.CxQuestion
import com.mju.sdk.core.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class CampusRagHit(
    val answerText: String,
    val similarity: Double,
    val hitMode: String,
    val elapsedMs: Long
)

/**
 * 闽江校园通本校 RAG 共享题库客户端（两级瀑布流第一层 + 众包飞轮回流，纯 JVM）：
 * - 查询阶段仅走 `use_ai=false` 的 `pgvector` HNSW 零成本向量检索，3.5s 快速超时，不拖慢本地 AI；
 * - 命中本校原题直接秒出解析（0 Token，免配 Key 也能查）；
 * - 未命中且用户本地 AI 解完后，若开启共享开关，仅异步匿名回流题干/答案/解析（绝不含学号/个人作答/API Key）。
 */
object CampusRagClient {

    /** 备案域名正式上线后可在此填入 HTTPS 地址，或由用户/配置注入；默认留空不主动请求远端节点 */
    const val DEFAULT_BASE_URL = ""

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val fastHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /** 构造脱敏后的纯净搜题文本（仅题干 + 选项，不含个人作答）。 */
    fun buildQueryText(q: CxQuestion): String = buildString {
        append(q.title.trim())
        if (q.options.isNotEmpty()) {
            append("\n")
            q.options.take(6).forEach { appendLine(it.trim()) }
        }
    }.trim().take(2000)

    /** 第一层：向本校 pgvector 向量库检索，命中则返回零消耗秒答结果，未命中/超时静默返回 null。 */
    fun queryCampusBank(baseUrl: String, question: CxQuestion): CampusRagHit? {
        val origin = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) return null
        val queryText = buildQueryText(question)
        if (queryText.length < 4) return null

        val start = System.currentTimeMillis()
        val payload = buildJsonObject {
            put("question", queryText)
            put("course", question.courseName.trim())
            put("use_ai", false)
        }.toString()

        val req = Request.Builder()
            .url("$origin/api/v1/rag/ask")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", MjuHttp.UA)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        return runCatching {
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val ok = (root["ok"] as? JsonPrimitive)?.booleanOrNull == true
                if (!ok) return null
                val hitMode = (root["hit_mode"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val similarity = (root["similarity"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                if (hitMode != "pgvector_direct") return null

                val ans = (root["answer"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                val exp = (root["explanation"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                val merged = buildString {
                    if (ans.isNotBlank()) appendLine("【参考答案】$ans")
                    if (exp.isNotBlank()) {
                        if (isNotEmpty()) appendLine()
                        appendLine("【考点解析】")
                        append(exp)
                    }
                }.trim()
                if (merged.isBlank()) return null

                CampusRagHit(
                    answerText = merged,
                    similarity = similarity,
                    hitMode = hitMode,
                    elapsedMs = System.currentTimeMillis() - start
                )
            }
        }.getOrNull()
    }

    /** 众包飞轮：将脱敏后的高质量题目与解析匿名回流本校题库（静默执行，失败不影响主流程）。 */
    fun contributeSilently(baseUrl: String, question: CxQuestion, aiAnswerText: String) {
        val origin = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) return
        val cleanQ = buildQueryText(question)
        val cleanExp = aiAnswerText.trim()
        if (cleanQ.length < 6 || cleanExp.length < 10) return

        val payload = buildJsonObject {
            put("course", question.courseName.trim().ifBlank { "通识课程" })
            put("question", cleanQ)
            put("answer", question.rightAnswer.trim())
            put("explanation", cleanExp.take(3500))
            put("source_type", "app_crowdsource")
        }.toString()

        val req = Request.Builder()
            .url("$origin/api/v1/rag/contribute")
            .header("Content-Type", "application/json")
            .header("User-Agent", MjuHttp.UA)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        runCatching {
            fastHttp.newCall(req).execute().use { /* fire-and-forget */ }
        }
    }
}
