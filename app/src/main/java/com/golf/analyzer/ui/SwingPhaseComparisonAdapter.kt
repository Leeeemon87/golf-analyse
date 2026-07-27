package com.golf.analyzer.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.golf.analyzer.databinding.ItemSwingPhaseComparisonBinding
import com.golf.analyzer.net.AnalysisBackendClient
import java.io.File

data class SwingPhaseComparisonItem(
    val older: AnalysisBackendClient.HistoryComparisonPose,
    val newer: AnalysisBackendClient.HistoryComparisonPose
) {
    val delta: Float = newer.score - older.score
}

class SwingPhaseComparisonAdapter(
    private val items: List<SwingPhaseComparisonItem>
) : RecyclerView.Adapter<SwingPhaseComparisonAdapter.VH>() {

    class VH(val binding: ItemSwingPhaseComparisonBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        ItemSwingPhaseComparisonBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.apply {
            tvPhaseTitle.text = "${item.newer.displayName} · ${item.newer.chineseName}"
            tvOlderScore.text = "较早  ${"%.0f".format(item.older.score)}"
            tvNewerScore.text = "较新  ${"%.0f".format(item.newer.score)}"
            tvDelta.text = formatDelta(item.delta)
            tvDelta.setTextColor(deltaColor(item.delta))
            Glide.with(ivOlder)
                .load(File(item.older.imagePath))
                .centerCrop()
                .into(ivOlder)
            Glide.with(ivNewer)
                .load(File(item.newer.imagePath))
                .centerCrop()
                .into(ivNewer)
        }
    }

    override fun onViewRecycled(holder: VH) {
        Glide.with(holder.binding.ivOlder).clear(holder.binding.ivOlder)
        Glide.with(holder.binding.ivNewer).clear(holder.binding.ivNewer)
        super.onViewRecycled(holder)
    }

    private fun formatDelta(delta: Float): String {
        return if (delta >= 0f) "+${"%.0f".format(delta)}" else "%.0f".format(delta)
    }

    private fun deltaColor(delta: Float): Int = when {
        delta > 0.5f -> Color.rgb(46, 125, 50)
        delta < -0.5f -> Color.rgb(198, 40, 40)
        else -> Color.rgb(97, 97, 97)
    }
}
