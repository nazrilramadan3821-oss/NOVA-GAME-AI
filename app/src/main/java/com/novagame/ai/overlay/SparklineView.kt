package com.novagame.ai.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Grafik garis sederhana (nilai 0..100) yang ringan digambar. */
class SparklineView(context: Context) : View(context) {

    private var values: List<Float> = emptyList()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00E5FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val basePaint = Paint().apply {
        color = 0x3300E5FF
        strokeWidth = 1f
    }
    private val path = Path()

    fun setValues(newValues: List<Float>) {
        values = newValues
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawLine(0f, h - 1f, w, h - 1f, basePaint)
        if (values.size < 2) return

        path.reset()
        val stepX = w / (values.size - 1)
        values.forEachIndexed { i, v ->
            val y = h - (v.coerceIn(0f, 100f) / 100f) * h
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * stepX, y)
        }
        canvas.drawPath(path, linePaint)
    }
}
