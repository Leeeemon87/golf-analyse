package com.golf.analyzer.analysis

import com.golf.analyzer.data.BiomechanicsData
import com.golf.analyzer.ml.PoseDetector
import kotlin.math.*

class BiomechanicsAnalyzer {

    private val angleHistory = ArrayDeque<Float>()

    fun analyze(kps: List<PoseDetector.Keypoint>, imgW: Int, imgH: Int): BiomechanicsData {
        fun px(i: Int) = Pair(kps[i].x * imgW, kps[i].y * imgH)

        val (lsx, lsy) = px(5);  val (rsx, rsy) = px(6)
        val (lhx, lhy) = px(11); val (rhx, rhy) = px(12)
        val (lwx, _)   = px(9);  val (rwx, _)   = px(10)
        val (lax, _)   = px(15); val (rax, _)   = px(16)

        val shoulderAngle = Math.toDegrees(
            atan2((rsy - lsy).toDouble(), (rsx - lsx).toDouble())
        ).toFloat()
        val hipAngle = Math.toDegrees(
            atan2((rhy - lhy).toDouble(), (rhx - lhx).toDouble())
        ).toFloat()
        val xFactor = circularAngleDistance(shoulderAngle, hipAngle)

        val hipMidX = (lhx + rhx) / 2f
        val hipMidY = (lhy + rhy) / 2f
        val shMidX  = (lsx + rsx) / 2f
        val shMidY  = (lsy + rsy) / 2f
        val spineTilt = abs(
            Math.toDegrees(atan2((shMidX - hipMidX).toDouble(), -(shMidY - hipMidY).toDouble()))
        ).toFloat()

        val lArm   = abs(lsx - lwx)
        val rArm   = abs(rsx - rwx)
        val armSym = (1f - abs(lArm - rArm) / (max(lArm, rArm) + 1e-6f)).coerceIn(0f, 1f)

        val visibleHeadX = (0..4)
            .filter { kps[it].score > 0.1f }
            .map { kps[it].x * imgW }
        val headMidX = visibleHeadX.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: shMidX
        val headOff = (abs(headMidX - shMidX) / (abs(rsx - lsx) + 1e-6f)).coerceIn(0f, 2f)

        val ld   = abs(lax - hipMidX)
        val rd   = abs(rax - hipMidX)
        val wBal = (1f - abs(ld - rd) / (ld + rd + 1e-6f)).coerceIn(0f, 1f)

        if (angleHistory.size >= 60) angleHistory.removeFirst()
        angleHistory.addLast(xFactor)
        val xfStretch = if (angleHistory.size >= 4)
            max(0f, xFactor - angleHistory[angleHistory.size - 4]) else 0f

        return BiomechanicsData(
            xFactor       = xFactor,
            shoulderAngle = shoulderAngle,
            hipAngle      = hipAngle,
            spineTilt     = spineTilt,
            armSymmetry   = armSym,
            headOffset    = headOff.toFloat(),
            weightBalance = wBal,
            xfStretch     = xfStretch
        )
    }

    private fun circularAngleDistance(first: Float, second: Float): Float =
        abs((first - second + 180f).mod(360f) - 180f)
}
