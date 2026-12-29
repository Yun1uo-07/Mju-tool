package com.mju.campus.platform.web

import android.annotation.SuppressLint
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidColors

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/** 让外部 Activity 能主动驱动 WebView 跳转（例如登录后自动打开课表页）。 */
class WebLoginController {
    internal var webView: WebView? = null
    fun loadUrl(url: String) {
        webView?.post { webView?.loadUrl(url) }
    }
    fun reload() {
        webView?.post { webView?.reload() }
    }
    fun currentUrl(): String = webView?.url.orEmpty()

    /** 在页面里执行 JS 并取回结果（主线程回调）。 */
    fun evaluate(js: String, onResult: (String) -> Unit) {
        webView?.post {
            webView?.evaluateJavascript(js) { value -> onResult(value.orEmpty()) }
        }
    }
}

/**
 * 通用内嵌网页登录页。
 *
 * 布局：顶部只有「返回 + 标题」，WebView 占满剩余空间，**「完成」按钮放在底部悬浮条**，
 * 不再挤在状态栏旁边。自动抓取只在 [isLoggedIn] 为真时触发；加载失败时允许在原页面重试。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(
    startUrl: String,
    title: String,
    hint: String,
    cookieUrl: String,
    onCancel: () -> Unit,
    onCookieReady: (String) -> Unit,
    isLoggedIn: (url: String, cookie: String) -> Boolean,
    statusText: String = "",
    busy: Boolean = false,
    controller: WebLoginController? = null,
    onPageFinished: ((url: String) -> Unit)? = null,
    allowedUrl: (String) -> Boolean = MjuLinks::allowed
) {
    var progress by remember { mutableFloatStateOf(0f) }
    var autoFired by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    val browser = controller ?: remember { WebLoginController() }
    var blockedHint by remember { mutableStateOf("") }

    val barProgress by animateFloatAsState(progress, label = "web-progress")

    fun readCookie(): String = CookieManager.getInstance().getCookie(cookieUrl).orEmpty()

    fun capture(url: String) {
        onPageFinished?.invoke(url)
        if (autoFired) return
        val c = readCookie()
        if (isLoggedIn(url, c)) {
            autoFired = true
            onCookieReady(c)
        }
    }

    BackHandler {
        val wv = browser.webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onCancel()
    }

    Column(Modifier.fillMaxSize()) {
        // ---- 顶部：返回 + 标题（不放按钮，避免挤在状态栏边）----
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassIconButton(onClick = onCancel) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }

        // ---- 进度条 ----
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Color.White.copy(alpha = 0.18f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(barProgress.coerceIn(0f, 1f))
                    .height(2.dp)
                    .background(Brush.horizontalGradient(listOf(LiquidColors.Blue, LiquidColors.Purple)))
            )
        }

        // ---- 网页：占满 ----
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        MjuLinks.applyHardenedSettings(settings, UA)
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        webViewClient = object : CampusPageClient() {
                            override fun loading(view: WebView, url: String?) {
                                failed = false
                                blockedHint = ""
                                pageLoaded = false
                            }

                            override fun unavailable(view: WebView, status: Int?) {
                                failed = true
                                pageLoaded = false
                                blockedHint = when (status) {
                                    403 -> "登录页面拒绝了本次访问"
                                    else -> "登录页面加载失败，请检查网络后重试"
                                }
                            }

                            override fun pageReady(view: WebView, url: String) {
                                if (browser.webView !== view || !allowedUrl(url)) return
                                CookieManager.getInstance().flush()
                                pageLoaded = true
                                capture(url)
                            }

                            override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(v, url, isReload)
                                if (ready && url != null && allowedUrl(url) && v.url == url) capture(url)
                            }

                            override fun shouldOverrideUrlLoading(
                                v: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                val target = request.url.toString()
                                if (!allowedUrl(target)) {
                                    if (request.isForMainFrame) {
                                        blockedHint = "已拦截非白名单页面跳转"
                                    }
                                    return true
                                }
                                blockedHint = ""
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val target = request?.url?.toString().orEmpty()
                                if (target.isNotBlank() && !allowedUrl(target)) {
                                    return MjuLinks.forbiddenResponse()
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?
                            ) {
                                handler?.cancel()
                                blockedHint = "证书校验失败，已终止连接"
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress / 100f
                            }
                        }

                        if (allowedUrl(startUrl)) {
                            loadUrl(startUrl)
                        } else {
                            blockedHint = "入口地址不在允许范围内"
                        }
                        browser.webView = this
                    }
                },
                onRelease = { view ->
                    if (browser.webView === view) browser.webView = null
                    view.stopLoading()
                    view.destroy()
                },
                update = { browser.webView = it }
            )
        }

        // ---- 底部：状态 + 完成（不再挤在顶部）----
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val effectiveStatus = blockedHint.ifBlank { statusText }
            if (effectiveStatus.isNotBlank() || busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busy) {
                        CircularProgressIndicator(
                            Modifier.size(13.dp),
                            strokeWidth = 2.dp,
                            color = LiquidColors.Blue
                        )
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(
                        effectiveStatus.ifBlank { "处理中…" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (blockedHint.isNotBlank()) MaterialTheme.colorScheme.error
                        else if (busy) LiquidColors.Blue
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            GlassButton(
                text = when {
                    failed -> "重新加载登录页"
                    busy -> "校验中…"
                    else -> "完成，回到 App"
                },
                onClick = {
                    if (failed) browser.reload()
                    else {
                        autoFired = true
                        onCookieReady(readCookie())
                    }
                },
                primary = true,
                enabled = !busy && (failed || pageLoaded),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
