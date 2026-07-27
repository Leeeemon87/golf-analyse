package com.golf.analyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.golf.analyzer.data.PhaseScoreDelta
import com.golf.analyzer.data.SwingComparisonSummary
import kotlin.math.abs

class SwingComparisonChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    private var summary: SwingComparisonSummary? = null
    private var selectedIndex: Int? = null
    private var phaseSelectedListener: ((PhaseScoreDelta) -> Unit)? = null

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(225, 225, 225)
        strokeWidth = density
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 120, 120)
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.RIGHT
    }
    private val phasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(95, 95, 95)
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val olderLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 144, 156)
        strokeWidth = 2.5f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val newerLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(46, 125, 50)
        strokeWidth = 3f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(40, 33, 33, 33)
        strokeWidth = 1.5f * density
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val tooltipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(33, 33, 33)
        style = Paint.Style.FILL
    }
    private val tooltipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 10.5f * scaledDensity
        textAlign = Paint.Align.CENTER
    }

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setData(value: SwingComparisonSummary) {
        summary = value
        selectedIndex = value.priorityPhase?.let { priority ->
            value.phases.indexOfFirst { it.phaseName == priority.phaseName }.takeIf { it >= 0 }
        }
        contentDescription = buildString {
            append("双次阶段变化图。较早平均 ${value.olderAverage.toInt()} 分，较新平均 ${value.newerAverage.toInt()} 分。")
            value.phases.forEach { phase ->
                append("${phase.chineseName} 从 ${phase.olderScore.toInt()} 分变为 ${phase.newerScore.toInt()} 分。")
            }
            append("点击节点定位逐阶段对照。")
        }
        invalidate()
    }

    fun setOnPhaseSelectedListener(listener: (PhaseScoreDelta) -> Unit) {
        phaseSelectedListener = listener
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val data = summary ?: return
        if (data.phases.isEmpty()) return
        val olderPoints = coordinates(data.phases.map { it.olderScore })
        val newerPoints = coordinates(data.phases.map { it.newerScore })
        val left = chartLeft()
        val right = chartRight()
        val bottom = chartBottom()

        listOf(0f, 50f, 70f, 85f, 100f).forEach { score ->
            val y = scoreToY(score)
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(score.toInt().toString(), left - 7f * density, y + 3f * density, axisPaint)
        }

        selectedIndex?.takeIf { it in data.phases.indices }?.let { index ->
            canvas.drawLine(olderPoints[index].first, chartTop(), olderPoints[index].first, bottom, selectionPaint)
        }
        drawLine(canvas, olderPoints, olderLinePaint)
        drawLine(canvas, newerPoints, newerLinePaint)

        data.phases.forEachIndexed { index, phase ->
            val olderPoint = olderPoints[index]
            val newerPoint = newerPoints[index]
            pointPaint.color = Color.rgb(120, 144, 156)
            canvas.drawCircle(olderPoint.first, olderPoint.second, 4.5f * density, pointPaint)
            pointPaint.color = Color.rgb(46, 125, 50)
            canvas.drawCircle(newerPoint.first, newerPoint.second, 5f * density, pointPaint)

            if (phase.phaseName == data.strongestImprovement?.phaseName && phase.delta > 0.5f) {
                highlightPaint.color = Color.rgb(21, 101, 192)
                canvas.drawCircle(newerPoint.first, newerPoint.second, 8f * density, highlightPaint)
            }
            if (phase.phaseName == data.largestDecline?.phaseName) {
                highlightPaint.color = Color.rgb(198, 40, 40)
                canvas.drawCircle(newerPoint.first, newerPoint.second, 8f * density, highlightPaint)
            }
            val label = if (phase.positionIndex > 0) "P${phase.positionIndex}" else phase.phaseName
            canvas.drawText(label, newerPoint.first, bottom + 18f * density, phasePaint)
        }

        selectedIndex?.takeIf { it in data.phases.indices }?.let { index ->
            val phase = data.phases[index]
            drawTooltip(canvas, phase, newerPoints[index].first, minOf(olderPoints[index].second, newerPoints[index].second))
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val data = summary ?: return false
        if (data.phases.isEmpty()) return false
        val points = coordinates(data.phases.map { it.newerScore })
        val nearest = points.indices.minByOrNull { abs(points[it].first - event.x) } ?: return false
        val maximumDistance = if (points.size <= 1) 32f * density else abs(points[1].first - points[0].first) * 0.55f
        if (abs(points[nearest].first - event.x) > maximumDistance) return false
        selectedIndex = nearest
        invalidate()
        performClick()
        phaseSelectedListener?.invoke(data.phases[nearest])
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun drawLine(canvas: Canvas, points: List<Pair<Float, Float>>, paint: Paint) {
        if (points.size < 2) return
        val path = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) path.moveTo(point.first, point.second) else path.lineTo(point.first, point.second)
        }
        canvas.drawPath(path, paint)
    }

    private fun drawTooltip(canvas: Canvas, phase: PhaseScoreDelta, x: Float, y: Float) {
        val delta = if (phase.delta >= 0f) "+${phase.delta.toInt()}" else phase.delta.toInt().toString()
        val text = "${phase.chineseName} ${phase.olderScore.toInt()}→${phase.newerScore.toInt()} ($delta)"
        val padding = 8f * density
        val width = tooltipTextPaint.measureText(text) + padding * 2f
        val height = 24f * density
        val centerX = x.coerceIn(width / 2f, this.width - width / 2f)
        val rectBottom = (y - 9f * density).coerceAtLeast(height + 2f * density)
        val rect = RectF(centerX - width / 2f, rectBottom - height, centerX + width / 2f, rectBottom)
        canvas.drawRoundRect(rect, 6f * density, 6f * density, tooltipPaint)
        canvas.drawText(text, centerX, rect.centerY() + 4f * density, tooltipTextPaint)
    }

    private fun coordinates(scores: List<Float>): List<Pair<Float, Float>> {
        val step = if (scores.size <= 1) 0f else (chartRight() - chartLeft()) / (scores.size - 1)
        return scores.mapIndexed { index, score ->
            val x = if (scores.size == 1) (chartLeft() + chartRight()) / 2f else chartLeft() + step * index
            x to scoreToY(score)
        }
    }

    private fun scoreToY(score: Float): Float =
        chartBottom() - score.coerceIn(0f, 100f) / 100f * (chartBottom() - chartTop())

    private fun chartLeft(): Float = 34f * density
    private fun chartRight(): Float = width - 12f * density
    private fun chartTop(): Float = 28f * density
    private fun chartBottom(): Float = height - 30f * density
}
