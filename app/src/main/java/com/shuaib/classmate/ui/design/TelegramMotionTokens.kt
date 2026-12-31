package com.shuaib.classmate.ui.design

import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Telegram-inspired motion tokens shared across Jetpack Compose and classic Android Views.
 *
 * Telegram's signature smoothness comes from:
 * - Fast initial velocity with long, silky deceleration (EaseOutQuint / EaseOutQuart)
 * - Interruptible spring physics for interactive controls, badges, and sheets
 * - Subtle parallax slide transitions instead of jarring fades or Activity restarts
 */
object TelegramMotionTokens {

    // ---- Durations (ms) ----
    const val DURATION_INSTANT = 120
    const val DURATION_FAST = 180
    const val DURATION_STANDARD = 260
    const val DURATION_SCREEN = 320
    const val DURATION_SHEET = 360

    // ---- Compose Easing Curves ----
    /** Telegram's primary screen/sheet deceleration curve (EaseOutQuint). */
    val EaseOutQuint = CubicBezierEasing(0.23f, 1.0f, 0.32f, 1.0f)

    /** Snappy deceleration for chips, buttons, and popovers. */
    val EaseOutQuart = CubicBezierEasing(0.25f, 1.0f, 0.5f, 1.0f)

    /** Smooth symmetric curve for tab indicators and shared-axis transitions. */
    val EaseInOutCubic = CubicBezierEasing(0.65f, 0.0f, 0.35f, 1.0f)

    /** Slight overshoot curve for attention-grabbing badges and reactions. */
    val Overshoot = CubicBezierEasing(0.18f, 0.89f, 0.32f, 1.15f)

    // ---- Android View Interpolators (for XML Views / RecyclerView / BottomSheet) ----
    val viewEaseOutQuint: Interpolator = PathInterpolator(0.23f, 1.0f, 0.32f, 1.0f)
    val viewEaseOutQuart: Interpolator = PathInterpolator(0.25f, 1.0f, 0.5f, 1.0f)
    val viewEaseInOutCubic: Interpolator = PathInterpolator(0.65f, 0.0f, 0.35f, 1.0f)
    val viewOvershoot: Interpolator = PathInterpolator(0.18f, 0.89f, 0.32f, 1.15f)

    // ---- Compose Spring Specs ----
    fun <T> snappySpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun <T> bouncySpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun <T> softSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessLow
    )

    // ---- Parallax Screen Transitions (Telegram ActionBarLayout feel) ----
    fun screenEnterForward(): EnterTransition =
        slideInHorizontally(
            animationSpec = tween(DURATION_SCREEN, easing = EaseOutQuint),
            initialOffsetX = { fullWidth -> fullWidth }
        ) + fadeIn(animationSpec = tween(DURATION_FAST, easing = EaseOutQuart))

    fun screenExitForward(): ExitTransition =
        slideOutHorizontally(
            animationSpec = tween(DURATION_SCREEN, easing = EaseOutQuint),
            targetOffsetX = { fullWidth -> -(fullWidth / 4) } // Subtle 25% parallax shift
        ) + fadeOut(animationSpec = tween(DURATION_STANDARD, easing = EaseOutQuart))

    fun screenEnterBack(): EnterTransition =
        slideInHorizontally(
            animationSpec = tween(DURATION_SCREEN, easing = EaseOutQuint),
            initialOffsetX = { fullWidth -> -(fullWidth / 4) }
        ) + fadeIn(animationSpec = tween(DURATION_STANDARD, easing = EaseOutQuart))

    fun screenExitBack(): ExitTransition =
        slideOutHorizontally(
            animationSpec = tween(DURATION_SCREEN, easing = EaseOutQuint),
            targetOffsetX = { fullWidth -> fullWidth }
        ) + fadeOut(animationSpec = tween(DURATION_FAST, easing = EaseOutQuart))
}

/**
 * Adds Telegram-style press-scale micro-interaction to any Compose element using
 * an existing [MutableInteractionSource] (so click ripples & press scale stay in sync).
 */
fun Modifier.tgPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f,
    enableHaptic: Boolean = false
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = if (isPressed) {
            tween(durationMillis = TelegramMotionTokens.DURATION_INSTANT, easing = TelegramMotionTokens.EaseOutQuart)
        } else {
            TelegramMotionTokens.bouncySpring()
        },
        label = "tgPressScale"
    )
    if (isPressed && enableHaptic) {
        remember(isPressed) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Standalone Telegram-style press scale modifier for elements that handle tap gestures
 * directly without a shared [MutableInteractionSource].
 */
fun Modifier.tgBounceOnTouch(
    pressedScale: Float = 0.96f
): Modifier = composed {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = if (pressed) {
            tween(TelegramMotionTokens.DURATION_INSTANT, easing = TelegramMotionTokens.EaseOutQuart)
        } else {
            TelegramMotionTokens.bouncySpring()
        },
        label = "tgBounceOnTouch"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    pressed = true
                    tryAwaitRelease()
                    pressed = false
                }
            )
        }
}
