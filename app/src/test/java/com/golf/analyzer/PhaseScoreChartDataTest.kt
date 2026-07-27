package com.golf.analyzer

import com.golf.analyzer.data.PhaseScoreEntry
import com.golf.analyzer.data.buildPhaseScoreChartData
import com.golf.analyzer.data.scoreDisplayValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhaseScoreChartDataTest {

    @Test
    fun `chart data follows position order and identifies exact extremes`() {
        val data = buildPhaseScoreChartData(
            listOf(
                PhaseScoreEntry("P04", "半程上杆", 4, 61.2f),
                PhaseScoreEntry("P01", "瞄准站位", 1, 84.3f),
                PhaseScoreEntry("P03", "起杆中段", 3, 66.0f),
                PhaseScoreEntry("P02", "起杆初段", 2, 79.0f)
            )
        )

        requireNotNull(data)
        assertEquals(listOf("P01", "P02", "P03", "P04"), data.entries.map { it.phaseName })
        assertEquals("P01", data.strongest.phaseName)
        assertEquals("P04", data.weakest.phaseName)
        assertEquals(72.625f, data.averageScore, 0.001f)
    }

    @Test
    fun `chart data drops invalid values and clamps display range`() {
        val data = buildPhaseScoreChartData(
            listOf(
                PhaseScoreEntry("P01", "瞄准站位", 1, Float.NaN),
                PhaseScoreEntry("P02", "起杆初段", 2, -5f),
                PhaseScoreEntry("P03", "起杆中段", 3, 108f)
            )
        )

        requireNotNull(data)
        assertEquals(listOf(0f, 100f), data.entries.map { it.score })
        assertEquals(50f, data.averageScore, 0.001f)
    }

    @Test
    fun `chart data is absent when no finite stage score exists`() {
        assertNull(
            buildPhaseScoreChartData(
                listOf(PhaseScoreEntry("P01", "瞄准站位", 1, Float.POSITIVE_INFINITY))
            )
        )
    }

    @Test
    fun `display score uses one rounded and clamped rule`() {
        assertEquals(69, scoreDisplayValue(68.66084f))
        assertEquals(70, scoreDisplayValue(69.61979f))
        assertEquals(89, scoreDisplayValue(88.50224f))
        assertEquals(0, scoreDisplayValue(Float.NaN))
        assertEquals(100, scoreDisplayValue(120f))
    }
}
