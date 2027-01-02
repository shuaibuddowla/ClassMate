package com.shuaib.classmate.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.ui.design.TgPalette

private data class WhatsNewEntry(
    val badge: String,
    val title: String,
    val detail: String,
    val tintHex: Long
)

private val WHATS_NEW_ENTRIES = listOf(
    WhatsNewEntry(
        badge = "⇄",
        title = "Drag to reorder tabs",
        detail = "Hold any bottom bar tab and slide it anywhere. Your first tab opens automatically on launch.",
        tintHex = 0xFF3B82F6
    ),
    WhatsNewEntry(
        badge = "⚡",
        title = "Faster parallel uploads",
        detail = "Notices and Course Materials jump straight into the feed with live %, radial cancel ring, and auto-saved drafts.",
        tintHex = 0xFF10B981
    ),
    WhatsNewEntry(
        badge = "PDF",
        title = "PDF previews",
        detail = "See Page-1 previews, page count, and instant Open state for downloaded files without re-downloading.",
        tintHex = 0xFFEF4444
    ),
    WhatsNewEntry(
        badge = "CT",
        title = "Tests cards & locked badge",
        detail = "Live Tests hero cards inside Notices, Post Test directly from the composer, and an always-on upcoming count badge.",
        tintHex = 0xFF6366F1
    ),
    WhatsNewEntry(
        badge = "✦",
        title = "Refreshed 6-theme wallpapers",
        detail = "Crisp theme-tinted doodle wallpapers with synced header fog across Classic, Telegram, Emerald, Midnight, Sunset & Ink.",
        tintHex = 0xFFF59E0B
    )
)

/**
 * Clean, Telegram-inspired one-time "What's New" release sheet shown once per app version.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewBottomSheet(
    versionName: String,
    onDismiss: () -> Unit,
    isDark: Boolean = isSystemInDarkTheme()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val surfaceColor = TgPalette.surface
    val textPrimary = TgPalette.textPrimary
    val textMuted = TgPalette.textMuted
    val accent = TgPalette.primary
    val borderColor = if (isDark) Color(0x26FFFFFF) else Color(0x160F172A)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = surfaceColor,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color(0x44FFFFFF) else Color(0x2E000000))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "What's New",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = textPrimary
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = if (isDark) 0.22f else 0.12f),
                    border = BorderStroke(0.8.dp, accent.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "v$versionName",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Faster, smoother, and cleaner across every tab.",
                fontSize = 13.sp,
                color = textMuted
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WHATS_NEW_ENTRIES.forEach { entry ->
                    val entryColor = Color(entry.tintHex)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isDark) Color(0xFF141C2E) else Color(0xFFF8FAFC),
                        border = BorderStroke(0.7.dp, borderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(entryColor.copy(alpha = if (isDark) 0.22f else 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = entry.badge,
                                    fontSize = if (entry.badge.length > 2) 9.5.sp else 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = entryColor
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = textPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = entry.detail,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = textMuted
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            val buttonFg = run {
                val lum = 0.299f * accent.red + 0.587f * accent.green + 0.114f * accent.blue
                if (lum > 0.58f) Color(0xFF09090B) else Color.White
            }
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Got it",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = buttonFg
                )
            }
        }
    }
}
