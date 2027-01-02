package com.shuaib.classmate.ui.design

import android.app.Activity
import android.content.Context
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.shuaib.classmate.utils.AppPreferences
import com.shuaib.classmate.utils.ThemeColors

data class ColorThemePalette(
    val bg: Color,
    val bgSecondary: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val card: Color,
    val primary: Color,
    val primarySoft: Color,
    val onPrimary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val divider: Color,
    val border: Color
)

/**
 * Full semantic color-palette themes for ClassMate (completely independent of Light/Dark mode).
 *
 * Unlike a grayscale filter, every theme defines tuned Light & Dark surfaces, cards,
 * active pills, accents, text hierarchy, and borders — while keeping profile pictures,
 * photos, and essential semantic status colors in crisp FULL COLOR.
 */
enum class ClassMateColorTheme(
    val id: String,
    val displayName: String,
    val swatchBg: Color,
    val swatchPrimary: Color,
    val swatchAccent: Color,
    val light: ColorThemePalette,
    val dark: ColorThemePalette
) {
    MONOCHROME(
        id = "monochrome",
        displayName = "Ink B&W",
        swatchBg = Color(0xFF141414),
        swatchPrimary = Color(0xFF000000),
        swatchAccent = Color(0xFFFFFFFF),
        // True comfortable Black & White UI — photos & essential icons remain in FULL COLOR!
        light = ColorThemePalette(
            bg = Color(0xFFEEEEEE),
            bgSecondary = Color(0xFFE4E4E7),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            primary = Color(0xFF141414),
            primarySoft = Color(0xFFE4E4E7),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF0A0A0A),
            textSecondary = Color(0xFF3F3F46),
            textMuted = Color(0xFF71717A),
            divider = Color(0xFFD4D4D8),
            border = Color(0xFFA1A1AA)
        ),
        dark = ColorThemePalette(
            bg = Color(0xFF050505),
            bgSecondary = Color(0xFF0D0D0D),
            surface = Color(0xFF141414),
            surfaceElevated = Color(0xFF1C1C1C),
            card = Color(0xFF141414),
            primary = Color(0xFFF5F5F5),
            primarySoft = Color(0xFF27272A),
            onPrimary = Color(0xFF09090B),
            textPrimary = Color(0xFFFAFAFA),
            textSecondary = Color(0xFFD4D4D8),
            textMuted = Color(0xFFA1A1AA),
            divider = Color(0xFF242424),
            border = Color(0xFF333333)
        )
    ),
    CLASSIC(
        id = "classic",
        displayName = "Classic",
        swatchBg = Color(0xFFF1F5F9),
        swatchPrimary = Color(0xFF1D4ED8),
        swatchAccent = Color(0xFF93C5FD),
        light = ColorThemePalette(
            bg = Color(0xFFF1F5F9),
            bgSecondary = Color(0xFFE5E7EB),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            primary = Color(0xFF1D4ED8),
            primarySoft = Color(0xFFEEF4FF),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF020617),
            textSecondary = Color(0xFF0F172A),
            textMuted = Color(0xFF334155),
            divider = Color(0xFFCBD5E1),
            border = Color(0xFF94A3B8)
        ),
        dark = ColorThemePalette(
            bg = Color(0xFF0B0C0E),
            bgSecondary = Color(0xFF111215),
            surface = Color(0xFF16171B),
            surfaceElevated = Color(0xFF1E2025),
            card = Color(0xFF16171B),
            primary = Color(0xFF3B82F6),
            primarySoft = Color(0xFF1A2234),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFCBD5E1),
            textMuted = Color(0xFF94A3B8),
            divider = Color(0xFF1F2126),
            border = Color(0xFF2A3942)
        )
    ),
    TELEGRAM(
        id = "telegram",
        displayName = "Telegram",
        swatchBg = Color(0xFF0E1621),
        swatchPrimary = Color(0xFF2AABEE),
        swatchAccent = Color(0xFFBAE6FD),
        light = ColorThemePalette(
            bg = Color(0xFFEBF3FA),
            bgSecondary = Color(0xFFE0ECF6),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            primary = Color(0xFF2AABEE),
            primarySoft = Color(0xFFE3F4FD),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF0E1C26),
            textSecondary = Color(0xFF345063),
            textMuted = Color(0xFF5D7A8C),
            divider = Color(0xFFCEE0EC),
            border = Color(0xFFAAC7DA)
        ),
        dark = ColorThemePalette(
            bg = Color(0xFF0E1621),
            bgSecondary = Color(0xFF131D2B),
            surface = Color(0xFF17212B),
            surfaceElevated = Color(0xFF202B36),
            card = Color(0xFF17212B),
            primary = Color(0xFF52B8F2),
            primarySoft = Color(0xFF1C3347),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFF1F5F9),
            textSecondary = Color(0xFFB3C5D4),
            textMuted = Color(0xFF7B94A8),
            divider = Color(0xFF1F2D3D),
            border = Color(0xFF2B3E52)
        )
    ),
    EMERALD(
        id = "emerald",
        displayName = "Emerald",
        swatchBg = Color(0xFF091310),
        swatchPrimary = Color(0xFF059669),
        swatchAccent = Color(0xFF6EE7B7),
        light = ColorThemePalette(
            bg = Color(0xFFECF7F2),
            bgSecondary = Color(0xFFDFF0E8),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            primary = Color(0xFF059669),
            primarySoft = Color(0xFFDFF7EE),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF062019),
            textSecondary = Color(0xFF274A3E),
            textMuted = Color(0xFF4B7062),
            divider = Color(0xFFC2E5D6),
            border = Color(0xFF91C9B2)
        ),
        dark = ColorThemePalette(
            bg = Color(0xFF091310),
            bgSecondary = Color(0xFF0E1C17),
            surface = Color(0xFF11201B),
            surfaceElevated = Color(0xFF182C25),
            card = Color(0xFF11201B),
            primary = Color(0xFF10B981),
            primarySoft = Color(0xFF133328),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFECFDF5),
            textSecondary = Color(0xFFB7DDD0),
            textMuted = Color(0xFF7BA899),
            divider = Color(0xFF1A3129),
            border = Color(0xFF26473B)
        )
    ),
    MIDNIGHT(
        id = "midnight",
        displayName = "Midnight",
        swatchBg = Color(0xFF0D0B18),
        swatchPrimary = Color(0xFF6D28D9),
        swatchAccent = Color(0xFFC4B5FD),
        light = ColorThemePalette(
            bg = Color(0xFFF1EFFC),
            bgSecondary = Color(0xFFE7E3F8),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            primary = Color(0xFF6D28D9),
            primarySoft = Color(0xFFEEE8FD),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF16102A),
            textSecondary = Color(0xFF3E355C),
            textMuted = Color(0xFF635A82),
            divider = Color(0xFFD8D1F5),
            border = Color(0xFFB4A9E6)
        ),
        dark = ColorThemePalette(
            bg = Color(0xFF0D0B18),
            bgSecondary = Color(0xFF131024),
            surface = Color(0xFF161329),
            surfaceElevated = Color(0xFF201B3B),
            card = Color(0xFF161329),
            primary = Color(0xFFA78BFA),
            primarySoft = Color(0xFF2A214A),
            onPrimary = Color(0xFF0D0B18),
            textPrimary = Color(0xFFF5F3FF),
            textSecondary = Color(0xFFCFC7EB),
            textMuted = Color(0xFF9388B8),
            divider = Color(0xFF241E40),
            border = Color(0xFF332B59)
        )
    ),
    AMBER(
        id = "amber",
        displayName = "Sunset",
        swatchBg = Color(0xFF140F0A),
        swatchPrimary = Color(0xFFD97706),
        swatchAccent = Color(0xFFFCD34D),
        light = ColorThemePalette(
            bg = Color(0xFFFBF4EA),
            bgSecondary = Color(0xFFF3E8D8),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            primary = Color(0xFFD97706),
            primarySoft = Color(0xFFFEF0D8),
            onPrimary = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF261708),
            textSecondary = Color(0xFF54391D),
            textMuted = Color(0xFF7D5F3F),
            divider = Color(0xFFEAD7BC),
            border = Color(0xFFD3B489)
        ),
        dark = ColorThemePalette(
            bg = Color(0xFF140F0A),
            bgSecondary = Color(0xFF1B140E),
            surface = Color(0xFF1F1710),
            surfaceElevated = Color(0xFF2B2016),
            card = Color(0xFF1F1710),
            primary = Color(0xFFF59E0B),
            primarySoft = Color(0xFF3A2811),
            onPrimary = Color(0xFF140F0A),
            textPrimary = Color(0xFFFFFBEB),
            textSecondary = Color(0xFFE5D2B7),
            textMuted = Color(0xFFB59B79),
            divider = Color(0xFF302317),
            border = Color(0xFF473422)
        )
    );

    fun palette(isDark: Boolean): ColorThemePalette = if (isDark) dark else light

    companion object {
        fun fromId(id: String?): ClassMateColorTheme =
            values().firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MONOCHROME
    }
}

object ClassMateColorThemeManager {
    var currentTheme by mutableStateOf(ClassMateColorTheme.MONOCHROME)
        private set

    private var initialized = false
    private var callbacksInstalled = false

    fun init(context: Context) {
        if (!initialized) {
            currentTheme = ClassMateColorTheme.fromId(AppPreferences(context).getColorTheme())
            initialized = true
        }
        val app = context.applicationContext as? android.app.Application
        if (app != null && !callbacksInstalled) {
            callbacksInstalled = true
            app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(a: Activity, savedInstanceState: android.os.Bundle?) {
                    applyToWindow(a)
                }
                override fun onActivityStarted(a: Activity) {}
                override fun onActivityResumed(a: Activity) {
                    applyToWindow(a)
                }
                override fun onActivityPaused(a: Activity) {}
                override fun onActivityStopped(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, outState: android.os.Bundle) {}
                override fun onActivityDestroyed(a: Activity) {}
            })
        }
    }

    fun select(activity: Activity, theme: ClassMateColorTheme) {
        if (currentTheme == theme) return
        AppPreferences(activity).setColorTheme(theme.id)
        currentTheme = theme
        initialized = true
        needsMainRecreate = true
        applyToWindow(activity)
    }

    var needsMainRecreate: Boolean = false

    fun overlayResFor(theme: ClassMateColorTheme): Int = when (theme) {
        ClassMateColorTheme.CLASSIC -> com.shuaib.classmate.R.style.ThemeOverlay_ClassMate_Classic
        ClassMateColorTheme.MONOCHROME -> com.shuaib.classmate.R.style.ThemeOverlay_ClassMate_Monochrome
        ClassMateColorTheme.TELEGRAM -> com.shuaib.classmate.R.style.ThemeOverlay_ClassMate_Telegram
        ClassMateColorTheme.EMERALD -> com.shuaib.classmate.R.style.ThemeOverlay_ClassMate_Emerald
        ClassMateColorTheme.MIDNIGHT -> com.shuaib.classmate.R.style.ThemeOverlay_ClassMate_Midnight
        ClassMateColorTheme.AMBER -> com.shuaib.classmate.R.style.ThemeOverlay_ClassMate_Amber
    }

    /**
     * Applies the active ThemeOverlay so ALL `?attr/cm*` XML layouts, drawables,
     * cards, icons, buttons, and text switch to the selected palette —
     * WITHOUT desaturating user profile pictures, photos, or semantic status icons!
     */
    fun applyToWindow(activity: Activity) {
        val window = activity.window ?: return
        val decor = window.decorView
        decor.setLayerType(View.LAYER_TYPE_NONE, null)

        // Apply semantic XML theme overlay so ?attr/cm* resolves to the active palette
        activity.theme.applyStyle(overlayResFor(currentTheme), true)

        val isDark = ThemeColors.isDark(activity)
        val p = currentTheme.palette(isDark)
        val bgArgb = p.bg.toArgb()
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bgArgb))
        activity.findViewById<View>(android.R.id.content)?.setBackgroundColor(bgArgb)
    }
}
