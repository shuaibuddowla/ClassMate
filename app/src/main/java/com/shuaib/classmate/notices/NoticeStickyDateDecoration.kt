package com.shuaib.classmate.notices

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.shuaib.classmate.R

/**
 * Draws a WhatsApp-style floating date pill ("Today", "Yesterday", "Tuesday", "10 December")
 * below the fold line ONLY when the user scrolls upward away from the newest notices at the bottom.
 *
 * When resting on the newest notices at the bottom (initial state or scrolled back down),
 * the floating date pill stays hidden and smoothly fades out after scrolling settles.
 */
class NoticeStickyDateDecoration(
    private val adapter: NoticeFeedAdapter,
    var topOffsetPx: Float = 0f
) : RecyclerView.ItemDecoration() {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val pillRect = RectF()
    private val shadowRect = RectF()

    private var attachedRecyclerView: RecyclerView? = null
    private var hasUserScrolledAwayFromBottom: Boolean = false
    private var isActivelyScrolling: Boolean = false
    private var isWithinHoldWindow: Boolean = false
    private var pillAlpha: Float = 0f
    private var alphaAnimator: ValueAnimator? = null

    private val hideHoldRunnable = Runnable {
        isWithinHoldWindow = false
        updateTargetVisibility()
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            when (newState) {
                RecyclerView.SCROLL_STATE_DRAGGING -> {
                    recyclerView.removeCallbacks(hideHoldRunnable)
                    isActivelyScrolling = true
                    if (recyclerView.canScrollVertically(1)) {
                        hasUserScrolledAwayFromBottom = true
                    }
                    updateTargetVisibility()
                }
                RecyclerView.SCROLL_STATE_SETTLING -> {
                    recyclerView.removeCallbacks(hideHoldRunnable)
                    isActivelyScrolling = true
                    updateTargetVisibility()
                }
                RecyclerView.SCROLL_STATE_IDLE -> {
                    isActivelyScrolling = false
                    val atNewestBottom = !recyclerView.canScrollVertically(1)
                    if (atNewestBottom) {
                        hasUserScrolledAwayFromBottom = false
                        isWithinHoldWindow = false
                        recyclerView.removeCallbacks(hideHoldRunnable)
                        updateTargetVisibility()
                    } else if (hasUserScrolledAwayFromBottom) {
                        isWithinHoldWindow = true
                        updateTargetVisibility()
                        recyclerView.removeCallbacks(hideHoldRunnable)
                        recyclerView.postDelayed(hideHoldRunnable, 900L)
                    }
                }
            }
        }

        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            val state = recyclerView.scrollState
            val isUserMotion = state == RecyclerView.SCROLL_STATE_DRAGGING ||
                state == RecyclerView.SCROLL_STATE_SETTLING
            if (isUserMotion && (dy < 0 || recyclerView.canScrollVertically(1))) {
                hasUserScrolledAwayFromBottom = true
                isActivelyScrolling = true
                recyclerView.removeCallbacks(hideHoldRunnable)
                updateTargetVisibility()
            } else if (!recyclerView.canScrollVertically(1) && state == RecyclerView.SCROLL_STATE_IDLE) {
                hasUserScrolledAwayFromBottom = false
                isWithinHoldWindow = false
                updateTargetVisibility()
            } else {
                if (!recyclerView.isComputingLayout) {
                    recyclerView.invalidateItemDecorations()
                } else {
                    recyclerView.post { recyclerView.invalidateItemDecorations() }
                }
            }
        }
    }

    fun attachToRecyclerView(recyclerView: RecyclerView) {
        if (attachedRecyclerView === recyclerView) return
        attachedRecyclerView?.removeOnScrollListener(scrollListener)
        attachedRecyclerView?.removeCallbacks(hideHoldRunnable)
        attachedRecyclerView = recyclerView
        recyclerView.addOnScrollListener(scrollListener)
    }

    /**
     * Resets the pill to hidden when opening the Notices tab or programmatically jumping to the newest bottom.
     */
    fun resetToInitialBottomState() {
        attachedRecyclerView?.removeCallbacks(hideHoldRunnable)
        alphaAnimator?.cancel()
        hasUserScrolledAwayFromBottom = false
        isActivelyScrolling = false
        isWithinHoldWindow = false
        pillAlpha = 0f
        attachedRecyclerView?.invalidate()
    }

    private fun updateTargetVisibility() {
        val rv = attachedRecyclerView ?: return
        val atNewestBottom = !rv.canScrollVertically(1)
        val shouldShow = NoticeStickyDatePolicy.shouldShowFloatingPill(
            hasUserScrolledAwayFromBottom = hasUserScrolledAwayFromBottom,
            isAtNewestBottom = atNewestBottom,
            isActivelyScrollingOrSettling = isActivelyScrolling,
            isWithinPostScrollHoldWindow = isWithinHoldWindow,
            hasInlineHeaderInTopZone = false
        )
        animateAlphaTo(if (shouldShow) 1f else 0f)
    }

    private fun animateAlphaTo(target: Float) {
        val rv = attachedRecyclerView ?: return
        if (kotlin.math.abs(pillAlpha - target) < 0.01f && alphaAnimator?.isRunning != true) {
            pillAlpha = target
            rv.invalidate()
            return
        }
        val currentTarget = alphaAnimator?.getTag() as? Float
        if (alphaAnimator?.isRunning == true && currentTarget == target) return

        alphaAnimator?.cancel()
        alphaAnimator = ValueAnimator.ofFloat(pillAlpha, target).apply {
            duration = if (target > pillAlpha) 150L else 240L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                pillAlpha = va.animatedValue as Float
                rv.invalidate()
            }
            start()
        }
    }

    private fun ValueAnimator.getTag(): Any? = null

    override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        attachToRecyclerView(parent)
        if (pillAlpha <= 0.01f) return

        val lm = parent.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        if (firstVisible == RecyclerView.NO_POSITION) return

        val density = parent.resources.displayMetrics.density
        val baseTop = parent.paddingTop + topOffsetPx + 6f * density
        val pillH = 25f * density

        // Check if an inline DateHeader is already occupying the top sticky zone
        val hasInlineHeaderAtTop = run {
            val firstRow = adapter.currentList.getOrNull(firstVisible)
            if (firstRow is NoticeFeedRow.DateHeader) {
                val firstView = lm.findViewByPosition(firstVisible)
                if (firstView != null && firstView.top >= -4f * density && firstView.top <= baseTop + pillH) {
                    return@run true
                }
            }
            false
        }

        val atNewestBottom = !parent.canScrollVertically(1)
        val allowed = NoticeStickyDatePolicy.shouldShowFloatingPill(
            hasUserScrolledAwayFromBottom = hasUserScrolledAwayFromBottom,
            isAtNewestBottom = atNewestBottom,
            isActivelyScrollingOrSettling = isActivelyScrolling,
            isWithinPostScrollHoldWindow = isWithinHoldWindow,
            hasInlineHeaderInTopZone = hasInlineHeaderAtTop
        )
        if (!allowed) return

        val currentLabel = findActiveDateLabel(firstVisible) ?: return
        val context = parent.context
        val rawBg = ContextCompat.getColor(context, R.color.cm_date_header_bg)
        val rawStroke = ContextCompat.getColor(context, R.color.cm_date_header_stroke)
        val rawText = ContextCompat.getColor(context, R.color.cm_date_header_text)

        bgPaint.color = multiplyAlpha(rawBg, pillAlpha)
        strokePaint.color = multiplyAlpha(rawStroke, pillAlpha)
        strokePaint.strokeWidth = 0.75f * density
        shadowPaint.color = multiplyAlpha(Color.argb(24, 0, 0, 0), pillAlpha)
        textPaint.color = multiplyAlpha(rawText, pillAlpha)
        textPaint.textSize = 11.5f * density

        val padH = 12f * density
        val cornerRadius = 8f * density
        val textW = textPaint.measureText(currentLabel)
        val pillW = textW + padH * 2f
        val left = (parent.width - pillW) / 2f

        // Smoothly push floating pill upward if the next inline DateHeader approaches from below
        var drawTop = baseTop
        val nextHeaderView = findNextHeaderView(lm, firstVisible)
        if (nextHeaderView != null) {
            val collideY = nextHeaderView.top - pillH - 6f * density
            if (collideY < drawTop) {
                drawTop = collideY
            }
        }
        if (drawTop + pillH <= 0f) return

        shadowRect.set(left, drawTop + 1f * density, left + pillW, drawTop + pillH + 1.5f * density)
        c.drawRoundRect(shadowRect, cornerRadius, cornerRadius, shadowPaint)

        pillRect.set(left, drawTop, left + pillW, drawTop + pillH)
        c.drawRoundRect(pillRect, cornerRadius, cornerRadius, bgPaint)
        c.drawRoundRect(pillRect, cornerRadius, cornerRadius, strokePaint)

        val baseline = drawTop + (pillH / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        c.drawText(currentLabel, parent.width / 2f, baseline, textPaint)
    }

    private fun multiplyAlpha(color: Int, factor: Float): Int {
        val a = ((Color.alpha(color) * factor).toInt()).coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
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
