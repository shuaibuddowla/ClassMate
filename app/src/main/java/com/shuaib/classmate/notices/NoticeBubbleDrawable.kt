package com.shuaib.classmate.notices

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Seamless single-path chat bubble drawable with an optional organic concave Bézier tail.
 *
 * Drawing the rounded rectangle body and the top-corner tail as ONE continuous [Path]
 * guarantees zero seams, zero detached triangles, and zero overlapping strokes in both
 * Light and Dark modes.
 */
class NoticeBubbleDrawable(
    private var isOutgoing: Boolean,
    private var showTail: Boolean,
    private var fillColor: Int,
    private var strokeColor: Int = Color.TRANSPARENT,
    private var cornerRadiusPx: Float,
    private var tailWidthPx: Float,
    private var tailHeightPx: Float,
    private var strokeWidthPx: Float = 0f
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = strokeColor
        strokeWidth = strokeWidthPx
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val rect = RectF()
    private var cachedWidth = -1
    private var cachedHeight = -1

    /** Updates properties in place without allocating a new Drawable/Paint/Path on RecyclerView bind. */
    fun update(
        isOutgoing: Boolean,
        showTail: Boolean,
        fillColor: Int,
        strokeColor: Int,
        cornerRadiusPx: Float,
        tailWidthPx: Float,
        tailHeightPx: Float,
        strokeWidthPx: Float
    ): Boolean {
        val geometryChanged = this.isOutgoing != isOutgoing ||
            this.showTail != showTail ||
            this.cornerRadiusPx != cornerRadiusPx ||
            this.tailWidthPx != tailWidthPx ||
            this.tailHeightPx != tailHeightPx ||
            this.strokeWidthPx != strokeWidthPx
        val paintChanged = this.fillColor != fillColor ||
            this.strokeColor != strokeColor ||
            this.strokeWidthPx != strokeWidthPx
        if (!geometryChanged && !paintChanged) return false

        this.isOutgoing = isOutgoing
        this.showTail = showTail
        this.fillColor = fillColor
        this.strokeColor = strokeColor
        this.cornerRadiusPx = cornerRadiusPx
        this.tailWidthPx = tailWidthPx
        this.tailHeightPx = tailHeightPx
        this.strokeWidthPx = strokeWidthPx

        fillPaint.color = fillColor
        strokePaint.color = strokeColor
        strokePaint.strokeWidth = strokeWidthPx
        if (geometryChanged) {
            cachedWidth = -1
            cachedHeight = -1
        }
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width()
        val h = b.height()
        if (w <= 0 || h <= 0) return

        if (cachedWidth != w || cachedHeight != h) {
            cachedWidth = w
            cachedHeight = h
            buildPath(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        }

        canvas.drawPath(path, fillPaint)
        if (strokeWidthPx > 0f && Color.alpha(strokeColor) > 0) {
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun buildPath(left: Float, top: Float, right: Float, bottom: Float) {
        path.reset()
        val inset = strokeWidthPx * 0.5f
        val l = left + inset
        val t = top + inset
        val r = right - inset
        val bt = bottom - inset
        val maxR = minOf((r - l) * 0.5f, (bt - t) * 0.5f).coerceAtLeast(0f)
        val rad = cornerRadiusPx.coerceAtMost(maxR)
        val tw = if (showTail) tailWidthPx.coerceAtMost((r - l) * 0.25f) else 0f
        val th = if (showTail) tailHeightPx.coerceAtMost((bt - t) * 0.6f) else 0f

        if (!showTail) {
            rect.set(l, t, r, bt)
            path.addRoundRect(rect, rad, rad, Path.Direction.CW)
            return
        }

        if (!isOutgoing) {
            // Incoming bubble: Telegram-style continuous concave tail at BOTTOM-LEFT corner next to resting avatar
            val bodyLeft = l + tw
            val tipX = l
            val tipY = bt - (th * 0.14f)

            path.moveTo(bodyLeft + rad, t)
            // Top edge to top-right corner
            path.lineTo(r - rad, t)
            path.quadTo(r, t, r, t + rad)
            // Right edge to bottom-right corner
            path.lineTo(r, bt - rad)
            path.quadTo(r, bt, r - rad, bt)
            // Bottom edge leftwards, then soft lower lip sweeping out to bottom-left tip
            path.lineTo(bodyLeft, bt)
            path.cubicTo(l + tw * 0.35f, bt, tipX, bt, tipX, tipY)
            // Concave upper lip curving smoothly up into the left edge of the bubble
            path.cubicTo(
                l + tw * 0.22f, bt - th * 0.36f,
                bodyLeft - tw * 0.18f, bt - th * 0.66f,
                bodyLeft, bt - th
            )
            // Left edge upward to top-left corner
            path.lineTo(bodyLeft, t + rad)
            path.quadTo(bodyLeft, t, bodyLeft + rad, t)
            path.close()
        } else {
            // Outgoing bubble: mirrored continuous concave tail at BOTTOM-RIGHT corner
            val bodyRight = r - tw
            val tipX = r
            val tipY = bt - (th * 0.14f)

            path.moveTo(l + rad, t)
            // Top edge to top-right corner
            path.lineTo(bodyRight - rad, t)
            path.quadTo(bodyRight, t, bodyRight, t + rad)
            // Right edge down to base of tail, then concave upper lip curving out to tip
            path.lineTo(bodyRight, bt - th)
            path.cubicTo(
                bodyRight + tw * 0.18f, bt - th * 0.66f,
                r - tw * 0.22f, bt - th * 0.36f,
                tipX, tipY
            )
            // Soft bottom lip sweeping back into bottom edge
            path.cubicTo(tipX, bt, r - tw * 0.35f, bt, bodyRight, bt)
            // Bottom edge to bottom-left corner
            path.lineTo(l + rad, bt)
            path.quadTo(l, bt, l, bt - rad)
            // Left edge up to top-left corner
            path.lineTo(l, t + rad)
            path.quadTo(l, t, l + rad, t)
            path.close()
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        strokePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
