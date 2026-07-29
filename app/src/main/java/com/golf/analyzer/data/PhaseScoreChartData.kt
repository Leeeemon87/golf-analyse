package com.golf.analyzer.data

import kotlin.math.roundToInt

data class PhaseScoreEntry(
    val phaseName: String,
    val chineseName: String,
    val positionIndex: Int,
    val score: Float
)

data class PhaseScoreChartData(
    val entries: List<PhaseScoreEntry>,
    val averageScore: Float,
    val strongestIndex: Int,
    val weakestIndex: Int
) {
    val strongest: PhaseScoreEntry get() = entries[strongestIndex]
    val weakest: PhaseScoreEntry get() = entries[weakestIndex]
}

fun scoreDisplayValue(score: Float): Int =
    score.takeIf { it.isFinite() }?.coerceIn(0f, 100f)?.roundToInt() ?: 0

fun buildPhaseScoreChartData(entries: List<PhaseScoreEntry>): PhaseScoreChartData? {
    val orderedEntries = entries
        .filter { it.score.isFinite() }
        .map { it.copy(score = it.score.coerceIn(0f, 100f)) }
        .sortedWith(compareBy<PhaseScoreEntry> { it.positionIndex }.thenBy { it.phaseName })

    if (orderedEntries.isEmpty()) return null

    val strongestIndex = orderedEntries.indices.maxByOrNull { orderedEntries[it].score } ?: 0
    val weakestIndex = orderedEntries.indices.minByOrNull { orderedEntries[it].score } ?: 0
    return PhaseScoreChartData(
        entries = orderedEntries,
        averageScore = orderedEntries.map { it.score }.average().toFloat(),
        strongestIndex = strongestIndex,
        weakestIndex = weakestIndex
    )
}
