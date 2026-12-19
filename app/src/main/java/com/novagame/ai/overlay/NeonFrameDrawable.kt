package com.novagame.ai.overlay

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Bingkai ala game: kotak dengan sudut dipotong miring (chamfer), isi kaca gelap bergradasi,
 * garis neon tipis dan lapisan glow di luarnya. Sudut dengan nilai 0 tetap siku (sisi yang menempel tepi layar).
 */
class NeonFrameDrawable(
    private val fillTop: Int,
    private val fillBottom: Int,
    private val neon: Int,
    private val cutTl: Float,
    private val cutTr: Float,
    private val cutBr: Float,
    private val cutBl: Float,
    private val lineWidth: Float,
    private val glowWidth: Float
) : Drawable() {

    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = glowWidth
        strokeJoin = Paint.Join.ROUND
        color = (neon and 0x00FFFFFF) or 0x33000000
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = lineWidth
        strokeJoin = Paint.Join.MITER
        color = neon
    }

    override fun onBoundsChange(bounds: Rect) {
        val inset = glowWidth / 2f
        val l = bounds.left + inset
        val t = bounds.top + inset
        val r = bounds.right - inset
        val b = bounds.bottom - inset
        path.reset()
        path.moveTo(l + cutTl, t)
        path.lineTo(r - cutTr, t)
        path.lineTo(r, t + cutTr)
        path.lineTo(r, b - cutBr)
        path.lineTo(r - cutBr, b)
        path.lineTo(l + cutBl, b)
        path.lineTo(l, b - cutBl)
        path.lineTo(l, t + cutTl)
        path.close()
        fill.shader = LinearGradient(0f, t, 0f, b, fillTop, fillBottom, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(path, fill)
        canvas.drawPath(path, glow)
        canvas.drawPath(path, line)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        glow.alpha = alpha / 3
        line.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        glow.colorFilter = colorFilter
        line.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
