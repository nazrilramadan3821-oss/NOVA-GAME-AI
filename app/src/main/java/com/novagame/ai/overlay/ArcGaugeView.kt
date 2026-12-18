package com.novagame.ai.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Gauge busur 270° ringan: caption di atas, nilai besar di tengah, satuan kecil di samping. */
class ArcGaugeView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private var fraction = 0f
    private var valueText = "–"
    private var unitText = ""
    private var captionText = ""

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
        color = 0x33FFFFFF
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFF00E5FF.toInt()
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.DEFAULT_BOLD
        textSize = 18f * density
        textAlign = Paint.Align.LEFT
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB8C4CF.toInt()
        textSize = 10f * density
        textAlign = Paint.Align.LEFT
    }
    private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB8C4CF.toInt()
        typeface = Typeface.DEFAULT_BOLD
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    fun setGauge(fraction: Float, value: String, unit: String, caption: String, color: Int) {
        this.fraction = fraction.coerceIn(0f, 1f)
        valueText = value
        unitText = unit
        captionText = caption
        arcPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = arcPaint.strokeWidth
        rect.set(pad, pad, w - pad, h - pad)

        canvas.drawArc(rect, 135f, 270f, false, trackPaint)
        if (fraction > 0f) {
            canvas.drawArc(rect, 135f, 270f * fraction, false, arcPaint)
        }

        val cx = w / 2f
        val cy = h / 2f
        canvas.drawText(captionText, cx, cy - 0.28f * h, captionPaint)

        val gap = 2f * density
        val valueWidth = valuePaint.measureText(valueText)
        val unitWidth = unitPaint.measureText(unitText)
        val startX = cx - (valueWidth + gap + unitWidth) / 2f
        val baseline = cy + 0.22f * h
        canvas.drawText(valueText, startX, baseline, valuePaint)
        canvas.drawText(unitText, startX + valueWidth + gap, baseline, unitPaint)
    }
}
