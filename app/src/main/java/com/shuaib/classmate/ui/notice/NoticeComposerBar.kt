package com.shuaib.classmate.ui.notice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.assessment.PlusJakartaBold
import com.shuaib.classmate.ui.design.TelegramMotionTokens

/**
 * Voice-reactive, layout-stable audio level meter for real-time voice recording.
 */
@Composable
fun PremiumVoiceRecordingWaveform(
    amplitude: Float,
    modifier: Modifier = Modifier,
    barCount: Int = 9,
    accentColor: Color = Color(0xFFEF4444)
) {
    val clampedAmp = amplitude.coerceIn(0f, 1f)
    // Symmetric bell curve weights so center bars respond most strongly, outer bars gently
    val weights = listOf(0.35f, 0.55f, 0.78f, 0.92f, 1.0f, 0.92f, 0.78f, 0.55f, 0.35f)
    val minHeightDp = 4f
    val maxHeightDp = 20f

    Row(
        modifier = modifier.height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until barCount) {
            val weight = weights.getOrElse(i) { 0.6f }
            val targetH = minHeightDp + (maxHeightDp - minHeightDp) * (clampedAmp * weight)
            val animatedH by animateFloatAsState(
                targetValue = targetH,
                animationSpec = tween(durationMillis = 80, easing = TelegramMotionTokens.EaseOutQuart),
                label = "voiceBar$i"
            )

            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(animatedH.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFFB7185),
                                accentColor,
                                Color(0xFFE11D48)
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Calm, layout-stable pulsing recording indicator dot.
 */
@Composable
fun GlowingRecordingDot(
    modifier: Modifier = Modifier,
    dotColor: Color = Color(0xFFEF4444)
) {
    val infiniteTransition = rememberInfiniteTransition(label = "dotGlow")

    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(720, easing = TelegramMotionTokens.EaseOutQuint),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloAlpha"
    )

    Box(
        modifier = modifier.size(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .graphicsLayer { alpha = haloAlpha }
                .clip(CircleShape)
                .background(dotColor)
        )
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
    }
}

@Composable
fun NoticeComposerBar(
    messageText: String,
    onMessageChange: (String) -> Unit,
    voiceState: VoiceRecordingState,
    voiceTimerText: String,
    voiceAmplitude: Float = 0f,
    onAttachDoc: () -> Unit,
    onAttachPhoto: () -> Unit,
    onVoiceClick: () -> Unit,
    onSendClick: () -> Unit,
    isSubmitting: Boolean,
    hasAttachments: Boolean = false,
    modifier: Modifier = Modifier,
    isDark: Boolean = false
) {
    val primaryColor = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
    val accentRed = Color(0xFFEF4444)
    val hasContent = messageText.isNotBlank() || hasAttachments
    val isTranscribing = voiceState == VoiceRecordingState.TRANSCRIBING
    val isRecording = voiceState == VoiceRecordingState.RECORDING
    // Remember styles & brushes so typing/pasting never allocates or triggers heavy layout work
    val inputTextStyle = remember(isDark, isTranscribing) {
        TextStyle(
            fontSize = 15.5.sp,
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            color = when {
                isTranscribing -> if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569)
                isDark -> Color(0xFFF8FAFC)
                else -> Color(0xFF0F172A)
            },
            lineHeight = 22.sp
        )
    }
    val cursorBrush = remember(primaryColor) { SolidColor(primaryColor) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
    ) {
        // WhatsApp-Style Row: [Elongated Input Bubble] + [Circular Action FAB]
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            // Main Input Bubble
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = if (isDark) Color(0xFF141C2E) else Color(0xFFFFFFFF),
                border = BorderStroke(
                    width = if (voiceState != VoiceRecordingState.IDLE || hasContent) 1.35.dp else 1.dp,
                    color = when {
                        voiceState == VoiceRecordingState.RECORDING -> accentRed.copy(alpha = 0.72f)
                        voiceState == VoiceRecordingState.TRANSCRIBING -> primaryColor.copy(alpha = 0.65f)
                        hasContent -> primaryColor.copy(alpha = if (isDark) 0.5f else 0.35f)
                        isDark -> Color(0x28FFFFFF)
                        else -> Color(0x1F0F172A)
                    }
                ),
                shadowElevation = if (isDark) 4.dp else 2.dp,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    // Left / Middle Content: Live Text Field + Status Strip
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp)
                    ) {
                        BasicTextField(
                            value = messageText,
                            onValueChange = onMessageChange,
                            enabled = !isTranscribing,
                            readOnly = isRecording,
                            textStyle = inputTextStyle,
                            cursorBrush = cursorBrush,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 26.dp, max = 160.dp)
                                .padding(vertical = 2.dp),
                            decorationBox = { innerTextField ->
                                if (messageText.isEmpty()) {
                                    Text(
                                        text = when {
                                            voiceState == VoiceRecordingState.RECORDING -> "Listening… speak naturally"
                                            voiceState == VoiceRecordingState.TRANSCRIBING -> "Organizing your notice…"
                                            hasAttachments -> "Add a caption (optional)…"
                                            else -> "Write notice · English or বাংলা…"
                                        },
                                        fontSize = 14.5.sp,
                                        fontFamily = PlusJakartaBold,
                                        fontWeight = FontWeight.Normal,
                                        color = when {
                                            voiceState == VoiceRecordingState.RECORDING -> accentRed.copy(alpha = 0.8f)
                                            voiceState == VoiceRecordingState.TRANSCRIBING -> primaryColor.copy(alpha = 0.85f)
                                            isDark -> Color(0xFF64748B)
                                            else -> Color(0xFF94A3B8)
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        )

                        if (voiceState == VoiceRecordingState.RECORDING) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                GlowingRecordingDot(dotColor = accentRed)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = voiceTimerText,
                                    fontSize = 12.sp,
                                    fontFamily = PlusJakartaBold,
                                    fontWeight = FontWeight.Bold,
                                    color = accentRed
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                PremiumVoiceRecordingWaveform(
                                    amplitude = voiceAmplitude,
                                    barCount = 9,
                                    accentColor = accentRed
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = "Live",
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaBold,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentRed.copy(alpha = 0.85f)
                                )
                            }
                        } else if (voiceState == VoiceRecordingState.TRANSCRIBING) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = primaryColor,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Organizing & polishing with AI…",
                                    fontSize = 12.sp,
                                    fontFamily = PlusJakartaBold,
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryColor
                                )
                            }
                        }
                    }

                    // Inside Bubble Action Icons (PDF, Photos, and 1-tap Mic when content exists)
                    if (voiceState == VoiceRecordingState.IDLE) {
                        val pillBg = if (isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9)
                        val iconTint = if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = 1.dp)
                        ) {
                            Surface(
                                onClick = onAttachDoc,
                                shape = CircleShape,
                                color = pillBg,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_composer_paperclip),
                                        contentDescription = "Attach File",
                                        tint = iconTint,
                                        modifier = Modifier.size(18.5.dp)
                                    )
                                }
                            }

                            Surface(
                                onClick = onAttachPhoto,
                                shape = CircleShape,
                                color = pillBg,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_composer_image),
                                        contentDescription = "Attach Photos",
                                        tint = iconTint,
                                        modifier = Modifier.size(18.5.dp)
                                    )
                                }
                            }

                            if (hasContent) {
                                Surface(
                                    onClick = onVoiceClick,
                                    shape = CircleShape,
                                    color = primaryColor.copy(alpha = if (isDark) 0.18f else 0.12f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_composer_mic),
                                            contentDescription = "Voice Dictation",
                                            tint = primaryColor,
                                            modifier = Modifier.size(18.5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Standalone WhatsApp-Style Action FAB (48dp circle with ambient aura when recording)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp)
            ) {
                // Breathing ambient glow ring when recording
                if (voiceState == VoiceRecordingState.RECORDING) {
                    val haloTransition = rememberInfiniteTransition(label = "fabHalo")
                    val haloScale by haloTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = 1.34f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(900, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "fabScale"
                    )
                    val haloAlpha by haloTransition.animateFloat(
                        initialValue = 0.5f,
                        targetValue = 0.0f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(900, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "fabAlpha"
                    )

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .graphicsLayer {
                                scaleX = haloScale
                                scaleY = haloScale
                                alpha = haloAlpha
                            }
                            .clip(CircleShape)
                            .background(accentRed)
                    )
                }

                Surface(
                    onClick = {
                        when {
                            voiceState == VoiceRecordingState.RECORDING -> onVoiceClick()
                            hasContent -> if (!isSubmitting) onSendClick()
                            else -> onVoiceClick()
                        }
                    },
                    shape = CircleShape,
                    color = when {
                        voiceState == VoiceRecordingState.RECORDING -> accentRed
                        else -> primaryColor
                    },
                    shadowElevation = if (isDark) 4.dp else 2.dp,
                    enabled = !isSubmitting,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when {
                            isSubmitting -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            }
                            voiceState == VoiceRecordingState.RECORDING -> {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_stop),
                                    contentDescription = "Stop Recording",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            hasContent -> {
                                Icon(
                                    painter = painterResource(R.drawable.ic_composer_send),
                                    contentDescription = "Publish Notice",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(end = 1.5.dp, top = 0.5.dp)
                                        .size(21.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    painter = painterResource(R.drawable.ic_mic),
                                    contentDescription = "Record Voice",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
