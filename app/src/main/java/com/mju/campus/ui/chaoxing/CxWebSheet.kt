package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mju.campus.platform.web.CxWebView
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.MjuRadius

/**
 * 强液态玻璃页内完成面板：作业作答、签到提交、扫码确认均走同一抽屉。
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
    val theme = LocalAppAppearance.current
    var progress by remember { mutableIntStateOf(0) }
    var lastUrl by remember { mutableStateOf(url) }
    var submitted by remember { mutableStateOf(false) }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = title.ifBlank { "学习通" },
        subtitle = if (submitted) "网页已返回 · 点击右侧核对最新状态" else "完成后点击刷新状态即可同步",
        contentPadding = PaddingValues(bottom = 8.dp),
        trailing = {
            GlassButton(
                text = "刷新状态",
                onClick = {
                    submitted = true
                    onFinished()
                    onDismiss()
                },
                variant = if (submitted) GlassButtonVariant.PRIMARY else GlassButtonVariant.TONAL,
                size = GlassButtonSize.COMPACT
            )
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
        ) {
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
                        .background(theme.accent)
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(MjuRadius.smShape)
            ) {
                CxWebView(
                    url = url,
                    onProgress = { progress = it },
                    onPageFinished = { u ->
                        lastUrl = u
                        if (u.contains("/work/list") || u.contains("/exam/list") || u.contains("studentSign")) {
                            if (u != url) submitted = true
                        }
                    }
                )
            }
        }
    }
}
