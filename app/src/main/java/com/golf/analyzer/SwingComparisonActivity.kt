package com.golf.analyzer

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.golf.analyzer.data.PhaseScoreSnapshot
import com.golf.analyzer.data.SwingHistoryComparison
import com.golf.analyzer.data.TempoComparisonSummary
import com.golf.analyzer.data.TempoTrend
import com.golf.analyzer.data.sameScoringAlgorithm
import com.golf.analyzer.data.scoreDisplayValue
import com.golf.analyzer.databinding.ActivitySwingComparisonBinding
import com.golf.analyzer.net.AnalysisBackendClient
import com.golf.analyzer.ui.SwingPhaseComparisonAdapter
import com.golf.analyzer.ui.SwingPhaseComparisonItem
import com.golf.analyzer.ui.applySystemBarPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SwingComparisonActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySwingComparisonBinding
    private val backendClient by lazy { AnalysisBackendClient(this) }
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySwingComparisonBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = true

        binding.btnBack.setOnClickListener { finish() }
        binding.rvPhaseComparison.layoutManager = LinearLayoutManager(this)

        val olderId = intent.getStringExtra(EXTRA_OLDER_ID)
        val newerId = intent.getStringExtra(EXTRA_NEWER_ID)
        if (olderId == null || newerId == null || olderId == newerId) {
            showError("请选择两次不同的分析记录")
            return
        }
        loadComparison(olderId, newerId)
    }

    private fun loadComparison(olderId: String, newerId: String) {
        lifecycleScope.launch {
            showLoading(true)
            val records = withContext(Dispatchers.IO) {
                coroutineScope {
                    val older = async { backendClient.loadHistoryForComparison(olderId) }
                    val newer = async { backendClient.loadHistoryForComparison(newerId) }
                    older.await() to newer.await()
                }
            }
            val older = records.first
            val newer = records.second
            if (older == null || newer == null) {
                showError("历史记录读取失败，请返回后重试")
                return@launch
            }

            val summary = SwingHistoryComparison.compare(
                older = older.poses.map { it.toScoreSnapshot() },
                newer = newer.poses.map { it.toScoreSnapshot() }
            )
            val olderByPhase = older.poses.associateBy { it.phaseName }
            val newerByPhase = newer.poses.associateBy { it.phaseName }
            val phaseItems = summary.phases.mapNotNull { phase ->
                val old = olderByPhase[phase.phaseName]
                val current = newerByPhase[phase.phaseName]
                if (old != null && current != null) SwingPhaseComparisonItem(old, current) else null
            }
            if (phaseItems.isEmpty()) {
                showError("两次分析没有可匹配的挥杆阶段")
                return@launch
            }
            binding.tvOlderLabel.text = "较早 · ${dateFormat.format(Date(older.createdAtMillis))}"
            binding.tvNewerLabel.text = "较新 · ${dateFormat.format(Date(newer.createdAtMillis))}"
            binding.tvOlderPro.text = older.pro
            binding.tvNewerPro.text = newer.pro
            val comparisonWarnings = buildList {
                if (older.pro != newer.pro) {
                    add("两次分析使用了不同职业参考（${older.pro} / ${newer.pro}）。")
                }
                if (!sameScoringAlgorithm(older.algorithmVersion, newer.algorithmVersion)) {
                    add("两次分析来自不同评分算法版本，只可查看动作帧，不应据此判断训练进步。")
                }
            }
            binding.tvReferenceWarning.visibility =
                if (comparisonWarnings.isEmpty()) View.GONE else View.VISIBLE
            binding.tvReferenceWarning.text = comparisonWarnings.joinToString("\n")
            val totalDelta = newer.totalScore - older.totalScore
            binding.tvOlderScore.text = scoreDisplayValue(older.totalScore).toString()
            binding.tvNewerScore.text = scoreDisplayValue(newer.totalScore).toString()
            binding.tvTotalDelta.text = totalDeltaText(totalDelta)
            binding.tvTotalDelta.setTextColor(deltaColor(totalDelta))
            val tempoSummary = SwingHistoryComparison.compareTempo(older.tempo, newer.tempo)
            binding.tempoComparisonPanel.visibility = if (tempoSummary != null) View.VISIBLE else View.GONE
            tempoSummary?.let { tempo ->
                binding.tvTempoComparison.text =
                    "${"%.0f".format(tempo.older.score)} 分 · ${"%.2f".format(tempo.older.ratio)} : 1  →  " +
                        "${"%.0f".format(tempo.newer.score)} 分 · ${"%.2f".format(tempo.newer.ratio)} : 1"
                binding.tvTempoDelta.text = tempoDeltaText(tempo)
                binding.tvTempoDelta.setTextColor(deltaColor(tempo.scoreDelta))
            }
            binding.tvInsight.text = buildInsight(summary, tempoSummary)
            binding.swingComparisonChart.setData(summary)
            binding.swingComparisonChart.setOnPhaseSelectedListener { phase ->
                val position = summary.phases.indexOfFirst { it.phaseName == phase.phaseName }
                if (position >= 0) binding.rvPhaseComparison.smoothScrollToPosition(position)
            }
            binding.tvChartMatchSummary.text = buildChartSummary(summary)
            binding.rvPhaseComparison.adapter = SwingPhaseComparisonAdapter(phaseItems)
            showLoading(false)
        }
    }

    private fun AnalysisBackendClient.HistoryComparisonPose.toScoreSnapshot() = PhaseScoreSnapshot(
        phaseName = phaseName,
        displayName = displayName,
        chineseName = chineseName,
        score = score,
        positionIndex = positionIndex
    )

    private fun buildChartSummary(summary: com.golf.analyzer.data.SwingComparisonSummary): String {
        val improvement = summary.strongestImprovement?.takeIf { it.delta > 0.5f }
        val decline = summary.largestDecline
        return buildString {
            append("匹配 ${summary.phases.size} 个阶段")
            improvement?.let { append(" · 最大进步 ${it.chineseName} +${"%.0f".format(it.delta)}") }
            decline?.let { append(" · 最大回落 ${it.chineseName} ${"%.0f".format(it.delta)}") }
        }
    }

    private fun buildInsight(
        summary: com.golf.analyzer.data.SwingComparisonSummary,
        tempo: TempoComparisonSummary?
    ): String {
        val improvement = summary.strongestImprovement
        val priority = summary.priorityPhase
        return buildString {
            if (improvement != null && improvement.delta > 0.5f) {
                append("进步最大：${improvement.chineseName} +${"%.0f".format(improvement.delta)} 分")
            } else {
                append("本次各阶段得分与上次接近")
            }
            if (priority != null) {
                append("\n优先训练：${priority.chineseName}（本次 ${"%.0f".format(priority.newerScore)} 分）")
            }
            tempo?.let {
                append("\n")
                when (it.trend) {
                    TempoTrend.IMPROVED -> append("节奏进步：更接近稳定目标，继续保持当前转换顺序。")
                    TempoTrend.STABLE -> append("节奏稳定：两次节奏接近，已具备较好的重复性。")
                    TempoTrend.DECLINED -> append("节奏波动：先用慢挥练习恢复上杆与下杆的固定拍点。")
                }
            }
        }
    }

    private fun tempoDeltaText(summary: TempoComparisonSummary): String = when (summary.trend) {
        TempoTrend.IMPROVED -> "节奏提升 ${signedDelta(summary.scoreDelta)} 分"
        TempoTrend.STABLE -> "节奏保持稳定"
        TempoTrend.DECLINED -> "节奏变化 ${signedDelta(summary.scoreDelta)} 分"
    }

    private fun signedDelta(delta: Float): String =
        if (delta >= 0f) "+${"%.0f".format(delta)}" else "%.0f".format(delta)

    private fun totalDeltaText(delta: Float): String = when {
        delta > 0.5f -> "总分提升 +${"%.0f".format(delta)}"
        delta < -0.5f -> "总分变化 ${"%.0f".format(delta)}"
        else -> "总分保持稳定"
    }

    private fun deltaColor(delta: Float): Int = when {
        delta > 0.5f -> Color.rgb(46, 125, 50)
        delta < -0.5f -> Color.rgb(198, 40, 40)
        else -> Color.rgb(97, 97, 97)
    }

    private fun showLoading(loading: Boolean) {
        binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        binding.content.visibility = if (loading) View.INVISIBLE else View.VISIBLE
        binding.tvError.visibility = View.GONE
    }

    private fun showError(message: String) {
        binding.progressBar.visibility = View.GONE
        binding.content.visibility = View.INVISIBLE
        binding.tvError.text = message
        binding.tvError.visibility = View.VISIBLE
    }

    companion object {
        private const val EXTRA_OLDER_ID = "older_history_id"
        private const val EXTRA_NEWER_ID = "newer_history_id"

        fun newIntent(context: Context, olderId: String, newerId: String): Intent {
            return Intent(context, SwingComparisonActivity::class.java)
                .putExtra(EXTRA_OLDER_ID, olderId)
                .putExtra(EXTRA_NEWER_ID, newerId)
        }
    }
}
