package com.golf.analyzer.data

import kotlin.math.abs

data class PhaseScoreSnapshot(
    val phaseName: String,
    val displayName: String,
    val chineseName: String,
    val score: Float,
    val positionIndex: Int = 0
)

data class PhaseScoreDelta(
    val phaseName: String,
    val displayName: String,
    val chineseName: String,
    val olderScore: Float,
    val newerScore: Float,
    val positionIndex: Int
) {
    val delta: Float = newerScore - olderScore
}

data class SwingComparisonSummary(
    val phases: List<PhaseScoreDelta>,
    val olderAverage: Float,
    val newerAverage: Float,
    val strongestImprovement: PhaseScoreDelta?,
    val largestDecline: PhaseScoreDelta?,
    val priorityPhase: PhaseScoreDelta?
) {
    val totalDelta: Float = newerAverage - olderAverage
}

data class TempoSnapshot(
    val score: Float,
    val ratio: Float
)

data class TempoComparisonSummary(
    val older: TempoSnapshot,
    val newer: TempoSnapshot
) {
    val scoreDelta: Float = newer.score - older.score
    val targetDistanceDelta: Float = abs(newer.ratio - TARGET_RATIO) - abs(older.ratio - TARGET_RATIO)

    val trend: TempoTrend = when {
        scoreDelta > 2f || targetDistanceDelta < -0.08f -> TempoTrend.IMPROVED
        scoreDelta < -2f || targetDistanceDelta > 0.08f -> TempoTrend.DECLINED
        else -> TempoTrend.STABLE
    }

    companion object {
        private const val TARGET_RATIO = 3f
    }
}

enum class TempoTrend {
    IMPROVED,
    STABLE,
    DECLINED
}

object SwingHistoryComparison {

    fun compare(
        older: List<PhaseScoreSnapshot>,
        newer: List<PhaseScoreSnapshot>
    ): SwingComparisonSummary {
        val newerByPhase = newer.associateBy { it.phaseName }
        val matched = older.mapNotNull { old ->
            newerByPhase[old.phaseName]?.let { current ->
                PhaseScoreDelta(
                    phaseName = old.phaseName,
                    displayName = current.displayName,
                    chineseName = current.chineseName,
                    olderScore = old.score,
                    newerScore = current.score,
                    positionIndex = current.positionIndex.takeIf { it > 0 } ?: old.positionIndex
                )
            }
        }.sortedWith(
            compareBy<PhaseScoreDelta> { it.positionIndex.takeIf { index -> index > 0 } ?: Int.MAX_VALUE }
                .thenBy { it.phaseName }
        )
        val olderAverage = matched.map { it.olderScore }.averageOrZero()
        val newerAverage = matched.map { it.newerScore }.averageOrZero()
        return SwingComparisonSummary(
            phases = matched,
            olderAverage = olderAverage,
            newerAverage = newerAverage,
            strongestImprovement = matched.maxByOrNull { it.delta },
            largestDecline = matched.minByOrNull { it.delta }?.takeIf { it.delta < -0.5f },
            priorityPhase = matched.minByOrNull { it.newerScore }
        )
    }

    fun compareTempo(older: SwingTempoAnalysis?, newer: SwingTempoAnalysis?): TempoComparisonSummary? {
        if (older == null || newer == null) return null
        return TempoComparisonSummary(
            older = TempoSnapshot(score = older.score, ratio = older.ratio),
            newer = TempoSnapshot(score = newer.score, ratio = newer.ratio)
        )
    }

    private fun List<Float>.averageOrZero(): Float {
        return if (isEmpty()) 0f else average().toFloat()
    }
}
