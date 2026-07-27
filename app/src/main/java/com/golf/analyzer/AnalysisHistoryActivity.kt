package com.golf.analyzer

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.golf.analyzer.databinding.ActivityAnalysisHistoryBinding
import com.golf.analyzer.data.sameScoringAlgorithm
import com.golf.analyzer.net.AnalysisBackendClient
import com.golf.analyzer.ui.AnalysisHistoryAdapter
import com.golf.analyzer.ui.applySystemBarPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AnalysisHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAnalysisHistoryBinding
    private lateinit var historyAdapter: AnalysisHistoryAdapter
    private val backendClient by lazy { AnalysisBackendClient(this) }
    private var selectedItems = emptyList<AnalysisBackendClient.AnalysisHistoryItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAnalysisHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = true

        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnCompareMode.setOnClickListener { toggleComparisonMode() }
        binding.btnStartComparison.setOnClickListener { startComparison() }
        onBackPressedDispatcher.addCallback(this) {
            if (::historyAdapter.isInitialized && historyAdapter.isSelectionMode()) {
                setComparisonMode(false)
            } else {
                finish()
            }
        }
        loadHistory()
    }

    private fun loadHistory() {
        lifecycleScope.launch {
            binding.progressBar.visibility = View.VISIBLE
            val items = withContext(Dispatchers.IO) { backendClient.listAnalysisHistory() }
            binding.progressBar.visibility = View.GONE
            binding.tvHistoryCount.text = historySummary(items)
            val latest = items.firstOrNull()
            val chronological = items
                .filter { item ->
                    latest != null && item.pro == latest.pro &&
                        sameScoringAlgorithm(item.algorithmVersion, latest.algorithmVersion)
                }
                .asReversed()
            binding.scoreTrend.setScores(
                values = chronological.map { it.totalScore },
                tempoValues = chronological.map { it.tempoScore }
            )
            binding.tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            binding.btnCompareMode.isEnabled = items.size >= 2
            binding.btnCompareMode.alpha = if (items.size >= 2) 1f else 0.5f
            historyAdapter = AnalysisHistoryAdapter(
                items = items,
                onItemClick = ::openHistoryItem,
                onSelectionChanged = ::updateSelection
            )
            binding.rvHistory.adapter = historyAdapter
        }
    }

    private fun toggleComparisonMode() {
        if (!::historyAdapter.isInitialized) return
        setComparisonMode(!historyAdapter.isSelectionMode())
    }

    private fun setComparisonMode(enabled: Boolean) {
        historyAdapter.setSelectionMode(enabled)
        binding.comparisonBar.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.btnCompareMode.text = if (enabled) "取消" else "双次对比"
    }

    private fun updateSelection(items: List<AnalysisBackendClient.AnalysisHistoryItem>) {
        selectedItems = items
        binding.tvSelectionHint.text = when (items.size) {
            0 -> "请选择两次分析"
            1 -> "已选择 1 次，还需选择 1 次"
            else -> "已选好两次分析，可以开始对比"
        }
        binding.btnStartComparison.isEnabled = items.size == 2
        binding.btnStartComparison.alpha = if (items.size == 2) 1f else 0.5f
    }

    private fun startComparison() {
        if (selectedItems.size != 2) return
        val ordered = selectedItems.sortedBy { it.createdAtMillis }
        startActivity(
            SwingComparisonActivity.newIntent(
                context = this,
                olderId = ordered[0].id,
                newerId = ordered[1].id
            )
        )
    }

    private fun historySummary(items: List<AnalysisBackendClient.AnalysisHistoryItem>): String {
        if (items.isEmpty()) return "还没有挥杆分析记录"
        val latest = items.first()
        val tempoText = latest.tempoScore?.let { " · 节奏 ${"%.0f".format(it)}" }.orEmpty()
        if (items.size == 1) {
            return "共 1 次 · 动作 ${"%.0f".format(latest.totalScore)}$tempoText"
        }

        val previous = items.drop(1).firstOrNull {
            it.pro == latest.pro && sameScoringAlgorithm(it.algorithmVersion, latest.algorithmVersion)
        } ?: return "共 ${items.size} 次 · 动作 ${"%.0f".format(latest.totalScore)} · 当前算法暂无可比上次"
        val actionDelta = signedDelta(latest.totalScore - previous.totalScore)
        val tempoDelta = if (latest.tempoScore != null && previous.tempoScore != null) {
            " · 节奏 ${"%.0f".format(latest.tempoScore)} ${signedDelta(latest.tempoScore - previous.tempoScore)}"
        } else {
            tempoText
        }
        return "共 ${items.size} 次 · 动作 ${"%.0f".format(latest.totalScore)} $actionDelta$tempoDelta"
    }

    private fun signedDelta(value: Float): String =
        if (value >= 0f) "+${"%.0f".format(value)}" else "%.0f".format(value)

    private fun openHistoryItem(item: AnalysisBackendClient.AnalysisHistoryItem) {
        lifecycleScope.launch {
            binding.progressBar.visibility = View.VISIBLE
            binding.rvHistory.isEnabled = false
            try {
                val result = withContext(Dispatchers.IO) {
                    backendClient.loadAnalysisHistory(item.id)
                }
                if (result == null || result.poseList.isEmpty()) {
                    Toast.makeText(this@AnalysisHistoryActivity, "该历史记录无法读取", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                (application as GolfApp).applyAnalysisResult(result)
                startActivity(Intent(this@AnalysisHistoryActivity, ResultActivity::class.java))
            } catch (e: Exception) {
                Toast.makeText(
                    this@AnalysisHistoryActivity,
                    "历史记录载入失败：${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.rvHistory.isEnabled = true
            }
        }
    }
}
