package com.golf.analyzer

import com.golf.analyzer.data.PhaseScoreSnapshot
import com.golf.analyzer.data.SwingHistoryComparison
import com.golf.analyzer.data.SwingTempoAnalysis
import com.golf.analyzer.data.TempoTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwingHistoryComparisonTest {

    @Test
    fun compare_matchesPhasesAndCalculatesInsights() {
        val older = listOf(
            phase("SETUP", "准备站姿", 60f),
            phase("IMPACT", "击球", 50f),
            phase("FINISH", "收势", 70f)
        )
        val newer = listOf(
            phase("SETUP", "准备站姿", 65f),
            phase("IMPACT", "击球", 62f),
            phase("FINISH", "收势", 68f)
        )

        val result = SwingHistoryComparison.compare(older, newer)

        assertEquals(3, result.phases.size)
        assertEquals(60f, result.olderAverage, 0.01f)
        assertEquals(65f, result.newerAverage, 0.01f)
        assertEquals(5f, result.totalDelta, 0.01f)
        assertEquals("IMPACT", result.strongestImprovement?.phaseName)
        assertEquals(12f, result.strongestImprovement?.delta ?: 0f, 0.01f)
        assertEquals("FINISH", result.largestDecline?.phaseName)
        assertEquals("IMPACT", result.priorityPhase?.phaseName)
    }

    @Test
    fun compare_ignoresPhasesMissingFromEitherAnalysis() {
        val older = listOf(phase("SETUP", "准备站姿", 50f), phase("TOP", "顶点", 80f))
        val newer = listOf(phase("SETUP", "准备站姿", 70f), phase("FINISH", "收势", 90f))

        val result = SwingHistoryComparison.compare(older, newer)

        assertEquals(1, result.phases.size)
        assertEquals("SETUP", result.phases.single().phaseName)
        assertEquals(20f, result.totalDelta, 0.01f)
    }

    @Test
    fun compare_emptyInputReturnsSafeEmptySummary() {
        val result = SwingHistoryComparison.compare(emptyList(), emptyList())

        assertEquals(0f, result.olderAverage, 0.01f)
        assertEquals(0f, result.newerAverage, 0.01f)
        assertEquals(0f, result.totalDelta, 0.01f)
        assertNull(result.strongestImprovement)
        assertNull(result.largestDecline)
        assertNull(result.priorityPhase)
    }

    @Test
    fun compare_ordersMatchedPhasesByRealPositionIndex() {
        val older = listOf(
            phase("P10", "击球瞬间", 72f, 10),
            phase("P02", "起杆初段", 68f, 2),
            phase("P06", "上杆顶点", 75f, 6)
        )
        val newer = listOf(
            phase("P06", "上杆顶点", 78f, 6),
            phase("P10", "击球瞬间", 80f, 10),
            phase("P02", "起杆初段", 70f, 2)
        )

        val result = SwingHistoryComparison.compare(older, newer)

        assertEquals(listOf("P02", "P06", "P10"), result.phases.map { it.phaseName })
        assertEquals(listOf(2, 6, 10), result.phases.map { it.positionIndex })
    }

    @Test
    fun compareTempo_detectsImprovementTowardTargetRatio() {
        val result = SwingHistoryComparison.compareTempo(
            older = tempo(score = 72f, ratio = 2.2f),
            newer = tempo(score = 91f, ratio = 2.7f)
        )

        assertEquals(19f, result?.scoreDelta ?: 0f, 0.01f)
        assertEquals(TempoTrend.IMPROVED, result?.trend)
    }

    @Test
    fun compareTempo_requiresBothAnalysesAndRecognizesStableResult() {
        assertNull(SwingHistoryComparison.compareTempo(tempo(90f, 2.8f), null))

        val stable = SwingHistoryComparison.compareTempo(
            older = tempo(score = 90f, ratio = 2.82f),
            newer = tempo(score = 91f, ratio = 2.86f)
        )
        assertEquals(TempoTrend.STABLE, stable?.trend)
    }

    private fun phase(name: String, chineseName: String, score: Float, positionIndex: Int = 0) = PhaseScoreSnapshot(
        phaseName = name,
        displayName = name.lowercase().replaceFirstChar { it.uppercase() },
        chineseName = chineseName,
        score = score,
        positionIndex = positionIndex
    )

    private fun tempo(score: Float, ratio: Float) = SwingTempoAnalysis(
        backswingMs = 2400f,
        downswingMs = 800f,
        transitionMs = 120f,
        followThroughMs = 900f,
        totalSwingMs = 4100f,
        ratio = ratio,
        score = score,
        rating = "节奏稳定",
        advice = emptyList()
    )
}
