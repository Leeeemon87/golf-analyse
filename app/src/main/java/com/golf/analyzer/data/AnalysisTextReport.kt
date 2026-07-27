package com.golf.analyzer.data

import java.util.Locale

data class AnalysisReportPhase(
    val positionIndex: Int,
    val phaseName: String,
    val chineseName: String,
    val score: Float
)

data class AnalysisReportInput(
    val referencePlayer: String,
    val totalScore: Float,
    val grade: String,
    val phases: List<AnalysisReportPhase>,
    val tempo: SwingTempoAnalysis? = null,
    val scoreSummary: ScoreSummary? = null,
    val personalBaseline: PersonalBaselineSummary? = null
)

data class AnalysisReportOptions(
    val includeScoreSummary: Boolean = true,
    val includePersonalBaseline: Boolean = true,
    val includeTempo: Boolean = true,
    val includeTrainingFocus: Boolean = true
)

enum class AnalysisReportPreset {
    FULL,
    COACH,
    MINIMAL
}

object AnalysisReportPresetOptions {
    fun forPreset(preset: AnalysisReportPreset): AnalysisReportOptions = when (preset) {
        AnalysisReportPreset.FULL -> AnalysisReportOptions()
        AnalysisReportPreset.COACH -> AnalysisReportOptions(includePersonalBaseline = false)
        AnalysisReportPreset.MINIMAL -> AnalysisReportOptions(
            includeScoreSummary = false,
            includePersonalBaseline = false,
            includeTempo = false,
            includeTrainingFocus = false
        )
    }

    fun matchingPreset(options: AnalysisReportOptions): AnalysisReportPreset? =
        AnalysisReportPreset.values().firstOrNull { forPreset(it) == options }
}

data class AnalysisReportDocument(
    val summary: String,
    val scoreSummary: String?,
    val personalBaseline: String?,
    val tempo: String?,
    val phases: String?,
    val trainingFocus: String?,
    val disclaimer: String
) {
    fun render(options: AnalysisReportOptions = AnalysisReportOptions()): String = listOfNotNull(
        summary,
        scoreSummary?.takeIf { options.includeScoreSummary },
        personalBaseline?.takeIf { options.includePersonalBaseline },
        tempo?.takeIf { options.includeTempo },
        phases,
        trainingFocus?.takeIf { options.includeTrainingFocus },
        disclaimer
    ).joinToString("\n\n")

    fun selectedSectionCount(options: AnalysisReportOptions = AnalysisReportOptions()): Int =
        2 +
            (if (scoreSummary != null && options.includeScoreSummary) 1 else 0) +
            (if (personalBaseline != null && options.includePersonalBaseline) 1 else 0) +
            (if (tempo != null && options.includeTempo) 1 else 0) +
            (if (phases != null) 1 else 0) +
            (if (trainingFocus != null && options.includeTrainingFocus) 1 else 0)
}

object AnalysisTextReportBuilder {

    fun build(
        input: AnalysisReportInput,
        options: AnalysisReportOptions = AnalysisReportOptions()
    ): String = document(input).render(options)

    fun document(input: AnalysisReportInput): AnalysisReportDocument {
        val summary = buildString {
            appendLine("Golf Analyzer 挥杆分析报告")
            appendLine("职业参考：${singleLine(input.referencePlayer)}")
            appendLine("总分：${number(input.totalScore)}（${singleLine(input.grade)}）")
            append("有效阶段：${input.phases.count { it.score.isFinite() }}")
        }

        val scoreSummary = input.scoreSummary?.let { scoreSummary ->
            buildString {
                appendLine("[评分可信度]")
                appendLine("可信度：${number(scoreSummary.confidence)}（${singleLine(scoreSummary.confidenceLevel)}）")
                appendLine("职业参考覆盖：${number(scoreSummary.referenceCoverage * 100f)}%")
                appendLine("阶段稳定性：${number(scoreSummary.consistencyScore)}")
                val componentText = componentSummary(scoreSummary.components)
                if (componentText.isNotBlank()) append("评分构成：$componentText")
            }.trimEnd()
        }

        val personalBaseline = input.personalBaseline?.let { baseline ->
            buildString {
                appendLine("[个人基线]")
                appendLine(
                    "同参考近 ${baseline.recentSampleSize} 次均分 ${number(baseline.recentAverage)}，" +
                        "本次 ${signed(baseline.deltaFromRecent)}"
                )
                append("历史排名：第 ${baseline.historicalRank}/${baseline.comparableSessionCount}")
                if (baseline.isPersonalBest) append("\n状态：刷新个人最佳")
            }
        }

        val tempo = input.tempo?.let { tempo ->
            buildString {
                appendLine("[挥杆节奏]")
                appendLine("节奏分：${number(tempo.score)}（${singleLine(tempo.rating)}）")
                appendLine("上杆：${seconds(tempo.backswingMs)} · 下杆：${seconds(tempo.downswingMs)}")
                append("节奏比：${twoDecimals(tempo.ratio)} : 1")
            }
        }

        val validPhases = input.phases
            .filter { it.score.isFinite() }
            .sortedWith(compareBy<AnalysisReportPhase> { it.positionIndex }.thenBy { it.phaseName })
        val phases = validPhases.takeIf { it.isNotEmpty() }?.let {
            buildString {
                appendLine("[阶段分数]")
                validPhases.forEach { phase ->
                    val index = phase.positionIndex.toString().padStart(2, '0')
                    appendLine("P$index ${singleLine(phase.chineseName)}：${number(phase.score)}")
                }
            }.trimEnd()
        }

        val trainingFocus = input.scoreSummary?.let { scoreSummary ->
            val strongest = scoreSummary.strongestPhase
            val weakest = scoreSummary.weakestPhase
            if (strongest != null || weakest != null) {
                buildString {
                    appendLine("[训练重点]")
                    strongest?.let { appendLine("相对强项：${singleLine(it.chineseName)} ${number(it.score)}") }
                    weakest?.let { appendLine("优先提升：${singleLine(it.chineseName)} ${number(it.score)}") }
                }.trimEnd()
            } else null
        }

        return AnalysisReportDocument(
            summary = summary,
            scoreSummary = scoreSummary,
            personalBaseline = personalBaseline,
            tempo = tempo,
            phases = phases,
            trainingFocus = trainingFocus,
            disclaimer = "说明：分数表示当前拍摄视角下与所选职业参考的 2D 动作相似度，不等同于差点或击球结果。"
        )
    }

    private fun componentSummary(components: Map<String, Float>): String {
        val labels = linkedMapOf(
            "poseSimilarity" to "姿态",
            "jointAngles" to "关节",
            "biomechanics" to "身体关系",
            "detectionQuality" to "识别"
        )
        return labels.mapNotNull { (key, label) ->
            components[key]?.takeIf { it.isFinite() }?.let { "$label ${number(it)}" }
        }.joinToString(" · ")
    }

    private fun number(value: Float): String = String.format(Locale.ROOT, "%.1f", value)
    private fun twoDecimals(value: Float): String = String.format(Locale.ROOT, "%.2f", value)
    private fun seconds(milliseconds: Float): String = String.format(Locale.ROOT, "%.2fs", milliseconds / 1_000f)
    private fun signed(value: Float): String = if (value >= 0f) "+${number(value)}" else number(value)
    private fun singleLine(value: String): String = value.replace(Regex("[\\r\\n]+"), " ").trim()
}
