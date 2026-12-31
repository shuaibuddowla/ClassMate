package com.shuaib.classmate.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.R

/**
 * Modern unified ClassMate search capsule for Jetpack Compose screens.
 *
 * Features animated focus ring, elevated surface transition, dynamic icon tint & scale,
 * spring pop-in clear chip, optional inline result count badge, haptic feedback,
 * and `ImeAction.Search` keyboard dismissal.
 */
@Composable
fun ClassMateSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isDark: Boolean = true,
    height: Dp = 46.dp,
    resultCount: Int? = null,
    accentColor: Color = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB),
    focusRequester: FocusRequester? = null,
    onSearchSubmit: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val internalFocusRequester = focusRequester ?: remember { FocusRequester() }

    val targetBg = when {
        isDark && isFocused -> Color(0xFF1E232D)
        isDark -> Color(0xFF1A1D24)
        isFocused -> Color.White
        else -> Color(0xFFF1F5F9)
    }
    val targetBorder = when {
        isFocused -> accentColor.copy(alpha = if (isDark) 0.85f else 0.9f)
        isDark -> Color(0xFF2D3442)
        else -> Color(0xFFE2E8F0)
    }
    val targetIconTint = when {
        isFocused -> accentColor
        isDark -> Color(0xFF94A3B8)
        else -> Color(0xFF64748B)
    }
    val textColor = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val placeholderColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8)
    val chipBg = if (isDark) Color(0xFF2A313E) else Color(0xFFE2E8F0)
    val chipTint = if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569)

    val bgColor by animateColorAsState(targetBg, tween(180), label = "search_bg")
    val borderColor by animateColorAsState(targetBorder, tween(180), label = "search_border")
    val iconTint by animateColorAsState(targetIconTint, tween(180), label = "search_icon")
    val borderWidth by animateDpAsState(if (isFocused) 1.5.dp else 1.dp, tween(180), label = "search_bw")
    val shadowElev by animateDpAsState(if (isFocused) 4.dp else 0.dp, tween(180), label = "search_elev")
    val iconScale by animateFloatAsState(
        targetValue = if (isFocused) 1.08f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "search_icon_scale"
    )

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(borderWidth, borderColor),
        shadowElevation = shadowElev,
        modifier = modifier
            .height(height)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                internalFocusRequester.requestFocus()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search_modern),
                contentDescription = "Search",
                tint = iconTint,
                modifier = Modifier
                    .size(18.dp)
                    .scale(iconScale)
            )
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = placeholderColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    interactionSource = interactionSource,
                    cursorBrush = SolidColor(accentColor),
                    textStyle = TextStyle(
                        color = textColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            focusManager.clearFocus()
                            onSearchSubmit?.invoke()
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(internalFocusRequester)
                )
            }

            AnimatedVisibility(
                visible = resultCount != null && query.isNotBlank(),
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.8f, animationSpec = tween(160)),
                exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.8f, animationSpec = tween(110))
            ) {
                val badgeText = if ((resultCount ?: 0) > 99) "99+" else (resultCount ?: 0).toString()
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accentColor.copy(alpha = if (isDark) 0.18f else 0.12f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = badgeText,
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(tween(150)) + scaleIn(
                    initialScale = 0.55f,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioMediumBouncy)
                ),
                exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.55f, animationSpec = tween(110))
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(chipBg)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onQueryChange("")
                            internalFocusRequester.requestFocus()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = "Clear search",
                        tint = chipTint,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            if (trailingContent != null) {
                Spacer(Modifier.width(4.dp))
                trailingContent()
            }
        }
    }
}
