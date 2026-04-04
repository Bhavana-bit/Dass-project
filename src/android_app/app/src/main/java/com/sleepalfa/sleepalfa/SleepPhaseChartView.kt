package com.sleepalfa.sleepalfa

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hypnogram-style sleep stage chart showing a fixed 24-hour window.
 *
 * Y-axis bands (top → bottom): Awake, REM, Light, Deep.
 * X-axis: real clock time spanning exactly 24 hours.
 * Supports pinch-to-zoom, scroll/pan, and double-tap to reset.
 * Default zoom: 8 hours fits one screen width.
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
        private const val WINDOW_HOURS = 24
        /** Default: 8 hours visible per screen width. */
        private const val DEFAULT_VISIBLE_HOURS = 8f
        private const val MIN_VISIBLE_HOURS = 2f
        private const val MAX_VISIBLE_HOURS = 24f
        private const val TIME_LABEL_HEIGHT_DP = 18f
    }

    // ── State ────────────────────────────────────────────

    private var sleepPhases: List<Phase> = emptyList()
    private var windowStartMs: Long = 0L
    private var windowEndMs: Long = 0L

    /** How many hours are currently visible in one screen width. */
    private var visibleHours: Float = DEFAULT_VISIBLE_HOURS
    /** Scroll offset in "hours from windowStart". */
    private var scrollHoursOffset: Float = 0f

    /** Fraction [0..1] of the last sleep block center within the 24-hour window. */
    var lastSleepBlockCenterFraction: Float = 0.5f
        private set

    /** Callback to enable/disable parent SwipeRefreshLayout. */
    var onTouchActiveChanged: ((active: Boolean) -> Unit)? = null

    // ── Paints ───────────────────────────────────────────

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
        textSize = 10f * resources.displayMetrics.density
        textAlign = Paint.Align.CENTER
    }

    // ── Gesture detectors ─────────────────────────────────

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                // Pinch-in → zoom in (fewer visible hours), pinch-out → zoom out
                val focusFrac = detector.focusX / width.toFloat()
                val oldHours = visibleHours
                visibleHours = (visibleHours / detector.scaleFactor)
                    .coerceIn(MIN_VISIBLE_HOURS, MAX_VISIBLE_HOURS)
                // Keep the focal point stable
                scrollHoursOffset += (oldHours - visibleHours) * focusFrac
                clampScroll()
                invalidate()
                return true
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float
            ): Boolean {
                // distanceX > 0 = finger moved left = scroll right
                val hoursPerPx = visibleHours / width.toFloat()
                scrollHoursOffset += distanceX * hoursPerPx
                clampScroll()
                invalidate()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                resetToDefault()
                return true
            }
        })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                onTouchActiveChanged?.invoke(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onTouchActiveChanged?.invoke(false)
            }
        }
        var handled = scaleDetector.onTouchEvent(event)
        handled = gestureDetector.onTouchEvent(event) || handled
        return handled || super.onTouchEvent(event)
    }

    private fun clampScroll() {
        scrollHoursOffset = scrollHoursOffset.coerceIn(
            0f, (WINDOW_HOURS - visibleHours).coerceAtLeast(0f)
        )
    }

    // ── Data setters ─────────────────────────────────────

    fun setData(phases: List<Phase>, windowEnd: Long) {
        windowEndMs = windowEnd
        windowStartMs = windowEnd - WINDOW_HOURS * 3600_000L
        sleepPhases = phases
            .filter { it.durationMinutes > 0 && it.startTimeMs > 0 }
            .sortedBy { it.startTimeMs }

        // Compute center of last contiguous sleep block (non-awake) for scroll positioning
        val realSleep = sleepPhases.filter { it.type != "awake" }
        if (realSleep.isNotEmpty()) {
            val lastPhase = realSleep.last()
            var blockStart = lastPhase.startTimeMs
            for (i in realSleep.size - 2 downTo 0) {
                val prev = realSleep[i]
                val prevEnd = prev.startTimeMs + prev.durationMinutes * 60_000L
                if (realSleep[i + 1].startTimeMs - prevEnd > 5 * 60_000L) break
                blockStart = prev.startTimeMs
            }
            val blockEnd = lastPhase.startTimeMs + lastPhase.durationMinutes * 60_000L
            val blockCenterMs = (blockStart + blockEnd) / 2
            lastSleepBlockCenterFraction =
                ((blockCenterMs - windowStartMs).toFloat() / (windowEndMs - windowStartMs).toFloat())
                    .coerceIn(0f, 1f)
        } else {
            lastSleepBlockCenterFraction = 0.5f
        }

        invalidate()
    }

    fun setPhaseData(phaseList: List<Phase>) {
        setData(phaseList, System.currentTimeMillis())
    }

    fun setAggregateData(deepMin: Int, lightMin: Int, remMin: Int, wakeMin: Int) {
        val now = System.currentTimeMillis()
        val total = deepMin + lightMin + remMin + wakeMin
        if (total <= 0) { sleepPhases = emptyList(); windowStartMs = now - WINDOW_HOURS * 3600_000L; windowEndMs = now; invalidate(); return }
        var cursor = now - total * 60_000L
        val list = mutableListOf<Phase>()
        fun add(t: String, m: Int) { if (m > 0) { list.add(Phase(t, m, cursor)); cursor += m * 60_000L } }
        add("deep", deepMin); add("light", lightMin); add("rem", remMin)
        setData(list, now)
    }

    /** Scroll so the given fraction [0..1] of the 24h window is centered. */
    fun scrollToFraction(fraction: Float) {
        val centerHour = fraction * WINDOW_HOURS
        scrollHoursOffset = (centerHour - visibleHours / 2f).coerceIn(
            0f, (WINDOW_HOURS - visibleHours).coerceAtLeast(0f)
        )
        invalidate()
    }

    /** Reset zoom and scroll to default (8h visible, centered on last sleep). */
    fun resetToDefault() {
        visibleHours = DEFAULT_VISIBLE_HOURS
        scrollToFraction(lastSleepBlockCenterFraction)
    }

    // ── Drawing ──────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (windowEndMs <= windowStartMs) return

        val w = width.toFloat()
        val density = resources.displayMetrics.density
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

        // The visible window in milliseconds
        val visStartMs = windowStartMs + (scrollHoursOffset * 3600_000L).toLong()
        val visEndMs = visStartMs + (visibleHours * 3600_000L).toLong()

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

        // Hourly grid + labels
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        var tickMs = (visStartMs / 3600_000L) * 3600_000L
        while (tickMs <= visEndMs) {
            val x = timeToX(tickMs, visStartMs, visEndMs, w)
            if (x in 0f..w) {
                canvas.drawLine(x, chartTop, x, chartBottom, paintTimeLine)
                canvas.drawText(
                    timeFmt.format(Date(tickMs)), x,
                    height.toFloat() - 2f * density, paintTimeText
                )
            }
            tickMs += 3600_000L
        }
    }

    private fun timeToX(timeMs: Long, visStart: Long, visEnd: Long, totalWidth: Float): Float {
        return ((timeMs - visStart).toFloat() / (visEnd - visStart).toFloat()) * totalWidth
    }
}
