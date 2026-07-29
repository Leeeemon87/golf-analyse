package com.golf.analyzer

import com.golf.analyzer.data.AnalysisReportInput
import com.golf.analyzer.data.AnalysisReportOptions
import com.golf.analyzer.data.AnalysisReportPhase
import com.golf.analyzer.data.AnalysisReportPreset
import com.golf.analyzer.data.AnalysisReportPresetOptions
import com.golf.analyzer.data.AnalysisTextReportBuilder
import com.golf.analyzer.data.PersonalBaselineSummary
import com.golf.analyzer.data.PersonalBaselineTrend
import com.golf.analyzer.data.ScorePhaseSummary
import com.golf.analyzer.data.ScoreSummary
import com.golf.analyzer.data.SwingTempoAnalysis
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisTextReportTest {

    @Test
    fun `report contains reliability baseline tempo phases and training focus`() {
        val report = AnalysisTextReportBuilder.build(
            AnalysisReportInput(
                referencePlayer = "Rory McIlroy",
                totalScore = 73.03f,
                grade = "ADVANCED",
                phases = listOf(
                    phase(4, "P04", "半程上杆", 61.21f),
                    phase(1, "P01", "瞄准站位", 84.34f)
                ),
                tempo = tempo(),
                scoreSummary = scoreSummary(),
                personalBaseline = baseline()
            )
        )

        assertTrue(report.contains("总分：73.0（ADVANCED）"))
        assertTrue(report.contains("可信度：100.0（高）"))
        assertTrue(report.contains("同参考近 3 次均分 52.0，本次 +21.0"))
        assertTrue(report.contains("节奏比：2.66 : 1"))
        assertTrue(report.indexOf("P01 瞄准站位") < report.indexOf("P04 半程上杆"))
        assertTrue(report.contains("优先提升：半程上杆 61.2"))
    }

    @Test
    fun `report omits unavailable optional sections for old history`() {
        val report = AnalysisTextReportBuilder.build(
            AnalysisReportInput(
                referencePlayer = "Rory McIlroy",
                totalScore = 41f,
                grade = "BEGINNER",
                phases = listOf(phase(1, "P01", "瞄准站位", 42f))
            )
        )

        assertFalse(report.contains("[评分可信度]"))
        assertFalse(report.contains("[个人基线]"))
        assertFalse(report.contains("[挥杆节奏]"))
        assertTrue(report.contains("[阶段分数]"))
    }

    @Test
    fun `report removes line breaks from user visible labels and skips invalid phases`() {
        val report = AnalysisTextReportBuilder.build(
            AnalysisReportInput(
                referencePlayer = "Rory\nMcIlroy",
                totalScore = 70f,
                grade = "ADVANCED",
                phases = listOf(
                    phase(1, "P01", "瞄准\n站位", 70f),
                    phase(2, "P02", "无效", Float.NaN)
                )
            )
        )

        assertTrue(report.contains("职业参考：Rory McIlroy"))
        assertTrue(report.contains("P01 瞄准 站位：70.0"))
        assertFalse(report.contains("无效"))
    }

    @Test
    fun `report options remove selected optional sections but preserve core results`() {
        val input = AnalysisReportInput(
            referencePlayer = "Rory McIlroy",
            totalScore = 73f,
            grade = "ADVANCED",
            phases = listOf(phase(1, "P01", "瞄准站位", 84f)),
            tempo = tempo(),
            scoreSummary = scoreSummary(),
            personalBaseline = baseline()
        )
        val report = AnalysisTextReportBuilder.build(
            input,
            AnalysisReportOptions(
                includeScoreSummary = false,
                includePersonalBaseline = false,
                includeTempo = false,
                includeTrainingFocus = false
            )
        )

        assertFalse(report.contains("[评分可信度]"))
        assertFalse(report.contains("[个人基线]"))
        assertFalse(report.contains("[挥杆节奏]"))
        assertFalse(report.contains("[训练重点]"))
        assertTrue(report.contains("总分：73.0（ADVANCED）"))
        assertTrue(report.contains("[阶段分数]"))
        assertTrue(report.contains("2D 动作相似度"))
    }

    @Test
    fun `report document exposes only available sections and counts current selection`() {
        val document = AnalysisTextReportBuilder.document(
            AnalysisReportInput(
                referencePlayer = "Rory McIlroy",
                totalScore = 41f,
                grade = "BEGINNER",
                phases = listOf(phase(1, "P01", "瞄准站位", 42f)),
                tempo = tempo()
            )
        )

        assertTrue(document.scoreSummary == null)
        assertTrue(document.personalBaseline == null)
        assertTrue(document.trainingFocus == null)
        assertTrue(document.tempo != null)
        assertTrue(document.selectedSectionCount() == 4)
        assertTrue(
            document.selectedSectionCount(AnalysisReportOptions(includeTempo = false)) == 3
        )
    }

    @Test
    fun `report presets provide full coach and minimal privacy levels`() {
        val full = AnalysisReportPresetOptions.forPreset(AnalysisReportPreset.FULL)
        val coach = AnalysisReportPresetOptions.forPreset(AnalysisReportPreset.COACH)
        val minimal = AnalysisReportPresetOptions.forPreset(AnalysisReportPreset.MINIMAL)

        assertTrue(full.includeScoreSummary && full.includePersonalBaseline)
        assertTrue(coach.includeScoreSummary && coach.includeTempo && coach.includeTrainingFocus)
        assertFalse(coach.includePersonalBaseline)
        assertFalse(minimal.includeScoreSummary)
        assertFalse(minimal.includePersonalBaseline)
        assertFalse(minimal.includeTempo)
        assertFalse(minimal.includeTrainingFocus)
    }

    @Test
    fun `preset matching recognizes templates and leaves custom choices unclassified`() {
        assertTrue(
            AnalysisReportPresetOptions.matchingPreset(AnalysisReportOptions()) ==
                AnalysisReportPreset.FULL
        )
        assertTrue(
            AnalysisReportPresetOptions.matchingPreset(
                AnalysisReportOptions(includePersonalBaseline = false)
            ) == AnalysisReportPreset.COACH
        )
        assertTrue(
            AnalysisReportPresetOptions.matchingPreset(
                AnalysisReportOptions(includeTempo = false)
            ) == null
        )
    }

    private fun phase(index: Int, name: String, chinese: String, score: Float) = AnalysisReportPhase(
        positionIndex = index,
        phaseName = name,
        chineseName = chinese,
        score = score
    )

    private fun tempo() = SwingTempoAnalysis(
        backswingMs = 2500f,
        downswingMs = 940f,
        transitionMs = 120f,
        followThroughMs = 800f,
        totalSwingMs = 4240f,
        ratio = 2.66f,
        score = 91f,
        rating = "节奏稳定",
        advice = emptyList()
    )

    private fun baseline() = PersonalBaselineSummary(
        recentSampleSize = 3,
        recentAverage = 52f,
        deltaFromRecent = 21f,
        previousBest = 73f,
        isPersonalBest = false,
        historicalRank = 1,
        comparableSessionCount = 4,
        trend = PersonalBaselineTrend.IMPROVING
    )

    private fun scoreSummary() = ScoreSummary(
        confidence = 100f,
        confidenceLevel = "高",
        phaseSpread = 23f,
        consistencyScore = 83f,
        referenceCoverage = 1f,
        analyzedPhaseCount = 12,
        strongestPhase = ScorePhaseSummary("P01", "Address", "瞄准站位", 1, 84.34f),
        weakestPhase = ScorePhaseSummary("P04", "Half Backswing", "半程上杆", 4, 61.21f),
        components = mapOf("poseSimilarity" to 78f, "jointAngles" to 65f),
        message = ""
    )
}
