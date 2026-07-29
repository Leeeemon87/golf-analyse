package com.golf.analyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.golf.analyzer.data.PhaseScoreChartData
import com.golf.analyzer.data.PhaseScoreEntry
import com.golf.analyzer.data.scoreDisplayValue
import kotlin.math.abs

class PhaseScoreChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    private var chartData: PhaseScoreChartData? = null
    private var selectedIndex: Int? = null
    private var phaseSelectedListener: ((PhaseScoreEntry) -> Unit)? = null

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(225, 225, 225)
        strokeWidth = density
    }
    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 120, 120)
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.RIGHT
    }
    private val phaseLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(95, 95, 95)
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(46, 125, 50)
        strokeWidth = 2.5f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val averagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(66, 66, 66)
        strokeWidth = 1.5f * density
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    }
    private val averageLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(66, 66, 66)
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.RIGHT
    }
    private val tooltipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(33, 33, 33)
        style = Paint.Style.FILL
    }
    private val tooltipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * scaledDensity
        textAlign = Paint.Align.CENTER
    }

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setData(data: PhaseScoreChartData) {
        chartData = data
        selectedIndex = data.weakestIndex
        contentDescription = buildString {
            append("阶段分布图，平均 ${scoreDisplayValue(data.averageScore)} 分。")
            data.entries.forEach { entry ->
                append("${entry.chineseName} ${scoreDisplayValue(entry.score)} 分。")
            }
            append("点击节点查看阶段详情。")
        }
        invalidate()
    }

    fun setOnPhaseSelectedListener(listener: (PhaseScoreEntry) -> Unit) {
        phaseSelectedListener = listener
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val data = chartData ?: return
        val coordinates = pointCoordinates(data)
        if (coordinates.isEmpty()) return

        val left = chartLeft()
        val right = chartRight()
        val top = chartTop()
        val bottom = chartBottom()

        listOf(0f, 50f, 70f, 85f, 100f).forEach { score ->
            val y = scoreToY(score)
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(score.toInt().toString(), left - 7f * density, y + 3f * density, axisLabelPaint)
        }

        val averageY = scoreToY(data.averageScore)
        canvas.drawLine(left, averageY, right, averageY, averagePaint)
        canvas.drawText(
            "均 ${scoreDisplayValue(data.averageScore)}",
            right,
            (averageY - 4f * density).coerceAtLeast(top + 10f * density),
            averageLabelPaint
        )

        val path = Path()
        coordinates.forEachIndexed { index, point ->
            if (index == 0) path.moveTo(point.first, point.second) else path.lineTo(point.first, point.second)
        }
        if (coordinates.size > 1) canvas.drawPath(path, linePaint)

        coordinates.forEachIndexed { index, (x, y) ->
            pointPaint.color = when (index) {
                data.strongestIndex -> Color.rgb(21, 101, 192)
                data.weakestIndex -> Color.rgb(239, 108, 0)
                else -> Color.rgb(46, 125, 50)
            }
            val radius = if (index == selectedIndex) 7f * density else 5f * density
            if (index == selectedIndex) {
                pointPaint.color = Color.WHITE
                canvas.drawCircle(x, y, radius + 2f * density, pointPaint)
                pointPaint.color = when (index) {
                    data.strongestIndex -> Color.rgb(21, 101, 192)
                    data.weakestIndex -> Color.rgb(239, 108, 0)
                    else -> Color.rgb(46, 125, 50)
                }
            }
            canvas.drawCircle(x, y, radius, pointPaint)
            canvas.drawText("P${data.entries[index].positionIndex}", x, bottom + 18f * density, phaseLabelPaint)
        }

        selectedIndex?.takeIf { it in data.entries.indices }?.let { index ->
            drawTooltip(canvas, data.entries[index], coordinates[index].first, coordinates[index].second)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val data = chartData ?: return false
        val coordinates = pointCoordinates(data)
        val nearestIndex = coordinates.indices.minByOrNull { abs(coordinates[it].first - event.x) } ?: return false
        val maximumDistance = if (coordinates.size <= 1) 32f * density else {
            abs(coordinates[1].first - coordinates[0].first) * 0.55f
        }
        if (abs(coordinates[nearestIndex].first - event.x) > maximumDistance) return false
        selectedIndex = nearestIndex
        invalidate()
        performClick()
        phaseSelectedListener?.invoke(data.entries[nearestIndex])
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun drawTooltip(canvas: Canvas, entry: PhaseScoreEntry, x: Float, y: Float) {
        val text = "${entry.chineseName} ${scoreDisplayValue(entry.score)}分"
        val horizontalPadding = 9f * density
        val width = tooltipTextPaint.measureText(text) + horizontalPadding * 2f
        val height = 25f * density
        val centerX = x.coerceIn(width / 2f, this.width - width / 2f)
        val bottom = (y - 10f * density).coerceAtLeast(height + 2f * density)
        val rect = RectF(centerX - width / 2f, bottom - height, centerX + width / 2f, bottom)
        canvas.drawRoundRect(rect, 6f * density, 6f * density, tooltipPaint)
        canvas.drawText(text, centerX, rect.centerY() + 4f * density, tooltipTextPaint)
    }

    private fun pointCoordinates(data: PhaseScoreChartData): List<Pair<Float, Float>> {
        val left = chartLeft()
        val right = chartRight()
        val step = if (data.entries.size <= 1) 0f else (right - left) / (data.entries.size - 1)
        return data.entries.mapIndexed { index, entry ->
            val x = if (data.entries.size == 1) (left + right) / 2f else left + step * index
            x to scoreToY(entry.score)
        }
    }

    private fun scoreToY(score: Float): Float =
        chartBottom() - score.coerceIn(0f, 100f) / 100f * (chartBottom() - chartTop())

    private fun chartLeft(): Float = 34f * density
    private fun chartRight(): Float = width - 12f * density
    private fun chartTop(): Float = 28f * density
    private fun chartBottom(): Float = height - 30f * density
}
