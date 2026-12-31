package com.shuaib.classmate.notices

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.shuaib.classmate.R

/**
 * Draws a floating translucent Telegram-style date pill ("Today", "Yesterday", "Dec 28")
 * pinned cleanly near the top of the Notices [RecyclerView] with zero extra View inflation.
 */
class NoticeStickyDateDecoration(
    private val adapter: NoticeFeedAdapter,
    private val topOffsetPx: Float = 0f
) : RecyclerView.ItemDecoration() {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val pillRect = RectF()

    override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val lm = parent.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        if (firstVisible == RecyclerView.NO_POSITION) return

        // Only float the sticky pill once scrolled past the inline first DateHeader,
        // so it syncs seamlessly with the in-between date pills (exact Telegram behavior).
        if (firstVisible == 0) {
            val firstView = lm.findViewByPosition(0)
            if (firstView != null && firstView.top >= 0) return
        }

        val currentLabel = findActiveDateLabel(firstVisible) ?: return
        val density = parent.resources.displayMetrics.density
        val context = parent.context
        val isDark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

        bgPaint.color = if (isDark) {
            Color.argb(205, 22, 28, 42)
        } else {
            Color.argb(215, 241, 245, 249)
        }
        textPaint.color = ContextCompat.getColor(context, R.color.cm_text_primary)
        textPaint.textSize = 12f * density

        val padH = 14f * density
        val pillH = 26f * density
        val textW = textPaint.measureText(currentLabel)
        val pillW = textW + padH * 2f
        val left = (parent.width - pillW) / 2f
        val baseTop = parent.paddingTop + topOffsetPx + 8f * density

        // Push pill up smoothly if the next DateHeader collides with it
        var drawTop = baseTop
        val nextHeaderView = findNextHeaderView(parent, lm, firstVisible)
        if (nextHeaderView != null) {
            val collideY = nextHeaderView.top - pillH - 8f * density
            if (collideY < drawTop) {
                drawTop = collideY
            }
        }

        pillRect.set(left, drawTop, left + pillW, drawTop + pillH)
        c.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, bgPaint)

        val baseline = drawTop + (pillH / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        c.drawText(currentLabel, parent.width / 2f, baseline, textPaint)
    }

    private fun findActiveDateLabel(position: Int): String? {
        val list = adapter.currentList
        for (i in position.coerceAtMost(list.lastIndex) downTo 0) {
            val row = list.getOrNull(i)
            if (row is NoticeFeedRow.DateHeader) return row.title
        }
        return null
    }

    private fun findNextHeaderView(
        parent: RecyclerView,
        lm: LinearLayoutManager,
        firstVisible: Int
    ): View? {
        val list = adapter.currentList
        val lastVisible = lm.findLastVisibleItemPosition().coerceAtMost(list.lastIndex)
        for (i in (firstVisible + 1)..lastVisible) {
            if (list.getOrNull(i) is NoticeFeedRow.DateHeader) {
                return lm.findViewByPosition(i)
            }
        }
        return null
    }
}
