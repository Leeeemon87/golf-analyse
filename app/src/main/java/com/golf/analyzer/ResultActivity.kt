package com.golf.analyzer

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import com.golf.analyzer.databinding.ActivityResultBinding
import com.golf.analyzer.ui.PoseThumbnailAdapter

class ResultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityResultBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val app = application as GolfApp
        val poses = app.lastCapturedPoseList.ifEmpty {
            SwingPhase.ALL.mapNotNull { app.lastCapturedPoses[it] }
        }
        android.util.Log.d("GOLF", "结果页收到阶段数: ${poses.size}, 详情: ${poses.map { it.phase.name }}")
        if (poses.isEmpty()) {
            finish()
            return
        }

        val avgScore = poses.map { it.score.total }.average().toFloat()
        val topGrade = poses.maxByOrNull { it.score.total }?.score?.grade ?: "BEGINNER"

        binding.tvTotalScore.text = "%.0f".format(avgScore)
        binding.tvGrade.text = topGrade
        binding.tvSummary.text = "完成 ${poses.size} 个定格分析 · 点击缩略图查看详情"

        binding.rvPoses.layoutManager = GridLayoutManager(this, 2)
        binding.rvPoses.adapter = PoseThumbnailAdapter(poses) { pose ->
            startActivity(
                Intent(this, PositionDetailActivity::class.java)
                    .putExtra(PositionDetailActivity.EXTRA_PHASE, pose.phaseName)
            )
        }

        binding.btnBack.setOnClickListener { finish() }
    }
}
