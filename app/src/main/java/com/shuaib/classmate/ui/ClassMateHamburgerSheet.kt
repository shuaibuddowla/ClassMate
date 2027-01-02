package com.shuaib.classmate.ui

import android.content.Intent
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.bumptech.glide.Glide
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.firebase.auth.FirebaseAuth
import com.shuaib.classmate.BuildConfig
import com.shuaib.classmate.R
import com.shuaib.classmate.activities.*
import com.shuaib.classmate.ui.design.TgCellRow
import com.shuaib.classmate.ui.design.TgGroupedSection
import com.shuaib.classmate.ui.design.TgIconBadge
import com.shuaib.classmate.ui.design.tgBounceOnTouch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

private val JakartaBold by lazy { FontFamily(Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold)) }
private val JakartaExtraBold by lazy { FontFamily(Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold)) }

internal object ClassMateHamburgerSheet {
    private var activeActivityRef: java.lang.ref.WeakReference<AppCompatActivity>? = null
    private var cachedComposeView: ComposeView? = null
    private var isSheetVisible by mutableStateOf(false)
    internal var isDragging by mutableStateOf(false)
    internal var drawerTarget by mutableStateOf(0f) // 0f closed, 1f open
    internal var dragFraction by mutableFloatStateOf(0f)
    internal var drawerWidthPx: Float = 900f
    internal var currentParams by mutableStateOf<SheetParams?>(null)
    internal var pendingAction: (() -> Unit)? = null

    internal class SheetParams(
        val activity: AppCompatActivity,
        val scope: CoroutineScope,
        val batchId: () -> String,
        val batchLabel: () -> String,
        val profile: () -> JSONObject
    )

    fun clearIfHost(activity: AppCompatActivity) {
        clearIfHost(activity as android.app.Activity)
    }

    fun clearIfHost(activity: android.app.Activity) {
        if (activeActivityRef?.get() === activity) {
            cachedComposeView?.let { oldView ->
                (oldView.parent as? ViewGroup)?.removeView(oldView)
            }
            cachedComposeView = null
            activeActivityRef = null
            currentParams = null
            pendingAction = null
            isSheetVisible = false
            isDragging = false
            drawerTarget = 0f
            dragFraction = 0f
        }
    }

    fun warmUp(activity: AppCompatActivity) {
        val decorView = activity.window.decorView as? ViewGroup ?: return
        if (cachedComposeView != null && activeActivityRef?.get() === activity) return
        ensureAttached(activity, decorView)
    }

    /** Called when user starts swiping left-to-right from the Timetable tab. */
    fun beginDragOpen(
        activity: AppCompatActivity,
        scope: CoroutineScope,
        batchId: () -> String,
        batchLabel: () -> String,
        profile: () -> JSONObject
    ) {
        val decorView = activity.window.decorView as? ViewGroup ?: return
        if (cachedComposeView == null || activeActivityRef?.get() !== activity) {
            ensureAttached(activity, decorView)
        }
        val density = activity.resources.displayMetrics.density
        val widthDp = activity.resources.configuration.screenWidthDp
        drawerWidthPx = (widthDp * 0.84f).coerceAtMost(332f) * density
        currentParams = SheetParams(activity, scope, batchId, batchLabel, profile)
        isDragging = true
        dragFraction = 0f
        drawerTarget = 0f
        isSheetVisible = true
    }

    fun updateDragOpen(dx: Float) {
        if (!isDragging) return
        dragFraction = (dx / drawerWidthPx).coerceIn(0f, 1f)
    }

    fun endDragOpen(dx: Float, velocityX: Float) {
        val frac = (dx / drawerWidthPx).coerceIn(0f, 1f)
        isDragging = false
        val shouldOpen = frac > 0.28f || velocityX > 480f
        if (shouldOpen) {
            drawerTarget = 1f
            isSheetVisible = true
        } else {
            drawerTarget = 0f
        }
    }

    private fun ensureAttached(activity: AppCompatActivity, decorView: ViewGroup) {
        cachedComposeView?.let { oldView ->
            (oldView.parent as? ViewGroup)?.removeView(oldView)
        }
        activeActivityRef = java.lang.ref.WeakReference(activity)

        val cv = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
            setContent {
                val params = currentParams
                val visible = isSheetVisible && params != null && activeActivityRef?.get() === activity
                if (visible && params != null) {
                    val isDark = com.shuaib.classmate.utils.ThemeColors.isDark(activity)
                    val colorScheme = if (isDark) {
                        darkColorScheme(
                            surface = colorResource(R.color.cm_surface),
                            onSurface = colorResource(R.color.cm_text_primary),
                            surfaceVariant = colorResource(R.color.cm_surface_elevated),
                            onSurfaceVariant = colorResource(R.color.cm_text_secondary),
                            background = colorResource(R.color.cm_bg),
                            onBackground = colorResource(R.color.cm_text_primary),
                            primary = colorResource(R.color.cm_primary)
                        )
                    } else {
                        lightColorScheme(
                            surface = colorResource(R.color.cm_surface),
                            onSurface = colorResource(R.color.cm_text_primary),
                            surfaceVariant = colorResource(R.color.cm_surface_light),
                            onSurfaceVariant = colorResource(R.color.cm_text_secondary),
                            background = colorResource(R.color.cm_bg),
                            onBackground = colorResource(R.color.cm_text_primary),
                            primary = colorResource(R.color.cm_primary)
                        )
                    }
                    MaterialTheme(colorScheme = colorScheme) {
                        ClassMateHamburgerModalSheet(
                            activity = params.activity,
                            scope = params.scope,
                            batchId = params.batchId,
                            batchLabel = params.batchLabel,
                            profile = params.profile,
                            onDismiss = {
                                isSheetVisible = false
                                val nextAction = pendingAction
                                pendingAction = null
                                if (nextAction != null) {
                                    params.activity.window.decorView.post {
                                        if (!params.activity.isFinishing && !params.activity.isDestroyed) {
                                            nextAction.invoke()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
        cachedComposeView = cv
        decorView.addView(cv)
    }

    fun show(
        activity: AppCompatActivity,
        scope: CoroutineScope,
        batchId: () -> String,
        batchLabel: () -> String,
        profile: () -> JSONObject
    ) {
        val decorView = activity.window.decorView as? ViewGroup ?: return
        if (cachedComposeView == null || activeActivityRef?.get() !== activity) {
            ensureAttached(activity, decorView)
        }
        val density = activity.resources.displayMetrics.density
        val widthDp = activity.resources.configuration.screenWidthDp
        drawerWidthPx = (widthDp * 0.84f).coerceAtMost(332f) * density
        currentParams = SheetParams(activity, scope, batchId, batchLabel, profile)
        isDragging = false
        drawerTarget = 1f
        isSheetVisible = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClassMateHamburgerModalSheet(
    activity: AppCompatActivity,
    scope: CoroutineScope,
    batchId: () -> String,
    batchLabel: () -> String,
    profile: () -> JSONObject,
    onDismiss: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val animatedProgress = remember { androidx.compose.animation.core.Animatable(0f) }

    // Drive GPU-accelerated progress from live finger drag OR ultra-fast Telegram tween
    LaunchedEffect(ClassMateHamburgerSheet.isDragging, ClassMateHamburgerSheet.drawerTarget, ClassMateHamburgerSheet.dragFraction) {
        if (ClassMateHamburgerSheet.isDragging) {
            animatedProgress.snapTo(ClassMateHamburgerSheet.dragFraction)
        } else {
            val opening = ClassMateHamburgerSheet.drawerTarget >= 0.5f
            animatedProgress.animateTo(
                targetValue = ClassMateHamburgerSheet.drawerTarget,
                animationSpec = tween(
                    durationMillis = if (opening) 155 else 125,
                    easing = if (opening) {
                        com.shuaib.classmate.ui.design.TelegramMotionTokens.EaseOutQuint
                    } else {
                        com.shuaib.classmate.ui.design.TelegramMotionTokens.EaseOutQuart
                    }
                )
            )
            if (ClassMateHamburgerSheet.drawerTarget == 0f && !ClassMateHamburgerSheet.isDragging) {
                onDismiss()
            }
        }
    }

    fun hideDrawer(afterHide: (() -> Unit)? = null) {
        ClassMateHamburgerSheet.isDragging = false
        ClassMateHamburgerSheet.drawerTarget = 0f
        coroutineScope.launch {
            animatedProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = 120,
                    easing = com.shuaib.classmate.ui.design.TelegramMotionTokens.EaseOutQuart
                )
            )
            onDismiss()
            afterHide?.invoke()
        }
    }

    BackHandler(enabled = ClassMateHamburgerSheet.drawerTarget > 0.5f || animatedProgress.value > 0.1f) {
        hideDrawer()
    }

    val p = remember(ClassMateHamburgerSheet.currentParams) { profile() }
    val fullName = remember(p) { p.optString("full_name").trim().ifBlank { "ClassMate User" } }
    val studentId = remember(p) { p.optString("student_id").trim() }
    val role = remember(p) { p.optString("role") }
    val isServerOwner = remember(p) { p.optBoolean("is_server_owner") }
    val isCr = remember(p) { p.optBoolean("is_cr") }
    val isTeacher = role == "teacher"
    val instShort = remember(p) { com.shuaib.classmate.activities.ClassMateAcademicCache.institutionShortName(activity) }
    val instName = remember(p) { com.shuaib.classmate.activities.ClassMateAcademicCache.institutionName(activity) }
    val hasTransit = remember(p) { com.shuaib.classmate.activities.ClassMateAcademicCache.hasBusTransit(activity) }
    val currentBatch = remember(batchLabel) { batchLabel().ifBlank { instShort } }
    val avatarUrl = remember(p) {
        val fromProfile = p.optString("avatar_url").takeUnless { it.isBlank() || it.equals("null", true) }
            ?: p.optString("photo_url").takeUnless { it.isBlank() || it.equals("null", true) }
            ?: p.optString("photoUrl").takeUnless { it.isBlank() || it.equals("null", true) }
            ?: p.optString("picture").takeUnless { it.isBlank() || it.equals("null", true) }
        fromProfile
            ?: GoogleSignIn.getLastSignedInAccount(activity)?.photoUrl?.toString()?.takeUnless { it.isBlank() }
            ?: FirebaseAuth.getInstance().currentUser?.photoUrl?.toString()?.takeUnless { it.isBlank() }
    }

    val jakartaBold = JakartaBold
    val jakartaExtraBold = JakartaExtraBold

    val configuration = LocalConfiguration.current
    val drawerWidth = (configuration.screenWidthDp.dp * 0.84f).coerceAtMost(332.dp)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val panelWidthPx = with(density) { drawerWidth.toPx() }

    val isDark = com.shuaib.classmate.utils.ThemeColors.isDark(activity)
    val sheetSurface = if (isDark) colorResource(R.color.cm_bg) else colorResource(R.color.cm_bg_secondary)
    val sectionCardColor = if (isDark) colorResource(R.color.cm_surface_elevated) else colorResource(R.color.cm_surface)
    val view = LocalView.current

    Box(modifier = Modifier.fillMaxSize()) {
        // GPU-accelerated dimmed backdrop scrim synced 1:1 to drawer progress
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (animatedProgress.value * 0.48f).coerceIn(0f, 0.48f) }
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    hideDrawer()
                }
        )

        // GPU-accelerated Left Sidebar Drawer Panel (60/120fps finger tracking, zero layout pass)
        Surface(
            modifier = Modifier
                .width(drawerWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = -(1f - animatedProgress.value) * panelWidthPx
                }
                .pointerInput(panelWidthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            ClassMateHamburgerSheet.isDragging = true
                            ClassMateHamburgerSheet.dragFraction = animatedProgress.value
                        },
                        onDragEnd = {
                            val current = animatedProgress.value
                            ClassMateHamburgerSheet.isDragging = false
                            if (current < 0.72f) {
                                hideDrawer()
                            } else {
                                ClassMateHamburgerSheet.drawerTarget = 1f
                            }
                        },
                        onDragCancel = {
                            ClassMateHamburgerSheet.isDragging = false
                            ClassMateHamburgerSheet.drawerTarget = if (animatedProgress.value >= 0.5f) 1f else 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            val next = (ClassMateHamburgerSheet.dragFraction + dragAmount / panelWidthPx).coerceIn(0f, 1f)
                            ClassMateHamburgerSheet.dragFraction = next
                            coroutineScope.launch { animatedProgress.snapTo(next) }
                        }
                    )
                },
            shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
            color = sheetSurface,
            contentColor = colorResource(R.color.cm_text_primary),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            border = androidx.compose.foundation.BorderStroke(
                width = 0.6.dp,
                color = colorResource(R.color.cm_border).copy(alpha = if (isDark) 0.5f else 0.35f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
            ) {
                    Spacer(modifier = Modifier.height(10.dp))

                    // Header Row: Brand Title with Logo + Close Button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_classmate_splash_logo),
                                contentDescription = "ClassMate Logo",
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "classmate",
                                fontFamily = jakartaExtraBold,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = colorResource(R.color.cm_text_primary)
                            )
                            Text(
                                text = ".",
                                fontFamily = jakartaExtraBold,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = colorResource(R.color.cm_primary)
                            )
                        }

                        IconButton(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                hideDrawer()
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .tgBounceOnTouch(pressedScale = 0.88f)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Close drawer",
                                tint = colorResource(R.color.cm_text_secondary),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // User Profile Card
                    DrawerProfileCard(
                        fullName = fullName,
                        studentId = studentId,
                        currentBatch = currentBatch,
                        isServerOwner = isServerOwner,
                        isTeacher = isTeacher,
                        isCr = isCr,
                        avatarUrl = avatarUrl,
                        jakartaBold = jakartaBold,
                        isDark = isDark
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Menu List — Telegram-style grouped sections with inset hairline dividers & spring press feedback
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        fun dismissAndRun(action: () -> Unit) {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            ClassMateHamburgerSheet.pendingAction = action
                            hideDrawer()
                        }

                val canManageAttendance = role in setOf("admin", "teacher") || isServerOwner || isCr

                Spacer(modifier = Modifier.height(0.dp))

                // SECTION 1: STUDY & EXAMS (highest priority — right at the top!)
                TgGroupedSection(
                    header = "Study & Exams",
                    containerColor = sectionCardColor
                ) {
                    TgDrawerRow(
                        title = "CSE Archive",
                        subtitle = "Batch-wise notes & shared files",
                        iconRes = R.drawable.ic_academic_cap,
                        iconTint = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7),
                        isDark = isDark,
                        showDivider = true,
                        onClick = {
                            dismissAndRun {
                                val intent = Intent(activity, ClassMateArchiveActivity::class.java).apply {
                                    putExtra(ClassMateArchiveActivity.EXTRA_MODE, ClassMateArchiveActivity.MODE_ARCHIVE)
                                    putExtra(ClassMateArchiveActivity.EXTRA_ROLE, role)
                                    putExtra(ClassMateArchiveActivity.EXTRA_IS_OWNER, isServerOwner)
                                    putExtra(ClassMateArchiveActivity.EXTRA_IS_CR, isCr)
                                    putExtra(ClassMateArchiveActivity.EXTRA_BATCH_ID, batchId())
                                }
                                activity.startActivity(intent)
                            }
                        }
                    )

                    TgDrawerRow(
                        title = "Question Bank",
                        subtitle = "Previous CT & semester final papers",
                        iconRes = R.drawable.ic_info,
                        iconTint = if (isDark) Color(0xFFC084FC) else Color(0xFF7C3AED),
                        isDark = isDark,
                        showDivider = true,
                        onClick = {
                            dismissAndRun {
                                val intent = Intent(activity, ClassMateArchiveActivity::class.java).apply {
                                    putExtra(ClassMateArchiveActivity.EXTRA_MODE, ClassMateArchiveActivity.MODE_QUESTIONS)
                                    putExtra(ClassMateArchiveActivity.EXTRA_ROLE, role)
                                    putExtra(ClassMateArchiveActivity.EXTRA_IS_OWNER, isServerOwner)
                                    putExtra(ClassMateArchiveActivity.EXTRA_IS_CR, isCr)
                                    putExtra(ClassMateArchiveActivity.EXTRA_BATCH_ID, batchId())
                                }
                                activity.startActivity(intent)
                            }
                        }
                    )

                    TgDrawerRow(
                        title = "Teachers Directory",
                        subtitle = "Faculty contacts & assigned courses",
                        iconRes = R.drawable.ic_academic_cap,
                        iconTint = if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED),
                        isDark = isDark,
                        showDivider = false,
                        onClick = {
                            dismissAndRun {
                                ClassMateTeachersDialog.show(
                                    context = activity,
                                    scope = scope,
                                    batchId = batchId(),
                                    batchLabel = batchLabel(),
                                    profile = profile()
                                )
                            }
                        }
                    )
                }

                // SECTION 2: MY BATCH
                TgGroupedSection(
                    header = "My Batch",
                    containerColor = sectionCardColor
                ) {
                    TgDrawerRow(
                        title = "Batchmates",
                        subtitle = "Student roster, rolls & contact info",
                        iconRes = R.drawable.ic_batch_friends,
                        iconTint = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0D9488),
                        isDark = isDark,
                        showDivider = true,
                        onClick = {
                            dismissAndRun {
                                val intent = Intent(activity, ClassMateBatchActivity::class.java).apply {
                                    putExtra("EXTRA_BATCH_ID", batchId())
                                    putExtra("EXTRA_BATCH_LABEL", batchLabel())
                                    putExtra("EXTRA_ROLE", role)
                                }
                                activity.startActivity(intent)
                            }
                        }
                    )

                    TgDrawerRow(
                        title = "Student Fund",
                        subtitle = "Treasury balance, collections & expenses",
                        iconRes = R.drawable.ic_fund_wallet,
                        iconTint = if (isDark) Color(0xFFFB923C) else Color(0xFFEA580C),
                        isDark = isDark,
                        showDivider = canManageAttendance,
                        onClick = {
                            dismissAndRun {
                                val intent = Intent(activity, ClassMateBatchFundActivity::class.java).apply {
                                    putExtra("batch_id", batchId())
                                    putExtra("batch_label", batchLabel())
                                }
                                activity.startActivity(intent)
                            }
                        }
                    )

                    if (canManageAttendance) {
                        TgDrawerRow(
                            title = "Manage Attendance",
                            subtitle = "Start sessions, rosters & RFID cards",
                            iconRes = R.drawable.ic_rfid_signal,
                            iconTint = if (isDark) Color(0xFF34D399) else Color(0xFF059669),
                            isDark = isDark,
                            showDivider = false,
                            onClick = {
                                dismissAndRun {
                                    val intent = Intent(activity, ClassMateAdminAttendanceActivity::class.java).apply {
                                        putExtra("EXTRA_BATCH_ID", batchId())
                                        putExtra("EXTRA_BATCH_LABEL", batchLabel())
                                    }
                                    activity.startActivity(intent)
                                }
                            }
                        )
                    }
                }

                // SECTION 3: CAMPUS & QUICK TOOLS
                TgGroupedSection(
                    header = "Campus & Quick Tools",
                    containerColor = sectionCardColor
                ) {
                    if (hasTransit) {
                        TgDrawerRow(
                            title = "$instShort Bus Transit",
                            subtitle = "Live bus radar, schedule & routes",
                            iconRes = R.drawable.ic_bus_filled,
                            iconTint = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB),
                            isDark = isDark,
                            showDivider = true,
                            onClick = {
                                dismissAndRun {
                                    val intent = Intent(activity, ClassMateTransitActivity::class.java).apply {
                                        putExtra("EXTRA_BATCH_ID", batchId())
                                        putExtra("EXTRA_ROLE", role)
                                    }
                                    activity.startActivity(intent)
                                }
                            }
                        )
                    }

                    TgDrawerRow(
                        title = "Export Class Routine",
                        subtitle = "Share weekly routine via WhatsApp",
                        iconRes = R.drawable.ic_share_outline,
                        iconTint = if (isDark) Color(0xFF818CF8) else Color(0xFF4338CA),
                        isDark = isDark,
                        showDivider = true,
                        onClick = {
                            dismissAndRun {
                                ClassMateRoutineExporter.exportRoutine(
                                    context = activity,
                                    accountId = p.optString("id"),
                                    batchId = batchId(),
                                    batchLabel = batchLabel()
                                )
                            }
                        }
                    )

                    TgDrawerRow(
                        title = "Blood Donor Directory",
                        subtitle = "Campus emergency blood donors",
                        iconRes = R.drawable.ic_blood_drop,
                        iconTint = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
                        isDark = isDark,
                        showDivider = true,
                        onClick = {
                            dismissAndRun {
                                val intent = Intent(activity, ClassMateBloodActivity::class.java).apply {
                                    putExtra("batch_id", batchId())
                                }
                                activity.startActivity(intent)
                            }
                        }
                    )

                    TgDrawerRow(
                        title = "Emergency Hotlines",
                        subtitle = "Proctor, Medical Center & Ambulance",
                        iconRes = R.drawable.ic_phone,
                        iconTint = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706),
                        isDark = isDark,
                        showDivider = false,
                        onClick = {
                            dismissAndRun {
                                ClassMateEmergencyDialog.show(activity)
                            }
                        }
                    )
                }

                // Footer Credits
                Text(
                    text = "ClassMate\nDeveloped by Mohammad Shoaib-Ud-Dowla",
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 15.sp, fontSize = 10.5.sp,
                    color = colorResource(R.color.cm_text_muted),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 6.dp)
                )

                Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun DrawerProfileCard(
    fullName: String,
    studentId: String,
    currentBatch: String,
    isServerOwner: Boolean,
    isTeacher: Boolean,
    isCr: Boolean,
    avatarUrl: String?,
    jakartaBold: FontFamily,
    isDark: Boolean
) {
    val cardBg = if (isDark) colorResource(R.color.cm_surface_elevated) else colorResource(R.color.cm_surface)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .tgBounceOnTouch(pressedScale = 0.985f),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                },
                update = { imageView ->
                    val url = avatarUrl
                    if (!url.isNullOrBlank()) {
                        Glide.with(imageView.context)
                            .load(url)
                            .circleCrop()
                            .placeholder(R.drawable.bg_circle_avatar_placeholder)
                            .error(R.drawable.bg_circle_avatar_placeholder)
                            .into(imageView)
                    } else {
                        imageView.setImageResource(R.drawable.bg_circle_avatar_placeholder)
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    text = fullName,
                    fontFamily = jakartaBold,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorResource(R.color.cm_text_primary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (studentId.isNotBlank()) "$studentId · $currentBatch" else currentBatch,
                    fontSize = 12.sp,
                    color = colorResource(R.color.cm_text_secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            val (badgeText, badgeColor, badgeBg) = when {
                isServerOwner -> Triple("Admin", Color(0xFFFB923C), Color(0xFFFB923C).copy(alpha = if (isDark) 0.20f else 0.12f))
                isTeacher -> Triple("Faculty", Color(0xFF60A5FA), Color(0xFF60A5FA).copy(alpha = if (isDark) 0.20f else 0.12f))
                isCr -> Triple("CR", Color(0xFFA78BFA), Color(0xFFA78BFA).copy(alpha = if (isDark) 0.20f else 0.12f))
                else -> Triple("Student", Color(0xFF4ADE80), Color(0xFF4ADE80).copy(alpha = if (isDark) 0.20f else 0.12f))
            }

            Box(
                modifier = Modifier
                    .wrapContentWidth()
                    .background(color = badgeBg, shape = RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = badgeText,
                    fontFamily = jakartaBold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor
                )
            }
        }
    }
}

@Composable
private fun TgDrawerRow(
    title: String,
    subtitle: String,
    iconRes: Int,
    iconTint: Color,
    isDark: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    TgCellRow(
        title = title,
        subtitle = subtitle,
        showDivider = showDivider,
        dividerStartIndent = 64.dp,
        enableHaptic = false, // dismissAndRun handles haptic on selection
        onClick = onClick,
        leading = {
            TgIconBadge(
                backgroundColor = iconTint.copy(alpha = if (isDark) 0.20f else 0.12f),
                size = 36.dp,
                cornerRadius = 10.dp
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        trailing = {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colorResource(R.color.cm_text_muted).copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
        }
    )
}
