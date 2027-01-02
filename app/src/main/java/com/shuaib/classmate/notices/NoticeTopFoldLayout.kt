package com.shuaib.classmate.notices

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.shuaib.classmate.ui.design.ClassMateColorThemeManager

/**
 * Full-bleed feed viewport behind the foggy-transparent Notices header.
 *
 * - Draws ZERO horizontal/parallel divider lines.
 * - Preserves the smooth 3D notice folding motion as notices scroll upward behind
 *   the foggy header area, softly dissolving their alpha so text is barely seen through the mist
 *   (matching the bottom navigation bar's foggy backdrop).
 */
class NoticeTopFoldLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    /**
     * Y coordinate (in this layout's space, starting from top of screen y = 0)
     * where the transparent header (and optional pinned bar) ends and the open chat area begins.
     */
    var foldLineY: Float = 56f * density
        set(value) {
            if (kotlin.math.abs(field - value) > 0.5f) {
                field = value
                cachedShaderBottom = -1f
                invalidate()
            }
        }

    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    private var cachedShaderBottom = -1f
    private var hasContentInFogZone = false

    private fun ensureFogMaskShader(fadeBottom: Float) {
        val safeBottom = fadeBottom.coerceAtLeast(1f)
        if (kotlin.math.abs(cachedShaderBottom - safeBottom) < 0.5f) return
        cachedShaderBottom = safeBottom

        // Multi-stop vertical alpha mask:
        // Notices scrolling behind the foggy header remain barely visible like silhouettes in mist,
        // reaching 100% crisp opacity smoothly just below the header with zero hard line.
        maskPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            safeBottom,
            intArrayOf(
                0x10000000,
                0x36000000,
                0x7A000000,
                0xD4000000.toInt(),
                0xFF000000.toInt()
            ),
            floatArrayOf(0f, 0.36f, 0.68f, 0.88f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    /**
     * Scroll clipping without bending, skewing, or folding transforms.
     * Ensures every notice stays crisp and undistorted while passing smoothly behind the foggy header.
     */
    fun applyFoldToChildren(recyclerView: RecyclerView) {
        val childCount = recyclerView.childCount
        var anyBehindHeader = false

        for (i in 0 until childCount) {
            val child = recyclerView.getChildAt(i) ?: continue
            if (child.top < foldLineY) {
                anyBehindHeader = true
            }
            if (
                child.scaleX != 1f ||
                child.scaleY != 1f ||
                child.rotationX != 0f ||
                child.translationY != 0f ||
                child.alpha != 1f
            ) {
                child.scaleX = 1f
                child.scaleY = 1f
                child.rotationX = 0f
                child.translationY = 0f
                child.alpha = 1f
            }
        }

        if (anyBehindHeader != hasContentInFogZone) {
            hasContentInFogZone = anyBehindHeader
            invalidate()
        }
    }

    fun resetFold(recyclerView: RecyclerView?) {
        if (recyclerView != null) {
            for (i in 0 until recyclerView.childCount) {
                val child = recyclerView.getChildAt(i) ?: continue
                child.scaleX = 1f
                child.scaleY = 1f
                child.rotationX = 0f
                child.translationY = 0f
                child.alpha = 1f
            }
        }
        if (hasContentInFogZone) {
            hasContentInFogZone = false
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0 || !hasContentInFogZone) {
            super.dispatchDraw(canvas)
            return
        }

        val fadeBottom = (foldLineY + 22f * density).coerceAtMost(height.toFloat())
        ensureFogMaskShader(fadeBottom)
        val saveCount = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.dispatchDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), fadeBottom, maskPaint)
        canvas.restoreToCount(saveCount)
    }
}

/**
 * Translucent foggy top backdrop for the Notices header, matching the bottom navigation bar's
 * multi-stop foggy fade (`TelegramFloatingBottomBar`) with zero hard border or parallel line.
 *
 * Keeps the wallpaper skin and barely-seen folded notices softly visible underneath while
 * ensuring crystal-clear header title and action readability.
 */
class NoticeHeaderFogView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val fogPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedHeight = -1
    private var cachedBaseColor = 0

    private fun isDarkMode(): Boolean {
        return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun withAlpha(rgb: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(rgb), Color.green(rgb), Color.blue(rgb))
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val dark = isDarkMode()
        // Automatically matches the locked Notices wallpaper palette (independent of app theme)
        val base = com.shuaib.classmate.utils.ThemeColors.noticeWallpaperBaseColor(context)

        if (cachedHeight != height || cachedBaseColor != base) {
            cachedHeight = height
            cachedBaseColor = base
            // Mirrors TelegramFloatingBottomBar's dreamy foggy gradient in reverse (top -> bottom):
            // foggy yet still translucent at the top, feathering smoothly to 0% alpha with zero line.
            fogPaint.shader = LinearGradient(
                0f,
                0f,
                0f,
                height.toFloat(),
                intArrayOf(
                    withAlpha(base, if (dark) 224 else 218),
                    withAlpha(base, if (dark) 186 else 178),
                    withAlpha(base, if (dark) 110 else 102),
                    withAlpha(base, if (dark) 36 else 32),
                    withAlpha(base, 0)
                ),
                floatArrayOf(0f, 0.46f, 0.72f, 0.89f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fogPaint)
    }
}
