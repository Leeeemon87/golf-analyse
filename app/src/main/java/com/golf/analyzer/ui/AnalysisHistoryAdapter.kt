package com.golf.analyzer.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.golf.analyzer.databinding.ItemAnalysisHistoryBinding
import com.golf.analyzer.net.AnalysisBackendClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AnalysisHistoryAdapter(
    private val items: List<AnalysisBackendClient.AnalysisHistoryItem>,
    private val onItemClick: (AnalysisBackendClient.AnalysisHistoryItem) -> Unit,
    private val onSelectionChanged: (List<AnalysisBackendClient.AnalysisHistoryItem>) -> Unit
) : RecyclerView.Adapter<AnalysisHistoryAdapter.VH>() {

    class VH(val binding: ItemAnalysisHistoryBinding) : RecyclerView.ViewHolder(binding.root)

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    private val selectedIds = linkedSetOf<String>()
    private var selectionMode = false

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        ItemAnalysisHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.apply {
            tvScore.text = "%.0f".format(item.totalScore)
            tvPro.text = item.pro
            tvMeta.text = "${item.grade} · ${item.poseCount} 个动作"
            tvTempo.apply {
                val tempoScore = item.tempoScore
                val tempoRatio = item.tempoRatio
                visibility = if (tempoScore != null && tempoRatio != null) View.VISIBLE else View.GONE
                text = if (tempoScore != null && tempoRatio != null) {
                    "节奏 ${"%.0f".format(tempoScore)} · ${"%.2f".format(tempoRatio)} : 1"
                } else {
                    ""
                }
            }
            tvDate.text = dateFormat.format(Date(item.createdAtMillis))
            cbSelect.visibility = if (selectionMode) View.VISIBLE else View.GONE
            tvOpen.visibility = if (selectionMode) View.GONE else View.VISIBLE
            cbSelect.isChecked = item.id in selectedIds
            root.alpha = if (!selectionMode || item.id in selectedIds) 1f else 0.82f
            root.setOnClickListener {
                if (selectionMode) toggleSelection(item) else onItemClick(item)
            }
        }
    }

    fun setSelectionMode(enabled: Boolean) {
        selectionMode = enabled
        if (!enabled) selectedIds.clear()
        notifyDataSetChanged()
        notifySelectionChanged()
    }

    fun isSelectionMode(): Boolean = selectionMode

    private fun toggleSelection(item: AnalysisBackendClient.AnalysisHistoryItem) {
        if (item.id in selectedIds) {
            selectedIds.remove(item.id)
        } else if (selectedIds.size < MAX_SELECTION_COUNT) {
            selectedIds.add(item.id)
        }
        notifyItemChanged(items.indexOf(item))
        notifySelectionChanged()
    }

    private fun notifySelectionChanged() {
        onSelectionChanged(items.filter { it.id in selectedIds })
    }

    companion object {
        private const val MAX_SELECTION_COUNT = 2
    }
}
