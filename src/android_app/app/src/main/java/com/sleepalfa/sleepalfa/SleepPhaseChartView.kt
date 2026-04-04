package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Custom view that draws a sleep phase timeline bar chart.
 *
 * Each phase is drawn as a colored bar whose width is proportional to its duration
 * and whose height represents sleep depth:
 *   - Deep  → full height
 *   - REM   → 70% height
 *   - Light → 50% height
 *   - Awake → 25% height
 */
class SleepPhaseChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Phase(val type: String, val durationMinutes: Int)

    private var phases: List<Phase> = emptyList()
    private var totalMinutes: Int = 0

    private val paintDeep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_deep)
    }
    private val paintLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_light)
    }
    private val paintRem = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_rem)
    }
    private val paintAwake = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_awake)
    }

    /**
     * Set phase data from aggregate minutes.
     * Builds a simplified timeline: deep → light → rem → awake (proportional widths).
     */
    fun setAggregateData(deepMin: Int, lightMin: Int, remMin: Int, wakeMin: Int) {
        val list = mutableListOf<Phase>()
        if (deepMin > 0) list.add(Phase("deep", deepMin))
        if (lightMin > 0) list.add(Phase("light", lightMin))
        if (remMin > 0) list.add(Phase("rem", remMin))
        if (wakeMin > 0) list.add(Phase("awake", wakeMin))
        totalMinutes = deepMin + lightMin + remMin + wakeMin
        phases = list
        invalidate()
    }

    /**
     * Set detailed phase data from Firestore phase list.
     * Each entry is a map with "type" (light/deep/rem/awake) and "durationMinutes".
     */
    fun setPhaseData(phaseList: List<Phase>) {
        phases = phaseList
        totalMinutes = phaseList.sumOf { it.durationMinutes }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (totalMinutes <= 0 || phases.isEmpty()) return

        val w = width.toFloat()
        val h = height.toFloat()
        val gap = 1f // 1px gap between bars
        val totalGap = gap * (phases.size - 1).coerceAtLeast(0)
        val drawableWidth = w - totalGap

        var x = 0f
        for ((i, phase) in phases.withIndex()) {
            val barWidth = (phase.durationMinutes.toFloat() / totalMinutes) * drawableWidth
            if (barWidth <= 0) continue

            val heightFraction = when (phase.type) {
                "deep" -> 1.0f
                "rem" -> 0.70f
                "light" -> 0.50f
                "awake" -> 0.25f
                else -> 0.50f
            }

            val paint = when (phase.type) {
                "deep" -> paintDeep
                "light" -> paintLight
                "rem" -> paintRem
                "awake" -> paintAwake
                else -> paintLight
            }

            val barHeight = h * heightFraction
            val top = h - barHeight
            canvas.drawRect(x, top, x + barWidth, h, paint)
            x += barWidth + (if (i < phases.size - 1) gap else 0f)
        }
    }
}
