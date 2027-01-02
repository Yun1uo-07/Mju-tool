package com.mju.design.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 强 iOS 26 液态玻璃通用弹窗容器：
 * 统一替代全站 50 处裸 Material3 `AlertDialog`，完整自适应多主题深浅模式。
 */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalAppAppearance.current
    val resolvedTint = if (iconTint == Color.Unspecified) theme.accent else iconTint

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties
    ) {
        GlassCard(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .widthIn(max = 420.dp),
            shape = MjuRadius.lgShape,
            level = GlassSurfaceLevel.OVERLAY,
            tint = if (iconTint != Color.Unspecified) iconTint else Color.Transparent,
            contentPadding = PaddingValues(MjuSpacing.cardHero)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(resolvedTint.copy(alpha = if (theme.isDark) 0.22f else 0.14f))
                            .border(0.75.dp, resolvedTint.copy(alpha = 0.34f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = resolvedTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            content()

            if (actions != null) {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
        }
    }
}

/**
 * 统一确认/危险操作液态玻璃弹窗（左取消右确认，支持 `destructive` 红色高危确认与 `confirmLoading` 防连点）。
 */
@Composable
fun GlassConfirmDialog(
    onDismissRequest: () -> Unit,
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    cancelText: String = "取消",
    icon: ImageVector? = null,
    destructive: Boolean = false,
    confirmLoading: Boolean = false,
    confirmEnabled: Boolean = true,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    val semantic = LocalMjuSemanticColors.current
    GlassDialog(
        onDismissRequest = { if (!confirmLoading) onDismissRequest() },
        title = title,
        icon = icon,
        iconTint = if (destructive) semantic.danger else Color.Unspecified,
        actions = {
            GlassButton(
                text = cancelText,
                onClick = onDismissRequest,
                enabled = !confirmLoading,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = confirmText,
                onClick = onConfirm,
                enabled = confirmEnabled,
                loading = confirmLoading,
                variant = if (destructive) GlassButtonVariant.DESTRUCTIVE else GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (extraContent != null) {
            Spacer(Modifier.height(12.dp))
            extraContent()
        }
    }
}

/**
 * 强 iOS 26 液态玻璃底部抽屉：
 * 统一替代全站 14 处裸 Material3 `ModalBottomSheet`，自带 28dp 大圆角玻璃顶盖、
 * 胶囊拖拽把手、可选标题关闭栏以及 `navigationBarsPadding()` + `imePadding()` 安全区避让。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    showCloseButton: Boolean = title != null,
    trailing: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(
        start = MjuSpacing.screenHorizontal,
        end = MjuSpacing.screenHorizontal,
        top = 4.dp,
        bottom = MjuSpacing.xl
    ),
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val sheetBg = remember(dark, theme.cardTop, theme.cardBottom) {
        Brush.verticalGradient(
            listOf(
                theme.cardTop.copy(alpha = if (dark) 0.96f else 0.97f),
                theme.cardBottom.copy(alpha = if (dark) 0.92f else 0.93f)
            )
        )
    }
    val topRim = remember(dark, theme.borderAlpha) {
        val alpha = (theme.borderAlpha * if (dark) 1.45f else 1.25f).coerceIn(0.24f, 0.94f)
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = alpha),
                Color.White.copy(alpha = alpha * 0.16f),
                Color.Transparent
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = Color.Black.copy(alpha = if (dark) 0.56f else 0.34f),
        dragHandle = null
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(MjuRadius.sheetTopShape)
                .background(sheetBg)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (dark) 0.10f else 0.32f),
                                Color.Transparent
                            ),
                            endY = 160f
                        )
                    )
                }
                .border(1.dp, topRim, MjuRadius.sheetTopShape)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // 顶部玻璃胶囊把手
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .width(40.dp)
                        .height(4.5.dp)
                        .clip(MjuRadius.pillShape)
                        .background(
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (dark) 0.38f else 0.26f)
                        )
                )
            }

            if (title != null || showCloseButton || trailing != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = MjuSpacing.screenHorizontal,
                            end = 14.dp,
                            top = 2.dp,
                            bottom = 8.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (title != null) {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (trailing != null) {
                        trailing()
                        Spacer(Modifier.width(4.dp))
                    }
                    if (showCloseButton) {
                        GlassIconButton(onClick = onDismissRequest, contentDescription = "关闭") {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    }
}
