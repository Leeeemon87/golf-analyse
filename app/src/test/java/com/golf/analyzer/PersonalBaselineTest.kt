package com.golf.analyzer

import com.golf.analyzer.data.BaselineSession
import com.golf.analyzer.data.PersonalBaselineAnalyzer
import com.golf.analyzer.data.PersonalBaselineTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalBaselineTest {

    @Test
    fun `baseline uses five latest earlier sessions with the same reference`() {
        val current = session("current", "Rory", 80f, 100L)
        val history = listOf(
            session("future", "Rory", 99f, 110L),
            session("other-pro", "Tiger", 10f, 99L),
            session("a", "Rory", 70f, 90L),
            session("b", "Rory", 72f, 80L),
            session("c", "Rory", 74f, 70L),
            session("d", "Rory", 76f, 60L),
            session("e", "Rory", 78f, 50L),
            session("too-old-for-average", "Rory", 30f, 40L)
        )

        val result = PersonalBaselineAnalyzer.analyze(current, history)

        requireNotNull(result)
        assertEquals(5, result.recentSampleSize)
        assertEquals(74f, result.recentAverage, 0.001f)
        assertEquals(6f, result.deltaFromRecent, 0.001f)
        assertEquals(7, result.comparableSessionCount)
        assertEquals(PersonalBaselineTrend.IMPROVING, result.trend)
    }

    @Test
    fun `baseline identifies a new personal best and historical rank`() {
        val result = PersonalBaselineAnalyzer.analyze(
            current = session("current", "Rory", 86f, 100L),
            sessions = listOf(
                session("a", "Rory", 82f, 90L),
                session("b", "Rory", 85f, 80L),
                session("c", "Rory", 70f, 70L)
            )
        )

        requireNotNull(result)
        assertTrue(result.isPersonalBest)
        assertEquals(1, result.historicalRank)
        assertEquals(4, result.comparableSessionCount)
        assertEquals(85f, result.previousBest, 0.001f)
    }

    @Test
    fun `baseline reports a result below recent level without calling it a best`() {
        val result = PersonalBaselineAnalyzer.analyze(
            current = session("current", "Rory", 65f, 100L),
            sessions = listOf(
                session("a", "Rory", 80f, 90L),
                session("b", "Rory", 70f, 80L),
                session("c", "Rory", 60f, 70L)
            )
        )

        requireNotNull(result)
        assertFalse(result.isPersonalBest)
        assertEquals(3, result.historicalRank)
        assertEquals(PersonalBaselineTrend.BELOW_BASELINE, result.trend)
    }

    @Test
    fun `baseline treats a two point difference as stable`() {
        val result = PersonalBaselineAnalyzer.analyze(
            current = session("current", "Rory", 72f, 100L),
            sessions = listOf(
                session("a", "Rory", 70f, 90L),
                session("invalid", "Rory", Float.NaN, 80L)
            )
        )

        requireNotNull(result)
        assertEquals(1, result.recentSampleSize)
        assertEquals(PersonalBaselineTrend.STABLE, result.trend)
    }

    @Test
    fun `baseline is absent without a comparable earlier session`() {
        assertNull(
            PersonalBaselineAnalyzer.analyze(
                current = session("current", "Rory", 80f, 100L),
                sessions = listOf(
                    session("future", "Rory", 90f, 110L),
                    session("other", "Tiger", 70f, 90L)
                )
            )
        )
    }

    @Test
    fun `baseline is absent for an invalid current score`() {
        assertNull(
            PersonalBaselineAnalyzer.analyze(
                current = session("current", "Rory", Float.POSITIVE_INFINITY, 100L),
                sessions = listOf(session("older", "Rory", 70f, 90L))
            )
        )
    }

    @Test
    fun `baseline excludes scores produced by a different algorithm version`() {
        val result = PersonalBaselineAnalyzer.analyze(
            current = session("current", "Rory", 68f, 100L, "score-v4"),
            sessions = listOf(
                session("v4-a", "Rory", 66f, 90L, "score-v4"),
                session("v3-high", "Rory", 82f, 80L, "score-v3"),
                session("v2-low", "Rory", 41f, 70L, "score-v2")
            )
        )

        requireNotNull(result)
        assertEquals(1, result.recentSampleSize)
        assertEquals(66f, result.recentAverage, 0.001f)
        assertEquals(2f, result.deltaFromRecent, 0.001f)
        assertEquals(2, result.comparableSessionCount)
        assertEquals(PersonalBaselineTrend.STABLE, result.trend)
    }

    private fun session(
        id: String,
        pro: String,
        score: Float,
        createdAt: Long,
        algorithmVersion: String? = null
    ) = BaselineSession(
        id = id,
        pro = pro,
        score = score,
        createdAtMillis = createdAt,
        algorithmVersion = algorithmVersion
    )
}
