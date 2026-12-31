package com.shuaib.classmate.ui.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.R

/**
 * ClassMate semantic color accessors for Compose, backed directly by `R.color.cm_*`
 * so every Telegram-style component automatically switches between Light & Dark themes
 * without needing to duplicate color definitions.
 */
object TgPalette {
    private val activePalette: ColorThemePalette
        @Composable get() = ClassMateColorThemeManager.currentTheme.palette(
            androidx.compose.foundation.isSystemInDarkTheme()
        )

    val bg: Color @Composable get() = activePalette.bg
    val bgSecondary: Color @Composable get() = activePalette.bgSecondary
    val surface: Color @Composable get() = activePalette.surface
    val surfaceElevated: Color @Composable get() = activePalette.surfaceElevated
    val card: Color @Composable get() = activePalette.card
    val primary: Color @Composable get() = activePalette.primary
    val primarySoft: Color @Composable get() = activePalette.primarySoft
    val onPrimary: Color @Composable get() = activePalette.onPrimary
    val textPrimary: Color @Composable get() = activePalette.textPrimary
    val textSecondary: Color @Composable get() = activePalette.textSecondary
    val textMuted: Color @Composable get() = activePalette.textMuted
    val divider: Color @Composable get() = activePalette.divider
}

/**
 * Telegram-style grouped section container (`16.dp` rounded corners, optional header/footer).
 * Replaces deeply nested XML cards with a single flat surface.
 */
@Composable
fun TgGroupedSection(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    cornerRadius: Dp = 16.dp,
    containerColor: Color = TgPalette.card,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!header.isNullOrBlank()) {
            Text(
                text = header,
                color = TgPalette.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp, top = 4.dp)
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(cornerRadius),
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                color = TgPalette.textMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 4.dp)
            )
        }
    }
}

/**
 * Telegram's signature inset `0.5.dp` hairline divider between rows inside a [TgGroupedSection].
 */
@Composable
fun TgHairlineDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 64.dp,
    endIndent: Dp = 0.dp,
    color: Color = TgPalette.divider.copy(alpha = 0.65f)
) {
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent, end = endIndent),
        thickness = 0.5.dp,
        color = color
    )
}

/**
 * Telegram-style interactive list / settings row with:
 * - Optional rounded icon badge on the left
 * - Crisp title + subtitle hierarchy
 * - Optional trailing value text or custom slot (Switch, Chevron, Badge)
 * - Soft press-scale + haptic feedback
 */
@Composable
fun TgCellRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailingText: String? = null,
    titleColor: Color = TgPalette.textPrimary,
    showDivider: Boolean = false,
    dividerStartIndent: Dp = 64.dp,
    enableHaptic: Boolean = true,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    val clickableModifier = if (onClick != null) {
        Modifier
            .tgPressScale(interactionSource, pressedScale = 0.985f)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = TgPalette.primary.copy(alpha = 0.14f)),
                onClick = {
                    if (enableHaptic) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick()
                }
            )
    } else {
        Modifier
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(clickableModifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    leading()
                }
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    color = titleColor,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = TgPalette.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!trailingText.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = trailingText,
                    color = TgPalette.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }

            if (trailing != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailing()
            }
        }

        if (showDivider) {
            TgHairlineDivider(startIndent = if (leading != null) dividerStartIndent else 16.dp)
        }
    }
}

/**
 * Rounded squircle icon badge used inside Telegram settings/menu rows.
 */
@Composable
fun TgIconBadge(
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    cornerRadius: Dp = 9.dp,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * Animated pill counter badge (like Telegram's unread message count) that pops smoothly
 * whenever [count] changes.
 */
@Composable
fun TgBadgeCount(
    count: Int,
    modifier: Modifier = Modifier,
    containerColor: Color = TgPalette.primary,
    contentColor: Color = TgPalette.onPrimary
) {
    if (count <= 0) return
    val label = if (count > 99) "99+" else count.toString()

    AnimatedContent(
        targetState = label,
        transitionSpec = {
            (scaleIn(initialScale = 0.72f, animationSpec = tween(TelegramMotionTokens.DURATION_FAST, easing = TelegramMotionTokens.Overshoot)) +
                fadeIn(tween(TelegramMotionTokens.DURATION_INSTANT))) togetherWith
                (scaleOut(targetScale = 0.72f, animationSpec = tween(TelegramMotionTokens.DURATION_INSTANT)) +
                    fadeOut(tween(TelegramMotionTokens.DURATION_INSTANT))) using
                SizeTransform(clip = false)
        },
        modifier = modifier,
        label = "tgBadgeCount"
    ) { text ->
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(containerColor)
                .padding(horizontal = 7.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = contentColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/**
 * Clean Telegram-style top header bar with optional subtitle and trailing actions.
 */
@Composable
fun TgFloatingHeaderBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backgroundColor: Color = TgPalette.surface.copy(alpha = 0.94f),
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = backgroundColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (navigationIcon != null) {
                    navigationIcon()
                    Spacer(modifier = Modifier.width(4.dp))
                } else {
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = title,
                        color = TgPalette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = TgPalette.textSecondary,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (actions != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = TgPalette.divider.copy(alpha = 0.5f))
        }
    }
}
