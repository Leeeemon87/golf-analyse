package com.golf.analyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.golf.analyzer.ml.PoseDetector

class PoseOverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val skeleton = listOf(
        0 to 1, 0 to 2, 1 to 3, 2 to 4,
        5 to 6, 5 to 7, 7 to 9, 6 to 8, 8 to 10,
        5 to 11, 6 to 12, 11 to 12,
        11 to 13, 13 to 15, 12 to 14, 14 to 16
    )

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN; strokeWidth = 3f; style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW; style = Paint.Style.FILL
    }

    private var keypoints: List<PoseDetector.Keypoint> = emptyList()
    private var imgWidth = 1
    private var imgHeight = 1

    fun update(kps: List<PoseDetector.Keypoint>, srcW: Int, srcH: Int) {
        keypoints = kps; imgWidth = srcW; imgHeight = srcH; invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (keypoints.isEmpty()) return
        val scaleX = width.toFloat() / imgWidth
        val scaleY = height.toFloat() / imgHeight
        for ((a, b) in skeleton) {
            val ka = keypoints[a]; val kb = keypoints[b]
            if (ka.score < 0.25f || kb.score < 0.25f) continue
            canvas.drawLine(
                ka.x * imgWidth * scaleX, ka.y * imgHeight * scaleY,
                kb.x * imgWidth * scaleX, kb.y * imgHeight * scaleY,
                linePaint
            )
        }
        for (kp in keypoints) {
            if (kp.score < 0.25f) continue
            canvas.drawCircle(
                kp.x * imgWidth * scaleX,
                kp.y * imgHeight * scaleY,
                6f, dotPaint
            )
        }
    }
}