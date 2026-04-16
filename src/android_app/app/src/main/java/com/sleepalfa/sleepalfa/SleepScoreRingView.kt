package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Rounded-rectangle ring that fills proportionally to [score] / 100.
 * Draws the score number centered inside.
 */
class SleepScoreRingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var score: Int = 0
        set(value) { field = value.coerceIn(0, 100); invalidate() }

    private val dp = resources.displayMetrics.density

    // ring
    private val ringWidth = 5f * dp
    private val cornerRadius = 16f * dp
    private val bgColor = 0xFF2A3070.toInt()      // dimmed track
    private val fillColor = 0xFF6898F0.toInt()     // bright filled portion
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bgColor; style = Paint.Style.FILL
    }
    private val ringTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1C2060.toInt(); style = Paint.Style.STROKE; strokeWidth = ringWidth
    }
    private val ringFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor; style = Paint.Style.STROKE; strokeWidth = ringWidth
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }

    private val rect = RectF()
    private val ringPath = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = ringWidth / 2f

        // background fill
        rect.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)

        // ring track (full loop)
        ringPath.reset()
        ringPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        canvas.drawPath(ringPath, ringTrackPaint)

        // ring fill — use path measure to draw only score% of path
        val pm = android.graphics.PathMeasure(ringPath, true)
        val totalLen = pm.length
        val fillLen = totalLen * score / 100f
        if (fillLen > 0) {
            val dst = Path()
            pm.getSegment(0f, fillLen, dst, true)
            canvas.drawPath(dst, ringFillPaint)
        }

        // score number
        textPaint.textSize = h * 0.38f
        val fm = textPaint.fontMetrics
        val ty = h / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(score.toString(), w / 2f, ty, textPaint)
    }
}
