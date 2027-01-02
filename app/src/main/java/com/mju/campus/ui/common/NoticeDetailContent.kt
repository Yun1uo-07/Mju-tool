package com.mju.campus.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing

/**
 * 原生绘制的通知详情页：不用 WebView 渲染正文，用玻璃卡片重排标题 / 正文 / 元信息，
 * 底部给「打开网页版」「复制链接」等操作，保持和 App 其它页面一致的视觉。
 */
@Composable
fun NoticeDetailContent(
    title: String,
    kindLabel: String,
    sender: String,
    time: String,
    content: String,
    url: String,
    busy: Boolean,
    status: String,
    onOpenWeb: () -> Unit,
    onCopyLink: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    /** 是否已完成（作业/考试）；null 表示不显示这个按钮 */
    done: Boolean? = null,
    onToggleDone: (() -> Unit)? = null
) {
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = MjuSpacing.screenHorizontal)
            .padding(bottom = MjuSpacing.md),
        verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
    ) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            level = GlassSurfaceLevel.HERO,
            shape = MjuRadius.lgShape,
            contentPadding = PaddingValues(20.dp),
            tint = LiquidColors.Blue
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassBadge(text = kindLabel, tone = GlassBadgeTone.ACCENT)
                Spacer(Modifier.weight(1f))
                Text(
                    listOf(sender, time).filter { it.isNotBlank() }.joinToString("  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (title.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
        }

        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            shape = MjuRadius.lgShape,
            contentPadding = PaddingValues(20.dp)
        ) {
            if (content.isBlank()) {
                Text(
                    "这条通知没有正文，点下面「打开网页版」查看完整内容。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    content,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (status.isNotBlank()) {
            Text(
                status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(
                text = if (busy) "处理中…" else "打开网页版",
                onClick = onOpenWeb,
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                loading = busy,
                enabled = !busy,
                modifier = Modifier.weight(1.25f)
            )
            GlassButton(
                text = "复制链接",
                onClick = onCopyLink,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                enabled = !busy && url.isNotBlank(),
                modifier = Modifier.weight(0.9f)
            )
        }
        if (onRefresh != null) {
            GlassButton(
                text = "刷新详情",
                onClick = onRefresh,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (done != null && onToggleDone != null) {
            GlassButton(
                text = if (done) "撤销「已完成」标记" else "标记为已完成",
                onClick = onToggleDone,
                variant = if (done) GlassButtonVariant.SECONDARY else GlassButtonVariant.TONAL,
                size = GlassButtonSize.COMPACT,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
