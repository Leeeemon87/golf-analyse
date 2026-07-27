package com.golf.analyzer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import com.bumptech.glide.Glide
import com.golf.analyzer.databinding.ActivityPositionDetailBinding
import com.golf.analyzer.ui.applySystemBarPadding
import java.io.File

class PositionDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPositionDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPositionDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = true

        val phaseName = intent.getStringExtra(EXTRA_PHASE) ?: run {
            finish()
            return
        }
        val app = application as GolfApp
        val pose = app.lastCapturedPoseList.firstOrNull { it.phaseName == phaseName }
            ?: runCatching { SwingPhase.valueOf(phaseName) }.getOrNull()?.let { app.lastCapturedPoses[it] }
            ?: run {
            finish()
            return
        }

        binding.tvPhaseTitle.text = "${pose.displayName} · ${pose.chineseName}"
        binding.tvScore.text = "%.0f".format(pose.score.total)
        binding.tvGrade.text = pose.score.grade
        binding.tvMetrics.text = buildString {
            appendLine("X-Factor: ${pose.biomechanics.xFactor.toInt()}°")
            appendLine("肩部角度: ${pose.biomechanics.shoulderAngle.toInt()}°")
            appendLine("髋部角度: ${pose.biomechanics.hipAngle.toInt()}°")
            appendLine("脊柱倾斜: ${pose.biomechanics.spineTilt.toInt()}°")
            appendLine("手臂对称: ${"%.2f".format(pose.biomechanics.armSymmetry)}")
            appendLine("头部偏移: ${formatRatioMetric(pose.biomechanics.headOffset)}")
            appendLine("重心平衡: ${"%.2f".format(pose.biomechanics.weightBalance)}")
            formatScoreBreakdown(pose.score.details)?.let { breakdown ->
                appendLine()
                appendLine("评分构成")
                append(breakdown)
            }
        }
        binding.tvTips.text = pose.score.tips.joinToString("\n").ifBlank { "这一帧的核心指标比较稳定。" }

        val comparison = pose.comparison
        if (comparison != null) {
            binding.tvComparisonTitle.text = "对比 ${comparison.player} · 相似度 ${"%.0f".format(comparison.score)}"
            binding.tvProImageTitle.text = comparison.player
            binding.tvComparisonBody.text = buildString {
                pose.proReferenceNote?.let {
                    appendLine("球星动作要点：$it")
                    appendLine()
                }
                append(comparison.advice.joinToString("\n"))
                if (pose.proReferenceMode == "fallback") {
                    appendLine()
                    appendLine()
                    append("提示：当前球星图为备用参考图；放入授权序列图后会自动替换为真实动作截图。")
                }
            }
            binding.tvComparisonDelta.text = formatDeltas(comparison.deltas)
        } else {
            binding.tvComparisonTitle.text = "暂无球星对比"
            binding.tvProImageTitle.text = "球星参考"
            binding.tvComparisonBody.text = "当前结果来自端侧实时捕捉，上传视频走后端后会生成球星对比。"
            binding.tvComparisonDelta.text = ""
        }

        Glide.with(this)
            .load(File(pose.filePath))
            .fitCenter()
            .into(binding.ivPoseLarge)

        val proImagePath = pose.proReferenceImagePath
        if (!proImagePath.isNullOrBlank()) {
            Glide.with(this)
                .load(File(proImagePath))
                .fitCenter()
                .into(binding.ivProPose)
        }

        binding.btnBack.setOnClickListener { finish() }
    }

    private fun formatDeltas(deltas: Map<String, Float>): String {
        if (deltas.isEmpty()) return ""
        val labels = mapOf(
            "xFactor" to "X-Factor",
            "spineTilt" to "脊柱倾斜",
            "armSymmetry" to "手臂对称",
            "headOffset" to "头部偏移",
            "weightBalance" to "重心平衡"
        )
        return deltas.entries.joinToString("\n") { (key, value) ->
            "${labels[key] ?: key}: ${if (value >= 0) "+" else ""}${"%.2f".format(value)}"
        }
    }

    private fun formatRatioMetric(value: Float): String {
        return if (value > 1f) {
            "${"%.2f".format(value)}（关键点可能偏移）"
        } else {
            "%.2f".format(value)
        }
    }

    private fun formatScoreBreakdown(details: Map<String, Float>): String? {
        val labels = listOf(
            "poseSimilarity" to "阶段姿态",
            "jointAngles" to "关节角度",
            "biomechanics" to "身体轴线",
            "detectionQuality" to "识别质量"
        )
        val available = labels.mapNotNull { (key, label) ->
            details[key]?.let { value -> "$label: ${"%.0f".format(value)}" }
        }
        return available.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    companion object {
        const val EXTRA_PHASE = "phase"
    }
}
