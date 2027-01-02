package com.shuaib.classmate.notices

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.design.TelegramMotionTokens

/**
 * Single-window reaction bar + Messenger-style action bottom sheet overlay.
 *
 * Renders the dim scrim, compact emoji reaction bar, and bottom action sheet inside ONE
 * shared FrameLayout attached to the Activity's decorView so there are zero dual-window
 * touch interceptions, zero double-dismiss glitches, and 100% synchronized predictive-back
 * and enter/exit physics.
 */
object NoticeReactionActionOverlay {

    private val REACTION_EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "🎉")

    class Handle(
        private val dismissFn: (keepSelectionBriefly: Boolean) -> Unit
    ) {
        fun dismiss(keepSelectionBriefly: Boolean = false) = dismissFn(keepSelectionBriefly)
    }

    fun show(
        context: Context,
        model: NoticePresentationModel,
        isOutgoing: Boolean,
        isAdmin: Boolean,
        tapRawX: Float,
        tapRawY: Float,
        anchorView: View,
        callbacks: NoticeCardCallbacks,
        onSelectionChanged: (selected: Boolean, style: NoticeThemeSelectionPalette.Style?) -> Unit,
        onDismissed: (keepSelectionBriefly: Boolean) -> Unit
    ): Handle? {
        val activity = findAppCompatActivity(context) ?: return null
        val decorRoot = activity.window?.decorView as? ViewGroup ?: return null

        // Remove any lingering overlay to prevent duplicates
        decorRoot.findViewWithTag<View>(OVERLAY_TAG)?.let { existing ->
            (existing.getTag(R.id.tag_view_holder_cache) as? (() -> Unit))?.invoke()
            decorRoot.removeView(existing)
        }

        val density = context.resources.displayMetrics.density
        val dp = { n: Int -> (n * density).toInt() }
        val dpF = { n: Float -> n * density }
        val isDark = com.shuaib.classmate.utils.ThemeColors.isDark(context)
        val activePalette = com.shuaib.classmate.ui.design.ClassMateColorThemeManager.currentTheme.palette(isDark)
        val accentArgb = android.graphics.Color.argb(
            255,
            (activePalette.primary.red * 255f).toInt().coerceIn(0, 255),
            (activePalette.primary.green * 255f).toInt().coerceIn(0, 255),
            (activePalette.primary.blue * 255f).toInt().coerceIn(0, 255)
        )
        val accentSoftArgb = android.graphics.Color.argb(
            if (isDark) 48 else 28,
            Color.red(accentArgb),
            Color.green(accentArgb),
            Color.blue(accentArgb)
        )
        val textPrimary = ContextCompat.getColor(context, R.color.cm_text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.cm_text_secondary)
        // Exact same surface color for BOTH the reaction bar and the bottom action sheet
        val unifiedSurfaceBg = if (isDark) Color.parseColor("#0D1526") else Color.WHITE
        val unifiedStroke = if (isDark) Color.argb(42, Color.red(accentArgb), Color.green(accentArgb), Color.blue(accentArgb)) else Color.argb(24, 15, 23, 42)
        val iconCircleBg = if (isDark) Color.argb(30, 255, 255, 255) else Color.argb(14, 15, 23, 42)
        val dangerColor = if (isDark) Color.parseColor("#FB7185") else Color.parseColor("#DC2626")
        val themeStyle = NoticeThemeSelectionPalette.resolve(
            com.shuaib.classmate.ui.design.ClassMateColorThemeManager.currentTheme,
            isDark
        )

        val insets = ViewCompat.getRootWindowInsets(decorRoot)
        val statusBarTop = insets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: dp(24)
        val navBarBottom = insets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0

        val overlayRoot = FrameLayout(context).apply {
            tag = OVERLAY_TAG
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            clipToPadding = false
            elevation = dpF(24f)
        }

        // 1. Completely transparent outside-tap scrim (100% original screen brightness & contrast)
        val scrim = View(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            alpha = 0f
        }
        overlayRoot.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // 2. Balanced floating emoji reaction pill (~46dp height, exact same surface as sheet)
        val reactionPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            elevation = dpF(12f)
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(unifiedSurfaceBg)
                cornerRadius = dpF(999f)
                setStroke(dp(1), unifiedStroke)
            }
        }

        // 3. Messenger-style bottom action sheet (exact same surface + Settings theme accent)
        val sheetContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            elevation = dpF(14f)
            setPadding(dp(10), dp(10), dp(10), dp(18) + navBarBottom)
            background = GradientDrawable().apply {
                setColor(unifiedSurfaceBg)
                cornerRadii = floatArrayOf(
                    dpF(24f), dpF(24f),
                    dpF(24f), dpF(24f),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1), unifiedStroke)
            }
        }

        // Drag handle
        sheetContainer.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
            background = GradientDrawable().apply {
                cornerRadius = dpF(2f)
                setColor(if (isDark) Color.argb(80, 255, 255, 255) else Color.argb(46, 15, 23, 42))
            }
        })

        // Horizontal Messenger-style icon-over-label action row
        val scrollRow = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(2), dp(6), dp(4))
        }
        scrollRow.addView(actionsRow)
        sheetContainer.addView(scrollRow)

        val adminMenuContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(10), dp(8), dp(2))
        }
        sheetContainer.addView(adminMenuContainer)

        var isDismissing = false
        var currentProgress = 1f // 0f = fully open, 1f = fully dismissed
        var anim: ValueAnimator? = null
        var backCallback: OnBackPressedCallback? = null

        fun applyProgress(progress: Float) {
            val p = progress.coerceIn(0f, 1.2f)
            currentProgress = p
            val visibleFraction = (1f - p).coerceIn(0f, 1f)

            scrim.alpha = visibleFraction

            val sheetH = sheetContainer.height.takeIf { it > 0 }?.toFloat() ?: dpF(168f)
            sheetContainer.translationY = sheetH * p
            sheetContainer.alpha = (0.35f + 0.65f * visibleFraction).coerceIn(0f, 1f)

            reactionPill.alpha = visibleFraction
            reactionPill.scaleX = 0.86f + 0.14f * visibleFraction
            reactionPill.scaleY = 0.86f + 0.14f * visibleFraction
            reactionPill.translationY = dpF(16f) * p
        }

        fun removeOverlayNow(keepSelectionBriefly: Boolean) {
            anim?.cancel()
            backCallback?.remove()
            backCallback = null
            decorRoot.removeView(overlayRoot)
            onDismissed(keepSelectionBriefly)
        }

        fun animateDismiss(keepSelectionBriefly: Boolean = false) {
            if (isDismissing) return
            isDismissing = true
            backCallback?.isEnabled = false
            anim?.cancel()
            val startP = currentProgress
            anim = ValueAnimator.ofFloat(startP, 1f).apply {
                duration = (TelegramMotionTokens.DURATION_FAST.toFloat() * (1f - startP).coerceIn(0.25f, 1f)).toLong()
                interpolator = TelegramMotionTokens.viewEaseOutQuart
                addUpdateListener { va ->
                    applyProgress(va.animatedValue as Float)
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        removeOverlayNow(keepSelectionBriefly)
                    }
                })
                start()
            }
        }

        fun animateOpen() {
            anim?.cancel()
            val startP = currentProgress
            anim = ValueAnimator.ofFloat(startP, 0f).apply {
                duration = TelegramMotionTokens.DURATION_STANDARD.toLong()
                interpolator = TelegramMotionTokens.viewEaseOutQuint
                addUpdateListener { va ->
                    applyProgress(va.animatedValue as Float)
                }
                start()
            }
            // Telegram ReactionsContainerLayout wave bloom across each emoji
            for (i in 0 until reactionPill.childCount) {
                val emojiCell = reactionPill.getChildAt(i) ?: continue
                emojiCell.scaleX = 0.45f
                emojiCell.scaleY = 0.45f
                emojiCell.alpha = 0f
                emojiCell.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setStartDelay((i * 18L))
                    .setDuration(220L)
                    .setInterpolator(TelegramMotionTokens.viewOvershoot)
                    .start()
            }
        }

        // Hook Android 14+ predictive back + standard back to drive BOTH reaction pill & sheet in lockstep
        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                anim?.cancel()
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    applyProgress(backEvent.progress.coerceIn(0f, 1f))
                }
            }

            override fun handleOnBackCancelled() {
                anim?.cancel()
                val startP = currentProgress
                anim = ValueAnimator.ofFloat(startP, 0f).apply {
                    duration = TelegramMotionTokens.DURATION_FAST.toLong()
                    interpolator = TelegramMotionTokens.viewOvershoot
                    addUpdateListener { va ->
                        applyProgress(va.animatedValue as Float)
                    }
                    start()
                }
            }

            override fun handleOnBackPressed() {
                animateDismiss(keepSelectionBriefly = false)
            }
        }
        activity.onBackPressedDispatcher.addCallback(activity, backCallback!!)

        overlayRoot.setTag(R.id.tag_view_holder_cache, {
            anim?.cancel()
            backCallback?.remove()
            backCallback = null
        })

        scrim.setOnClickListener { animateDismiss(keepSelectionBriefly = false) }

        fun addSheetAction(
            iconRes: Int,
            label: String,
            isActive: Boolean = false,
            isDestructive: Boolean = false,
            keepOverlayBriefly: Boolean = false,
            dismissOnClick: Boolean = true,
            onClick: () -> Unit
        ) {
            val itemCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
                layoutParams = LinearLayout.LayoutParams(dp(66), -2)
                val out = android.util.TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
                setBackgroundResource(out.resourceId)
                isClickable = true
                isFocusable = true
            }

            val destructiveBg = if (isDark) Color.argb(46, 239, 68, 68) else Color.argb(26, 220, 38, 38)
            val circleColor = when {
                isActive -> accentArgb
                isDestructive -> destructiveBg
                else -> iconCircleBg
            }
            val iconTint = when {
                isActive -> com.shuaib.classmate.utils.ThemeColors.contrastTextColor(accentArgb)
                isDestructive -> dangerColor
                else -> accentArgb
            }
            val labelColor = when {
                isActive -> accentArgb
                isDestructive -> dangerColor
                else -> textSecondary
            }

            val iconCircle = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply {
                    bottomMargin = dp(6)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(circleColor)
                }
            }
            val iv = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(iconTint, PorterDuff.Mode.SRC_IN)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            }
            iconCircle.addView(iv)

            val tv = TextView(context).apply {
                text = label
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(labelColor)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            }

            itemCol.addView(iconCircle)
            itemCol.addView(tv)
            itemCol.setOnClickListener {
                if (dismissOnClick) {
                    animateDismiss(keepSelectionBriefly = keepOverlayBriefly)
                }
                onClick()
            }
            actionsRow.addView(itemCol)
        }

        val copyAction = {
            val copyText = if (model.isPoll || model.poll != null) {
                NoticePollFormatter.resolveQuestion(model)
            } else {
                model.cleanBody.toString().ifBlank { model.title }
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Notice", copyText))
            android.widget.Toast.makeText(context, "Copied notice", android.widget.Toast.LENGTH_SHORT).show()
        }

        val translateLabel = when {
            model.isTranslating -> "Working…"
            model.isTranslated -> "Original"
            else -> "Translate"
        }

        if (isAdmin) {
            // Admin / CR / Author: prioritized quick actions (Edit, Delete, Translate, Pin, More)
            // Viewers removed (accessible directly by tapping the eye counter on the notice bubble).
            addSheetAction(R.drawable.ic_wa_edit, "Edit") {
                callbacks.onEditClick(model)
            }

            addSheetAction(R.drawable.ic_wa_delete, "Delete", isDestructive = true) {
                callbacks.onDeleteClick(model)
            }

            addSheetAction(
                iconRes = R.drawable.ic_translate_small,
                label = translateLabel,
                isActive = model.isTranslated || model.isTranslating
            ) {
                if (!model.isTranslating) callbacks.onTranslateClick(model)
            }

            addSheetAction(
                iconRes = R.drawable.ic_wa_pin,
                label = if (model.isPinned) "Unpin" else "Pin",
                isActive = model.isPinned
            ) {
                callbacks.onPinClick(model)
            }

            addSheetAction(
                iconRes = R.drawable.ic_hamburger_menu,
                label = "More",
                dismissOnClick = false
            ) {
                val showNow = adminMenuContainer.visibility != View.VISIBLE
                adminMenuContainer.visibility = if (showNow) View.VISIBLE else View.GONE
            }

            adminMenuContainer.addView(View(context).apply {
                setBackgroundColor(if (isDark) Color.argb(30, 255, 255, 255) else Color.argb(20, 15, 23, 42))
                layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(8) }
            })

            fun addOverflowMenuRow(iconRes: Int, title: String, keepOverlayBriefly: Boolean = false, onClick: () -> Unit) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    val out = android.util.TypedValue()
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
                    setBackgroundResource(out.resourceId)
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                }
                row.addView(ImageView(context).apply {
                    setImageResource(iconRes)
                    setColorFilter(textPrimary, PorterDuff.Mode.SRC_IN)
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(14) }
                })
                row.addView(TextView(context).apply {
                    text = title
                    textSize = 14.5f
                    setTextColor(textPrimary)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                })
                row.setOnClickListener {
                    animateDismiss(keepSelectionBriefly = keepOverlayBriefly)
                    onClick()
                }
                adminMenuContainer.addView(row)
            }

            addOverflowMenuRow(R.drawable.ic_wa_copy, "Copy notice") { copyAction() }
            addOverflowMenuRow(R.drawable.ic_wa_share, "Share notice", keepOverlayBriefly = true) {
                callbacks.onShareClick(model)
            }
            addOverflowMenuRow(R.drawable.ic_wa_reminder, "Set reminder") {
                callbacks.onReminderClick(model, anchorView)
            }
        } else {
            // Students: crisp 5-action balanced row (Viewers removed)
            addSheetAction(
                iconRes = R.drawable.ic_translate_small,
                label = translateLabel,
                isActive = model.isTranslated || model.isTranslating
            ) {
                if (!model.isTranslating) callbacks.onTranslateClick(model)
            }

            addSheetAction(R.drawable.ic_wa_copy, "Copy") {
                copyAction()
            }

            addSheetAction(R.drawable.ic_wa_share, "Share", keepOverlayBriefly = true) {
                callbacks.onShareClick(model)
            }

            addSheetAction(
                iconRes = R.drawable.ic_wa_pin,
                label = if (model.isPinned) "Unpin" else "Pin",
                isActive = model.isPinned
            ) {
                callbacks.onPinClick(model)
            }

            addSheetAction(R.drawable.ic_wa_reminder, "Remind") {
                callbacks.onReminderClick(model, anchorView)
            }
        }

        // Balanced emoji reaction items (~22sp emoji, snug 34dp x 34dp selected highlight pill)
        val myEmoji = model.myReaction
        REACTION_EMOJIS.forEach { emoji ->
            val isMine = (myEmoji == emoji)
            val cell = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(36)).apply {
                    marginStart = dp(1)
                    marginEnd = dp(1)
                }
                isClickable = true
                isFocusable = true
                val out = android.util.TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
                setBackgroundResource(out.resourceId)
            }
            if (isMine) {
                cell.addView(
                    View(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(accentSoftArgb)
                            setStroke(dp(1), Color.argb(120, Color.red(accentArgb), Color.green(accentArgb), Color.blue(accentArgb)))
                        }
                    },
                    FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                )
            }
            val tv = TextView(context).apply {
                text = emoji
                textSize = 22f
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            cell.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            cell.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.animate().cancel()
                        v.animate().scaleX(1.24f).scaleY(1.24f).setDuration(90L)
                            .setInterpolator(TelegramMotionTokens.viewEaseOutQuart).start()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate().cancel()
                        v.animate().scaleX(1f).scaleY(1f).setDuration(160L)
                            .setInterpolator(TelegramMotionTokens.viewOvershoot).start()
                    }
                }
                false
            }
            cell.setOnClickListener {
                if (isDismissing) return@setOnClickListener
                runCatching { cell.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
                callbacks.onReactClick(model, emoji)
                animateDismiss(keepSelectionBriefly = false)
            }
            reactionPill.addView(cell)
        }

        // Attach sheet to bottom & reaction pill at tap-anchored position (single shared window!)
        overlayRoot.addView(
            sheetContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        reactionPill.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        sheetContainer.measure(
            View.MeasureSpec.makeMeasureSpec(decorRoot.width.coerceAtLeast(1), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        val pillW = reactionPill.measuredWidth
        val pillH = reactionPill.measuredHeight
        val sheetH = sheetContainer.measuredHeight
        val screenW = decorRoot.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val screenH = decorRoot.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels

        val decorLoc = IntArray(2)
        decorRoot.getLocationOnScreen(decorLoc)
        val localTapX = if (tapRawX > 0f) tapRawX - decorLoc[0] else {
            val loc = IntArray(2)
            anchorView.getLocationOnScreen(loc)
            (loc[0] - decorLoc[0]) + anchorView.width * 0.5f
        }
        val localTapY = if (tapRawY > 0f) tapRawY - decorLoc[1] else {
            val loc = IntArray(2)
            anchorView.getLocationOnScreen(loc)
            (loc[1] - decorLoc[1]) + (anchorView.height * 0.5f).coerceAtMost(dpF(90f))
        }

        // Center the reaction bar horizontally around the user's exact tap X (clamped within screen bounds)
        val maxPillLeft = (screenW - pillW - dp(10)).coerceAtLeast(dp(10))
        val targetLeft = (localTapX - pillW * 0.5f).toInt().coerceIn(dp(10), maxPillLeft)

        // Anchor ~24dp above the user's finger (works mid-text on long notices!); flip below if near status bar
        val minPillTop = statusBarTop + dp(8)
        val maxPillTop = (screenH - sheetH - pillH - dp(12)).coerceAtLeast(minPillTop)
        val preferredAboveTop = (localTapY - pillH - dp(24)).toInt()
        val targetTop = if (preferredAboveTop >= minPillTop) {
            preferredAboveTop.coerceAtMost(maxPillTop)
        } else {
            (localTapY + dp(24)).toInt().coerceIn(minPillTop, maxPillTop)
        }

        // Anchor reaction pill bloom pivot directly to the tapped point (Telegram physics)
        reactionPill.pivotX = (localTapX - targetLeft).coerceIn(dpF(18f), (pillW - dpF(18f)).coerceAtLeast(dpF(18f)))
        reactionPill.pivotY = pillH.toFloat()

        overlayRoot.addView(
            reactionPill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                leftMargin = targetLeft
                topMargin = targetTop
            }
        )

        onSelectionChanged(true, themeStyle)
        decorRoot.addView(overlayRoot)
        applyProgress(1f)
        overlayRoot.post { animateOpen() }

        return Handle { keepSelectionBriefly ->
            animateDismiss(keepSelectionBriefly)
        }
    }

    private fun findAppCompatActivity(context: Context): AppCompatActivity? {
        var ctx: Context? = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is AppCompatActivity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    private const val OVERLAY_TAG = "classmate_notice_reaction_overlay"
}
