package com.sleepalfa.sleepalfa

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hypnogram-style sleep stage chart.
 *
 * Y-axis bands (top → bottom): Awake, REM, Light, Deep.
 * X-axis: auto-fitted to the actual sleep window (first sleep phase → last sleep phase).
 * Touch to reveal a vertical indicator with time and sleep stage tooltip.
 */
@SuppressLint("ClickableViewAccessibility")
class SleepPhaseChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // ── Public data class ───────────────────────────────

    data class Phase(
        val type: String,            // "deep", "light", "rem", "awake"
        val durationMinutes: Int,
        val startTimeMs: Long = 0L   // epoch millis; 0 = unknown
    )

    // ── Constants ────────────────────────────────────────

    companion object {
        private const val TIME_LABEL_HEIGHT_DP = 18f
        /** Margin in minutes added before first and after last sleep phase. */
        private const val MARGIN_MINUTES = 15
    }

    // ── State ────────────────────────────────────────────

    private var sleepPhases: List<Phase> = emptyList()
    /** Visible time window — auto-fitted to actual sleep data. */
    private var visStartMs: Long = 0L
    private var visEndMs: Long = 0L

    /** Touch indicator position; null when not touching. */
    private var touchX: Float? = null

    /** Callback to enable/disable parent SwipeRefreshLayout. */
    var onTouchActiveChanged: ((active: Boolean) -> Unit)? = null

    // kept for backward compat (HomeFragment references it, but no longer needed)
    @Suppress("unused")
    var lastSleepBlockCenterFraction: Float = 0.5f
        private set

    // ── Paints ───────────────────────────────────────────

    private val density = resources.displayMetrics.density

    private val paintDeep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_deep); style = Paint.Style.FILL
    }
    private val paintLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_light); style = Paint.Style.FILL
    }
    private val paintRem = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_rem); style = Paint.Style.FILL
    }
    private val paintAwake = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.sleep_awake); style = Paint.Style.FILL
    }
    private val paintTimeLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33FFFFFF; strokeWidth = 1f
    }
    private val paintTimeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0B0B0.toInt()
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
    }
    private val paintIndicator = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt(); strokeWidth = 1.5f * density
    }
    private val paintTooltipBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDD1E2840.toInt(); style = Paint.Style.FILL
    }
    private val paintTooltipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
    }

    // ── Touch handling ────────────────────────────────────
    // Long-press activates the tooltip indicator; normal vertical drags
    // pass through to the parent ScrollView so the page can scroll.

    private var touchDownX = 0f
    private var touchDownY = 0f
    private var tooltipActive = false
    private val longPressRunnable = Runnable {
        tooltipActive = true
        parent?.requestDisallowInterceptTouchEvent(true)
        onTouchActiveChanged?.invoke(true)
        invalidate()
    }
    private val longPressTimeoutMs = 300L
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                touchX = event.x
                tooltipActive = false
                handler.postDelayed(longPressRunnable, longPressTimeoutMs)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (tooltipActive) {
                    touchX = event.x
                    invalidate()
                } else {
                    val dx = event.x - touchDownX
                    val dy = event.y - touchDownY
                    if (Math.abs(dy) > touchSlop || Math.abs(dx) > touchSlop) {
                        // User is scrolling — cancel long-press, let parent handle it
                        handler.removeCallbacks(longPressRunnable)
                        touchX = null
                        invalidate()
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return false
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                tooltipActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                onTouchActiveChanged?.invoke(false)
                touchX = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // ── Data setters ─────────────────────────────────────

    fun setData(phases: List<Phase>, @Suppress("UNUSED_PARAMETER") windowEnd: Long) {
        sleepPhases = phases
            .filter { it.durationMinutes > 0 && it.startTimeMs > 0 }
            .sortedBy { it.startTimeMs }

        // Auto-fit visible window to actual sleep data
        val realSleep = sleepPhases.filter { it.type != "awake" }
        if (realSleep.isNotEmpty()) {
            val firstSleepStart = realSleep.first().startTimeMs
            val lastSleepEnd = realSleep.last().let { it.startTimeMs + it.durationMinutes * 60_000L }
            visStartMs = firstSleepStart - MARGIN_MINUTES * 60_000L
            visEndMs = lastSleepEnd + MARGIN_MINUTES * 60_000L
        } else if (sleepPhases.isNotEmpty()) {
            visStartMs = sleepPhases.first().startTimeMs
            visEndMs = sleepPhases.last().let { it.startTimeMs + it.durationMinutes * 60_000L }
        } else {
            val now = System.currentTimeMillis()
            visStartMs = now - 8 * 3600_000L
            visEndMs = now
        }

        invalidate()
    }

    fun setPhaseData(phaseList: List<Phase>) {
        setData(phaseList, System.currentTimeMillis())
    }

    fun setAggregateData(deepMin: Int, lightMin: Int, remMin: Int, wakeMin: Int) {
        val now = System.currentTimeMillis()
        val total = deepMin + lightMin + remMin + wakeMin
        if (total <= 0) {
            sleepPhases = emptyList()
            visStartMs = now - 8 * 3600_000L
            visEndMs = now
            invalidate()
            return
        }
        var cursor = now - total * 60_000L
        val list = mutableListOf<Phase>()
        fun add(t: String, m: Int) { if (m > 0) { list.add(Phase(t, m, cursor)); cursor += m * 60_000L } }
        add("deep", deepMin); add("light", lightMin); add("rem", remMin)
        setData(list, now)
    }

    /** No-op kept for backward compat. */
    @Suppress("unused")
    fun scrollToFraction(@Suppress("UNUSED_PARAMETER") fraction: Float) { /* no-op */ }

    /** No-op kept for backward compat. */
    @Suppress("unused")
    fun resetToDefault() { /* no-op */ }

    // ── Drawing ──────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visEndMs <= visStartMs) return

        val w = width.toFloat()
        val timeLabelH = TIME_LABEL_HEIGHT_DP * density
        val chartTop = 0f
        val chartBottom = height.toFloat() - timeLabelH
        val chartH = chartBottom - chartTop
        if (chartH <= 0) return

        val bandH = chartH / 4f
        val bandY = mapOf(
            "awake" to chartTop,
            "rem"   to chartTop + bandH,
            "light" to chartTop + 2 * bandH,
            "deep"  to chartTop + 3 * bandH
        )

        // Draw phases
        for (phase in sleepPhases) {
            val phaseEndMs = phase.startTimeMs + phase.durationMinutes * 60_000L
            if (phaseEndMs <= visStartMs || phase.startTimeMs >= visEndMs) continue
            val xStart = timeToX(phase.startTimeMs, visStartMs, visEndMs, w)
            val xEnd = timeToX(phaseEndMs, visStartMs, visEndMs, w)
            val top = bandY[phase.type] ?: (chartTop + 2 * bandH)
            val paint = when (phase.type) {
                "deep" -> paintDeep; "light" -> paintLight
                "rem" -> paintRem; "awake" -> paintAwake; else -> paintLight
            }
            canvas.drawRect(xStart, top, xEnd, top + bandH, paint)
        }

        // Stepped outline
        if (sleepPhases.size > 1) {
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x44FFFFFF; style = Paint.Style.STROKE; strokeWidth = 1.5f * density
            }
            val path = Path()
            var first = true
            for (phase in sleepPhases) {
                val phaseEndMs = phase.startTimeMs + phase.durationMinutes * 60_000L
                if (phaseEndMs <= visStartMs || phase.startTimeMs >= visEndMs) continue
                val x1 = timeToX(phase.startTimeMs, visStartMs, visEndMs, w)
                val x2 = timeToX(phaseEndMs, visStartMs, visEndMs, w)
                val yMid = (bandY[phase.type] ?: 0f) + bandH / 2f
                if (first) { path.moveTo(x1, yMid); first = false } else path.lineTo(x1, yMid)
                path.lineTo(x2, yMid)
            }
            canvas.drawPath(path, linePaint)
        }

        // Hourly grid + labels (collision-free)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val labelY = height.toFloat() - 2f * density
        val minGap = 6f * density  // minimum pixel gap between any two labels

        // Collect all candidate labels: edge labels first (priority), then hourly ticks
        data class LabelCandidate(val text: String, val xLeft: Float, val xRight: Float, val xDraw: Float, val align: Paint.Align)

        val firstLabel = timeFmt.format(Date(visStartMs))
        val lastLabel = timeFmt.format(Date(visEndMs))
        val firstW = paintTimeText.measureText(firstLabel)
        val lastW = paintTimeText.measureText(lastLabel)

        // Edge labels are always drawn; hourly ticks drawn only if they fit
        val drawnRanges = mutableListOf<Pair<Float, Float>>() // list of (left, right) occupied ranges

        // Draw first edge label (left-aligned at x=0)
        paintTimeText.textAlign = Paint.Align.LEFT
        canvas.drawText(firstLabel, 0f, labelY, paintTimeText)
        drawnRanges.add(0f to firstW)

        // Draw last edge label (right-aligned at x=w)
        paintTimeText.textAlign = Paint.Align.RIGHT
        canvas.drawText(lastLabel, w, labelY, paintTimeText)
        drawnRanges.add((w - lastW) to w)

        // Hourly tick labels (center-aligned)
        paintTimeText.textAlign = Paint.Align.CENTER
        var tickMs = ((visStartMs / 3600_000L) + 1) * 3600_000L
        while (tickMs <= visEndMs) {
            val x = timeToX(tickMs, visStartMs, visEndMs, w)
            if (x in 0f..w) {
                // Always draw the grid line
                canvas.drawLine(x, chartTop, x, chartBottom, paintTimeLine)

                // Check if label fits without overlapping any drawn label
                val tickLabel = timeFmt.format(Date(tickMs))
                val tickW = paintTimeText.measureText(tickLabel)
                val tickLeft = x - tickW / 2f
                val tickRight = x + tickW / 2f

                val overlaps = drawnRanges.any { (l, r) ->
                    tickLeft < r + minGap && tickRight > l - minGap
                }
                if (!overlaps) {
                    canvas.drawText(tickLabel, x, labelY, paintTimeText)
                    drawnRanges.add(tickLeft to tickRight)
                }
            }
            tickMs += 3600_000L
        }

        // ── Touch indicator + tooltip ──
        val tx = touchX
        if (tx != null && tx in 0f..w) {
            // Vertical line
            canvas.drawLine(tx, chartTop, tx, chartBottom, paintIndicator)

            // Find which phase is at this X position
            val touchTimeMs = xToTime(tx, visStartMs, visEndMs, w)
            val hitPhase = sleepPhases.firstOrNull { p ->
                val pEnd = p.startTimeMs + p.durationMinutes * 60_000L
                touchTimeMs in p.startTimeMs..pEnd
            }

            val timeStr = timeFmt.format(Date(touchTimeMs))
            val typeStr = when (hitPhase?.type) {
                "deep" -> "Deep Sleep"
                "light" -> "Light Sleep"
                "rem" -> "REM Sleep"
                "awake" -> "Awake"
                else -> "—"
            }
            val label = "$timeStr · $typeStr"

            // Tooltip bubble
            val textW = paintTooltipText.measureText(label)
            val padH = 8f * density
            val padV = 4f * density
            val bubbleW = textW + padH * 2
            val bubbleH = paintTooltipText.textSize + padV * 2
            val bubbleX = (tx - bubbleW / 2f).coerceIn(0f, w - bubbleW)
            val bubbleY = chartTop + 4f * density

            canvas.drawRoundRect(
                RectF(bubbleX, bubbleY, bubbleX + bubbleW, bubbleY + bubbleH),
                6f * density, 6f * density, paintTooltipBg
            )
            canvas.drawText(
                label,
                bubbleX + bubbleW / 2f,
                bubbleY + padV + paintTooltipText.textSize * 0.85f,
                paintTooltipText
            )
        }
    }

    private fun timeToX(timeMs: Long, visStart: Long, visEnd: Long, totalWidth: Float): Float {
        return ((timeMs - visStart).toFloat() / (visEnd - visStart).toFloat()) * totalWidth
    }

    private fun xToTime(x: Float, visStart: Long, visEnd: Long, totalWidth: Float): Long {
        return visStart + ((x / totalWidth) * (visEnd - visStart)).toLong()
    }
}
