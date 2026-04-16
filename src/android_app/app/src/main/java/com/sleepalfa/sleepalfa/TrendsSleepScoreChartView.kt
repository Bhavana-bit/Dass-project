package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Sleep-score line chart with filled gradient, supporting 7, 30, or 12 points.
 * Labels are drawn below; dots only shown when point count is small.
 */
class TrendsSleepScoreChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private var values: FloatArray = floatArrayOf()
    private var labels: List<String> = emptyList()
    private var visibleLabelIndices: Set<Int> = emptySet()

    private val minVal = 40f
    private val maxVal = 100f

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.brand_purple)
        strokeWidth = 2.5f * density
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.brand_purple)
        style = Paint.Style.FILL
    }
    private val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.elevation_2)
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1AFFFFFF; strokeWidth = 0.5f * density; style = Paint.Style.STROKE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9298B4.toInt()
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
    }

    fun setData(values: FloatArray, labels: List<String>, visibleLabelIndices: Set<Int>? = null) {
        this.values = values
        this.labels = labels
        this.visibleLabelIndices = visibleLabelIndices ?: emptySet()
        rebuildShader()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    private fun rebuildShader() {
        if (height <= 0) return
        fillPaint.shader = LinearGradient(
            0f, 12f * density, 0f, height.toFloat(),
            Color.argb(60, 56, 96, 200), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return

        val labelH = 18f * density
        val pL = 12f * density
        val pR = 12f * density
        val pT = 8f * density
        val pB = labelH
        val cW = width - pL - pR
        val cH = height - pT - pB
        if (cW <= 0 || cH <= 0) return

        // Grid lines
        for (i in 0..3) {
            val y = pT + cH * i / 3f
            canvas.drawLine(pL, y, width - pR, y, gridPaint)
        }

        val n = values.size
        val step = if (n > 1) cW / (n - 1) else 0f
        val linePath = Path()
        val fill = Path()
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            val x = pL + i * step
            val v = values[i].coerceIn(minVal, maxVal)
            val y = pT + cH * (1f - (v - minVal) / (maxVal - minVal))
            xs[i] = x; ys[i] = y
            if (i == 0) { linePath.moveTo(x, y); fill.moveTo(x, y) }
            else { linePath.lineTo(x, y); fill.lineTo(x, y) }
        }
        fill.lineTo(xs.last(), pT + cH)
        fill.lineTo(xs.first(), pT + cH)
        fill.close()

        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(linePath, linePaint)

        // Dots only when few points (readability)
        if (n <= 10) {
            for (i in 0 until n) {
                canvas.drawCircle(xs[i], ys[i], 5f * density, dotPaint)
                canvas.drawCircle(xs[i], ys[i], 2.5f * density, dotInnerPaint)
            }
        }

        // Labels
        for (i in labels.indices) {
            if (i >= n) break
            val drawLabel = visibleLabelIndices.isEmpty() || i in visibleLabelIndices
            if (!drawLabel) continue
            canvas.drawText(labels[i], xs[i], height - 4f * density, labelPaint)
        }
    }
}
