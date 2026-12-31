package com.shuaib.classmate.ui.design

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/**
 * Reusable Telegram-style interactive left-edge swipe-back helper for inner Activities.
 *
 * Usage in any Activity's `onCreate()`:
 * ```kotlin
 * TelegramSwipeBack.attach(this)
 * ```
 */
object TelegramSwipeBack {

    private const val EDGE_SLOP_DP = 28f
    private const val DISMISS_THRESHOLD_FRACTION = 0.34f
    private const val MIN_FLING_VELOCITY_DP = 650f

    @SuppressLint("ClickableViewAccessibility")
    fun attach(
        activity: Activity,
        contentRoot: View? = activity.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0),
        onDismiss: () -> Unit = { activity.finish() }
    ) {
        val target = contentRoot ?: return
        val parent = target.parent as? ViewGroup ?: return
        val density = activity.resources.displayMetrics.density
        val edgeSlopPx = EDGE_SLOP_DP * density
        val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
        val minFlingPx = MIN_FLING_VELOCITY_DP * density

        val scrim = View(activity).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            isClickable = false
            isFocusable = false
        }
        val targetIndex = parent.indexOfChild(target).coerceAtLeast(0)
        parent.addView(
            scrim,
            targetIndex,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        var downX = 0f
        var downY = 0f
        var dragging = false
        var trackingEdge = false
        var velocityTracker: VelocityTracker? = null

        fun updateProgress(translationX: Float, width: Int) {
            val clamped = translationX.coerceIn(0f, width.toFloat())
            target.translationX = clamped
            val progress = if (width > 0) clamped / width.toFloat() else 0f
            scrim.alpha = 0.28f * (1f - progress)
        }

        fun animateTo(endX: Float, width: Int, finishAfter: Boolean) {
            val startX = target.translationX
            val animator = ValueAnimator.ofFloat(startX, endX).apply {
                duration = if (finishAfter) {
                    TelegramMotionTokens.DURATION_FAST.toLong()
                } else {
                    TelegramMotionTokens.DURATION_STANDARD.toLong()
                }
                interpolator = TelegramMotionTokens.viewEaseOutQuint
                addUpdateListener { updateProgress(it.animatedValue as Float, width) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (finishAfter) {
                            onDismiss()
                            @Suppress("DEPRECATION")
                            activity.overridePendingTransition(0, 0)
                        }
                    }
                })
            }
            animator.start()
        }

        target.setOnTouchListener { v, event ->
            val width = v.width.coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                    trackingEdge = downX <= edgeSlopPx
                    if (trackingEdge) {
                        velocityTracker?.recycle()
                        velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!trackingEdge) return@setOnTouchListener false
                    velocityTracker?.addMovement(event)
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && dx > touchSlop && abs(dx) > abs(dy) * 1.4f) {
                        dragging = true
                    }
                    if (dragging) {
                        updateProgress(dx, width)
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!trackingEdge) return@setOnTouchListener false
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null
                    trackingEdge = false

                    if (dragging) {
                        dragging = false
                        val shouldDismiss =
                            target.translationX > width * DISMISS_THRESHOLD_FRACTION || vx > minFlingPx
                        animateTo(if (shouldDismiss) width.toFloat() else 0f, width, shouldDismiss)
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }
}
