package com.mju.campus.ui.classroom

import android.annotation.SuppressLint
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
import com.mju.campus.data.TermCalculator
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
 * 网页模式查空闲教室。
 *
 * 为什么需要它：正方教务的「查询空闲教室」接口依赖服务端会话里的**菜单访问状态**，
 * 用纯 OkHttp 从外部调用时，即使 Cookie 正确也常被判定为未访问而返回 HTML 错误页。
 * 这里把 WebView 打开到该页面（等价于用户在网页里点进这个菜单），
 * 然后在**同源上下文**里用同步 XHR 发查询请求，Cookie / Referer / 会话状态全部天然正确。
 */
class ClassroomWebActivity : ComponentActivity() {

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        val auto = TermCalculator.autoTerm()
        val year = intent.getStringExtra(EXTRA_YEAR).orEmpty().ifBlank { auto.xnm.toString() }
        val term = intent.getStringExtra(EXTRA_TERM).orEmpty().ifBlank { auto.jwglXqm }
        val zcd = intent.getIntExtra(EXTRA_ZCD, 0)
        val jcd = intent.getIntExtra(EXTRA_JCD, 0)
        val xqj = intent.getIntExtra(EXTRA_XQJ, 1)
        val keyword = intent.getStringExtra(EXTRA_KEYWORD).orEmpty()
        val minSeats = intent.getIntExtra(EXTRA_MIN_SEATS, 0)
        val buildingId = intent.getStringExtra(EXTRA_BUILDING).orEmpty()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    var progress by remember { mutableStateOf(0f) }
                    var status by remember { mutableStateOf("正在打开教务空闲教室页面…") }
                    var done by remember { mutableStateOf(false) }
                    var webView by remember { mutableStateOf<WebView?>(null) }
                    val bar by animateFloatAsState(progress, label = "cls-progress")

                    fun fireQuery(wv: WebView) {
                        if (done) return
                        done = true
                        status = "页面已就绪，正在查询…"
                        val js = buildQueryJs(year, term, zcd, jcd, xqj, keyword, minSeats, buildingId)
                        wv.evaluateJavascript(js) { }
                    }

                    BackHandler { finish() }

                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconButton(onClick = { finish() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "空闲教室 · 网页模式",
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

                                        addJavascriptInterface(
                                            Bridge { json ->
                                                val liveCookie = CookieManager.getInstance()
                                                    .getCookie("http://jwgl.mju.edu.cn")
                                                    .orEmpty()
                                                runOnUiThread {
                                                    setResult(
                                                        Activity.RESULT_OK,
                                                        Intent()
                                                            .putExtra(EXTRA_RESULT_JSON, json)
                                                            .putExtra(EXTRA_COOKIE, liveCookie)
                                                    )
                                                    finish()
                                                }
                                            },
                                            "MjuBridge"
                                        )

                                        webViewClient = object : WebViewClient() {
                                            override fun onPageFinished(v: WebView, url: String?) {
                                                super.onPageFinished(v, url)
                                                CookieManager.getInstance().flush()
                                                // 页面加载完成后再发查询，保证会话状态已建立
                                                v.postDelayed({ fireQuery(v) }, 900)
                                            }

                                            override fun shouldOverrideUrlLoading(
                                                v: WebView,
                                                request: WebResourceRequest
                                            ): Boolean = !MjuLinks.allowedJwglOnly(request.url.toString())

                                            override fun shouldInterceptRequest(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): WebResourceResponse? {
                                                val u = request?.url?.toString().orEmpty()
                                                if (u.isNotBlank() && !MjuLinks.allowedJwglOnly(u)) {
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
                                            }
                                        }
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                                progress = newProgress / 100f
                                            }
                                        }

                                        loadUrl(
                                            "http://jwgl.mju.edu.cn/jwglxt/cdjy/cdjy_cxKxcdlb.html" +
                                                "?gnmkdm=N2155&layout=default"
                                        )
                                        webView = this
                                    }
                                },
                                update = { webView = it }
                            )
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            GlassButton(
                                text = "手动重新查询",
                                onClick = {
                                    val wv = webView
                                    if (wv != null) {
                                        done = false
                                        fireQuery(wv)
                                    }
                                },
                                primary = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    /** JS 回调桥。 */
    private class Bridge(private val onResult: (String) -> Unit) {
        @JavascriptInterface
        fun onJson(json: String) = onResult(json)
    }

    companion object {
        const val EXTRA_YEAR = "year"
        const val EXTRA_TERM = "term"
        const val EXTRA_ZCD = "zcd"
        const val EXTRA_JCD = "jcd"
        const val EXTRA_XQJ = "xqj"
        const val EXTRA_KEYWORD = "keyword"
        const val EXTRA_MIN_SEATS = "min_seats"
        const val EXTRA_BUILDING = "building"
        const val EXTRA_RESULT_JSON = "result_json"
        const val EXTRA_COOKIE = "cookie"

        /** 同源同步 XHR：直接打 doType=query，把 JSON 通过 MjuBridge 回传。 */
        fun buildQueryJs(
            year: String,
            term: String,
            zcd: Int,
            jcd: Int,
            xqj: Int,
            keyword: String,
            minSeats: Int,
            buildingId: String
        ): String {
            val kw = keyword.replace("\\", "\\\\").replace("'", "\\'")
            return """
                (function () {
                  try {
                    var body = 'xqh_id=1&xnm=$year&xqm=$term&cdlb_id=&cdejlb_id=' +
                      '&qszws=${if (minSeats > 0) minSeats else ""}&jszws=&cdmc=' + encodeURIComponent('$kw') +
                      '&lh=$buildingId&jyfs=0&cdjylx=&sfbhkc=' +
                      '&zcd=$zcd&xqj=$xqj&jcd=$jcd' +
                      '&_search=false&nd=' + Date.now() +
                      '&queryModel.showCount=200&queryModel.currentPage=1' +
                      '&queryModel.sortName=cdbh+&queryModel.sortOrder=asc&time=1';
                    var x = new XMLHttpRequest();
                    x.open('POST', '/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155', false);
                    x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
                    x.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
                    x.send(body);
                    var t = x.responseText || '';
                    MjuBridge.onJson(t);
                  } catch (e) {
                    MjuBridge.onJson('');
                  }
                })()
            """.trimIndent()
        }
    }
}
