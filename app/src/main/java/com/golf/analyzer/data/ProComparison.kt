package com.golf.analyzer.data

data class ProComparison(
    val player: String = "Rory McIlroy",
    val score: Float = 0f,
    val deltas: Map<String, Float> = emptyMap(),
    val advice: List<String> = emptyList()
)
