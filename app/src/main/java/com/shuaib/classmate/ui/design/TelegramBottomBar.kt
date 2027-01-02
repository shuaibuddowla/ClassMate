package com.shuaib.classmate.ui.design

import android.widget.ImageView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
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
    onTabsReordered: ((List<ClassMateTab>) -> Unit)? = null,
    isDark: Boolean = isSystemInDarkTheme()
) {
    if (visibleTabs.isEmpty()) return

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val tgAccent = TgPalette.primary
    // 100% SOLID opaque capsule (exact match to Telegram — adapts to active Color Theme!)
    val capsuleBg = TgPalette.surface
    val capsuleBorder = if (isDark) Color(0x28FFFFFF) else Color(0x180F172A)
    val activePillBg = tgAccent.copy(alpha = if (isDark) 0.24f else 0.14f)
    val inactiveTint = TgPalette.textMuted
    val badgeColor = tgAccent
    val fadeBase = TgPalette.bg

    // Local live order list for silky 60/120fps drag swaps without mutating parent every frame
    val liveTabs = remember { mutableStateListOf<ClassMateTab>().apply { addAll(visibleTabs) } }
    var draggingTab by remember { mutableStateOf<ClassMateTab?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    val latestOnTabsReordered by rememberUpdatedState(onTabsReordered)

    androidx.compose.runtime.LaunchedEffect(visibleTabs) {
        if (draggingTab == null && liveTabs.toList() != visibleTabs) {
            liveTabs.clear()
            liveTabs.addAll(visibleTabs)
        }
    }

    val selectedIndex = liveTabs.indexOf(selectedTab).coerceAtLeast(0)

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
                    .pointerInput(liveTabs.size, onTabsReordered != null) {
                        if (latestOnTabsReordered == null || liveTabs.size <= 1) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startOffset ->
                                val tabWidthPx = size.width.toFloat() / liveTabs.size.coerceAtLeast(1)
                                val idx = (startOffset.x / tabWidthPx).toInt().coerceIn(0, liveTabs.lastIndex)
                                draggingTab = liveTabs[idx]
                                dragOffsetX = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDrag = { change, dragAmount ->
                                val activeTab = draggingTab ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                val tabWidthPx = size.width.toFloat() / liveTabs.size.coerceAtLeast(1)
                                val currentIdx = liveTabs.indexOf(activeTab)
                                if (currentIdx == -1) return@detectDragGesturesAfterLongPress

                                val minOffset = -currentIdx * tabWidthPx
                                val maxOffset = (liveTabs.lastIndex - currentIdx) * tabWidthPx
                                dragOffsetX = (dragOffsetX + dragAmount.x).coerceIn(minOffset, maxOffset)

                                val halfWidth = tabWidthPx * 0.5f
                                if (dragOffsetX > halfWidth && currentIdx < liveTabs.lastIndex) {
                                    liveTabs.removeAt(currentIdx)
                                    liveTabs.add(currentIdx + 1, activeTab)
                                    dragOffsetX -= tabWidthPx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (dragOffsetX < -halfWidth && currentIdx > 0) {
                                    liveTabs.removeAt(currentIdx)
                                    liveTabs.add(currentIdx - 1, activeTab)
                                    dragOffsetX += tabWidthPx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onDragEnd = {
                                val changed = liveTabs.toList() != visibleTabs
                                draggingTab = null
                                dragOffsetX = 0f
                                if (changed) {
                                    latestOnTabsReordered?.invoke(liveTabs.toList())
                                }
                            },
                            onDragCancel = {
                                draggingTab = null
                                dragOffsetX = 0f
                                liveTabs.clear()
                                liveTabs.addAll(visibleTabs)
                            }
                        )
                    }
            ) {
                val tabWidth = maxWidth / liveTabs.size
                val isAnyDragging = draggingTab != null
                val draggedSelected = isAnyDragging && draggingTab == selectedTab
                val baseIndicatorTarget = tabWidth * selectedIndex
                val indicatorOffset by animateDpAsState(
                    targetValue = baseIndicatorTarget,
                    animationSpec = spring(
                        dampingRatio = 0.80f,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "tgNavIndicator"
                )
                val pillShiftPx = if (draggedSelected) dragOffsetX else 0f

                // Sliding rounded active pill behind the selected tab (glides under finger if selected tab is dragged)
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .graphicsLayer {
                            translationX = pillShiftPx
                            if (draggedSelected) {
                                scaleX = 1.05f
                                scaleY = 1.05f
                            }
                        }
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(26.dp))
                        .background(activePillBg)
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    liveTabs.forEach { tab ->
                        val isSelected = tab == selectedTab
                        val isDraggingThis = draggingTab == tab
                        val interactionSource = remember(tab) { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val scale by animateFloatAsState(
                            targetValue = when {
                                isDraggingThis -> 1.12f
                                isPressed -> 0.88f
                                isSelected -> 1.03f
                                else -> 1.0f
                            },
                            animationSpec = if (isPressed || isDraggingThis) {
                                tween(110, easing = TelegramMotionTokens.EaseOutQuart)
                            } else {
                                TelegramMotionTokens.bouncySpring()
                            },
                            label = "tgTabScale"
                        )
                        val tint by animateColorAsState(
                            targetValue = if (isSelected || isDraggingThis) tgAccent else inactiveTint,
                            animationSpec = tween(160, easing = TelegramMotionTokens.EaseOutQuart),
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
                                .zIndex(if (isDraggingThis) 2f else 0f)
                                .graphicsLayer {
                                    translationX = if (isDraggingThis) dragOffsetX else 0f
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = if (isAnyDragging && !isDraggingThis) 0.72f else 1f
                                }
                                .clip(RoundedCornerShape(26.dp))
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    enabled = !isAnyDragging,
                                    onClick = {
                                        if (!isSelected) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onTabSelected(tab)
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
                                if (badge != null && (!isSelected || tab == ClassMateTab.UPCOMING)) {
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
