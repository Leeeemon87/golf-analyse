package com.golf.analyzer.data

data class BaselineSession(
    val id: String,
    val pro: String,
    val score: Float,
    val createdAtMillis: Long,
    val algorithmVersion: String? = null
)

enum class PersonalBaselineTrend {
    IMPROVING,
    STABLE,
    BELOW_BASELINE
}

data class PersonalBaselineSummary(
    val recentSampleSize: Int,
    val recentAverage: Float,
    val deltaFromRecent: Float,
    val previousBest: Float,
    val isPersonalBest: Boolean,
    val historicalRank: Int,
    val comparableSessionCount: Int,
    val trend: PersonalBaselineTrend
)

fun sameScoringAlgorithm(first: String?, second: String?): Boolean =
    first?.trim()?.takeIf { it.isNotEmpty() } == second?.trim()?.takeIf { it.isNotEmpty() }

object PersonalBaselineAnalyzer {

    fun analyze(
        current: BaselineSession,
        sessions: List<BaselineSession>,
        recentLimit: Int = 5
    ): PersonalBaselineSummary? {
        if (!current.score.isFinite() || recentLimit <= 0) return null
        val comparable = sessions
            .asSequence()
            .filter { it.id != current.id }
            .filter { it.pro == current.pro }
            .filter { sameScoringAlgorithm(it.algorithmVersion, current.algorithmVersion) }
            .filter { it.createdAtMillis < current.createdAtMillis }
            .filter { it.score.isFinite() }
            .sortedByDescending { it.createdAtMillis }
            .toList()
        if (comparable.isEmpty()) return null

        val recent = comparable.take(recentLimit)
        val recentAverage = recent.map { it.score }.average().toFloat()
        val delta = current.score - recentAverage
        val previousBest = comparable.maxOf { it.score }
        val trend = when {
            delta > 2f -> PersonalBaselineTrend.IMPROVING
            delta < -2f -> PersonalBaselineTrend.BELOW_BASELINE
            else -> PersonalBaselineTrend.STABLE
        }
        val historicalRank = 1 + comparable.count { it.score > current.score + 0.5f }
        return PersonalBaselineSummary(
            recentSampleSize = recent.size,
            recentAverage = recentAverage,
            deltaFromRecent = delta,
            previousBest = previousBest,
            isPersonalBest = current.score > previousBest + 0.5f,
            historicalRank = historicalRank,
            comparableSessionCount = comparable.size + 1,
            trend = trend
        )
    }

}
