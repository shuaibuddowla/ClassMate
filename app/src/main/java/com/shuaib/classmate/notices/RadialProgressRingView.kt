package com.shuaib.classmate.notices

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight Telegram `RadialProgress2`-style circular determinate progress ring.
 * Renders a subtle circular track + sweeping progress arc (0..100%) + optional center cancel '×'.
 * Zero external dependencies, GPU-friendly Canvas draw.
 */
class RadialProgressRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = context.resources.displayMetrics.density
    private val rect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        color = Color.argb(48, 99, 102, 241)
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#6366F1")
    }

    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#6366F1")
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 8.5f * density
        isFakeBoldText = true
        color = Color.parseColor("#6366F1")
    }

    var progress: Int = 0
        set(value) {
            val clamped = value.coerceIn(0, 100)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var showCancelCross: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun setAccentColor(color: Int) {
        arcPaint.color = color
        crossPaint.color = color
        textPaint.color = color
        trackPaint.color = Color.argb(48, Color.red(color), Color.green(color), Color.blue(color))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 2.4f * density
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= pad * 2 || h <= pad * 2) return

        rect.set(pad, pad, w - pad, h - pad)
        canvas.drawOval(rect, trackPaint)

        val sweep = if (progress in 1..100) (progress / 100f) * 360f else 28f
        canvas.drawArc(rect, -90f, sweep, false, arcPaint)

        val cx = w / 2f
        val cy = h / 2f
        if (showCancelCross) {
            val r = 4.2f * density
            canvas.drawLine(cx - r, cy - r, cx + r, cy + r, crossPaint)
            canvas.drawLine(cx + r, cy - r, cx - r, cy + r, crossPaint)
        } else if (progress in 1..99) {
            val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText("$progress", cx, textY, textPaint)
        }
    }
}
