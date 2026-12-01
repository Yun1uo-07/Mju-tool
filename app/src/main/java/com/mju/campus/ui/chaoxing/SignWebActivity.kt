package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.content.Intent
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.mju.campus.data.SecureStore
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.MjuCampusTheme

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/**
 * 用 WebView 在 `mobilelearn.chaoxing.com` 同源上下文里拉签到活动列表。
 *
 * 为什么要这么做：`activelist` 接口的会话 Cookie 是按域名隔离的，
 * 从 OkHttp 直接带 `i.chaoxing.com` 的 Cookie 去请求 `mobilelearn.chaoxing.com`
 * 会拿到登录页 HTML（表现为「会话失效」）。
 * 在 WebView 里打开该站点后，Cookie 天然正确，再用同步 XHR 取 JSON 回传即可。
 */
class SignWebActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        val cookieEnc = intent.getStringExtra(EXTRA_COOKIE_ENC).orEmpty()
        val cookie = runCatching { SecureStore.decrypt(cookieEnc) }.getOrDefault("")

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    Content(cookie = cookie, onBack = { finish() })
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Content(cookie: String, onBack: () -> Unit) {
        var progress by remember { mutableStateOf(0f) }
        var status by remember { mutableStateOf("正在打开学习通签到页…") }
        var done by remember { mutableStateOf(false) }
        var webView by remember { mutableStateOf<WebView?>(null) }
        val bar by animateFloatAsState(progress, label = "sign-progress")

        fun fire(wv: WebView) {
            if (done) return
            done = true
            status = "正在读取签到列表…"
            wv.evaluateJavascript(buildJs(), null)
        }

        BackHandler { onBack() }

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "学习通签到",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.18f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(bar.coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(Brush.horizontalGradient(listOf(LiquidColors.Blue, LiquidColors.Purple)))
                )
            }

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
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)
                            if (cookie.isNotBlank()) {
                                for (host in listOf(
                                    "https://mobilelearn.chaoxing.com",
                                    "https://i.chaoxing.com",
                                    "https://notice.chaoxing.com",
                                    "https://mooc1.chaoxing.com",
                                    "https://passport2.chaoxing.com"
                                )) {
                                    for (part in cookie.split(";")) {
                                        val s = part.trim()
                                        if (s.isNotEmpty()) cm.setCookie(host, s)
                                    }
                                }
                                cm.flush()
                            }

                            addJavascriptInterface(
                                Bridge { json ->
                                    runOnUiThread {
                                        if (json.isBlank()) {
                                            setResult(Activity.RESULT_CANCELED)
                                        } else {
                                            setResult(
                                                Activity.RESULT_OK,
                                                Intent().putExtra(EXTRA_RESULT_JSON, json)
                                            )
                                        }
                                        finish()
                                    }
                                },
                                "MjuSignBridge"
                            )

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(v: WebView, url: String?) {
                                    super.onPageFinished(v, url)
                                    CookieManager.getInstance().flush()
                                    v.postDelayed({ fire(v) }, 1200)
                                }

                                override fun shouldOverrideUrlLoading(
                                    v: WebView,
                                    request: WebResourceRequest
                                ): Boolean = !MjuLinks.allowed(request.url.toString())

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val u = request?.url?.toString().orEmpty()
                                    if (u.isNotBlank() && !MjuLinks.allowed(u)) return MjuLinks.forbiddenResponse()
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?
                                ) {
                                    handler?.cancel()
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress / 100f
                                }
                            }

                            loadUrl("https://mobilelearn.chaoxing.com/page/active/list")
                            webView = this
                        }
                    },
                    update = { webView = it }
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                GlassButton(
                    text = "重新读取",
                    onClick = {
                        val wv = webView
                        if (wv != null) {
                            done = false
                            fire(wv)
                        }
                    },
                    primary = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    private class Bridge(private val onResult: (String) -> Unit) {
        @JavascriptInterface
        fun onJson(json: String) = onResult(json)
    }

    companion object {
        const val EXTRA_COOKIE_ENC = "cookie_enc"
        const val EXTRA_RESULT_JSON = "result_json"

        /**
         * 在学习通签到页内拉 activelist。
         * 先试 `v2/apis/active/student/activelist`，失败再试老的 `v1/activity/list`。
         */
        fun buildJs(): String = """
            (function () {
              function post(url, body) {
                try {
                  var x = new XMLHttpRequest();
                  x.open('POST', url, false);
                  x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
                  x.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
                  x.send(body);
                  return x.responseText || '';
                } catch (e) { return ''; }
              }
              var t = post('/v2/apis/active/student/activelist',
                'fid=0&time=' + Date.now());
              if (t && t.charAt(0) === '{') { MjuSignBridge.onJson(t); return; }
              t = post('/v1/activity/list', 'fid=0&time=' + Date.now());
              if (t && t.charAt(0) === '{') { MjuSignBridge.onJson(t); return; }
              MjuSignBridge.onJson('');
            })()
        """.trimIndent()
    }
}
