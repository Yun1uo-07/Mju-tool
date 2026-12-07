package com.mju.campus.ui.reserve

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.net.MjuHttp
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.data.reserve.ReserveApi
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import com.mju.campus.ui.theme.MjuCampusTheme

/**
 * 图书馆预约认证与官方 H5 兜底容器：
 * - [MODE_LOGIN]：走统一身份认证 OAuth2（不写死一次性 code），登录后从 localStorage 自动提取 Blade-Auth 令牌并关闭；
 * - [MODE_WEB]：完整官方 H5 页面（支持研讨空间、特色空间申请表文件上传与平面座位图）。
 */
class ReserveWebActivity : ComponentActivity() {

    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val cb = filePathCallback
        filePathCallback = null
        cb?.onReceiveValue(if (uri != null) arrayOf(uri) else emptyArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_WEB
        if (mode == MODE_LOGIN) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        enableEdgeToEdge()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    ReserveWebContent(
                        loginOnly = mode == MODE_LOGIN,
                        onBack = { finish() },
                        onOpenFileChooser = { cb ->
                            filePathCallback?.onReceiveValue(emptyArray())
                            filePathCallback = cb
                            runCatching { filePickerLauncher.launch("*/*") }.onFailure {
                                filePathCallback?.onReceiveValue(emptyArray())
                                filePathCallback = null
                            }
                        },
                        onSessionCaptured = { sessionJson ->
                            setResult(
                                Activity.RESULT_OK,
                                Intent().putExtra(EXTRA_SESSION_JSON, sessionJson)
                            )
                            finish()
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(emptyArray())
        filePathCallback = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_LOGIN = "login"
        const val MODE_WEB = "web"
        const val EXTRA_SESSION_JSON = "session_json"

        fun createLoginIntent(context: Context): Intent =
            Intent(context, ReserveWebActivity::class.java).putExtra(EXTRA_MODE, MODE_LOGIN)

        fun createWebIntent(context: Context): Intent =
            Intent(context, ReserveWebActivity::class.java).putExtra(EXTRA_MODE, MODE_WEB)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ReserveWebContent(
    loginOnly: Boolean,
    onBack: () -> Unit,
    onOpenFileChooser: (ValueCallback<Array<Uri>>) -> Unit,
    onSessionCaptured: (String) -> Unit
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var captured by remember { mutableStateOf(false) }
    val handler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(Unit) {
        onDispose {
            handler.removeCallbacksAndMessages(null)
            webView?.destroy()
        }
    }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }

    fun probeToken(wv: WebView) {
        if (captured) return
        wv.evaluateJavascript(EXTRACT_SESSION_JS) { raw ->
            if (captured || raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return@evaluateJavascript
            // evaluateJavascript 返回带引号的 JSON 字符串，需反转为普通 JSON 对象串
            val unescaped = runCatching {
                org.json.JSONTokener(raw).nextValue() as? String
            }.getOrNull().orEmpty()
            if (unescaped.startsWith("{") && unescaped.contains("\"token\"")) {
                captured = true
                handler.removeCallbacksAndMessages(null)
                onSessionCaptured(unescaped)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = if (loginOnly) "统一身份认证登录" else "图书馆预约（官方页）",
            subtitle = if (loginOnly) "登录完成后自动同步加密令牌并返回" else "支持座位平面图与研讨/特色空间申请表上传",
            onBack = onBack,
            trailing = {
                GlassIconButton(onClick = {
                    loadError = null
                    webView?.reload()
                }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        )

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = LiquidColors.Blue
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        MjuLinks.applyHardenedSettings(settings, MjuHttp.UA)
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        val pollTask = object : Runnable {
                            override fun run() {
                                if (!captured && url?.contains(MjuLinks.RESERVE_HOST) == true) {
                                    probeToken(this@apply)
                                }
                                if (!captured) handler.postDelayed(this, 800)
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onPermissionRequest(request: PermissionRequest) {
                                request.grant(request.resources)
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                onOpenFileChooser(filePathCallback)
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest
                            ): Boolean {
                                val u = request.url.toString()
                                return !MjuLinks.allowedReserve(u)
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest
                            ): WebResourceResponse? {
                                val u = request.url.toString()
                                if (request.isForMainFrame && !MjuLinks.allowedReserve(u)) {
                                    return MjuLinks.forbiddenResponse()
                                }
                                return null
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                super.onPageFinished(view, url)
                                if (loginOnly && url?.contains(MjuLinks.RESERVE_HOST) == true) {
                                    probeToken(view)
                                    handler.removeCallbacks(pollTask)
                                    handler.postDelayed(pollTask, 600)
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    loadError = "无法打开图书馆预约页，请确认已连接校园网或校内 VPN（${error?.description}）"
                                }
                            }
                        }

                        loadUrl(ReserveApi.OAUTH_AUTHORIZE_URL)
                        webView = this
                    }
                },
                update = { webView = it }
            )

            loadError?.let { msg ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.Red.copy(alpha = 0.92f))
                        .padding(14.dp)
                ) {
                    Text(msg, color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private const val EXTRACT_SESSION_JS = """
(function() {
  try {
    var t = localStorage.getItem('TOKEN') || '';
    if (!t) return '';
    return JSON.stringify({
      token: t,
      refreshToken: localStorage.getItem('REFRESHTOKEN') || '',
      userId: String(localStorage.getItem('USERID') || ''),
      userName: String(localStorage.getItem('USERNAME') || ''),
      realName: String(localStorage.getItem('REALNAME') || ''),
      roleName: String(localStorage.getItem('ROLEIDNAME') || ''),
      account: String(localStorage.getItem('ACCOUNT') || ''),
      uuid: String(localStorage.getItem('UUID') || '')
    });
  } catch (e) {
    return '';
  }
})();
"""
