package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Small bell-curve distribution graphic with a marker at the given [percentile].
 * The marker is placed using the inverse normal CDF (probit) so that
 * percentile 50 → centre, 84 → +1σ, 97.7 → +2σ, etc.
 */
class BellCurveView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var percentile: Int = 74
        set(value) { field = value.coerceIn(1, 99); invalidate() }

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
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL
    }

    private val curvePath = Path()
    private val fillPath = Path()
    private val arrowPath = Path()

    /** Standard Gaussian PDF (mean=0, sddev=1). */
    private fun gaussian(x: Double): Double = exp(-x * x / 2.0) / 2.5066

    /**
     * Rational approximation of the inverse normal CDF (probit).
     * Maps a probability p ∈ (0,1) → z-score (number of std devs from mean).
     * Abramowitz & Stegun formula 26.2.23, |error| < 4.5e-4.
     */
    private fun probit(p: Double): Double {
        if (p <= 0.0) return -3.0
        if (p >= 1.0) return 3.0
        val sign: Double
        val pp: Double
        if (p < 0.5) { sign = -1.0; pp = p } else { sign = 1.0; pp = 1.0 - p }
        val t = sqrt(-2.0 * ln(pp))
        val c0 = 2.515517; val c1 = 0.802853; val c2 = 0.010328
        val d1 = 1.432788; val d2 = 0.189269; val d3 = 0.001308
        val z = t - (c0 + c1 * t + c2 * t * t) / (1.0 + d1 * t + d2 * t * t + d3 * t * t * t)
        return sign * z
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val padH = 4f * dp
        val padBottom = 8f * dp   // extra room for arrow below curve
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

        // Map percentile → z-score → screen position via probit function
        val zScore = probit(percentile / 100.0).coerceIn(-3.0, 3.0)
        val markerFrac = ((zScore + 3.0) / 6.0).toFloat()
        val markerX = padH + plotW * markerFrac
        val markerYVal = gaussian(zScore)
        val markerY = plotH * (1f - (markerYVal / peakY).toFloat())

        // Dashed vertical line from curve to baseline
        canvas.drawLine(markerX, markerY, markerX, plotH, markerPaint)

        // Small upward-pointing arrow below the baseline
        val arrowH = 4f * dp
        val arrowW = 3.5f * dp
        arrowPath.reset()
        arrowPath.moveTo(markerX, plotH + 1f * dp)          // tip
        arrowPath.lineTo(markerX - arrowW, plotH + 1f * dp + arrowH)
        arrowPath.lineTo(markerX + arrowW, plotH + 1f * dp + arrowH)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowPaint)
    }
}
