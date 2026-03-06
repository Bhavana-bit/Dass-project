package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View

/**
 * A simple line chart view that draws weekly sleep score data points
 * connected by lines with a gradient fill beneath.
 * This is purely a UI component — no functional logic.
 */
class WeeklyLineChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val scores = floatArrayOf(75f, 68f, 82f, 90f, 60f, 85f, 78f)
    private val minVal = 40f
    private val maxVal = 100f

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFBB86FC")
        strokeWidth = dp(2.5f)
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFBB86FC")
        style = Paint.Style.FILL
    }

    private val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF1E1E1E")
        style = Paint.Style.FILL
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1AFFFFFF")
        strokeWidth = dp(0.5f)
        style = Paint.Style.STROKE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fillPaint.shader = LinearGradient(
            0f, dp(12f), 0f, h.toFloat(),
            Color.argb(50, 187, 134, 252),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val pL = dp(20f)
        val pR = dp(20f)
        val pT = dp(12f)
        val pB = dp(8f)

        val cW = width - pL - pR
        val cH = height - pT - pB
        val step = cW / (scores.size - 1)

        // Horizontal grid
        for (i in 0..3) {
            val y = pT + cH * i / 3f
            canvas.drawLine(pL, y, width - pR, y, gridPaint)
        }

        val linePath = Path()
        val fill = Path()
        val pts = mutableListOf<Pair<Float, Float>>()

        for (i in scores.indices) {
            val x = pL + i * step
            val y = pT + cH * (1f - (scores[i] - minVal) / (maxVal - minVal))
            pts.add(x to y)
            if (i == 0) { linePath.moveTo(x, y); fill.moveTo(x, y) }
            else { linePath.lineTo(x, y); fill.lineTo(x, y) }
        }

        fill.lineTo(pts.last().first, pT + cH)
        fill.lineTo(pts.first().first, pT + cH)
        fill.close()

        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(linePath, linePaint)

        for ((x, y) in pts) {
            canvas.drawCircle(x, y, dp(5f), dotPaint)
            canvas.drawCircle(x, y, dp(2.5f), dotInnerPaint)
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}
