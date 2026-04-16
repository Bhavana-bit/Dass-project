package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 7-column × 4-row consistency heatmap. Each cell is a rounded square colored
 * by intensity (0.0 → lightest, 1.0 → deepest blue).
 * Column headers (S M T W T F S) are drawn above the grid.
 */
class TrendsConsistencyHeatmapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    /** 4 rows × 7 columns, values 0..1. */
    private var grid: List<FloatArray> = List(4) { FloatArray(7) { 0.5f } }

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB8BEDA.toInt()
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
    }

    private val headers = listOf("S", "M", "T", "W", "T", "F", "S")

    fun setGrid(grid: List<FloatArray>) {
        this.grid = grid
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cols = 7
        val rows = 4
        val gap = 6f * density
        val headerH = 20f * density
        val availW = width - gap * (cols - 1)
        val cell = availW / cols
        val corner = 6f * density

        // Draw headers
        for (c in 0 until cols) {
            val cx = c * (cell + gap) + cell / 2f
            canvas.drawText(headers[c], cx, headerH - 6f * density, headerPaint)
        }

        // Draw cells
        for (r in 0 until rows) {
            val rowData = if (r < grid.size) grid[r] else FloatArray(cols) { 0.5f }
            for (c in 0 until cols) {
                val v = (if (c < rowData.size) rowData[c] else 0.5f).coerceIn(0f, 1f)
                val x = c * (cell + gap)
                val y = headerH + r * (cell + gap)
                cellPaint.color = intensityToColor(v)
                canvas.drawRoundRect(
                    RectF(x, y, x + cell, y + cell),
                    corner, corner, cellPaint
                )
            }
        }
    }

    /** Blend between a light muted blue (0) and a rich brand blue (1). */
    private fun intensityToColor(t: Float): Int {
        // Start: #BCD0F0  End: #3860C8
        val sr = 0xBC; val sg = 0xD0; val sb = 0xF0
        val er = 0x38; val eg = 0x60; val eb = 0xC8
        val r = (sr + (er - sr) * t).toInt()
        val g = (sg + (eg - sg) * t).toInt()
        val b = (sb + (eb - sb) * t).toInt()
        return Color.rgb(r, g, b)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val cols = 7; val rows = 4
        val gap = 6f * density
        val headerH = 20f * density
        val cell = (w - gap * (cols - 1)) / cols
        val desiredH = (headerH + rows * cell + (rows - 1) * gap).toInt()
        setMeasuredDimension(w, desiredH)
    }
}
