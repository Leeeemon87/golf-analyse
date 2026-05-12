package com.golf.analyzer.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.databinding.ItemPoseCardBinding
import java.io.File

class PoseCardAdapter(
    private val poses: List<CapturedPose>,
    private val onPoseClick: (CapturedPose) -> Unit = {}
) : RecyclerView.Adapter<PoseCardAdapter.VH>() {

    inner class VH(val binding: ItemPoseCardBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        ItemPoseCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun getItemCount() = poses.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val pose = poses[position]
        val b = holder.binding
        b.tvPhase.text     = "${position + 1}. ${pose.phase.chineseName}"
        b.tvScore.text     = "综合分: ${"%.1f".format(pose.score.total)}"
        b.tvGrade.text     = pose.score.grade
        b.tvXFactor.text   = "X-Factor: ${pose.biomechanics.xFactor.toInt()}°"
        b.tvSpineTilt.text = "脊柱倾斜: ${pose.biomechanics.spineTilt.toInt()}°"
        b.tvArmSym.text    = "手臂对称: ${"%.2f".format(pose.biomechanics.armSymmetry)}"
        b.tvHeadOff.text   = "头部偏移: ${"%.2f".format(pose.biomechanics.headOffset)}"
        b.tvBalance.text   = "重心平衡: ${"%.2f".format(pose.biomechanics.weightBalance)}"
        b.tvTip.text       = pose.score.tips.firstOrNull() ?: ""
        val comparison = pose.comparison
        b.tvComparison.text = if (comparison != null) {
            "对比 ${comparison.player}: ${"%.0f".format(comparison.score)}"
        } else {
            "点击查看详情"
        }
        b.root.setOnClickListener { onPoseClick(pose) }
        Glide.with(b.ivPose.context)
            .load(File(pose.filePath))
            .centerCrop()
            .into(b.ivPose)
    }
}
