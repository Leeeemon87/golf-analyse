package com.golf.analyzer.data

data class SwingTempoAnalysis(
    val backswingMs: Float,
    val downswingMs: Float,
    val transitionMs: Float,
    val followThroughMs: Float,
    val totalSwingMs: Float,
    val ratio: Float,
    val score: Float,
    val rating: String,
    val advice: List<String>
)
