package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.platform.web.CxWebView
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors

/**
 * 页内完成面板：作业作答、签到提交、扫码确认都走这一个 Sheet。
 *
 * 为什么不跳 Activity：做完一份作业回来要重新找列表位置，来回两次就迷路了。
 * Sheet 关掉直接回调刷新，列表当场变状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CxWebSheet(
    url: String,
    title: String,
    onDismiss: () -> Unit,
    onFinished: () -> Unit = {}
) {
    if (url.isBlank()) return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var progress by remember { mutableIntStateOf(0) }
    var lastUrl by remember { mutableStateOf(url) }
    var submitted by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title.ifBlank { "学习通" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (submitted) "网页已返回 · 核对最新状态" else "在网页完成后，点此核对最新状态",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (submitted) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                GlassChip(
                    label = "刷新状态",
                    selected = submitted,
                    onClick = {
                        submitted = true
                        onFinished()
                        onDismiss()
                    },
                    accent = LiquidColors.Mint
                )
                Spacer(Modifier.width(8.dp))
                GlassChip(label = "关闭", selected = false, onClick = onDismiss)
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.16f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((progress / 100f).coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(LiquidColors.Blue)
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
            ) {
                CxWebView(
                    url = url,
                    onProgress = { progress = it },
                    onPageFinished = { u ->
                        lastUrl = u
                        // 提交成功后学习通会跳回列表页；只认这一种回跳，避免误判
                        if (u.contains("/work/list") || u.contains("/exam/list") || u.contains("studentSign")) {
                            if (u != url) submitted = true
                        }
                    }
                )
            }
        }
    }
}

@Suppress("unused")
@Composable
private fun SheetLoadingBar(progress: Float) {
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth(),
        color = LiquidColors.Blue
    )
}

@Suppress("unused")
private val SheetGap = Arrangement.spacedBy(8.dp)
