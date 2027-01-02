package com.mju.sdk.ai

import kotlinx.serialization.Serializable

/**
 * OpenAI 兼容大模型服务快捷预设。
 */
data class AiProviderPreset(
    val id: String,
    val name: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val hint: String
)

object AiProviderPresets {
    val deepseek = AiProviderPreset(
        id = "deepseek",
        name = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        hint = "性价比高，适合批量错题解答"
    )
    val dashscope = AiProviderPreset(
        id = "dashscope",
        name = "通义千问",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-plus",
        hint = "国内直连稳定，支持阿里云百炼 Key"
    )
    val siliconflow = AiProviderPreset(
        id = "siliconflow",
        name = "硅基流动",
        defaultBaseUrl = "https://api.siliconflow.cn/v1",
        defaultModel = "Qwen/Qwen2.5-7B-Instruct",
        hint = "国内聚合节点，多款开源模型可选"
    )
    val gemini = AiProviderPreset(
        id = "gemini",
        name = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-2.5-flash",
        hint = "Google OpenAI 兼容端点"
    )
    val openai = AiProviderPreset(
        id = "openai",
        name = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        hint = "官方接口或兼容中转"
    )
    val custom = AiProviderPreset(
        id = "custom",
        name = "自定义",
        defaultBaseUrl = "",
        defaultModel = "",
        hint = "任意 OpenAI Chat Completions 兼容端点"
    )

    val all: List<AiProviderPreset> = listOf(
        deepseek,
        dashscope,
        siliconflow,
        gemini,
        openai,
        custom
    )

    fun resolve(id: String?): AiProviderPreset =
        all.firstOrNull { it.id == id } ?: deepseek
}

/**
 * AI 错题解答非敏感配置（存 `mju_prefs`；API Key 独立走 Keystore 加密存 `mju_secure`）。
 */
@Serializable
data class AiSolverConfig(
    val providerId: String = AiProviderPresets.deepseek.id,
    val baseUrl: String = AiProviderPresets.deepseek.defaultBaseUrl,
    val model: String = AiProviderPresets.deepseek.defaultModel,
    /** 是否已在 Keystore 中保存 API Key（仅 UI 展示态，不承载明文） */
    val hasApiKey: Boolean = false,
    /** 优先查本校 RAG 共享题库（0 Token 秒答，免 Key 也可查已收录原题） */
    val enableCampusRag: Boolean = true,
    /** AI 解完新题后匿名共享题干与解析到本校题库（绝不上传个人信息/Key） */
    val contributeToCampusBank: Boolean = true,
    /** 本校 RAG 后端基址（可选；留空表示未启用远端共享题库，支持填入自建或备案 HTTPS 域名） */
    val campusRagBaseUrl: String = CampusRagClient.DEFAULT_BASE_URL
) {
    /** 归一化成可直接 POST 的 `/chat/completions` 完整地址。 */
    fun chatCompletionsUrl(): String {
        val raw = baseUrl.trim().trimEnd('/')
        if (raw.isBlank()) return ""
        if (raw.endsWith("/chat/completions", ignoreCase = true)) return raw
        return "$raw/chat/completions"
    }

    val isReady: Boolean
        get() = hasApiKey && baseUrl.isNotBlank() && model.isNotBlank()

    val isCampusRagReady: Boolean
        get() = enableCampusRag && campusRagBaseUrl.isNotBlank()

    fun normalized(): AiSolverConfig = copy(
        providerId = AiProviderPresets.resolve(providerId).id,
        baseUrl = baseUrl.trim().trimEnd('/'),
        model = model.trim(),
        campusRagBaseUrl = campusRagBaseUrl.trim().trimEnd('/').ifBlank { CampusRagClient.DEFAULT_BASE_URL }
    )
}
