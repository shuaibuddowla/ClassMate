package com.shuaib.classmate.activities

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.shuaib.classmate.R

/**
 * Clean Open / Download action sheet shared across Question Bank, CSE Archive,
 * and Course Materials. Downloads files directly into the device Downloads folder.
 */
object ClassMateFileActionSheet {

    fun download(context: Context, url: String, fileName: String) {
        val cleanName = fileName
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "classmate_file" }
        try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(cleanName)
                .setDescription("Downloading from ClassMate…")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, cleanName)
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(context, "Downloading $cleanName…", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Could not start download. Opening in browser…", Toast.LENGTH_SHORT).show()
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun show(
        context: Context,
        title: String,
        subtitle: String = "Tap Open to view or Download to save offline",
        fileUrl: String,
        fileName: String = title,
        onOpen: (() -> Unit)? = null
    ) {
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val sheet = BottomSheetDialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(26))
            background = GradientDrawable().apply {
                setColor(context.getColor(R.color.cm_surface))
                cornerRadii = floatArrayOf(
                    dp(24).toFloat(), dp(24).toFloat(),
                    dp(24).toFloat(), dp(24).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
        }

        // Drag handle
        root.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(context.getColor(R.color.cm_divider))
                cornerRadius = dp(2).toFloat()
            }
        }, LinearLayout.LayoutParams(dp(40), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(16)
        })

        // File header
        root.addView(TextView(context).apply {
            text = title
            textSize = 16.5f
            maxLines = 2
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(context.getColor(R.color.cm_text_primary))
        })
        root.addView(TextView(context).apply {
            text = subtitle
            textSize = 12.5f
            setTextColor(context.getColor(R.color.cm_text_secondary))
            setPadding(0, dp(3), 0, dp(16))
        })

        fun actionRow(label: String, desc: String, iconRes: Int, accent: Int, action: () -> Unit): LinearLayout {
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = GradientDrawable().apply {
                    setColor(context.getColor(R.color.cm_card_alt))
                    cornerRadius = dp(16).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    sheet.dismiss()
                    action()
                }
                addView(FrameLayout(context).apply {
                    background = GradientDrawable().apply {
                        setColor(ColorUtils.setAlphaComponent(accent, 28))
                        cornerRadius = dp(12).toFloat()
                    }
                    addView(ImageView(context).apply {
                        setImageResource(iconRes)
                        imageTintList = android.content.res.ColorStateList.valueOf(accent)
                    }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = label
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(context.getColor(R.color.cm_text_primary))
                    })
                    addView(TextView(context).apply {
                        text = desc
                        textSize = 12f
                        setTextColor(context.getColor(R.color.cm_text_secondary))
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    imageTintList = android.content.res.ColorStateList.valueOf(context.getColor(R.color.cm_text_muted))
                }, LinearLayout.LayoutParams(dp(18), dp(18)))
            }
        }

        root.addView(
            actionRow("Open File", "View directly in browser", R.drawable.ic_open_external, Color.parseColor("#2563EB")) {
                if (onOpen != null) onOpen()
                else runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fileUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        )

        root.addView(
            actionRow("Download File", "Save to your Downloads folder", R.drawable.ic_download_outline, Color.parseColor("#10B981")) {
                download(context, fileUrl, fileName)
            },
            LinearLayout.LayoutParams(-1, -2)
        )

        sheet.setContentView(root)
        sheet.show()
    }
}
