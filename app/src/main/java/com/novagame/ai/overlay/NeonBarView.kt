package com.novagame.ai.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Batang progres tipis bergaya neon. Hanya menggambar; nilai diisi lewat [set]. */
class NeonBarView(context: Context) : View(context) {

    private var fraction = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2AFFFFFF }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
    private val rect = RectF()

    fun set(fraction: Float, color: Int) {
        this.fraction = fraction.coerceIn(0f, 1f)
        bar.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2f
        rect.set(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(rect, r, r, track)
        if (fraction > 0f) {
            rect.set(0f, 0f, maxOf(h, width * fraction), h)
            canvas.drawRoundRect(rect, r, r, bar)
        }
    }

}
