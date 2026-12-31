package com.shuaib.classmate.utils

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.ColorRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.shuaib.classmate.R

/**
 * Utility to access semantic colors from the theme reliably.
 */
object ThemeColors {

    fun isDark(context: Context?): Boolean {
        if (context == null) return false
        return (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    /**
     * Applies the user theme mode across both AppCompat and Android 13+ OS UiModeManager
     * so that both runtime activities and system-rendered splash starting windows match.
     */
    fun applyThemeMode(context: Context, mode: String) {
        val appCompatMode = when (mode) {
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(appCompatMode)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
                val osMode = when (mode) {
                    "dark" -> UiModeManager.MODE_NIGHT_YES
                    "light" -> UiModeManager.MODE_NIGHT_NO
                    else -> UiModeManager.MODE_NIGHT_AUTO
                }
                uiModeManager?.setApplicationNightMode(osMode)
            } catch (t: Throwable) {
                android.util.Log.w("ThemeColors", "Failed to set application night mode: ${t.message}")
            }
        }
    }

    /**
     * Switches theme mode with a subtle Telegram-inspired haptic + smooth fade transition
     * instead of a harsh instantaneous blink.
     */
    fun applyThemeModeSmoothly(activity: android.app.Activity, mode: String) {
        val decor = activity.window?.decorView
        decor?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        if (decor != null) {
            decor.animate()
                .alpha(0.88f)
                .setDuration(90L)
                .setInterpolator(com.shuaib.classmate.ui.design.TelegramMotionTokens.viewEaseOutQuart)
                .withEndAction {
                    applyThemeMode(activity, mode)
                    @Suppress("DEPRECATION")
                    activity.overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
                    decor.alpha = 1f
                }
                .start()
        } else {
            applyThemeMode(activity, mode)
        }
    }

    fun get(context: Context, @ColorRes colorRes: Int): Int =
        ContextCompat.getColor(context, colorRes)

    fun bg(context: Context): Int = get(context, R.color.cm_bg)
    fun bgSecondary(context: Context): Int = get(context, R.color.cm_bg_secondary)
    fun surface(context: Context): Int = get(context, R.color.cm_surface)
    fun surfaceElevated(context: Context): Int = get(context, R.color.cm_surface_elevated)
    fun card(context: Context): Int = get(context, R.color.cm_card)
    fun cardAlt(context: Context): Int = get(context, R.color.cm_card_alt)
    fun primary(context: Context): Int = get(context, R.color.cm_primary)
    fun primaryLight(context: Context): Int = get(context, R.color.cm_primary_light)
    fun primaryDark(context: Context): Int = get(context, R.color.cm_primary_dark)
    fun primaryContainer(context: Context): Int = get(context, R.color.cm_primary_container)
    fun primarySoft(context: Context): Int = get(context, R.color.cm_primary_soft)
    fun onPrimary(context: Context): Int = get(context, R.color.cm_on_primary)
    fun textPrimary(context: Context): Int = get(context, R.color.cm_text_primary)
    fun textSecondary(context: Context): Int = get(context, R.color.cm_text_secondary)
    fun textMuted(context: Context): Int = get(context, R.color.cm_text_muted)
    fun textDisabled(context: Context): Int = get(context, R.color.cm_text_disabled)
    fun textInverse(context: Context): Int = get(context, R.color.cm_text_inverse)
    fun border(context: Context): Int = get(context, R.color.cm_border)
    fun borderStrong(context: Context): Int = get(context, R.color.cm_border_strong)
    fun divider(context: Context): Int = get(context, R.color.cm_divider)
    fun success(context: Context): Int = get(context, R.color.cm_success)
    fun warning(context: Context): Int = get(context, R.color.cm_warning)
    fun error(context: Context): Int = get(context, R.color.cm_error)
    fun info(context: Context): Int = get(context, R.color.cm_info)
}
