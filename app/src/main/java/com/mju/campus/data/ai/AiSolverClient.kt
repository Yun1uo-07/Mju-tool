package com.mju.campus.data.ai

import com.mju.campus.data.CxQuestion
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class AiSolveResult(
    val answerText: String,
    val modelUsed: String,
    val elapsedMs: Long
)

/**
 * 通用 OpenAI Chat Completions 兼容错题解答客户端。
 *
 * - 支持任意 OpenAI 兼容端点（DeepSeek / 通义千问 / 硅基流动 / Gemini 兼容 / OpenAI / 自建中转）；
 * - 纯 Kotlin 构造 JSON + 解析响应，不引入额外 SDK 依赖；
 * - API Key 仅放在请求头 `Authorization: Bearer ...`，不打印、不落日志。
 */
class AiSolverClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /** 测试 Endpoint + API Key + Model 连通性，返回耗时与简要反馈。 */
    fun testConnection(config: AiSolverConfig, apiKey: String): String {
        val url = config.chatCompletionsUrl()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "接口地址必须以 https:// 或 http:// 开头"
        }
        require(apiKey.isNotBlank()) { "请先填写 API Key" }
        require(config.model.isNotBlank()) { "请先填写模型名称" }

        val start = System.currentTimeMillis()
        val payload = buildRequestPayload(
            model = config.model,
            systemPrompt = "你是一个简洁的连通性测试助手。",
            userPrompt = "请只回复：OK",
            maxTokens = 16
        )
        val raw = executePost(url, apiKey, payload)
        val parsed = parseCompletionText(raw)
        val elapsed = System.currentTimeMillis() - start
        return "连接成功（${elapsed}ms · ${parsed.second.ifBlank { config.model }}）"
    }

    /** 针对一道错题生成结构化参考答案与解析。 */
    fun solveQuestion(
        config: AiSolverConfig,
        apiKey: String,
        question: CxQuestion
    ): AiSolveResult {
        val url = config.chatCompletionsUrl()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "请先配置正确的 AI 接口地址"
        }
        require(apiKey.isNotBlank()) { "请先配置 API Key" }
        require(config.model.isNotBlank()) { "请先配置模型名称" }

        val start = System.currentTimeMillis()
        val payload = buildRequestPayload(
            model = config.model,
            systemPrompt = SYSTEM_PROMPT,
            userPrompt = buildQuestionPrompt(question),
            maxTokens = 1024
        )
        val raw = executePost(url, apiKey, payload)
        val (content, modelUsed) = parseCompletionText(raw)
        val cleaned = cleanMarkdown(content)
        if (cleaned.isBlank()) error("AI 返回了空内容，请检查模型名称或稍后重试")
        return AiSolveResult(
            answerText = cleaned,
            modelUsed = modelUsed.ifBlank { config.model },
            elapsedMs = System.currentTimeMillis() - start
        )
    }

    internal fun buildQuestionPrompt(q: CxQuestion): String = buildString {
        if (q.courseName.isNotBlank()) appendLine("课程：${q.courseName}")
        if (q.sourceTitle.isNotBlank()) appendLine("来源：${q.sourceTitle}")
        append("题型：").append(q.typeLabel.ifBlank { "未知题型" })
        if (q.score.isNotBlank()) append("（满分 ${q.score} 分")
        if (q.earnedScore.isNotBlank()) {
            if (q.score.isNotBlank()) append("，实得 ${q.earnedScore} 分）")
            else append("（实得 ${q.earnedScore} 分）")
        } else if (q.score.isNotBlank()) {
            append("）")
        }
        appendLine()
        appendLine("题目：")
        appendLine(q.title.trim())
        if (q.options.isNotEmpty()) {
            appendLine("选项：")
            q.options.forEach { appendLine(it) }
        }
        if (q.myAnswer.isNotBlank()) {
            appendLine("我的作答：${q.myAnswer}")
        }
        if (q.rightAnswer.isNotBlank()) {
            appendLine("页面给出的标准答案：${q.rightAnswer}")
            appendLine("请结合标准答案解释为什么选/写这个答案，并指出我做错的原因。")
        } else {
            appendLine("说明：老师未公开本题标准答案，请先给出最准确的参考答案，再给出清晰的解题步骤，并分析我的作答存在的问题。")
        }
    }.trim()

    internal fun buildRequestPayload(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String {
        val body = buildJsonObject {
            put("model", model)
            put("temperature", 0.2)
            put("max_tokens", maxTokens)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
        }
        return body.toString()
    }

    /** 解析 OpenAI 兼容响应，返回 `(正文, 实际模型名)`。 */
    internal fun parseCompletionText(raw: String): Pair<String, String> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: error("接口返回的不是合法 JSON：${raw.take(120)}")
        (root["error"] as? JsonObject)?.let { err ->
            val msg = err["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
            error(msg.ifBlank { "AI 服务返回错误" })
        }
        val model = root["model"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val choices = root["choices"] as? JsonArray
            ?: error("返回体缺少 choices 字段")
        val first = choices.firstOrNull() as? JsonObject
            ?: error("返回体 choices 为空")
        val message = first["message"] as? JsonObject
        val content = extractTextField(message?.get("content"))
            .ifBlank { extractTextField(message?.get("reasoning_content")) }
            .ifBlank { extractTextField(first["text"]) }
        if (content.isBlank()) error("未从模型响应中提取到解答正文")
        return content to model
    }

    private fun extractTextField(el: kotlinx.serialization.json.JsonElement?): String = when (el) {
        is JsonPrimitive -> el.contentOrNull.orEmpty()
        is JsonArray -> el.mapNotNull { item ->
            (item as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
        }.joinToString("\n")
        else -> ""
    }

    /** 清理常见 Markdown 粗体/标题符号，让手机卡片与 PDF 排版更工整。 */
    internal fun cleanMarkdown(raw: String): String = raw
        .replace(Regex("""(?m)^\s*#{1,6}\s+"""), "")
        .replace("**", "")
        .replace("__", "")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()

    private fun executePost(url: String, apiKey: String, payload: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return MjuHttp.ai.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    (json.parseToJsonElement(body).jsonObject["error"] as? JsonObject)
                        ?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull().orEmpty()
                val hint = when (resp.code) {
                    401 -> "API Key 无效或已过期（HTTP 401）"
                    403 -> "无权访问该模型或账号受限（HTTP 403）"
                    404 -> "接口地址或模型名不存在（HTTP 404）"
                    429 -> "请求过于频繁或余额不足（HTTP 429）"
                    else -> "AI 请求失败（HTTP ${resp.code}）"
                }
                error(if (errMsg.isNotBlank()) "$hint：$errMsg" else hint)
            }
            body
        }
    }

    companion object {
        private val SYSTEM_PROMPT = """
            你是严谨、清晰的高校课程辅导老师。请用简体中文解答学生的错题，严格按以下三段纯文本格式输出（不要使用 Markdown 星号或代码块）：
            【参考答案】
            先给出最直接、准确的答案（选择题标明选项字母与结论，填空题逐空列出，主观题给出得分要点）。
            【解题思路】
            用 2-5 条简洁步骤讲清核心知识点和推导过程。
            【错因提醒】
            若学生有作答，简短指出其错因或易混点；若未作答，给出记忆技巧。
        """.trimIndent()
    }
}
