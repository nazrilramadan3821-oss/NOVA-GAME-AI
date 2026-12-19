package com.novagame.ai.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * Bola logo NOVA di tengah beranda. Cincin luar berputar sendiri; cincin tengah berputar
 * berlawanan arah. Sentuh dan putar dengan jari: bola mengikuti jari, lalu meluncur dan
 * pelan-pelan kembali ke kecepatan putar biasa.
 */
class NovaOrbView(context: Context) : View(context) {

    private companion object {
        const val BASE_SPEED = 45f // derajat per detik
        const val MAX_SPEED = 900f
        const val SETTLE_RATE = 1.2f // seberapa cepat kecepatan kembali ke BASE_SPEED
    }

    private val density = resources.displayMetrics.density

    private var angle = 0f
    private var speed = BASE_SPEED
    private var lastFrameNs = 0L
    private var running = false

    private var dragging = false
    private var lastTouchAngle = 0f
    private var lastTouchNs = 0L
    private var dragVelocity = 0f

    private val rect = RectF()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFF00E5FF.toInt()
    }
    private val outerDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x3300B0FF
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF2979FF.toInt()
    }
    private val midArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFF00B8FF.toInt()
    }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF08142E.toInt()
    }
    private val discStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF00E5FF.toInt()
    }
    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSkewX = -0.18f
    }

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            step()
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun step() {
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0f else ((now - lastFrameNs) / 1e9f).coerceIn(0f, 0.05f)
        lastFrameNs = now
        if (dragging) return
        angle = (angle + speed * dt) % 360f
        speed += (BASE_SPEED - speed) * min(1f, dt * SETTLE_RATE)
    }

    private fun start() {
        if (running) return
        running = true
        lastFrameNs = 0L
        postOnAnimation(frame)
    }

    private fun stop() {
        running = false
        removeCallbacks(frame)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE) start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        var size = if (w > 0 && h > 0) min(w, h) else max(w, h)
        if (size <= 0) size = (140 * density).toInt()
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f
        glowPaint.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(0x5500B8FF, 0x2200B8FF, 0x0000B8FF), floatArrayOf(0.45f, 0.8f, 1f),
            Shader.TileMode.CLAMP
        )
        letterPaint.shader = LinearGradient(
            cx - r * 0.3f, cy - r * 0.4f, cx + r * 0.3f, cy + r * 0.4f,
            0xFF00E5FF.toInt(), 0xFF2979FF.toInt(), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 3f * density
        if (r <= 0f) return

        canvas.drawCircle(cx, cy, r + 3f * density, glowPaint)

        // Cincin luar: tiga busur, berputar searah jarum jam.
        canvas.save()
        canvas.rotate(angle, cx, cy)
        outerPaint.strokeWidth = r * 0.07f
        outerDimPaint.strokeWidth = r * 0.02f
        val outer = r * 0.92f
        rect.set(cx - outer, cy - outer, cx + outer, cy + outer)
        canvas.drawCircle(cx, cy, outer, outerDimPaint)
        for (i in 0 until 3) canvas.drawArc(rect, i * 120f + 10f, 80f, false, outerPaint)
        canvas.restore()

        // Cincin tengah: garis putus-putus + dua busur terang, berputar berlawanan arah.
        canvas.save()
        canvas.rotate(-angle * 1.6f, cx, cy)
        val mid = r * 0.78f
        dashPaint.strokeWidth = r * 0.025f
        dashPaint.pathEffect = DashPathEffect(floatArrayOf(r * 0.05f, r * 0.06f), 0f)
        canvas.drawCircle(cx, cy, mid, dashPaint)
        midArcPaint.strokeWidth = r * 0.045f
        rect.set(cx - mid, cy - mid, cx + mid, cy + mid)
        canvas.drawArc(rect, -20f, 40f, false, midArcPaint)
        canvas.drawArc(rect, 160f, 40f, false, midArcPaint)
        canvas.restore()

        // Cakram dalam dan huruf N tetap diam.
        val disc = r * 0.64f
        canvas.drawCircle(cx, cy, disc, discPaint)
        discStroke.strokeWidth = 2f * density
        canvas.drawCircle(cx, cy, disc, discStroke)
        letterPaint.textSize = r * 0.78f
        val baseline = cy - (letterPaint.descent() + letterPaint.ascent()) / 2f
        canvas.drawText("N", cx, baseline, letterPaint)
    }

    private fun touchAngle(event: MotionEvent): Float =
        Math.toDegrees(atan2((event.y - height / 2f).toDouble(), (event.x - width / 2f).toDouble())).toFloat()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                dragVelocity = 0f
                lastTouchAngle = touchAngle(event)
                lastTouchNs = System.nanoTime()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val a = touchAngle(event)
                var delta = a - lastTouchAngle
                if (delta > 180f) delta -= 360f
                if (delta < -180f) delta += 360f
                val now = System.nanoTime()
                val dt = (now - lastTouchNs) / 1e9f
                angle = (angle + delta) % 360f
                if (dt > 0f) dragVelocity = 0.5f * dragVelocity + 0.5f * (delta / dt)
                lastTouchAngle = a
                lastTouchNs = now
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                speed = dragVelocity.coerceIn(-MAX_SPEED, MAX_SPEED)
                lastFrameNs = 0L
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
