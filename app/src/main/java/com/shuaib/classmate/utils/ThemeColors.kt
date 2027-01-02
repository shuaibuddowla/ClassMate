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
     * Telegram-calibrated bubble + ambient gradient wallpaper harmony palettes
     * for all 6 ClassMate color themes (light & dark).
     *
     * Key Telegram principle: keep the canvas subtly cooler/darker than incoming bubbles
     * (soft ambient gradient, zero neon), so white/elevated incoming bubbles feel airy
     * and tinted outgoing bubbles blend naturally without ever clashing with text.
     */
    fun noticeBubbleColors(context: Context): NoticeBubbleColors {
        val dark = isDark(context)
        val themeId = AppPreferences(context).getColorTheme().lowercase()
        return when (themeId) {
            "monochrome", "ink", "bw" -> if (dark) {
                NoticeBubbleColors(
                    outgoingFill = 0xFF2B2C32.toInt(),
                    incomingFill = 0xFF191A1F.toInt(),
                    outgoingStroke = 0x1EFFFFFF,
                    incomingStroke = 0x16FFFFFF,
                    wallpaperTop = 0xFF0C0D10.toInt(),
                    wallpaperBottom = 0xFF111216.toInt()
                )
            } else {
                NoticeBubbleColors(
                    outgoingFill = 0xFFE6E9EE.toInt(),
                    incomingFill = 0xFFFFFFFF.toInt(),
                    outgoingStroke = 0x100F172A,
                    incomingStroke = 0x120F172A,
                    wallpaperTop = 0xFFECEFF3.toInt(),
                    wallpaperBottom = 0xFFE3E7EC.toInt()
                )
            }
            "telegram" -> if (dark) {
                NoticeBubbleColors(
                    outgoingFill = 0xFF1F4266.toInt(),
                    incomingFill = 0xFF17212B.toInt(),
                    outgoingStroke = 0x245EB5F7,
                    incomingStroke = 0x16FFFFFF,
                    wallpaperTop = 0xFF0D141C.toInt(),
                    wallpaperBottom = 0xFF121C26.toInt()
                )
            } else {
                NoticeBubbleColors(
                    outgoingFill = 0xFFE1F3FF.toInt(),
                    incomingFill = 0xFFFFFFFF.toInt(),
                    outgoingStroke = 0x1A0284C7,
                    incomingStroke = 0x120F172A,
                    wallpaperTop = 0xFFE4EEF5.toInt(),
                    wallpaperBottom = 0xFFD9E6F0.toInt()
                )
            }
            "emerald" -> if (dark) {
                NoticeBubbleColors(
                    outgoingFill = 0xFF164030.toInt(),
                    incomingFill = 0xFF14211D.toInt(),
                    outgoingStroke = 0x2410B981,
                    incomingStroke = 0x16FFFFFF,
                    wallpaperTop = 0xFF0B1411.toInt(),
                    wallpaperBottom = 0xFF101C17.toInt()
                )
            } else {
                NoticeBubbleColors(
                    outgoingFill = 0xFFDFF7EA.toInt(),
                    incomingFill = 0xFFFFFFFF.toInt(),
                    outgoingStroke = 0x1A059669,
                    incomingStroke = 0x120F172A,
                    wallpaperTop = 0xFFE5F0EB.toInt(),
                    wallpaperBottom = 0xFFDAE8E1.toInt()
                )
            }
            "midnight" -> if (dark) {
                NoticeBubbleColors(
                    outgoingFill = 0xFF2D275B.toInt(),
                    incomingFill = 0xFF1A192E.toInt(),
                    outgoingStroke = 0x24A78BFA,
                    incomingStroke = 0x16FFFFFF,
                    wallpaperTop = 0xFF0E0D1B.toInt(),
                    wallpaperBottom = 0xFF141326.toInt()
                )
            } else {
                NoticeBubbleColors(
                    outgoingFill = 0xFFECE9FF.toInt(),
                    incomingFill = 0xFFFFFFFF.toInt(),
                    outgoingStroke = 0x1A6D28D9,
                    incomingStroke = 0x120F172A,
                    wallpaperTop = 0xFFECEAF6.toInt(),
                    wallpaperBottom = 0xFFE2DFEF.toInt()
                )
            }
            "amber", "sunset" -> if (dark) {
                NoticeBubbleColors(
                    outgoingFill = 0xFF452D19.toInt(),
                    incomingFill = 0xFF201A15.toInt(),
                    outgoingStroke = 0x24F59E0B,
                    incomingStroke = 0x16FFFFFF,
                    wallpaperTop = 0xFF130F0C.toInt(),
                    wallpaperBottom = 0xFF1A1410.toInt()
                )
            } else {
                NoticeBubbleColors(
                    outgoingFill = 0xFFFFF1DB.toInt(),
                    incomingFill = 0xFFFFFFFF.toInt(),
                    outgoingStroke = 0x1AD97706,
                    incomingStroke = 0x120F172A,
                    wallpaperTop = 0xFFF3ECE4.toInt(),
                    wallpaperBottom = 0xFFEAE1D6.toInt()
                )
            }
            else -> if (dark) { // classic
                NoticeBubbleColors(
                    outgoingFill = 0xFF1E375C.toInt(),
                    incomingFill = 0xFF171F2E.toInt(),
                    outgoingStroke = 0x243B82F6,
                    incomingStroke = 0x16FFFFFF,
                    wallpaperTop = 0xFF0B1019.toInt(),
                    wallpaperBottom = 0xFF101724.toInt()
                )
            } else {
                NoticeBubbleColors(
                    outgoingFill = 0xFFE4EEFF.toInt(),
                    incomingFill = 0xFFFFFFFF.toInt(),
                    outgoingStroke = 0x1A2563EB,
                    incomingStroke = 0x120F172A,
                    wallpaperTop = 0xFFE7EDF5.toInt(),
                    wallpaperBottom = 0xFFDDE5F0.toInt()
                )
            }
        }
    }

    /**
     * Builds ClassMate's Notices wallpaper:
     * `bg_doodle_tile_light` / `bg_doodle_tile_dark` are opaque tile bitmaps (NOT alpha-masked PNGs),
     * so we blend them with `MULTIPLY` (light mode) or `SCREEN` (dark mode) against a clean
     * theme-matched tint — keeping 100% of the doodle artwork razor-sharp while harmonizing
     * cleanly with every single one of the 6 themes.
     */
    fun buildNoticeWallpaperDrawable(context: Context): android.graphics.drawable.Drawable {
        val dark = isDark(context)
        val themeId = AppPreferences(context).getColorTheme().lowercase()
        val canvasColor = bg(context)
        // Light mode MULTIPLY tint (white stays soft theme tint, dark doodle strokes stay crisp & visible)
        // Dark mode SCREEN tint (black stays dark theme canvas, light doodle strokes stay crisp & visible)
        val blendTint = when (themeId) {
            "monochrome", "ink", "bw" -> if (dark) 0xFF141518.toInt() else 0xFFF2F3F5.toInt()
            "telegram" -> if (dark) 0xFF0E1B28.toInt() else 0xFFEAF4FB.toInt()
            "emerald" -> if (dark) 0xFF0D1F18.toInt() else 0xFFE9F6EF.toInt()
            "midnight" -> if (dark) 0xFF151228.toInt() else 0xFFF1EEFB.toInt()
            "amber", "sunset" -> if (dark) 0xFF20150D.toInt() else 0xFFFBF2E6.toInt()
            else -> if (dark) 0xFF0F1726.toInt() else 0xFFEDF2FA.toInt() // classic
        }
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
