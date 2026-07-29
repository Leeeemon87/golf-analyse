package com.golf.analyzer

import com.golf.analyzer.data.LocalTrainingAdvice
import com.golf.analyzer.data.LocalTrainingRecommendation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTrainingAdviceTest {

    @Test
    fun displayTextKeepsActionReasonAndSafetyContext() {
        val advice = LocalTrainingAdvice(
            summary = "先稳定半程上杆。",
            recommendations = listOf(
                LocalTrainingRecommendation(
                    title = "慢速一体化起杆",
                    action = "以 50% 速度完成 8 次空挥。",
                    reason = "半程上杆是最低分阶段。"
                )
            ),
            safetyNote = "练习前充分热身。",
            generator = "local-llm",
            model = "Qwen2.5-0.5B-Instruct Q4_K_M",
            inferenceMs = 1800f,
            fallbackReason = null
        )

        val text = advice.displayText()

        assertTrue(advice.generatedByModel)
        assertTrue(text.contains("1. 慢速一体化起杆"))
        assertTrue(text.contains("原因：半程上杆是最低分阶段。"))
        assertTrue(text.contains("安全提示：练习前充分热身。"))
    }

    @Test
    fun fallbackResponseIsNotReportedAsModelGenerated() {
        val advice = LocalTrainingAdvice(
            summary = "使用确定性计划。",
            recommendations = emptyList(),
            safetyNote = "",
            generator = "rule-fallback",
            model = "Qwen2.5-0.5B-Instruct Q4_K_M",
            inferenceMs = 0f,
            fallbackReason = "model unavailable"
        )

        assertFalse(advice.generatedByModel)
    }
}
