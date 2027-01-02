package com.mju.design.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全站统一页面骨架：
 * 统一透明底、显式零双倍 `WindowInsets(0, 0, 0, 0)`、统一 `LiquidTopBar`（主 Tab 大标题 / 二级页紧凑标题）。
 */
@Composable
fun MjuPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    compactTopBar: Boolean = onBack != null,
    trailing: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = title,
                subtitle = subtitle,
                onBack = onBack,
                trailing = trailing,
                compact = compactTopBar
            )
        },
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        content = content
    )
}

/** 语义状态徽章色阶。 */
enum class GlassBadgeTone {
    ACCENT,
    SUCCESS,
    WARNING,
    DANGER,
    NEUTRAL
}

/**
 * 统一液态玻璃状态胶囊徽章（用于“3 件待取”“运行中”“余额不足”“今天”等短态标签）。
 */
@Composable
fun GlassBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: GlassBadgeTone = GlassBadgeTone.ACCENT,
    customColor: Color = Color.Unspecified,
    icon: ImageVector? = null
) {
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val dark = theme.isDark

    val (fg, bg, rim) = when {
        customColor != Color.Unspecified -> Triple(
            customColor,
            customColor.copy(alpha = if (dark) 0.22f else 0.14f),
            customColor.copy(alpha = if (dark) 0.36f else 0.24f)
        )
        tone == GlassBadgeTone.ACCENT -> Triple(
            theme.accent,
            theme.accentSoft.copy(alpha = if (dark) 0.80f else 0.95f),
            theme.accent.copy(alpha = if (dark) 0.34f else 0.22f)
        )
        tone == GlassBadgeTone.SUCCESS -> Triple(
            semantic.success,
            semantic.successContainer,
            semantic.success.copy(alpha = 0.28f)
        )
        tone == GlassBadgeTone.WARNING -> Triple(
            semantic.warning,
            semantic.warningContainer,
            semantic.warning.copy(alpha = 0.28f)
        )
        tone == GlassBadgeTone.DANGER -> Triple(
            semantic.danger,
            semantic.dangerContainer,
            semantic.danger.copy(alpha = 0.30f)
        )
        else -> Triple(
            semantic.neutralBadgeText,
            semantic.neutralBadge,
            Color.White.copy(alpha = theme.borderAlpha * 0.45f)
        )
    }

    Row(
        modifier = modifier
            .clip(MjuRadius.pillShape)
            .background(bg)
            .border(0.65.dp, rim, MjuRadius.pillShape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp)
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.labelSmall.tabular(),
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 统一空态 / 加载态 / 错误态 / 需重登态玻璃卡片。
 */
@Composable
fun GlassStateCard(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    icon: ImageVector? = null,
    tone: GlassBadgeTone = GlassBadgeTone.NEUTRAL,
    loading: Boolean = false,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionText: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val tintColor = when (tone) {
        GlassBadgeTone.ACCENT -> theme.accent
        GlassBadgeTone.SUCCESS -> semantic.success
        GlassBadgeTone.WARNING -> semantic.warning
        GlassBadgeTone.DANGER -> semantic.danger
        GlassBadgeTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        level = GlassSurfaceLevel.REGULAR,
        tint = if (tone == GlassBadgeTone.NEUTRAL) Color.Transparent else tintColor,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.6.dp,
                    color = theme.accent
                )
            } else if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(tintColor.copy(alpha = if (theme.isDark) 0.20f else 0.12f))
                        .border(0.75.dp, tintColor.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = tintColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            if (!message.isNullOrBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (secondaryActionText != null && onSecondaryAction != null) {
                        GlassButton(
                            text = secondaryActionText,
                            onClick = onSecondaryAction,
                            variant = GlassButtonVariant.SECONDARY,
                            size = GlassButtonSize.COMPACT
                        )
                    }
                    GlassButton(
                        text = actionText,
                        onClick = onAction,
                        variant = if (tone == GlassBadgeTone.DANGER) GlassButtonVariant.DESTRUCTIVE else GlassButtonVariant.PRIMARY,
                        size = GlassButtonSize.COMPACT
                    )
                }
            }
        }
    }
}

/**
 * 统一列表设置行（最小高度 56dp，带玻璃图标底块、主副标题、可选值/箭头/自定义右侧槽位）。
 */
@Composable
fun GlassSettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    showChevron: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val theme = LocalAppAppearance.current
    val resolvedTint = if (iconTint == Color.Unspecified) theme.accent else iconTint
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && onClick != null && enabled) 0.985f else 1f,
        animationSpec = MjuMotion.cardPressSpec(reducedMotion),
        label = "setting-row-press"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScaleState(scaleState) else Modifier)
            .alpha(if (enabled) 1f else 0.48f)
            .defaultMinSize(minHeight = MjuControlSize.settingRowMinHeight)
            .clip(MjuRadius.smShape)
            .background(
                if (pressed && onClick != null && enabled) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (theme.isDark) 0.08f else 0.05f)
                } else {
                    Color.Transparent
                }
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        enabled = enabled,
                        role = Role.Button,
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        }
                    )
                } else Modifier
            )
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(MjuRadius.xsShape)
                    .background(resolvedTint.copy(alpha = if (theme.isDark) 0.20f else 0.12f))
                    .border(0.65.dp, resolvedTint.copy(alpha = 0.26f), MjuRadius.xsShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = resolvedTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!value.isNullOrBlank()) {
            Text(
                value,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trailing != null) {
            trailing()
        } else if (showChevron) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

data class GlassSegmentItem(
    val label: String,
    val icon: ImageVector? = null,
    val badge: String? = null
)

/**
 * 强 iOS 26 液态玻璃分段控制器：
 * GPU 零重组滑块胶囊 + 物理弹簧切换 + 触觉反馈，统一替代各页手搓分段栏。
 */
@Composable
fun GlassSegmentedControl(
    items: List<GlassSegmentItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = MjuControlSize.segmentedHeight
) {
    if (items.isEmpty()) return
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val clampedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val innerPad = 3.dp
    val capsule = MjuRadius.pillShape

    val indicatorState = animateFloatAsState(
        targetValue = clampedIndex.toFloat(),
        animationSpec = MjuMotion.indicatorSpec(reducedMotion),
        label = "segment-indicator-gpu"
    )

    val trackBg = remember(dark, theme.cardTop, theme.cardBottom) {
        Brush.verticalGradient(
            listOf(
                theme.cardBottom.copy(alpha = if (dark) 0.56f else 0.72f),
                theme.cardTop.copy(alpha = if (dark) 0.36f else 0.56f)
            )
        )
    }
    val thumbBg = remember(dark, theme.accent, theme.cardTop) {
        if (dark) {
            Brush.verticalGradient(
                listOf(
                    theme.accent.copy(alpha = 0.92f),
                    theme.accent.copy(alpha = 0.76f)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    theme.accent,
                    theme.accent.copy(alpha = 0.86f)
                )
            )
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(capsule)
            .background(trackBg)
            .border(0.75.dp, Color.White.copy(alpha = theme.borderAlpha * 0.95f), capsule)
            .padding(innerPad)
    ) {
        val segWidth: Dp = maxWidth / items.size
        val segWidthPx = with(density) { segWidth.toPx() }
        val innerHeight: Dp = height - innerPad * 2

        Box(
            Modifier
                .graphicsLayer {
                    translationX = indicatorState.value * segWidthPx
                }
                .width(segWidth)
                .height(innerHeight)
                .clip(capsule)
                .background(thumbBg)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.24f), Color.Transparent),
                            endY = size.height * 0.55f
                        )
                    )
                }
                .border(0.75.dp, Color.White.copy(alpha = 0.45f), capsule)
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { idx, item ->
                val isSelected = idx == clampedIndex
                val fg = if (isSelected) theme.onAccent else MaterialTheme.colorScheme.onSurfaceVariant
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .width(segWidth)
                        .height(innerHeight)
                        .clip(capsule)
                        .semantics { selected = isSelected }
                        .clickable(
                            role = Role.Tab,
                            interactionSource = interaction,
                            indication = null,
                            onClick = {
                                if (!isSelected) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelect(idx)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        if (item.icon != null) {
                            Icon(
                                item.icon,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Text(
                            item.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!item.badge.isNullOrBlank()) {
                            Text(
                                item.badge,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = fg.copy(alpha = 0.88f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
