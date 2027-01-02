package com.mju.design.components

import android.content.Context
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LiquidTopBar
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing

/**
 * 校内认证 / H5 官方兜底页共用 WebView 壳子：
 * 统一承载顶栏、刷新按钮、加载进度条、返回栈拦截、生命周期销毁与底部错误横幅。
 */
@Composable
fun CampusWebShell(
    title: String,
    subtitle: String,
    progress: Int,
    loadError: String?,
    progressColor: Color = LiquidColors.Blue,
    ready: Boolean = true,
    showReload: Boolean = true,
    onBack: () -> Unit,
    onReloadClearError: () -> Unit = {},
    onDisposeExtra: () -> Unit = {},
    onReleaseWebView: ((WebView) -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    createWebView: (Context) -> WebView
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    val semantic = LocalMjuSemanticColors.current

    DisposableEffect(Unit) {
        onDispose {
            onDisposeExtra()
            if (onReleaseWebView == null) {
                webView?.stopLoading()
                webView?.destroy()
            }
        }
    }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            trailing = {
                if (showReload) {
                    GlassIconButton(
                        onClick = {
                            onReloadClearError()
                            webView?.reload()
                        },
                        contentDescription = "刷新网页"
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        )

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = progressColor
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (ready) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> createWebView(ctx).also { webView = it } },
                    update = { webView = it },
                    onRelease = { view -> onReleaseWebView?.invoke(view) }
                )
            }

            loadError?.let { msg ->
                GlassCard(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(MjuSpacing.md)
                        .fillMaxWidth(),
                    level = GlassSurfaceLevel.OVERLAY,
                    shape = MjuRadius.smShape,
                    tint = semantic.danger,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        msg,
                        color = semantic.danger,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        bottomBar?.invoke()
    }
}
