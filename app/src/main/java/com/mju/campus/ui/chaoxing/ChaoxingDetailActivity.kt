package com.mju.campus.ui.chaoxing

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.SecureStore
import kotlinx.coroutines.launch
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.common.NoticeDetailContent
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.MjuCampusTheme

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/**
 * 学习通通知详情。
 *
 * 两种视图：
 *  - **原生视图（默认）**：用玻璃卡片重排标题 / 正文 / 元信息，和 App 其它页面一致；
 *  - **网页视图**：需要交作业、看附件、做测验时切到内嵌浏览器，已注入登录 Cookie。
 */
class ChaoxingDetailActivity : ComponentActivity() {

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val content = intent.getStringExtra(EXTRA_CONTENT).orEmpty()
        val kindLabel = intent.getStringExtra(EXTRA_KIND).orEmpty().ifBlank { "通知" }
        val sender = intent.getStringExtra(EXTRA_SENDER).orEmpty()
        val time = intent.getStringExtra(EXTRA_TIME).orEmpty()
        val cookieEnc = intent.getStringExtra(EXTRA_COOKIE_ENC).orEmpty()
        val cookie = runCatching { SecureStore.decrypt(cookieEnc) }.getOrDefault("")
        val noticeId = intent.getStringExtra(EXTRA_NOTICE_ID).orEmpty()
        val initialDone = intent.getBooleanExtra(EXTRA_DONE, false)

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    var webMode by remember { mutableStateOf(false) }
                    var status by remember { mutableStateOf("") }
                    var done by remember { mutableStateOf(initialDone) }

                    BackHandler {
                        if (webMode) webMode = false else finish()
                    }

                    Column(Modifier.fillMaxSize()) {
                        // 顶部
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconButton(onClick = {
                                if (webMode) webMode = false else finish()
                            }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (webMode) "网页版" else kindLabel + "详情",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!webMode && title.isNotBlank()) {
                                    Text(
                                        title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            GlassChip(
                                label = if (webMode) "原生" else "网页",
                                selected = false,
                                onClick = { webMode = !webMode }
                            )
                        }

                        AnimatedContent(
                            targetState = webMode,
                            transitionSpec = {
                                (fadeIn(tween(220))).togetherWith(fadeOut(tween(160)))
                            },
                            label = "detail-mode"
                        ) { isWeb ->
                            if (isWeb) {
                                WebViewPane(
                                    url = url,
                                    cookie = cookie,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                NoticeDetailContent(
                                    title = title,
                                    kindLabel = kindLabel,
                                    sender = sender,
                                    time = time,
                                    content = content,
                                    url = url,
                                    busy = false,
                                    status = status,
                                    onOpenWeb = {
                                        if (url.isBlank()) {
                                            status = "这条通知没有可打开的链接"
                                        } else {
                                            webMode = true
                                        }
                                    },
                                    onCopyLink = {
                                        if (url.isBlank()) {
                                            status = "没有可复制的链接"
                                        } else {
                                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("url", url))
                                            Toast.makeText(this@ChaoxingDetailActivity, "链接已复制", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    done = if (noticeId.isBlank()) null else done,
                                    onToggleDone = if (noticeId.isBlank()) null else {
                                        {
                                            val next = !done
                                            done = next
                                            status = if (next) "已标记为完成，列表里不再显示未读数字" else "已撤销完成标记"
                                            kotlinx.coroutines.MainScope().launch {
                                                val repo = com.mju.campus.data.AppRepository.get(this@ChaoxingDetailActivity)
                                                repo.markNoticeDone(noticeId, next)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun WebViewPane(url: String, cookie: String, modifier: Modifier = Modifier) {
        var progress by remember { mutableStateOf(0f) }
        Column(modifier) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.18f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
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
                                    "https://i.chaoxing.com",
                                    "https://notice.chaoxing.com",
                                    "https://mooc1.chaoxing.com",
                                    "https://mooc1-1.chaoxing.com",
                                    "https://mobilelearn.chaoxing.com",
                                    "https://passport2.chaoxing.com"
                                )) {
                                    for (part in cookie.split(";")) {
                                        val s = part.trim()
                                        if (s.isNotEmpty()) cm.setCookie(host, s)
                                    }
                                }
                                cm.flush()
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(v: WebView, u: String?) {
                                    super.onPageFinished(v, u)
                                    CookieManager.getInstance().flush()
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
                            if (url.isBlank()) {
                                loadDataWithBaseURL(
                                    null,
                                    "<html><body style='font-family:sans-serif;padding:24px;color:#666'>" +
                                        "这条通知没有可打开的链接。</body></html>",
                                    "text/html", "UTF-8", null
                                )
                            } else {
                                loadUrl(url)
                            }
                        }
                    }
                )
            }
        }
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CONTENT = "content"
        const val EXTRA_KIND = "kind"
        const val EXTRA_SENDER = "sender"
        const val EXTRA_TIME = "time"
        const val EXTRA_COOKIE_ENC = "cookie_enc"
        const val EXTRA_NOTICE_ID = "notice_id"
        const val EXTRA_DONE = "done"
    }
}
