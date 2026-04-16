package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Sleep-debt bar chart: bars above zero = debt (red), below = surplus (green).
 * Each value is in hours (positive = debt, negative = surplus).
 */
class TrendsSleepDebtChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private var values: FloatArray = floatArrayOf()
    private var labels: List<String> = emptyList()
    private var visibleLabelIndices: Set<Int> = emptySet()

    private val paintDebt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.semantic_danger)
        style = Paint.Style.FILL
    }
    private val paintSurplus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.success_border)
        style = Paint.Style.FILL
    }
    private val paintZero = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40FFFFFF; strokeWidth = 1f * density
    }
    private val paintLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9298B4.toInt()
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
    }

    fun setData(values: FloatArray, labels: List<String>, visibleLabelIndices: Set<Int>? = null) {
        this.values = values
        this.labels = labels
        this.visibleLabelIndices = visibleLabelIndices ?: emptySet()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return

        val labelH = 18f * density
        val chartTop = 4f * density
        val chartBottom = height - labelH
        val chartH = chartBottom - chartTop
        if (chartH <= 0) return

        val absMax = (values.maxOfOrNull { kotlin.math.abs(it) } ?: 1f).coerceAtLeast(1f)
        val zeroY = chartTop + chartH / 2f

        // Zero baseline
        canvas.drawLine(0f, zeroY, width.toFloat(), zeroY, paintZero)

        val n = values.size
        val slot = width.toFloat() / n
        val barW = (slot * if (n <= 7) 0.35f else if (n <= 12) 0.5f else 0.65f)
            .coerceAtMost(18f * density)

        for (i in 0 until n) {
            val v = values[i]
            val cx = slot * i + slot / 2f
            val left = cx - barW / 2f
            val right = cx + barW / 2f
            val h = (chartH / 2f) * (kotlin.math.abs(v) / absMax)

            if (v >= 0f) {
                // Debt bar — grows upward from zero
                canvas.drawRect(left, zeroY - h, right, zeroY, paintDebt)
            } else {
                // Surplus bar — grows downward from zero
                canvas.drawRect(left, zeroY, right, zeroY + h, paintSurplus)
            }

            // Label
            if (i < labels.size) {
                val drawLabel = visibleLabelIndices.isEmpty() || i in visibleLabelIndices
                if (drawLabel) {
                    canvas.drawText(labels[i], cx, height - 4f * density, paintLabel)
                }
            }
        }
    }
}
