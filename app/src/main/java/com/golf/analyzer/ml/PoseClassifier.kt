package com.golf.analyzer.ml

import com.golf.analyzer.SwingPhase
import kotlin.math.abs

object PoseClassifier {

    fun classify(kps: List<PoseDetector.Keypoint>): SwingPhase {
        val validCount = kps.count { it.score > 0.15f }
        if (validCount < 6) return SwingPhase.SETUP

        val ls = kps[5];  val rs = kps[6]   // shoulders
        val lh = kps[11]; val rh = kps[12]  // hips
        val lw = kps[9];  val rw = kps[10]  // wrists
        val nose = kps[0]

        val hipMidY      = (lh.y + rh.y) / 2f
        val shoulderMidY = (ls.y + rs.y) / 2f
        val shoulderMidX = (ls.x + rs.x) / 2f
        val wristMinY    = minOf(lw.y, rw.y)   // y越小=屏幕越高
        val wristMaxY    = maxOf(lw.y, rw.y)

        // 肩膀旋转角度
        val shoulderAngle = Math.toDegrees(
            Math.atan2((rs.y - ls.y).toDouble(), (rs.x - ls.x).toDouble())
        ).toFloat()

        // 髋部旋转角度
        val hipAngle = Math.toDegrees(
            Math.atan2((rh.y - lh.y).toDouble(), (rh.x - lh.x).toDouble())
        ).toFloat()

        val xFactor = circularAngleDistance(shoulderAngle, hipAngle)

        // 手腕相对于髋部和肩膀的位置（归一化）
        val bodyHeight   = hipMidY - shoulderMidY  // 正值（hip在下）
        val wristRelHip  = hipMidY - wristMinY     // 正=手腕高于髋部

        return when {
            // 准备：手腕在髋部附近，几乎没有旋转
            xFactor < 12f && wristRelHip < bodyHeight * 0.3f ->
                SwingPhase.SETUP

            // 瞄准：手腕在髋部附近，有少量旋转
            xFactor < 20f && wristRelHip < bodyHeight * 0.5f ->
                SwingPhase.ADDRESS

            // 起杆：手腕开始上升，超过髋部
            wristRelHip in 0f..(bodyHeight * 0.8f) && shoulderAngle < -5f ->
                SwingPhase.TAKEAWAY

            // 半程后挥：手腕到肩膀高度一半
            wristRelHip in (bodyHeight * 0.8f)..(bodyHeight * 1.3f) ->
                SwingPhase.HALF_BACKSWING

            // 顶点：手腕高于肩膀，肩膀大幅旋转
            wristMinY < shoulderMidY && shoulderAngle < -25f ->
                SwingPhase.TOP

            // 过渡：手腕开始下降，肩膀开始回转
            wristMinY < shoulderMidY && shoulderAngle in -25f..(-5f) ->
                SwingPhase.TRANSITION

            // 半程下挥：手腕降到肩膀以下，xFactor仍然较大
            wristMinY > shoulderMidY && wristRelHip > bodyHeight * 0.8f && xFactor > 20f ->
                SwingPhase.HALF_DOWNSWING

            // 击球：手腕回到击球区，xFactor达到峰值
            wristMaxY > hipMidY && xFactor > 30f ->
                SwingPhase.IMPACT

            // 随挥：手腕继续上升，肩膀向前转
            wristMinY < shoulderMidY && shoulderAngle > 5f ->
                SwingPhase.FOLLOW_THROUGH

            // 收势：其他情况
            else -> SwingPhase.FINISH
        }
    }

    private fun circularAngleDistance(first: Float, second: Float): Float =
        abs((first - second + 180f).mod(360f) - 180f)
}
