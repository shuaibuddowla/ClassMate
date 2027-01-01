package com.shuaib.classmate.ui.notice

import android.net.Uri
import android.widget.ImageView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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

    var showAttachSheet by remember { mutableStateOf(false) }
    var showQuickPollSheet by remember { mutableStateOf(false) }
    var showCancelClassSheet by remember { mutableStateOf(false) }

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
                .imePadding()
                .then(if (imeOpen) Modifier else Modifier.navigationBarsPadding())
                .padding(start = 10.dp, end = 10.dp, bottom = if (imeOpen) 8.dp else 78.dp, top = 4.dp)
        ) {
            // Optional upload status chip
            if (isSubmitting && uploadStatusText.isNotBlank()) {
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

            // Selected FILE chips remain OUTSIDE/above the message box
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
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = surfaceColor,
                            border = BorderStroke(0.8.dp, borderColor)
                        ) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .padding(start = 10.dp, end = 26.dp, top = 9.dp, bottom = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_composer_doc_chip),
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = att.name,
                                        fontSize = 12.sp,
                                        color = textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.heightIn(max = 20.dp)
                                    )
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

            // Main input row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom
            ) {
                Surface(
                    shape = RoundedCornerShape(if (imageAttachments.isNotEmpty()) 20.dp else 24.dp),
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
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .shadow(
                            elevation = if (isDark) 8.dp else 5.dp,
                            shape = RoundedCornerShape(if (imageAttachments.isNotEmpty()) 20.dp else 24.dp),
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.4f else 0.1f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.12f)
                        )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Selected IMAGES appear INSIDE the message box, expanding it cleanly
                        if (imageAttachments.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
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

                        val isMultiLine = messageText.contains('\n')
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = if (isMultiLine || imageAttachments.isNotEmpty()) Alignment.Bottom else Alignment.CenterVertically
                        ) {
                        // Left '+' More Actions shortcut (Poll & Cancel Class)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isSubmitting && !isRecording) {
                                    onLoadCoursesRequested()
                                    showAttachSheet = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_composer_plus),
                                contentDescription = "More actions",
                                tint = textMuted,
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        // Input field OR Live voice transcription bar
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 36.dp)
                                .padding(horizontal = 4.dp, vertical = if (isMultiLine) 6.dp else 0.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (isRecording) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    GlowingRecordingDot(dotColor = accentRed)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = voiceTimerText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accentRed
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    PremiumVoiceRecordingWaveform(
                                        amplitude = voiceAmplitude,
                                        barCount = 9,
                                        accentColor = accentRed
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = "Dictating…",
                                        fontSize = 11.5.sp,
                                        color = accentRed.copy(alpha = 0.85f)
                                    )
                                }
                            } else if (isTranscribing) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = accent,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Transcribing voice…",
                                        fontSize = 12.5.sp,
                                        color = accent,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            } else {
                                BasicTextField(
                                    value = messageText,
                                    onValueChange = onMessageChange,
                                    textStyle = inputStyle,
                                    cursorBrush = SolidColor(accent),
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 24.dp, max = 132.dp),
                                    decorationBox = { innerTextField ->
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            if (messageText.isEmpty()) {
                                                Text(
                                                    text = if (attachments.isNotEmpty()) "Add a caption…" else "Post a notice…",
                                                    color = textMuted,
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
                        }

                        // Right-side inline Photo & File (angled paperclip) shortcuts inside the message box
                        if (!isRecording && !isTranscribing) {
                            Box(
                                modifier = Modifier
                                    .size(35.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSubmitting) { onAttachPhoto() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_image),
                                    contentDescription = "Attach photos",
                                    tint = textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(35.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSubmitting) { onAttachFile() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_paperclip),
                                    contentDescription = "Attach files",
                                    tint = textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        // Voice dictation shortcut ONLY when text/attachments already exist
                        if (hasContent && !isRecording && !isTranscribing) {
                            Box(
                                modifier = Modifier
                                    .size(35.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSubmitting) { onVoiceClick() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_mic),
                                    contentDescription = "Voice dictate",
                                    tint = accent,
                                    modifier = Modifier.size(19.5.dp)
                                )
                            }
                        }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(7.dp))

                // Morphing circular Mic <-> Send button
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
                    color = if (isRecording) accentRed else accent,
                    modifier = Modifier
                        .size(48.dp)
                        .shadow(
                            elevation = 6.dp,
                            shape = CircleShape,
                            ambientColor = accent.copy(alpha = 0.35f),
                            spotColor = accent.copy(alpha = 0.4f)
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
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
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    1 -> Icon(
                                        painter = painterResource(R.drawable.ic_composer_send),
                                        contentDescription = "Send notice",
                                        tint = Color.White,
                                        modifier = Modifier
                                            .padding(end = 1.5.dp, top = 0.5.dp)
                                            .size(21.dp)
                                    )
                                    else -> Icon(
                                        painter = painterResource(R.drawable.ic_composer_mic),
                                        contentDescription = "Voice to text",
                                        tint = Color.White,
                                        modifier = Modifier.size(21.5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Independent Attach Bottom Sheet (Poll & Post Class Cancellation only — Photo & File live inline in the box)
    if (showAttachSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            sheetState = sheetState,
            containerColor = surfaceColor,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "More Actions",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary,
                    modifier = Modifier.padding(start = 6.dp, bottom = 14.dp)
                )

                Surface(
                    onClick = {
                        showAttachSheet = false
                        showQuickPollSheet = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF059669).copy(alpha = if (isDark) 0.16f else 0.09f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_poll_circle_selected),
                            contentDescription = null,
                            tint = Color(0xFF059669),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Create Poll",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF059669)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    onClick = {
                        showAttachSheet = false
                        onLoadCoursesRequested()
                        showCancelClassSheet = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFDC2626).copy(alpha = if (isDark) 0.16f else 0.09f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_notice),
                            contentDescription = null,
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Post Class Cancellation",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFDC2626)
                        )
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
