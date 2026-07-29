package com.golf.analyzer.data

data class ScorePhaseSummary(
    val phase: String,
    val displayName: String,
    val chineseName: String,
    val positionIndex: Int,
    val score: Float
)

data class ScoreSummary(
    val confidence: Float,
    val confidenceLevel: String,
    val phaseSpread: Float,
    val consistencyScore: Float,
    val referenceCoverage: Float,
    val analyzedPhaseCount: Int,
    val strongestPhase: ScorePhaseSummary?,
    val weakestPhase: ScorePhaseSummary?,
    val components: Map<String, Float>,
    val message: String
)
