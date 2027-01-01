package com.shuaib.classmate.ui.design

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.github.chrisbanes.photoview.PhotoView
import com.shuaib.classmate.R
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Full-screen interactive media photo viewer powered by [PhotoView].
 *
 * Features:
 * - Edge-to-edge with light status bar icons and proper top window insets
 * - Subtle dark top gradient scrim behind status bar & header for readability on any photo
 * - Instant Save / Download button using MediaStore (scoped storage)
 * - Pinch-to-zoom, double-tap zoom, swipe-down to dismiss, and tap-to-toggle chrome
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
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.statusBarColor = Color.TRANSPARENT
                win.navigationBarColor = Color.TRANSPARENT
                WindowCompat.getInsetsController(win, win.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
        }

        var loadedBitmap: Bitmap? = null

        val photoView = PhotoView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            maximumScale = 4.5f
            mediumScale = 2.2f
        }
        Glide.with(context).load(imageUrl).into(photoView)
        Glide.with(context)
            .asBitmap()
            .load(imageUrl)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    loadedBitmap = resource
                }
                override fun onLoadCleared(placeholder: Drawable?) {
                    loadedBitmap = null
                }
            })
        root.addView(photoView)

        // Subtle dark top gradient scrim behind status bar + header for crisp legibility on bright photos
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(195, 0, 0, 0),
                    Color.argb(120, 0, 0, 0),
                    Color.TRANSPARENT
                )
            )
            setPadding(dp(8), dp(28), dp(10), dp(20))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val topInset = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(dp(8), topInset + dp(8), dp(10), dp(20))
            insets
        }

        val btnClose = ImageButton(context).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(Color.WHITE)
            val out = android.util.TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
            setBackgroundResource(out.resourceId)
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            applyTgPressScale(0.88f, enableHaptic = false)
            setOnClickListener {
                dismissAnimated(root, photoView, dialog)
            }
        }
        topBar.addView(btnClose)

        val titleView = TextView(context).apply {
            text = title.ifBlank { "Notice Image" }
            setTextColor(Color.WHITE)
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(4f, 0f, 1f, Color.argb(140, 0, 0, 0))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(8)
            }
        }
        topBar.addView(titleView)

        val btnSave = ImageButton(context).apply {
            setImageResource(R.drawable.ic_download_outline)
            setColorFilter(Color.WHITE)
            val out = android.util.TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
            setBackgroundResource(out.resourceId)
            contentDescription = "Save image to gallery"
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            applyTgPressScale(0.88f, enableHaptic = true)
            setOnClickListener {
                val bmp = loadedBitmap
                if (bmp == null) {
                    Toast.makeText(context, "Image is still loading…", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                isEnabled = false
                saveBitmapToGallery(context, bmp)
                isEnabled = true
            }
        }
        topBar.addView(btnSave)
        root.addView(topBar)

        // Single tap toggles top bar visibility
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
        ViewCompat.requestApplyInsets(topBar)

        root.animate().alpha(1f).setDuration(TelegramMotionTokens.DURATION_FAST.toLong()).start()
        photoView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(TelegramMotionTokens.DURATION_STANDARD.toLong())
            .setInterpolator(TelegramMotionTokens.viewEaseOutQuint)
            .start()
    }

    private fun saveBitmapToGallery(context: Context, bmp: Bitmap) {
        try {
            val fileName = "ClassMate_Notice_${System.currentTimeMillis()}.jpg"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ClassMate")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { stream ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    Toast.makeText(context, "Saved to Gallery", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not save image", Toast.LENGTH_SHORT).show()
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory("${Environment.DIRECTORY_PICTURES}/ClassMate")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                FileOutputStream(file).use { stream ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                }
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("image/jpeg"),
                    null
                )
                Toast.makeText(context, "Saved to Gallery", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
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
