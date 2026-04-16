package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.exp

/**
 * Small bell-curve distribution graphic with a marker at the given [percentile].
 */
class BellCurveView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var percentile: Int = 74
        set(value) { field = value.coerceIn(0, 100); invalidate() }

    private val dp = resources.displayMetrics.density

    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6898F0.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f * dp
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.5f * dp
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
    }

    private val curvePath = Path()
    private val fillPath = Path()

    /** Standard Gaussian PDF (mean=0, sddev=1). */
    private fun gaussian(x: Double): Double = exp(-x * x / 2.0) / 2.5066

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val padH = 4f * dp
        val padBottom = 2f * dp
        val plotW = w - padH * 2
        val plotH = h - padBottom

        // Build bell curve path – x from -3σ to +3σ
        curvePath.reset()
        fillPath.reset()
        val steps = 60
        val peakY = gaussian(0.0)
        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val xSigma = -3.0 + 6.0 * frac
            val yVal = gaussian(xSigma)
            val px = padH + plotW * frac
            val py = plotH * (1f - (yVal / peakY).toFloat())
            if (i == 0) { curvePath.moveTo(px, py); fillPath.moveTo(px, plotH) }
            curvePath.lineTo(px, py)
            fillPath.lineTo(px, py)
        }
        fillPath.lineTo(padH + plotW, plotH)
        fillPath.close()

        // Gradient fill under curve
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, plotH,
            intArrayOf(0x306898F0.toInt(), 0x056898F0.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(curvePath, curvePaint)

        // Percentile marker line
        val markerFrac = percentile / 100f
        // Map percentile 0-100 → sigma -3 to +3 → screen X
        val markerX = padH + plotW * markerFrac
        val markerSigma = -3.0 + 6.0 * markerFrac
        val markerYVal = gaussian(markerSigma)
        val markerY = plotH * (1f - (markerYVal / peakY).toFloat())
        canvas.drawLine(markerX, markerY, markerX, plotH, markerPaint)
    }
}
