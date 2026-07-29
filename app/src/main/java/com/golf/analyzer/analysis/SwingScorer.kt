package com.golf.analyzer.analysis

import com.golf.analyzer.data.BiomechanicsData
import com.golf.analyzer.data.SwingScore
import com.golf.analyzer.SwingPhase
import kotlin.math.abs

class SwingScorer {

    private data class Standard(val lo: Float, val hi: Float, val weight: Float)

    fun compute(bio: BiomechanicsData, phase: SwingPhase? = null): SwingScore {
        val xFactorRange = when (phase) {
            SwingPhase.SETUP, SwingPhase.ADDRESS -> 0f to 20f
            SwingPhase.TAKEAWAY, SwingPhase.FINISH -> 0f to 30f
            else -> 0f to 55f
        }
        val standards = mapOf(
            "xFactor"       to Standard(xFactorRange.first, xFactorRange.second, 0.15f),
            "spineTilt"     to Standard(5f, 48f, 0.20f),
            "armSymmetry"   to Standard(0.45f, 1f, 0.20f),
            "headOffset"    to Standard(0f, 1f, 0.20f),
            "weightBalance" to Standard(0.35f, 1f, 0.25f)
        )
        val values = mapOf(
            "xFactor"       to bio.xFactor,
            "spineTilt"     to bio.spineTilt,
            "armSymmetry"   to bio.armSymmetry,
            "headOffset"    to bio.headOffset,
            "weightBalance" to bio.weightBalance
        )
        val details = mutableMapOf<String, Float>()
        var total = 0f
        for ((key, std) in standards) {
            val s = scoreMetric(values[key] ?: 0f, std.lo, std.hi)
            details[key] = s
            total += s * std.weight
        }
        val grade = when {
            total >= 85 -> "PRO"
            total >= 70 -> "ADVANCED"
            total >= 55 -> "INTER"
            else        -> "BEGINNER"
        }
        val tips = buildList {
            if (bio.xFactor < 35f)        add("X-Factor偏低(${bio.xFactor.toInt()}°) — 加强髋部灵活性")
            else if (bio.xFactor > 65f)   add("X-Factor偏高(${bio.xFactor.toInt()}°) — 注意保护腰部")
            else                          add("X-Factor良好(${bio.xFactor.toInt()}°)")
            if (bio.spineTilt < 12f)      add("脊柱过于垂直 — 适当前倾")
            if (bio.spineTilt > 25f)      add("脊柱倾斜过大 — 保持适度")
            if (bio.headOffset > 0.2f)    add("头部晃动过大 — 保持头部稳定")
            if (bio.armSymmetry < 0.8f)   add("双臂不对称 — 检查握杆姿势")
            if (bio.weightBalance < 0.6f) add("重心失衡 — 调整站距")
            if (isEmpty()) add("所有指标良好，继续保持！")
        }
        return SwingScore(total = total, grade = grade, details = details, tips = tips)
    }

    private fun scoreMetric(v: Float, lo: Float, hi: Float): Float {
        if (v in lo..hi) return 100f
        val dist = minOf(abs(v - lo), abs(v - hi))
        val span = (hi - lo).coerceAtLeast(1f)
        return (100f - (dist / span) * 60f).coerceAtLeast(0f)
    }
}
