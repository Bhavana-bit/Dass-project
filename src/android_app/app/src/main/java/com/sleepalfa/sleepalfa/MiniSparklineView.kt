package com.sleepalfa.sleepalfa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Small sparkline used inside Health Metrics cards. Single-color line with a
 * soft gradient fill below. No axes, no labels.
 */
class MiniSparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private var values: FloatArray = floatArrayOf()
    private var lineColor: Int = 0xFFE04848.toInt()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 2f * density
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun setData(values: FloatArray, color: Int) {
        this.values = values
        this.lineColor = color
        linePaint.color = color
        rebuildShader()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    private fun rebuildShader() {
        if (height <= 0) return
        val r = Color.red(lineColor)
        val g = Color.green(lineColor)
        val b = Color.blue(lineColor)
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            Color.argb(80, r, g, b), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.size < 2) return
        val padH = 2f * density
        val padV = 2f * density
        val cW = width - padH * 2
        val cH = height - padV * 2
        val min = values.min()
        val max = values.max()
        val range = (max - min).coerceAtLeast(0.0001f)
        val step = cW / (values.size - 1)

        val line = Path()
        val fill = Path()
        val xs = FloatArray(values.size)
        val ys = FloatArray(values.size)
        for (i in values.indices) {
            val x = padH + i * step
            val y = padV + cH * (1f - (values[i] - min) / range)
            xs[i] = x; ys[i] = y
            if (i == 0) { line.moveTo(x, y); fill.moveTo(x, y) }
            else { line.lineTo(x, y); fill.lineTo(x, y) }
        }
        fill.lineTo(xs.last(), padV + cH)
        fill.lineTo(xs.first(), padV + cH)
        fill.close()

        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, linePaint)
    }
}
