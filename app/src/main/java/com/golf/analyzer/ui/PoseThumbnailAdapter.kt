package com.golf.analyzer.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.databinding.ItemPoseThumbnailBinding
import java.io.File

class PoseThumbnailAdapter(
    private val poses: List<CapturedPose>,
    private val onPoseClick: (CapturedPose) -> Unit
) : RecyclerView.Adapter<PoseThumbnailAdapter.VH>() {

    inner class VH(val binding: ItemPoseThumbnailBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        ItemPoseThumbnailBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun getItemCount() = poses.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val pose = poses[position]
        val b = holder.binding
        b.tvPhase.text = "${pose.positionIndex}. ${pose.chineseName}"
        b.tvScore.text = "%.0f".format(pose.score.total)
        b.root.setOnClickListener { onPoseClick(pose) }
        Glide.with(b.ivPose.context)
            .load(File(pose.filePath))
            .centerCrop()
            .into(b.ivPose)
    }
}
