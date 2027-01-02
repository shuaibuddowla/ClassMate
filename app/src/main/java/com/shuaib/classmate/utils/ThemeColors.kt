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

    /** Guaranteed readable foreground (near-black or white) for any solid pill/button color. */
    fun contrastTextColor(backgroundColor: Int): Int {
        val luminance = (0.299 * android.graphics.Color.red(backgroundColor) +
            0.587 * android.graphics.Color.green(backgroundColor) +
            0.114 * android.graphics.Color.blue(backgroundColor)) / 255.0
        return if (luminance > 0.58) 0xFF09090B.toInt() else android.graphics.Color.WHITE
    }

    data class NoticeBubbleColors(
        val outgoingFill: Int,
        val incomingFill: Int,
        val outgoingStroke: Int,
        val incomingStroke: Int,
        val wallpaperTop: Int,
        val wallpaperBottom: Int
    )

    /**
     * Locked Notices screen bubble & wallpaper palette (independent of app color theme):
     *  - Light mode: crisp pure white bubbles (#FFFFFF) over a serene misty slate-sage wallpaper.
     *  - Dark mode: clean elevated dark bubbles (#1B2226) over a matching deep charcoal-sage wallpaper.
     *
     * Separating the Notices canvas from user-selected accent themes guarantees zero visual conflict
     * between bubbles, doodles, text, and theme accents.
     */
    fun noticeWallpaperBaseColor(context: Context): Int =
        if (isDark(context)) 0xFF0E1514.toInt() else 0xFFDFE7E4.toInt()

    fun noticeBubbleColors(context: Context): NoticeBubbleColors {
        val dark = isDark(context)
        return if (dark) {
            NoticeBubbleColors(
                outgoingFill = 0xFF1B2226.toInt(),
                incomingFill = 0xFF1B2226.toInt(),
                outgoingStroke = 0x1EFFFFFF,
                incomingStroke = 0x1AFFFFFF,
                wallpaperTop = 0xFF0E1514.toInt(),
                wallpaperBottom = 0xFF121B1A.toInt()
            )
        } else {
            NoticeBubbleColors(
                outgoingFill = 0xFFFFFFFF.toInt(),
                incomingFill = 0xFFFFFFFF.toInt(),
                outgoingStroke = 0x180F172A,
                incomingStroke = 0x160F172A,
                wallpaperTop = 0xFFDFE7E4.toInt(),
                wallpaperBottom = 0xFFD7E1DD.toInt()
            )
        }
    }

    /**
     * Builds ClassMate's locked Notices doodle wallpaper:
     * `bg_doodle_tile_light` / `bg_doodle_tile_dark` are opaque tile bitmaps (NOT alpha-masked PNGs),
     * blended with `MULTIPLY` (light mode) or `SCREEN` (dark mode) against a locked neutral
     * slate-sage palette that never shifts with the app's color theme setting.
     */
    fun buildNoticeWallpaperDrawable(context: Context): android.graphics.drawable.Drawable {
        val dark = isDark(context)
        val canvasColor = noticeWallpaperBaseColor(context)
        val blendTint = if (dark) 0xFF162220.toInt() else 0xFFE5ECE9.toInt()
        val blendMode = if (dark) android.graphics.PorterDuff.Mode.SCREEN else android.graphics.PorterDuff.Mode.MULTIPLY
        val base = android.graphics.drawable.ColorDrawable(canvasColor)
        val tileRes = if (dark) R.drawable.bg_doodle_tile_dark else R.drawable.bg_doodle_tile_light
        val opts = android.graphics.BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val tileBitmap = runCatching {
            android.graphics.BitmapFactory.decodeResource(context.resources, tileRes, opts)
        }.getOrNull() ?: return base
        tileBitmap.density = context.resources.displayMetrics.densityDpi
        val pattern = android.graphics.drawable.BitmapDrawable(context.resources, tileBitmap).apply {
            setTargetDensity(context.resources.displayMetrics)
            setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
            colorFilter = android.graphics.PorterDuffColorFilter(blendTint, blendMode)
            alpha = 255
            isFilterBitmap = false
            setAntiAlias(false)
            setDither(false)
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(base, pattern))
    }
}
