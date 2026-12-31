package com.shuaib.classmate.ui.design

import android.widget.ImageView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.ClassMateTab
import com.shuaib.classmate.ui.NavBadge

/**
 * Standalone Telegram-style floating pill bottom navigation bar.
 *
 * Kept completely separate from `ClassMateBottomBar.kt` so flipping the
 * `useTelegramBottomBar` flag in AppPreferences / Settings restores the original bar instantaneously.
 *
 * Visual details inspired by Telegram Android:
 * - Floating translucent rounded capsule (`32.dp` radius) with subtle hairline border & soft shadow
 * - Smooth spring-animated sliding active pill indicator behind the selected tab
 * - Filled active icon + crisp compact label (`10.5.sp`) in Telegram blue accent (`#2AABEE` / primary)
 * - Dynamic circular profile avatar with active ring indicator
 * - Animated unread count pill badges (`TgBadgeCount`)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TelegramFloatingBottomBar(
    selectedTab: ClassMateTab,
    onTabSelected: (ClassMateTab) -> Unit,
    modifier: Modifier = Modifier,
    visibleTabs: List<ClassMateTab> = ClassMateTab.values().toList(),
    batchTabTitle: String = "Batch",
    badges: Map<ClassMateTab, NavBadge> = emptyMap(),
    isVisible: Boolean = true,
    userAvatarUrl: String? = null,
    userName: String = "",
    onTabLongClick: ((ClassMateTab) -> Unit)? = null,
    isDark: Boolean = isSystemInDarkTheme()
) {
    if (visibleTabs.isEmpty()) return

    val haptic = LocalHapticFeedback.current
    val tgAccent = TgPalette.primary
    // 100% SOLID opaque capsule (exact match to Telegram — adapts to active Color Theme!)
    val capsuleBg = TgPalette.surface
    val capsuleBorder = if (isDark) Color(0x28FFFFFF) else Color(0x180F172A)
    val activePillBg = tgAccent.copy(alpha = if (isDark) 0.24f else 0.14f)
    val inactiveTint = TgPalette.textMuted
    val badgeColor = tgAccent
    val fadeBase = TgPalette.bg

    val selectedIndex = visibleTabs.indexOf(selectedTab).coerceAtLeast(0)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0.0f to fadeBase.copy(alpha = 0f),
                    0.32f to fadeBase.copy(alpha = 0.58f),
                    0.65f to fadeBase.copy(alpha = 0.90f),
                    1.0f to fadeBase
                )
            )
            .padding(top = 22.dp)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .shadow(
                    elevation = if (isDark) 14.dp else 10.dp,
                    shape = RoundedCornerShape(31.dp),
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.12f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.50f else 0.14f)
                )
                .border(0.6.dp, capsuleBorder, RoundedCornerShape(31.dp)),
            shape = RoundedCornerShape(31.dp),
            color = capsuleBg,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                val tabWidth = maxWidth / visibleTabs.size
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedIndex,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "tgNavIndicator"
                )

                // Sliding rounded active pill behind the selected tab
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(26.dp))
                        .background(activePillBg)
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    visibleTabs.forEach { tab ->
                        val isSelected = tab == selectedTab
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val scale by animateFloatAsState(
                            targetValue = when {
                                isPressed -> 0.88f
                                isSelected -> 1.03f
                                else -> 1.0f
                            },
                            animationSpec = if (isPressed) {
                                tween(90, easing = TelegramMotionTokens.EaseOutQuart)
                            } else {
                                TelegramMotionTokens.bouncySpring()
                            },
                            label = "tgTabScale"
                        )
                        val tint by animateColorAsState(
                            targetValue = if (isSelected) tgAccent else inactiveTint,
                            animationSpec = tween(180, easing = TelegramMotionTokens.EaseOutQuart),
                            label = "tgTabTint"
                        )

                        val label = when (tab) {
                            ClassMateTab.BATCH -> batchTabTitle
                            ClassMateTab.UPCOMING -> "Tests"
                            else -> tab.defaultTitle
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .scale(scale)
                                .clip(RoundedCornerShape(26.dp))
                                .combinedClickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    onClick = {
                                        if (!isSelected) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onTabSelected(tab)
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onTabLongClick?.invoke(tab)
                                    }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier.size(26.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (tab == ClassMateTab.SETTINGS && !userAvatarUrl.isNullOrBlank()) {
                                    AndroidView(
                                        factory = { ctx ->
                                            ImageView(ctx).apply {
                                                scaleType = ImageView.ScaleType.CENTER_CROP
                                            }
                                        },
                                        update = { iv ->
                                            Glide.with(iv.context)
                                                .load(userAvatarUrl)
                                                .circleCrop()
                                                .placeholder(R.drawable.ic_default_avatar)
                                                .error(R.drawable.ic_default_avatar)
                                                .into(iv)
                                        },
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(1.8.dp, tgAccent, CircleShape)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                } else {
                                    val filledIconRes = when (tab) {
                                        ClassMateTab.TIMETABLE -> R.drawable.ic_tg_nav_timetable_filled
                                        ClassMateTab.NOTICES -> R.drawable.ic_tg_nav_notice_filled
                                        ClassMateTab.UPCOMING -> R.drawable.ic_tg_nav_upcoming_filled
                                        ClassMateTab.COURSES -> R.drawable.ic_tg_nav_courses_filled
                                        else -> tab.filledIcon
                                    }
                                    androidx.compose.animation.Crossfade(
                                        targetState = isSelected,
                                        animationSpec = tween(
                                            durationMillis = 180,
                                            easing = TelegramMotionTokens.EaseOutQuart
                                        ),
                                        label = "tgIconFill"
                                    ) { selected ->
                                        Icon(
                                            painter = painterResource(
                                                if (selected) filledIconRes else tab.outlineIcon
                                            ),
                                            contentDescription = label,
                                            tint = if (selected) tgAccent else inactiveTint,
                                            modifier = Modifier.size(23.dp)
                                        )
                                    }
                                }

                                val badge = badges[tab]
                                if (badge != null && !isSelected) {
                                    when (badge) {
                                        is NavBadge.Count -> if (badge.count > 0) {
                                            TgBadgeCount(
                                                count = badge.count,
                                                containerColor = badgeColor,
                                                contentColor = Color.White,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .offset(x = 9.dp, y = (-5).dp)
                                            )
                                        }
                                        NavBadge.Dot -> {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .offset(x = 2.dp, y = (-1).dp)
                                                    .size(7.dp)
                                                    .background(badgeColor, CircleShape)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(2.dp))

                            Text(
                                text = label,
                                color = tint,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
