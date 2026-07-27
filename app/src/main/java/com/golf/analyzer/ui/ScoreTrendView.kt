package com.golf.analyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min

class ScoreTrendView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var scores: List<Float> = emptyList()
    private var tempoScores: List<Float?> = emptyList()
    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(34, 34, 34)
        textSize = 16f * scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 120, 120)
        textSize = 12f * scaledDensity
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(224, 224, 224)
        strokeWidth = 1f * density
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(46, 125, 50)
        strokeWidth = 3f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(46, 125, 50)
        style = Paint.Style.FILL
    }
    private val tempoLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(239, 108, 0)
        strokeWidth = 3f * density
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tempoPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(239, 108, 0)
        style = Paint.Style.FILL
    }

    fun setScores(values: List<Float>, tempoValues: List<Float?> = emptyList()) {
        scores = values.takeLast(20)
        val alignedTempo = tempoValues.takeLast(scores.size)
        tempoScores = List((scores.size - alignedTempo.size).coerceAtLeast(0)) { null } + alignedTempo
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = 18f * density
        val right = width - 18f * density
        canvas.drawText("训练趋势", left, 28f * density, titlePaint)

        val tempoLegendWidth = hintPaint.measureText("节奏")
        canvas.drawCircle(right - tempoLegendWidth - 12f * density, 23f * density, 4f * density, tempoPointPaint)
        canvas.drawText("节奏", right - tempoLegendWidth, 28f * density, hintPaint)
        val actionLegendRight = right - tempoLegendWidth - 32f * density
        val actionLegendWidth = hintPaint.measureText("动作")
        canvas.drawCircle(actionLegendRight - actionLegendWidth - 12f * density, 23f * density, 4f * density, pointPaint)
        canvas.drawText("动作", actionLegendRight - actionLegendWidth, 28f * density, hintPaint)

        if (scores.isEmpty()) {
            canvas.drawText("完成分析后将在这里显示动作与节奏变化", left, 66f * density, hintPaint)
            return
        }

        val chartTop = 48f * density
        val chartBottom = height - 28f * density
        val chartHeight = max(chartBottom - chartTop, 1f)
        val allValues = scores + tempoScores.filterNotNull()
        val rawMin = allValues.minOrNull() ?: 0f
        val rawMax = allValues.maxOrNull() ?: 100f
        val minScore = max(0f, rawMin - 10f)
        val maxScore = min(100f, max(rawMax + 10f, minScore + 20f))
        val scoreRange = max(maxScore - minScore, 1f)

        for (step in 0..2) {
            val y = chartTop + chartHeight * step / 2f
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        val xStep = if (scores.size <= 1) 0f else (right - left) / (scores.size - 1)
        val scorePoints = scores.mapIndexed { index, score ->
            val x = if (scores.size == 1) (left + right) / 2f else left + xStep * index
            val normalized = (score - minScore) / scoreRange
            val y = chartBottom - normalized * chartHeight
            x to y
        }

        val path = Path()
        scorePoints.forEachIndexed { index, (x, y) ->
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (scorePoints.size > 1) canvas.drawPath(path, linePaint)
        scorePoints.forEach { (x, y) -> canvas.drawCircle(x, y, 5f * density, pointPaint) }

        val tempoPath = Path()
        var tempoPathStarted = false
        var tempoPointCount = 0
        tempoScores.forEachIndexed { index, score ->
            if (score == null) {
                if (tempoPointCount > 1) canvas.drawPath(tempoPath, tempoLinePaint)
                tempoPath.reset()
                tempoPathStarted = false
                tempoPointCount = 0
            } else {
                val x = if (scores.size == 1) (left + right) / 2f else left + xStep * index
                val normalized = (score - minScore) / scoreRange
                val y = chartBottom - normalized * chartHeight
                if (tempoPathStarted) tempoPath.lineTo(x, y) else tempoPath.moveTo(x, y)
                tempoPathStarted = true
                tempoPointCount += 1
                canvas.drawCircle(x, y, 4f * density, tempoPointPaint)
            }
        }
        if (tempoPointCount > 1) canvas.drawPath(tempoPath, tempoLinePaint)

        val latestAction = "最新 动作 ${"%.0f".format(scores.last())}"
        canvas.drawText(latestAction, left, height - 7f * density, hintPaint)
        tempoScores.lastOrNull { it != null }?.let { latestTempo ->
            val tempoText = "节奏 ${"%.0f".format(latestTempo)}"
            canvas.drawText(
                tempoText,
                right - hintPaint.measureText(tempoText),
                height - 7f * density,
                hintPaint
            )
        }
    }
}
