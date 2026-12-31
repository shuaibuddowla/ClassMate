package com.shuaib.classmate.update

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.BuildConfig
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.design.TgPalette
import com.shuaib.classmate.utils.ThemeColors

private data class WhatsNewItem(
    val title: String,
    val description: String,
    val tag: String,
    val accent: Color,
    val iconRes: Int
)

/**
 * Industry-standard post-update "What's New" dialog.
 *
 * Shown automatically ONCE when a user opens ClassMate after upgrading to a newer
 * `BuildConfig.VERSION_CODE`. Can also be invoked manually via `show(activity)`.
 */
object ClassMateWhatsNewDialog {
    private const val PREFS_NAME = "classmate_whats_new_prefs"
    private const val KEY_LAST_SEEN_VERSION = "last_seen_version_code"
    private var shownThisSession = false

    fun showIfUpdated(activity: ComponentActivity) {
        if (shownThisSession || activity.isFinishing || activity.isDestroyed) return
        val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentCode = BuildConfig.VERSION_CODE
        val lastSeen = prefs.getInt(KEY_LAST_SEEN_VERSION, -1)

        if (lastSeen == -1) {
            // First launch on this prefs store: record current version cleanly so we notify on the next update
            prefs.edit().putInt(KEY_LAST_SEEN_VERSION, currentCode).apply()
            return
        }

        if (currentCode > lastSeen) {
            shownThisSession = true
            prefs.edit().putInt(KEY_LAST_SEEN_VERSION, currentCode).apply()
            show(activity)
        }
    }

    fun show(activity: ComponentActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val isDark = ThemeColors.isDark(activity)

        val dialog = object : Dialog(activity) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))

                val cv = ComposeView(context).apply {
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    setContent {
                        val scheme = if (isDark) {
                            darkColorScheme(
                                surface = colorResource(R.color.cm_surface_elevated),
                                background = colorResource(R.color.cm_bg),
                                primary = colorResource(R.color.cm_primary)
                            )
                        } else {
                            lightColorScheme(
                                surface = colorResource(R.color.cm_surface),
                                background = colorResource(R.color.cm_bg_secondary),
                                primary = colorResource(R.color.cm_primary)
                            )
                        }
                        MaterialTheme(colorScheme = scheme) {
                            WhatsNewContent(
                                isDark = isDark,
                                versionName = BuildConfig.VERSION_NAME,
                                onDismiss = { dismiss() }
                            )
                        }
                    }
                }
                setContentView(cv)
                setCancelable(true)
                setCanceledOnTouchOutside(true)

                window?.let { win ->
                    val dm = activity.resources.displayMetrics
                    val maxWidth = (400 * dm.density).toInt()
                    win.setLayout(
                        (dm.widthPixels * 0.90).toInt().coerceAtMost(maxWidth),
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    win.setGravity(Gravity.CENTER)
                }
            }
        }
        dialog.show()
    }
}

@Composable
private fun WhatsNewContent(
    isDark: Boolean,
    versionName: String,
    onDismiss: () -> Unit
) {
    val surfaceColor = if (isDark) TgPalette.surfaceElevated else TgPalette.surface
    val cardColor = if (isDark) TgPalette.bg else TgPalette.bgSecondary
    val borderColor = if (isDark) Color(0x28FFFFFF) else Color(0x140F172A)

    val highlights = listOf(
        WhatsNewItem(
            title = "Question Bank & CSE Archive",
            description = "Quick exam-night access right on your Courses tab with smart 2-column semester selection.",
            tag = "NEW",
            accent = Color(0xFF7C3AED),
            iconRes = R.drawable.ic_academic_cap
        ),
        WhatsNewItem(
            title = "Telegram-Speed Left Sidebar",
            description = "Swipe right from Timetable or tap the menu icon for an instant, finger-tracking navigation drawer.",
            tag = "NEW",
            accent = Color(0xFF2563EB),
            iconRes = R.drawable.ic_hamburger_menu
        ),
        WhatsNewItem(
            title = "Redesigned Courses & Tests Badge",
            description = "Minimal 2-column Theory & Lab tiles sorted by course code, plus a live pending count on Tests.",
            tag = "IMPROVED",
            accent = Color(0xFF0D9488),
            iconRes = R.drawable.ic_filter_lab
        ),
        WhatsNewItem(
            title = "Accurate Off-Day Bus Sync",
            description = "MBSTU Wheels now automatically switches to off-day schedules on Thu/Fri & calendar vacations.",
            tag = "FIXED",
            accent = Color(0xFFEA580C),
            iconRes = R.drawable.ic_bus_filled
        ),
        WhatsNewItem(
            title = "Smoother Profile & Settings",
            description = "Telegram-style single-page profile, instant info copy, and silky swipe-back transitions.",
            tag = "IMPROVED",
            accent = Color(0xFF0284C7),
            iconRes = R.drawable.ic_sparkle
        )
    )

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = surfaceColor,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(28.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Hero Badge
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(TgPalette.primary.copy(alpha = if (isDark) 0.22f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_sparkle),
                    contentDescription = null,
                    tint = TgPalette.primary,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Version Pill
            Surface(
                shape = RoundedCornerShape(50),
                color = TgPalette.primary.copy(alpha = if (isDark) 0.20f else 0.10f)
            ) {
                Text(
                    text = "ClassMate v$versionName",
                    color = TgPalette.primary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "What's New",
                color = TgPalette.textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Thanks for updating! Here are the highlights in this release.",
                color = TgPalette.textSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 310.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                highlights.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardColor,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(item.accent.copy(alpha = if (isDark) 0.22f else 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(item.iconRes),
                                    contentDescription = null,
                                    tint = item.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = item.title,
                                        color = TgPalette.textPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = item.accent.copy(alpha = if (isDark) 0.22f else 0.12f)
                                    ) {
                                        Text(
                                            text = item.tag,
                                            color = item.accent,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.4.sp,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.description,
                                    color = TgPalette.textSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TgPalette.primary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Got it",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
