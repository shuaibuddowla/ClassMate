package com.shuaib.classmate.ui.design

import android.annotation.SuppressLint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * Adds Telegram-style silky press-scale & spring bounce micro-interaction to any classic
 * Android [View] (XML rows, cards, buttons) without consuming clicks or overriding
 * existing [View.OnClickListener]s.
 */
@SuppressLint("ClickableViewAccessibility")
fun View.applyTgPressScale(
    pressedScale: Float = 0.98f,
    enableHaptic: Boolean = false
) {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (enableHaptic) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                v.animate()
                    .scaleX(pressedScale)
                    .scaleY(pressedScale)
                    .setDuration(TelegramMotionTokens.DURATION_INSTANT.toLong())
                    .setInterpolator(TelegramMotionTokens.viewEaseOutQuart)
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(TelegramMotionTokens.DURATION_FAST.toLong())
                    .setInterpolator(TelegramMotionTokens.viewOvershoot)
                    .start()
            }
        }
        false
    }
}
