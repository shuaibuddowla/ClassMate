package com.shuaib.classmate.activities

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import com.shuaib.classmate.BuildConfig
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.design.TelegramSwipeBack
import com.shuaib.classmate.ui.design.TgCellRow
import com.shuaib.classmate.ui.design.TgFloatingHeaderBar
import com.shuaib.classmate.ui.design.TgGroupedSection
import com.shuaib.classmate.ui.design.TgIconBadge
import com.shuaib.classmate.ui.design.TgPalette
import com.shuaib.classmate.ui.design.tgBounceOnTouch
import com.shuaib.classmate.update.UpdateCoordinator
import com.shuaib.classmate.utils.AppPreferences
import com.shuaib.classmate.utils.ThemeColors
import com.shuaib.classmate.utils.overrideCloseTransition
import java.io.File

/**
 * Dedicated Telegram-style Settings screen opened from the Profile tab's "Settings" button.
 * Supports live left-edge swipe-back ([TelegramSwipeBack]) with parallax & dim scrim.
 */
class ClassMateSettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val isDark = ThemeColors.isDark(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        val prefs = AppPreferences(this)
        val initialIsAdmin = ClassMateAuthApi.notificationIdentity()?.optString("role") == "admin"
        com.shuaib.classmate.ui.design.ClassMateColorThemeManager.init(this)
        com.shuaib.classmate.ui.design.ClassMateColorThemeManager.applyToWindow(this)

        setContent {
            var isAdminUser by remember { mutableStateOf(initialIsAdmin) }
            var readReceiptsEnabled by remember { mutableStateOf(prefs.isNoticeReadReceiptsEnabled()) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                runCatching {
                    val isOwner = ClassMateAuthApi.rpcText("is_owner", org.json.JSONObject()).trim() == "true"
                    if (isOwner) {
                        isAdminUser = true
                        val res = ClassMateAuthApi.rpc("owner_preferences", org.json.JSONObject())
                        if (res.has("read_receipts_enabled")) {
                            val enabled = res.optBoolean("read_receipts_enabled", true)
                            readReceiptsEnabled = enabled
                            prefs.setNoticeReadReceiptsEnabled(enabled)
                        }
                    }
                }
            }
            val activePal = com.shuaib.classmate.ui.design.ClassMateColorThemeManager.currentTheme.palette(isDark)
            val colors = if (isDark) {
                darkColorScheme(
                    background = activePal.bg,
                    surface = activePal.surfaceElevated,
                    primary = activePal.primary,
                    onPrimary = activePal.onPrimary,
                    onBackground = activePal.textPrimary,
                    onSurface = activePal.textPrimary
                )
            } else {
                lightColorScheme(
                    background = activePal.bgSecondary,
                    surface = activePal.surface,
                    primary = activePal.primary,
                    onPrimary = activePal.onPrimary,
                    onBackground = activePal.textPrimary,
                    onSurface = activePal.textPrimary
                )
            }

            MaterialTheme(colorScheme = colors) {
                SettingsScreenContent(
                    isDark = isDark,
                    initialThemeMode = prefs.getThemeMode(),
                    initialUseTelegramNavBar = prefs.isTelegramBottomBarEnabled(),
                    initialNotificationsEnabled = prefs.isNotificationsEnabled() &&
                        NotificationManagerCompat.from(this).areNotificationsEnabled(),
                    isAdminUser = isAdminUser,
                    readReceiptsEnabled = readReceiptsEnabled,
                    onToggleReadReceipts = { enabled ->
                        readReceiptsEnabled = enabled
                        prefs.setNoticeReadReceiptsEnabled(enabled)
                        scope.launch {
                            runCatching {
                                ClassMateAuthApi.rpc(
                                    "save_owner_preferences",
                                    org.json.JSONObject().put("target_read_receipts", enabled)
                                )
                            }.onFailure { err ->
                                Toast.makeText(
                                    this@ClassMateSettingsActivity,
                                    "Could not save privacy setting: ${com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(err)}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    initialAutoUpdates = prefs.isAutoUpdateEnabled(),
                    initialWifiOnly = prefs.isWifiOnlyUpdates(),
                    initialCacheBytes = remember { folderSize(cacheDir) },
                    onBack = {
                        finish()
                        overrideCloseTransition()
                    },
                    onSelectTheme = { mode ->
                        prefs.setThemeMode(mode)
                        ThemeColors.applyThemeModeSmoothly(this, mode)
                    },
                    onSelectColorTheme = { colorTheme ->
                        com.shuaib.classmate.ui.design.ClassMateColorThemeManager.select(this, colorTheme)
                    },
                    onToggleTelegramNavBar = { enabled ->
                        prefs.setTelegramBottomBarEnabled(enabled)
                        Toast.makeText(
                            this,
                            if (enabled) "Telegram bottom bar enabled (reopen app to apply)" else "Classic bottom bar enabled (reopen app to apply)",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleNotifications = { enabled ->
                        prefs.setNotificationsEnabled(enabled)
                        if (enabled && !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                            startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                            )
                        }
                    },
                    onOpenSystemNotifications = {
                        startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        )
                    },
                    onClearCache = {
                        runCatching { cacheDir.deleteRecursively() }
                        runCatching { cacheDir.mkdirs() }
                        Toast.makeText(this, "Offline cache cleared", Toast.LENGTH_SHORT).show()
                        folderSize(cacheDir)
                    },
                    onCheckUpdates = {
                        startActivity(
                            Intent(this, com.shuaib.classmate.update.UpdateActionActivity::class.java).apply {
                                action = com.shuaib.classmate.update.UpdateActionActivity.ACTION_CHECK
                            }
                        )
                    },
                    onToggleAutoUpdates = { enabled ->
                        prefs.setAutoUpdateEnabled(enabled)
                    },
                    onToggleWifiOnly = { enabled ->
                        prefs.setWifiOnlyUpdates(enabled)
                    },
                    onOpenAbout = {
                        ClassMateFeatureUi.developer(this)
                    }
                )
            }
        }

        window.decorView.post {
            TelegramSwipeBack.attach(this)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        super.onBackPressed()
        overrideCloseTransition()
    }

    private fun folderSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) folderSize(child) else child.length()
        }
        return total
    }
}

@Composable
private fun SettingsScreenContent(
    isDark: Boolean,
    initialThemeMode: String,
    initialUseTelegramNavBar: Boolean,
    initialNotificationsEnabled: Boolean,
    isAdminUser: Boolean,
    readReceiptsEnabled: Boolean,
    onToggleReadReceipts: (Boolean) -> Unit,
    initialAutoUpdates: Boolean,
    initialWifiOnly: Boolean,
    initialCacheBytes: Long,
    onBack: () -> Unit,
    onSelectTheme: (String) -> Unit,
    onSelectColorTheme: (com.shuaib.classmate.ui.design.ClassMateColorTheme) -> Unit,
    onToggleTelegramNavBar: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onOpenSystemNotifications: () -> Unit,
    onClearCache: () -> Long,
    onCheckUpdates: () -> Unit,
    onToggleAutoUpdates: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onOpenAbout: () -> Unit
) {
    var themeMode by remember { mutableStateOf(initialThemeMode) }
    var useTelegramNavBar by remember { mutableStateOf(initialUseTelegramNavBar) }
    var notificationsOn by remember { mutableStateOf(initialNotificationsEnabled) }
    var autoUpdates by remember { mutableStateOf(initialAutoUpdates) }
    var wifiOnly by remember { mutableStateOf(initialWifiOnly) }
    var cacheBytes by remember { mutableLongStateOf(initialCacheBytes) }

    val pageBg = if (isDark) TgPalette.bg else TgPalette.bgSecondary
    val cardBg = if (isDark) TgPalette.surfaceElevated else TgPalette.surface

    val context = androidx.compose.ui.platform.LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding()
    ) {
        TgFloatingHeaderBar(
            title = "Settings",
            backgroundColor = pageBg,
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.tgBounceOnTouch(0.88f)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "Back",
                        tint = TgPalette.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Appearance
            TgGroupedSection(
                header = "Appearance",
                containerColor = cardBg
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = "Theme",
                        color = TgPalette.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isDark) TgPalette.bg else TgPalette.bgSecondary)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("light" to "Light", "dark" to "Dark", "system" to "System").forEach { (key, label) ->
                            val selected = themeMode == key
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) TgPalette.primary else Color.Transparent)
                                    .clickable {
                                        if (themeMode != key) {
                                            themeMode = key
                                            onSelectTheme(key)
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) TgPalette.onPrimary else TgPalette.textSecondary,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Choose Theme",
                        color = TgPalette.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Changes colors & style across every screen",
                        color = TgPalette.textSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val activeColorTheme = com.shuaib.classmate.ui.design.ClassMateColorThemeManager.currentTheme
                        com.shuaib.classmate.ui.design.ClassMateColorTheme.values().toList().chunked(3).forEach { rowThemes ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowThemes.forEach { ct ->
                                    val selected = activeColorTheme == ct
                                    val pal = ct.palette(isDark)
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (selected) pal.primary.copy(alpha = if (isDark) 0.24f else 0.13f)
                                                else if (isDark) TgPalette.bg else TgPalette.bgSecondary
                                            )
                                            .clickable { onSelectColorTheme(ct) }
                                            .padding(vertical = 10.dp, horizontal = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(ct.swatchBg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(ct.swatchPrimary),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_check),
                                                        contentDescription = null,
                                                        tint = if (ct.swatchPrimary == Color(0xFFF5F5F5)) Color.Black else Color.White,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(8.dp)
                                                            .clip(CircleShape)
                                                            .background(ct.swatchAccent)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = ct.displayName,
                                            color = if (selected) TgPalette.textPrimary else TgPalette.textSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                TgCellRow(
                    title = "Telegram Bottom Bar",
                    subtitle = "Floating pill bar with sliding indicator",
                    showDivider = false,
                    trailing = {
                        Switch(
                            checked = useTelegramNavBar,
                            onCheckedChange = {
                                useTelegramNavBar = it
                                onToggleTelegramNavBar(it)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = TgPalette.primary)
                        )
                    }
                )
            }

            // Notifications
            TgGroupedSection(
                header = "Notifications",
                containerColor = cardBg
            ) {
                TgCellRow(
                    title = "Push Notifications",
                    subtitle = "Notices, class changes & exam alerts",
                    showDivider = true,
                    leading = {
                        TgIconBadge(backgroundColor = Color(0xFF2563EB).copy(alpha = if (isDark) 0.22f else 0.12f)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_notifications),
                                contentDescription = null,
                                tint = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    trailing = {
                        Switch(
                            checked = notificationsOn,
                            onCheckedChange = {
                                notificationsOn = it
                                onToggleNotifications(it)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = TgPalette.primary)
                        )
                    }
                )
                TgCellRow(
                    title = "System Notification Settings",
                    subtitle = "Sound, vibration & channel controls",
                    showDivider = false,
                    onClick = onOpenSystemNotifications,
                    leading = {
                        TgIconBadge(backgroundColor = Color(0xFF0D9488).copy(alpha = if (isDark) 0.22f else 0.12f)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_nav_settings),
                                contentDescription = null,
                                tint = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0D9488),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    trailing = {
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = TgPalette.textMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
            }

            // Privacy (Admin Only)
            if (isAdminUser) {
                TgGroupedSection(
                    header = "Privacy",
                    containerColor = cardBg
                ) {
                    TgCellRow(
                        title = "Notice Read Receipts",
                        subtitle = if (readReceiptsEnabled) {
                            "Counts only in your home batch (hidden in other batches)"
                        } else {
                            "Silent mode — hidden across all batches"
                        },
                        showDivider = false,
                        leading = {
                            TgIconBadge(backgroundColor = Color(0xFF8B5CF6).copy(alpha = if (isDark) 0.22f else 0.12f)) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_wa_eye),
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        trailing = {
                            Switch(
                                checked = readReceiptsEnabled,
                                onCheckedChange = onToggleReadReceipts,
                                colors = SwitchDefaults.colors(checkedTrackColor = TgPalette.primary)
                            )
                        }
                    )
                }
            }

            // Data & Storage
            TgGroupedSection(
                header = "Data & Storage",
                containerColor = cardBg
            ) {
                TgCellRow(
                    title = "Clear Offline Cache",
                    subtitle = "Frees temporary images & cached files",
                    trailingText = Formatter.formatShortFileSize(context, cacheBytes),
                    showDivider = true,
                    onClick = { cacheBytes = onClearCache() },
                    leading = {
                        TgIconBadge(backgroundColor = Color(0xFFEA580C).copy(alpha = if (isDark) 0.22f else 0.12f)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = null,
                                tint = if (isDark) Color(0xFFFB923C) else Color(0xFFEA580C),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                )
                TgCellRow(
                    title = "Check for Updates",
                    subtitle = "Current version v${BuildConfig.VERSION_NAME}",
                    showDivider = true,
                    onClick = onCheckUpdates,
                    leading = {
                        TgIconBadge(backgroundColor = Color(0xFF7C3AED).copy(alpha = if (isDark) 0.22f else 0.12f)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_info),
                                contentDescription = null,
                                tint = if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                )
                TgCellRow(
                    title = "Auto-Download Updates",
                    subtitle = "Check automatically when opening app",
                    showDivider = true,
                    trailing = {
                        Switch(
                            checked = autoUpdates,
                            onCheckedChange = {
                                autoUpdates = it
                                onToggleAutoUpdates(it)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = TgPalette.primary)
                        )
                    }
                )
                TgCellRow(
                    title = "Wi-Fi Only Updates",
                    subtitle = "Save mobile data on APK downloads",
                    showDivider = false,
                    trailing = {
                        Switch(
                            checked = wifiOnly,
                            onCheckedChange = {
                                wifiOnly = it
                                onToggleWifiOnly(it)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = TgPalette.primary)
                        )
                    }
                )
            }

            // About
            TgGroupedSection(
                header = "About",
                containerColor = cardBg
            ) {
                TgCellRow(
                    title = "About ClassMate & Developer",
                    subtitle = "Version ${BuildConfig.VERSION_NAME}",
                    showDivider = false,
                    onClick = onOpenAbout,
                    leading = {
                        TgIconBadge(backgroundColor = Color(0xFF059669).copy(alpha = if (isDark) 0.22f else 0.12f)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_academic_cap),
                                contentDescription = null,
                                tint = if (isDark) Color(0xFF34D399) else Color(0xFF059669),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    trailing = {
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = TgPalette.textMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
