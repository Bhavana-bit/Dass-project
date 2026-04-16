package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Stacked bar chart showing sleep phase composition (Deep / Light / REM / Awake)
 * per period (7 days / 30 days / 12 months). Bar width auto-adapts to bar count.
 */
class TrendsStackedBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** One bar of stacked sleep data. All values are in minutes. */
    data class BarData(
        val label: String,
        val deep: Int,
        val light: Int,
        val rem: Int,
        val awake: Int
    )

    private val density = resources.displayMetrics.density

    private var bars: List<BarData> = emptyList()
    /** Which labels to actually draw below the chart. Empty = draw all. */
    private var visibleLabelIndices: Set<Int> = emptySet()

    private val paintDeep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_deep)
        style = Paint.Style.FILL
    }
    private val paintLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_light)
        style = Paint.Style.FILL
    }
    private val paintRem = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_rem)
        style = Paint.Style.FILL
    }
    private val paintAwake = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_awake)
        style = Paint.Style.FILL
    }
    private val paintLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9298B4.toInt()
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
    }

    /** @param visibleLabelIndices which indices in `data` should have their label drawn. Null/empty = all. */
    fun setData(data: List<BarData>, visibleLabelIndices: Set<Int>? = null) {
        bars = data
        this.visibleLabelIndices = visibleLabelIndices ?: emptySet()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bars.isEmpty()) return

        val labelH = 18f * density
        val chartTop = 4f * density
        val chartBottom = height - labelH
        val chartH = chartBottom - chartTop
        if (chartH <= 0) return

        // Calculate max total (minutes) across all bars for normalization
        val maxTotal = bars.maxOf { (it.deep + it.light + it.rem + it.awake).coerceAtLeast(1) }
            .toFloat()

        // Bar layout: evenly distributed with gap
        val n = bars.size
        val slot = width.toFloat() / n
        val barW = (slot * if (n <= 7) 0.55f else if (n <= 12) 0.6f else 0.75f)
            .coerceAtMost(28f * density)

        val corner = 2f * density

        for (i in bars.indices) {
            val b = bars[i]
            val total = (b.deep + b.light + b.rem + b.awake).toFloat()
            if (total <= 0f) continue

            val cx = slot * i + slot / 2f
            val left = cx - barW / 2f
            val right = cx + barW / 2f

            // Scale bar height by total / maxTotal
            val barH = chartH * (total / maxTotal)
            val barTop = chartBottom - barH

            // Stack order (bottom → top): deep, light, rem, awake
            var y = chartBottom
            val deepH = barH * (b.deep / total)
            val lightH = barH * (b.light / total)
            val remH = barH * (b.rem / total)
            val awakeH = barH * (b.awake / total)

            if (deepH > 0) {
                canvas.drawRect(left, y - deepH, right, y, paintDeep); y -= deepH
            }
            if (lightH > 0) {
                canvas.drawRect(left, y - lightH, right, y, paintLight); y -= lightH
            }
            if (remH > 0) {
                canvas.drawRect(left, y - remH, right, y, paintRem); y -= remH
            }
            if (awakeH > 0) {
                // Awake segment with top rounded corners
                val rect = RectF(left, y - awakeH, right, y)
                canvas.drawRoundRect(rect, corner, corner, paintAwake)
                // mask bottom corners by overdrawing a small rect
                canvas.drawRect(left, y - corner, right, y, paintAwake)
            }
            // Ignore unused
            @Suppress("UNUSED_VARIABLE") val unused = barTop

            // Label
            val drawLabel = visibleLabelIndices.isEmpty() || i in visibleLabelIndices
            if (drawLabel && b.label.isNotEmpty()) {
                canvas.drawText(b.label, cx, height - 4f * density, paintLabel)
            }
        }
    }
}
