package com.golf.analyzer.data

data class LocalTrainingRecommendation(
    val title: String,
    val action: String,
    val reason: String
)

data class LocalTrainingAdvice(
    val summary: String,
    val recommendations: List<LocalTrainingRecommendation>,
    val safetyNote: String,
    val generator: String,
    val model: String,
    val inferenceMs: Float,
    val fallbackReason: String?
) {
    val generatedByModel: Boolean
        get() = generator == "local-llm"

    fun displayText(): String = buildString {
        append(summary)
        recommendations.forEachIndexed { index, item ->
            append("\n\n${index + 1}. ${item.title}\n")
            append(item.action)
            if (item.reason.isNotBlank()) append("\n原因：${item.reason}")
        }
        if (safetyNote.isNotBlank()) append("\n\n安全提示：$safetyNote")
    }
}
