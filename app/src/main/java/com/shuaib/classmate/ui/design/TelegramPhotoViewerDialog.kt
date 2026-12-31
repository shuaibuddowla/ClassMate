package com.shuaib.classmate.ui.design

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.WindowCompat
import com.bumptech.glide.Glide
import com.github.chrisbanes.photoview.PhotoView
import com.shuaib.classmate.R
import kotlin.math.abs

/**
 * Telegram-style interactive full-screen media photo viewer powered by [PhotoView].
 *
 * Features:
 * - Pinch-to-zoom & double-tap zoom
 * - Smooth `EaseOutQuint` scale/fade open & close
 * - Swipe-down to dismiss with live background scrim fade
 * - Single tap toggles floating top bar chrome
 */
object TelegramPhotoViewerDialog {

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        context: Context,
        imageUrl: String,
        title: String = ""
    ) {
        if (imageUrl.isBlank()) return
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            window?.let { win ->
                WindowCompat.getInsetsController(win, win.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
        }

        val photoView = PhotoView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            maximumScale = 4.5f
            mediumScale = 2.2f
        }
        Glide.with(context).load(imageUrl).into(photoView)
        root.addView(photoView)

        // Floating translucent top chrome bar
        val topBar = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(145, 0, 0, 0))
            setPadding(dp(8), dp(36), dp(16), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val btnClose = ImageButton(context).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(Color.WHITE)
            background = null
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.START or Gravity.CENTER_VERTICAL)
            applyTgPressScale(0.88f, enableHaptic = false)
            setOnClickListener {
                dismissAnimated(root, photoView, dialog)
            }
        }
        topBar.addView(btnClose)

        if (title.isNotBlank()) {
            topBar.addView(TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 16f
                maxLines = 1
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL
                ).apply {
                    marginStart = dp(52)
                }
            })
        }
        root.addView(topBar)

        // Single tap toggles top bar visibility (Telegram behavior)
        var chromeVisible = true
        photoView.setOnPhotoTapListener { _, _, _ ->
            chromeVisible = !chromeVisible
            topBar.animate()
                .alpha(if (chromeVisible) 1f else 0f)
                .setDuration(TelegramMotionTokens.DURATION_INSTANT.toLong())
                .start()
        }

        // Swipe-down-to-dismiss when not zoomed in
        var downY = 0f
        var dragging = false
        photoView.setOnTouchListener { v, event ->
            if (photoView.scale > 1.05f) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - downY
                    if (!dragging && abs(dy) > dp(18)) {
                        dragging = true
                    }
                    if (dragging) {
                        v.translationY = dy
                        val progress = (abs(dy) / (root.height * 0.45f)).coerceIn(0f, 1f)
                        root.background.alpha = ((1f - progress * 0.7f) * 255).toInt()
                        topBar.alpha = (1f - progress * 2f).coerceIn(0f, 1f)
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        val shouldDismiss = abs(v.translationY) > dp(120)
                        if (shouldDismiss) {
                            dismissAnimated(root, v, dialog)
                        } else {
                            v.animate()
                                .translationY(0f)
                                .setDuration(TelegramMotionTokens.DURATION_FAST.toLong())
                                .setInterpolator(TelegramMotionTokens.viewEaseOutQuint)
                                .start()
                            topBar.animate().alpha(if (chromeVisible) 1f else 0f).setDuration(150).start()
                            root.background.alpha = 255
                        }
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }

        dialog.setContentView(root)
        photoView.scaleX = 0.88f
        photoView.scaleY = 0.88f
        root.alpha = 0f
        dialog.show()

        root.animate().alpha(1f).setDuration(TelegramMotionTokens.DURATION_FAST.toLong()).start()
        photoView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(TelegramMotionTokens.DURATION_STANDARD.toLong())
            .setInterpolator(TelegramMotionTokens.viewEaseOutQuint)
            .start()
    }

    private fun dismissAnimated(root: View, photoView: View, dialog: Dialog) {
        photoView.animate()
            .scaleX(0.86f)
            .scaleY(0.86f)
            .setDuration(TelegramMotionTokens.DURATION_INSTANT.toLong())
            .setInterpolator(TelegramMotionTokens.viewEaseOutQuart)
            .start()
        root.animate()
            .alpha(0f)
            .setDuration(TelegramMotionTokens.DURATION_INSTANT.toLong())
            .withEndAction { dialog.dismiss() }
            .start()
    }
}
