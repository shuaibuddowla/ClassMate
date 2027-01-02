package com.shuaib.classmate.ui.notice

import android.net.Uri
import android.content.Context
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.design.TelegramMotionTokens
import com.shuaib.classmate.ui.design.TgPalette

data class InlineNoticeAttachmentDraft(
    val id: String,
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isImage: Boolean
)

data class InlineCourseOption(
    val offeringId: String,
    val label: String
)

private val POLL_DURATION_OPTIONS = listOf(
    "1 hour" to 1,
    "6 hours" to 6,
    "12 hours" to 12,
    "24 hours" to 24,
    "2 days" to 48,
    "3 days (default)" to 72,
    "7 days" to 168,
    "No expiration" to null
)

/**
 * Fully independent Telegram `ChatActivityEnterView`-style integrated Notices message box.
 *
 * - Lifts smoothly with the keyboard via `imePadding()` / `WindowInsets.isImeVisible`
 * - Zero dependency on `ClassMatePublishActivity` / `PostNoticeScreen`
 * - Inline photo/file preview chips above the input capsule
 * - Attach sheet: Photo, File (PDF/DOCX/etc.), Poll (with expiry dropdown), Post Class Cancellation (course + Today/Tomorrow)
 * - Voice button is strictly for voice-to-text transcription
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoticeIntegratedComposer(
    visible: Boolean,
    messageText: String,
    onMessageChange: (String) -> Unit,
    attachments: List<InlineNoticeAttachmentDraft>,
    onRemoveAttachment: (String) -> Unit,
    uploadStatusText: String,
    voiceState: VoiceRecordingState,
    voiceTimerText: String,
    voiceAmplitude: Float,
    isSubmitting: Boolean,
    availableCourses: List<InlineCourseOption>,
    onLoadCoursesRequested: () -> Unit,
    onSendNotice: () -> Unit,
    onVoiceClick: () -> Unit,
    onAttachPhoto: () -> Unit,
    onAttachFile: () -> Unit,
    onAddCourseMaterial: () -> Unit = {},
    onPostAssessment: () -> Unit = {},
    triggerQuickPollSheet: Boolean = false,
    onQuickPollSheetOpened: () -> Unit = {},
    triggerCancelClassSheet: Boolean = false,
    onCancelClassSheetOpened: () -> Unit = {},
    onPanelOpenChange: (Boolean) -> Unit = {},
    onSubmitQuickPoll: (question: String, options: List<String>, isMulti: Boolean, isAnon: Boolean, durationHours: Int?) -> Unit,
    onSubmitCancellation: (courseOfferingId: String, dateOption: String) -> Unit,
    isDark: Boolean = isSystemInDarkTheme(),
    modifier: Modifier = Modifier
) {
    val accent = TgPalette.primary
    val surfaceColor = TgPalette.surface
    val textPrimary = TgPalette.textPrimary
    val textMuted = TgPalette.textMuted
    val borderColor = if (isDark) Color(0x2EFFFFFF) else Color(0x1C0F172A)
    val accentRed = Color(0xFFEF4444)

    val hasContent = messageText.isNotBlank() || attachments.isNotEmpty()
    val isRecording = voiceState == VoiceRecordingState.RECORDING
    val isTranscribing = voiceState == VoiceRecordingState.TRANSCRIBING
    val imeOpen = WindowInsets.isImeVisible
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val localView = LocalView.current
    val prefs = remember(context) { context.getSharedPreferences("classmate_composer_prefs", Context.MODE_PRIVATE) }

    // Static per-device keyboard height cached once (zero frame-by-frame recomposition!)
    val fallbackKbDp = remember(config.screenHeightDp) { (config.screenHeightDp * 0.34f).coerceIn(240f, 340f) }
    var savedKeyboardHeightDp by remember {
        mutableFloatStateOf(prefs.getFloat("keyboard_height_dp", fallbackKbDp).coerceIn(220f, 440f))
    }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showQuickPollSheet by remember { mutableStateOf(false) }
    var showCancelClassSheet by remember { mutableStateOf(false) }
    LaunchedEffect(triggerQuickPollSheet) {
        if (triggerQuickPollSheet) {
            showAttachSheet = false
            onPanelOpenChange(false)
            showQuickPollSheet = true
            onQuickPollSheetOpened()
        }
    }
    LaunchedEffect(triggerCancelClassSheet) {
        if (triggerCancelClassSheet) {
            showAttachSheet = false
            onPanelOpenChange(false)
            onLoadCoursesRequested()
            showCancelClassSheet = true
            onCancelClassSheetOpened()
        }
    }
    val plusRotation by animateFloatAsState(
        targetValue = if (showAttachSheet) 45f else 0f,
        animationSpec = tween(180, easing = TelegramMotionTokens.EaseOutQuint),
        label = "composerPlusRotate"
    )

    val inputScrollState = rememberScrollState()
    LaunchedEffect(messageText, isRecording, isTranscribing) {
        if ((isRecording || isTranscribing) && inputScrollState.maxValue > 0) {
            inputScrollState.animateScrollTo(inputScrollState.maxValue)
        }
    }

    BackHandler(enabled = visible && showAttachSheet) {
        showAttachSheet = false
        onPanelOpenChange(false)
    }

    val inputStyle = remember(isDark, isTranscribing) {
        TextStyle(
            fontSize = 15.sp,
            fontFamily = FontFamily.Default,
            color = if (isTranscribing) textMuted else textPrimary,
            lineHeight = 21.sp
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(TelegramMotionTokens.DURATION_STANDARD, easing = TelegramMotionTokens.EaseOutQuint),
            initialOffsetY = { it / 2 }
        ) + fadeIn(tween(TelegramMotionTokens.DURATION_FAST, easing = TelegramMotionTokens.EaseOutQuart)) +
            scaleIn(
                animationSpec = tween(TelegramMotionTokens.DURATION_STANDARD, easing = TelegramMotionTokens.EaseOutQuint),
                initialScale = 0.96f
            ),
        exit = slideOutVertically(
            animationSpec = tween(TelegramMotionTokens.DURATION_FAST, easing = TelegramMotionTokens.EaseOutQuart),
            targetOffsetY = { it / 2 }
        ) + fadeOut(tween(TelegramMotionTokens.DURATION_INSTANT, easing = TelegramMotionTokens.EaseOutQuart)) +
            scaleOut(
                animationSpec = tween(TelegramMotionTokens.DURATION_FAST, easing = TelegramMotionTokens.EaseOutQuart),
                targetScale = 0.96f
            ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (imeOpen && !showAttachSheet) Modifier else Modifier.navigationBarsPadding())
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    bottom = if (showAttachSheet) 0.dp else if (imeOpen) 6.dp else 72.dp,
                    top = 4.dp
                )
        ) {
            // Optional upload status chip (visible even while composer stays unlocked for next notice)
            if (uploadStatusText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = surfaceColor,
                    border = BorderStroke(0.8.dp, borderColor),
                    modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = accent,
                            strokeWidth = 1.8.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(uploadStatusText, fontSize = 11.5.sp, color = textPrimary)
                    }
                }
            }

            val imageAttachments = attachments.filter { it.isImage }
            val fileAttachments = attachments.filter { !it.isImage }

            // Selected FILE chips: Telegram-compact cards (max 168dp wide) so multiple selected files are ALWAYS visible side-by-side
            if (fileAttachments.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 6.dp, start = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    fileAttachments.forEach { att ->
                        val ext = att.name.substringAfterLast('.', "").uppercase().takeIf { it.length in 2..4 } ?: "FILE"
                        val badgeColor = when (ext) {
                            "PDF" -> Color(0xFFDC2626)
                            "DOC", "DOCX", "TXT", "RTF" -> Color(0xFF2563EB)
                            "PPT", "PPTX" -> Color(0xFFEA580C)
                            "XLS", "XLSX", "CSV" -> Color(0xFF059669)
                            "ZIP", "RAR", "7Z" -> Color(0xFFD97706)
                            else -> accent
                        }
                        val sizeText = when {
                            att.sizeBytes >= 1024L * 1024L -> String.format(java.util.Locale.ENGLISH, "%.1f MB", att.sizeBytes / (1024.0 * 1024.0))
                            att.sizeBytes > 0L -> "${(att.sizeBytes / 1024L).coerceAtLeast(1L)} KB"
                            else -> ext
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = surfaceColor,
                            border = BorderStroke(0.8.dp, borderColor),
                            modifier = Modifier.widthIn(min = 128.dp, max = 168.dp)
                        ) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .padding(start = 8.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(badgeColor.copy(alpha = if (isDark) 0.22f else 0.12f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = ext,
                                            color = badgeColor,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(7.dp))
                                    Column(modifier = Modifier.weight(1f, fill = false)) {
                                        Text(
                                            text = att.name,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$ext · $sizeText",
                                            fontSize = 10.sp,
                                            color = textMuted,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .clickable { onRemoveAttachment(att.id) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = "Remove",
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Main unified full-width composer card (text spans 100% width above toolbar row — zero narrow wrapping)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = surfaceColor,
                border = BorderStroke(
                    width = if (isRecording || hasContent) 1.2.dp else 0.8.dp,
                    color = when {
                        isRecording -> accentRed.copy(alpha = 0.7f)
                        isTranscribing -> accent.copy(alpha = 0.65f)
                        hasContent -> accent.copy(alpha = 0.45f)
                        else -> borderColor
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (isDark) 8.dp else 5.dp,
                        shape = RoundedCornerShape(24.dp),
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.4f else 0.1f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.12f)
                    )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Selected IMAGES appear INSIDE the top of the message box
                    if (imageAttachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            imageAttachments.forEach { att ->
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(0.7.dp, borderColor, RoundedCornerShape(12.dp))
                                ) {
                                    AndroidView(
                                        factory = { ctx ->
                                            ImageView(ctx).apply {
                                                scaleType = ImageView.ScaleType.CENTER_CROP
                                            }
                                        },
                                        update = { iv ->
                                            Glide.with(iv.context).load(att.uri).into(iv)
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .clickable { onRemoveAttachment(att.id) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_close),
                                            contentDescription = "Remove photo",
                                            tint = Color.White,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Row 1: FULL-WIDTH input field (ALWAYS stays visible so live voice transcription streams right inside!)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = if (imageAttachments.isNotEmpty()) 8.dp else 13.dp,
                                bottom = 4.dp
                            ),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = messageText,
                            onValueChange = onMessageChange,
                            textStyle = inputStyle,
                            cursorBrush = SolidColor(accent),
                            enabled = !isSubmitting && !isRecording && !isTranscribing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 24.dp, max = 180.dp)
                                .verticalScroll(inputScrollState)
                                .onFocusChanged { state ->
                                    if (state.isFocused && showAttachSheet) {
                                        showAttachSheet = false
                                        onPanelOpenChange(false)
                                    }
                                },
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (messageText.isEmpty()) {
                                        Text(
                                            text = when {
                                                isRecording -> "Listening… speak now"
                                                isTranscribing -> "Polishing with ClassMate AI…"
                                                attachments.isNotEmpty() -> "Add a caption…"
                                                else -> "Post a notice…"
                                            },
                                            color = if (isRecording) accentRed.copy(alpha = 0.85f)
                                            else if (isTranscribing) accent
                                            else textMuted,
                                            fontSize = 15.sp,
                                            lineHeight = 21.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                    }

                    // Row 2: Dedicated bottom toolbar (+ on left, Photo / File / Mic / Send on right)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left '+' More Actions toggle (replaces keyboard area inline — rotates to '×' when open)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (showAttachSheet) accent.copy(alpha = if (isDark) 0.22f else 0.12f)
                                    else Color.Transparent
                                )
                                .clickable(enabled = !isSubmitting && !isRecording) {
                                    if (showAttachSheet) {
                                        showAttachSheet = false
                                        onPanelOpenChange(false)
                                    } else {
                                        val rootInsets = ViewCompat.getRootWindowInsets(localView)
                                        val imePx = rootInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                                        val navPx = rootInsets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
                                        val kbDp = with(density) { (imePx - navPx).coerceAtLeast(0).toDp().value }
                                        if (kbDp >= 140f) {
                                            val clamped = kbDp.coerceIn(220f, 440f)
                                            savedKeyboardHeightDp = clamped
                                            prefs.edit().putFloat("keyboard_height_dp", clamped).apply()
                                        }
                                        onLoadCoursesRequested()
                                        showAttachSheet = true
                                        onPanelOpenChange(true)
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_composer_plus),
                                contentDescription = if (showAttachSheet) "Close actions" else "More actions",
                                tint = if (showAttachSheet) accent else textMuted,
                                modifier = Modifier
                                    .size(22.dp)
                                    .rotate(plusRotation)
                            )
                        }

                        if (messageText.isNotBlank() && !isRecording && !isTranscribing) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = accent.copy(alpha = if (isDark) 0.16f else 0.10f)
                            ) {
                                Text(
                                    text = "Draft saved",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        if (isRecording) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                GlowingRecordingDot(dotColor = accentRed)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = voiceTimerText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accentRed
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                PremiumVoiceRecordingWaveform(
                                    amplitude = voiceAmplitude,
                                    barCount = 12,
                                    accentColor = accentRed
                                )
                            }
                        } else if (isTranscribing) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    color = accent,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Polishing…",
                                    fontSize = 12.sp,
                                    color = accent,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        if (!isRecording && !isTranscribing) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSubmitting) { onAttachPhoto() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_image),
                                    contentDescription = "Attach photos",
                                    tint = textMuted,
                                    modifier = Modifier.size(20.5.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSubmitting) { onAttachFile() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_paperclip),
                                    contentDescription = "Attach files",
                                    tint = textMuted,
                                    modifier = Modifier.size(20.5.dp)
                                )
                            }
                        }
                        if (hasContent && !isRecording && !isTranscribing) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSubmitting) { onVoiceClick() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_mic),
                                    contentDescription = "Voice dictate",
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        // Morphing circular Mic <-> Send button neatly inside the unified container
                        val sendBg = if (isRecording) accentRed else accent
                        val sendFg = if (isRecording) Color.White else {
                            val lum = 0.299f * sendBg.red + 0.587f * sendBg.green + 0.114f * sendBg.blue
                            if (lum > 0.58f) Color(0xFF09090B) else Color.White
                        }
                        Surface(
                            onClick = {
                                when {
                                    isSubmitting || isTranscribing -> Unit
                                    isRecording -> onVoiceClick()
                                    hasContent -> onSendNotice()
                                    else -> onVoiceClick()
                                }
                            },
                            shape = CircleShape,
                            color = sendBg,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = sendFg,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    AnimatedContent(
                                        targetState = when {
                                            isRecording -> 2
                                            hasContent -> 1
                                            else -> 0
                                        },
                                        transitionSpec = {
                                            (scaleIn(
                                                tween(180, easing = TelegramMotionTokens.EaseOutQuint),
                                                initialScale = 0.25f
                                            ) + fadeIn(tween(150))) togetherWith
                                                (scaleOut(
                                                    tween(140, easing = TelegramMotionTokens.EaseOutQuart),
                                                    targetScale = 0.25f
                                                ) + fadeOut(tween(120)))
                                        },
                                        label = "tgMicSendMorph"
                                    ) { mode ->
                                        when (mode) {
                                            2 -> Icon(
                                                painter = painterResource(R.drawable.ic_composer_stop),
                                                contentDescription = "Stop recording",
                                                tint = sendFg,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            1 -> Icon(
                                                painter = painterResource(R.drawable.ic_composer_send),
                                                contentDescription = "Send notice",
                                                tint = sendFg,
                                                modifier = Modifier
                                                    .padding(end = 1.dp, top = 0.5.dp)
                                                    .size(19.dp)
                                            )
                                            else -> Icon(
                                                painter = painterResource(R.drawable.ic_composer_mic),
                                                contentDescription = "Voice to text",
                                                tint = sendFg,
                                                modifier = Modifier.size(19.5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Inline Messenger-style action panel (reuses static measured keyboard height — zero lag)
            if (showAttachSheet) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = surfaceColor,
                    border = BorderStroke(0.8.dp, borderColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(savedKeyboardHeightDp.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Row 1: 3 evenly spaced tiles
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                ComposerActionTile(
                                    label = "Create Poll",
                                    iconRes = R.drawable.ic_composer_poll,
                                    tint = Color(0xFF059669),
                                    containerColor = Color(0xFF059669).copy(alpha = if (isDark) 0.20f else 0.11f),
                                    textColor = textPrimary,
                                    onClick = {
                                        showAttachSheet = false
                                        onPanelOpenChange(false)
                                        showQuickPollSheet = true
                                    }
                                )
                            }
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                ComposerActionTile(
                                    label = "Cancel Class",
                                    iconRes = R.drawable.ic_notice,
                                    tint = Color(0xFFDC2626),
                                    containerColor = Color(0xFFDC2626).copy(alpha = if (isDark) 0.20f else 0.11f),
                                    textColor = textPrimary,
                                    onClick = {
                                        showAttachSheet = false
                                        onPanelOpenChange(false)
                                        onLoadCoursesRequested()
                                        showCancelClassSheet = true
                                    }
                                )
                            }
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                ComposerActionTile(
                                    label = "Course\nMaterials",
                                    iconRes = R.drawable.ic_composer_material,
                                    tint = Color(0xFF4F46E5),
                                    containerColor = Color(0xFF4F46E5).copy(alpha = if (isDark) 0.22f else 0.11f),
                                    textColor = textPrimary,
                                    onClick = {
                                        showAttachSheet = false
                                        onPanelOpenChange(false)
                                        onAddCourseMaterial()
                                    }
                                )
                            }
                        }

                        // Row 2: Tests cleanly aligned in column 1 (same 3-column grid width)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                ComposerActionTile(
                                    label = "Tests",
                                    iconRes = R.drawable.ic_upcoming,
                                    tint = Color(0xFFD97706),
                                    containerColor = Color(0xFFD97706).copy(alpha = if (isDark) 0.22f else 0.11f),
                                    textColor = textPrimary,
                                    onClick = {
                                        showAttachSheet = false
                                        onPanelOpenChange(false)
                                        onPostAssessment()
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    // Independent Quick Poll Sheet (WITH Poll Expiry Duration dropdown)
    if (showQuickPollSheet) {
        var question by remember { mutableStateOf("") }
        val options = remember { mutableStateListOf("", "") }
        var isMulti by remember { mutableStateOf(false) }
        var isAnon by remember { mutableStateOf(false) }
        var selectedDurationIndex by remember { mutableStateOf(5) } // "3 days (default)"
        var durationMenuOpen by remember { mutableStateOf(false) }
        val pollSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { showQuickPollSheet = false },
            sheetState = pollSheetState,
            containerColor = surfaceColor,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "Create Poll",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                OutlinedTextField(
                    value = question,
                    onValueChange = { if (it.length <= 500) question = it },
                    label = { Text("Poll Question") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))

                options.forEachIndexed { idx, opt ->
                    OutlinedTextField(
                        value = opt,
                        onValueChange = { options[idx] = it },
                        label = { Text("Option ${idx + 1}") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    )
                }

                if (options.size < 10) {
                    TextButton(onClick = { options.add("") }) {
                        Text("+ Add option", color = accent, fontWeight = FontWeight.SemiBold)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = isMulti,
                        onCheckedChange = { isMulti = it },
                        colors = CheckboxDefaults.colors(checkedColor = accent)
                    )
                    Text("Multiple answers", fontSize = 13.sp, color = textPrimary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Checkbox(
                        checked = isAnon,
                        onCheckedChange = { isAnon = it },
                        colors = CheckboxDefaults.colors(checkedColor = accent)
                    )
                    Text("Anonymous", fontSize = 13.sp, color = textPrimary)
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Poll Expiry Duration dropdown (matches Post Notice page)
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { durationMenuOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Poll Duration: ${POLL_DURATION_OPTIONS[selectedDurationIndex].first}",
                                color = textPrimary,
                                fontSize = 13.5.sp
                            )
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_down),
                                contentDescription = null,
                                tint = textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = durationMenuOpen,
                        onDismissRequest = { durationMenuOpen = false }
                    ) {
                        POLL_DURATION_OPTIONS.forEachIndexed { idx, (label, _) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    selectedDurationIndex = idx
                                    durationMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val cleanOpts = options.map { it.trim() }.filter { it.isNotBlank() }
                Button(
                    onClick = {
                        showQuickPollSheet = false
                        onSubmitQuickPoll(
                            question.trim(),
                            cleanOpts,
                            isMulti,
                            isAnon,
                            POLL_DURATION_OPTIONS[selectedDurationIndex].second
                        )
                    },
                    enabled = question.isNotBlank() && cleanOpts.size >= 2,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Publish Poll", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }

    // Independent Class Cancellation Sheet (Course dropdown + Today/Tomorrow dropdown)
    if (showCancelClassSheet) {
        var selectedCourse by remember(availableCourses) { mutableStateOf(availableCourses.firstOrNull()) }
        var courseMenuOpen by remember { mutableStateOf(false) }
        var selectedDate by remember { mutableStateOf("Today") }
        var dateMenuOpen by remember { mutableStateOf(false) }
        val cancelSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { showCancelClassSheet = false },
            sheetState = cancelSheetState,
            containerColor = surfaceColor,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "Post Class Cancellation",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary,
                    modifier = Modifier.padding(bottom = 14.dp)
                )

                Text("Cancelled Course", fontSize = 12.sp, color = textMuted, modifier = Modifier.padding(bottom = 6.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            if (availableCourses.isEmpty()) onLoadCoursesRequested()
                            courseMenuOpen = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedCourse?.label ?: if (availableCourses.isEmpty()) "Loading courses…" else "Select a course",
                                color = textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_down),
                                contentDescription = null,
                                tint = textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = courseMenuOpen,
                        onDismissRequest = { courseMenuOpen = false }
                    ) {
                        availableCourses.forEach { course ->
                            DropdownMenuItem(
                                text = { Text(course.label) },
                                onClick = {
                                    selectedCourse = course
                                    courseMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text("When", fontSize = 12.sp, color = textMuted, modifier = Modifier.padding(bottom = 6.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { dateMenuOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = selectedDate, color = textPrimary)
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_down),
                                contentDescription = null,
                                tint = textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = dateMenuOpen,
                        onDismissRequest = { dateMenuOpen = false }
                    ) {
                        listOf("Today", "Tomorrow").forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option) },
                                onClick = {
                                    selectedDate = option
                                    dateMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = {
                        val course = selectedCourse ?: return@Button
                        showCancelClassSheet = false
                        onSubmitCancellation(course.offeringId, selectedDate)
                    },
                    enabled = selectedCourse != null,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Post Cancellation", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun AttachGridItem(
    iconRes: Int,
    label: String,
    circleColor: Color,
    labelColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(circleColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(23.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = labelColor,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ComposerActionTile(
    label: String,
    iconRes: Int,
    tint: Color,
    containerColor: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = containerColor,
            modifier = Modifier
                .width(68.dp)
                .height(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 2,
            textAlign = TextAlign.Center
        )
    }
}
