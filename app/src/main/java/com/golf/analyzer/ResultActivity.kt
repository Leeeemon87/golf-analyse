package com.golf.analyzer

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.golf.analyzer.databinding.ActivityResultBinding
import com.golf.analyzer.data.AnalysisReportInput
import com.golf.analyzer.data.AnalysisReportPhase
import com.golf.analyzer.data.AnalysisTextReportBuilder
import com.golf.analyzer.data.BaselineSession
import com.golf.analyzer.data.PhaseScoreEntry
import com.golf.analyzer.data.PersonalBaselineAnalyzer
import com.golf.analyzer.data.PersonalBaselineSummary
import com.golf.analyzer.data.PersonalBaselineTrend
import com.golf.analyzer.data.buildPhaseScoreChartData
import com.golf.analyzer.data.scoreDisplayValue
import com.golf.analyzer.net.AnalysisBackendClient
import com.golf.analyzer.ui.PoseThumbnailAdapter
import com.golf.analyzer.ui.applySystemBarPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class ResultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityResultBinding
    private val backendClient by lazy { AnalysisBackendClient(this) }
    private var currentBaselineSummary: PersonalBaselineSummary? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResultBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = true

        val app = application as GolfApp
        val poses = app.lastCapturedPoseList.ifEmpty {
            SwingPhase.ALL.mapNotNull { app.lastCapturedPoses[it] }
        }
        android.util.Log.d("GOLF", "结果页收到阶段数: ${poses.size}, 详情: ${poses.map { it.phase.name }}")
        if (poses.isEmpty()) {
            finish()
            return
        }

        val stageAverageScore = poses.map { it.score.total }.average().toFloat()
        val totalScore = app.lastTotalScore
            ?.takeIf { it.isFinite() }
            ?.coerceIn(0f, 100f)
            ?: stageAverageScore
        binding.tvTotalScore.text = scoreDisplayValue(totalScore).toString()
        binding.tvGrade.text = gradeForScore(totalScore)
        binding.tvSummary.text = "完成 ${poses.size} 个定格分析 · 点击缩略图查看详情"
        loadPersonalBaseline(app, totalScore)

        app.lastTempoAnalysis?.let { tempo ->
            binding.tempoPanel.visibility = View.VISIBLE
            binding.tvTempoRating.text = "${tempo.rating} · ${"%.0f".format(tempo.score)}分"
            binding.tvBackswingTime.text = formatSeconds(tempo.backswingMs)
            binding.tvDownswingTime.text = formatSeconds(tempo.downswingMs)
            binding.tvTempoRatio.text = String.format(Locale.getDefault(), "%.2f : 1", tempo.ratio)
            binding.tvTempoAdvice.text = tempo.advice.joinToString("\n")
        } ?: run {
            binding.tempoPanel.visibility = View.GONE
        }

        app.lastScoreSummary?.let { summary ->
            binding.scoreSummaryPanel.visibility = View.VISIBLE
            binding.tvScoreConfidence.text =
                "${summary.confidenceLevel} · ${"%.0f".format(summary.confidence)}分"
            binding.tvScoreSummary.text =
                "职业参考 ${"%.0f".format(summary.referenceCoverage * 100f)}% · " +
                    "阶段稳定性 ${"%.0f".format(summary.consistencyScore)}分"
            binding.tvScoreComponents.text = formatComponents(summary.components)
            val strongest = summary.strongestPhase
            val weakest = summary.weakestPhase
            binding.tvScoreHighlights.text = buildString {
                if (strongest != null) {
                    append("强项：${strongest.chineseName} ${"%.0f".format(strongest.score)}分")
                }
                if (weakest != null) {
                    if (isNotEmpty()) append("\n")
                    append("优先提升：${weakest.chineseName} ${"%.0f".format(weakest.score)}分")
                }
            }
        } ?: run {
            binding.scoreSummaryPanel.visibility = View.GONE
        }

        val chartData = buildPhaseScoreChartData(
            poses.map { pose ->
                PhaseScoreEntry(
                    phaseName = pose.phaseName,
                    chineseName = pose.chineseName,
                    positionIndex = pose.positionIndex,
                    score = pose.score.total
                )
            }
        )
        if (chartData != null && chartData.entries.size >= 2) {
            binding.phaseScoreChartPanel.visibility = View.VISIBLE
            binding.phaseScoreChart.setData(chartData)
            binding.tvPhaseChartSummary.text =
                "平均 ${scoreDisplayValue(chartData.averageScore)} · " +
                    "最高 ${chartData.strongest.chineseName} ${scoreDisplayValue(chartData.strongest.score)} · " +
                    "最低 ${chartData.weakest.chineseName} ${scoreDisplayValue(chartData.weakest.score)}"
            binding.phaseScoreChart.setOnPhaseSelectedListener { entry ->
                poses.firstOrNull { it.phaseName == entry.phaseName }?.let { openPoseDetail(it.phaseName) }
            }
        } else {
            binding.phaseScoreChartPanel.visibility = View.GONE
        }

        binding.rvPoses.layoutManager = GridLayoutManager(this, 2)
        binding.rvPoses.adapter = PoseThumbnailAdapter(poses) { pose ->
            openPoseDetail(pose.phaseName)
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnShareReport.setOnClickListener {
            openAnalysisReportPreview(app, poses, totalScore)
        }
        binding.btnTrainingPlan.setOnClickListener {
            startActivity(Intent(this, TrainingPlanActivity::class.java))
        }
    }

    private fun gradeForScore(score: Float): String = when {
        score >= 85f -> "PRO"
        score >= 70f -> "ADVANCED"
        score >= 55f -> "INTER"
        else -> "BEGINNER"
    }

    private fun formatSeconds(milliseconds: Float): String =
        String.format(Locale.getDefault(), "%.2fs", milliseconds / 1_000f)

    private fun formatComponents(components: Map<String, Float>): String {
        val labels = linkedMapOf(
            "poseSimilarity" to "姿态",
            "jointAngles" to "关节",
            "biomechanics" to "身体关系",
            "detectionQuality" to "识别"
        )
        return labels.mapNotNull { (key, label) ->
            components[key]?.let { "$label ${"%.0f".format(it)}" }
        }.joinToString(" · ")
    }

    private fun loadPersonalBaseline(app: GolfApp, currentScore: Float) {
        val currentId = app.lastAnalysisId ?: run {
            binding.personalBaselinePanel.visibility = View.GONE
            return
        }
        lifecycleScope.launch {
            val history = withContext(Dispatchers.IO) { backendClient.listAnalysisHistory() }
            val currentHistory = history.firstOrNull { it.id == currentId } ?: run {
                binding.personalBaselinePanel.visibility = View.GONE
                return@launch
            }
            val current = BaselineSession(
                id = currentId,
                pro = app.lastComparisonPlayer,
                score = currentScore,
                createdAtMillis = currentHistory.createdAtMillis,
                algorithmVersion = app.lastAlgorithmVersion
            )
            val summary = PersonalBaselineAnalyzer.analyze(
                current = current,
                sessions = history.map { item ->
                    BaselineSession(
                        id = item.id,
                        pro = item.pro,
                        score = item.totalScore,
                        createdAtMillis = item.createdAtMillis,
                        algorithmVersion = item.algorithmVersion
                    )
                }
            )
            if (summary == null) {
                currentBaselineSummary = null
                binding.personalBaselinePanel.visibility = View.GONE
            } else {
                showPersonalBaseline(summary, app.lastComparisonPlayer)
            }
        }
    }

    private fun showPersonalBaseline(summary: PersonalBaselineSummary, pro: String) {
        currentBaselineSummary = summary
        binding.personalBaselinePanel.visibility = View.VISIBLE
        binding.tvBaselineBadge.text = when (summary.trend) {
            PersonalBaselineTrend.IMPROVING -> "提升 ${signedScore(summary.deltaFromRecent)}"
            PersonalBaselineTrend.STABLE -> "保持稳定"
            PersonalBaselineTrend.BELOW_BASELINE ->
                "低于近期 ${"%.0f".format(-summary.deltaFromRecent)}分"
        }
        binding.tvBaselineBadge.setTextColor(
            when (summary.trend) {
                PersonalBaselineTrend.IMPROVING -> Color.rgb(46, 125, 50)
                PersonalBaselineTrend.STABLE -> Color.rgb(97, 97, 97)
                PersonalBaselineTrend.BELOW_BASELINE -> Color.rgb(198, 40, 40)
            }
        )
        binding.tvBaselineDetail.text = buildString {
            append("同一参考近 ${summary.recentSampleSize} 次均分 ${"%.0f".format(summary.recentAverage)}")
            append(" · 历史第 ${summary.historicalRank}/${summary.comparableSessionCount}")
            if (summary.isPersonalBest) {
                append(" · 刷新个人最佳")
            } else {
                val gap = (summary.previousBest - summary.recentAverage - summary.deltaFromRecent).coerceAtLeast(0f)
                if (gap > 0.5f) append(" · 距最佳 ${"%.0f".format(gap)} 分")
            }
            append("\n基准：$pro，仅使用当前记录之前的数据")
        }
    }

    private fun signedScore(value: Float): String =
        if (value >= 0f) "+${"%.0f".format(value)}分" else "${"%.0f".format(value)}分"

    private fun openAnalysisReportPreview(
        app: GolfApp,
        poses: List<com.golf.analyzer.data.CapturedPose>,
        score: Float
    ) {
        val document = AnalysisTextReportBuilder.document(
            AnalysisReportInput(
                referencePlayer = app.lastComparisonPlayer,
                totalScore = score,
                grade = gradeForScore(score),
                phases = poses.map { pose ->
                    AnalysisReportPhase(
                        positionIndex = pose.positionIndex,
                        phaseName = pose.phaseName,
                        chineseName = pose.chineseName,
                        score = pose.score.total
                    )
                },
                tempo = app.lastTempoAnalysis,
                scoreSummary = app.lastScoreSummary,
                personalBaseline = currentBaselineSummary
            )
        )
        startActivity(AnalysisReportPreviewActivity.newIntent(this, document))
    }

    private fun openPoseDetail(phaseName: String) {
        startActivity(
            Intent(this, PositionDetailActivity::class.java)
                .putExtra(PositionDetailActivity.EXTRA_PHASE, phaseName)
        )
    }
}
