package com.golf.analyzer.data
import java.util.Collections.emptyList
import java.util.Collections.emptyMap
data class SwingScore(
    val total: Float = 0f,
    val grade: String = "BEGINNER",
    val details: Map<String, Float> = emptyMap(),
    val tips: List<String> = emptyList()
)