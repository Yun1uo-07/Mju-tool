package com.mju.sdk.ai

import com.mju.sdk.chaoxing.CxQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSdkTest {

    @Test
    fun configNormalizationAndPromptBuildingWork() {
        val cfg = AiSolverConfig(
            providerId = "unknown_provider",
            baseUrl = "https://api.example.com/v1/",
            model = "  deepseek-chat  ",
            hasApiKey = true
        ).normalized()

        assertEquals(AiProviderPresets.deepseek.id, cfg.providerId)
        assertEquals("https://api.example.com/v1/chat/completions", cfg.chatCompletionsUrl())
        assertTrue(cfg.isReady)

        val notReady = cfg.copy(hasApiKey = false)
        assertFalse(notReady.isReady)
        assertEquals("", CampusRagClient.DEFAULT_BASE_URL)
        assertFalse(cfg.isCampusRagReady)
        assertTrue(cfg.copy(campusRagBaseUrl = "https://rag.example.com").isCampusRagReady)

        val client = AiSolverClient()
        val prompt = client.buildQuestionPrompt(
            CxQuestion(
                courseName = "操作系统",
                typeLabel = "单选题",
                title = "进程与线程的核心区别是什么？",
                options = listOf("A. 资源分配单位不同", "B. 无区别"),
                myAnswer = "B",
                rightAnswer = "A"
            )
        )
        assertTrue(prompt.contains("操作系统"))
        assertTrue(prompt.contains("标准答案：A"))

        val (answer, model) = client.parseCompletionText(
            """{"model":"deepseek-chat","choices":[{"message":{"content":"### 【参考答案】\n**A**"}}]}"""
        )
        assertEquals("deepseek-chat", model)
        assertEquals("【参考答案】\nA", client.cleanMarkdown(answer))
    }
}
