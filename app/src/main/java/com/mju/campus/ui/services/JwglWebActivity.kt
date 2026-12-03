package com.mju.campus.ui.services

import android.annotation.SuppressLint
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.net.MjuHttp
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.MjuCampusTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * 低频教务服务通用 WebView（仅允许访问校内域名，自动注入已保存的教务 Cookie）。
 */
class JwglWebActivity : ComponentActivity() {

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "教务服务" }
        val targetUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
            .takeIf { MjuLinks.allowedJwglOnly(it) }
            ?: "http://jwgl.mju.edu.cn/jwglxt/xtgl/index_initMenu.html"

        val savedCookie = runBlocking {
            val enc = AppRepository.get(applicationContext).jwglConfig.first().cookieEnc
            runCatching { SecureStore.decrypt(enc) }.getOrDefault("")
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        if (savedCookie.isNotBlank()) {
            savedCookie.split(";").forEach { part ->
                val item = part.trim()
                if (item.contains("=")) {
                    cm.setCookie("http://jwgl.mju.edu.cn", item)
                }
            }
            cm.flush()
        }

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    var progress by remember { mutableFloatStateOf(0f) }
                    var webView by remember { mutableStateOf<WebView?>(null) }
                    val animatedProgress by animateFloatAsState(progress, label = "jwgl-web-progress")

                    BackHandler(enabled = webView?.canGoBack() == true) {
                        webView?.goBack()
                    }

                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconButton(onClick = { finish() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (animatedProgress in 0.01f..0.99f) {
                            Box(
                                Modifier
                                    .fillMaxWidth(animatedProgress)
                                    .height(2.dp)
                                    .background(LiquidColors.Blue)
                            )
                        }
                        AndroidView(
                            modifier = Modifier.fillMaxSize().background(Color.White),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    MjuLinks.applyHardenedSettings(settings, MjuHttp.UA)
                                    settings.setSupportZoom(true)
                                    settings.builtInZoomControls = true
                                    settings.displayZoomControls = false
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            progress = newProgress / 100f
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                            val u = request?.url?.toString().orEmpty()
                                            return !MjuLinks.allowedJwglOnly(u)
                                        }

                                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                            val u = request?.url?.toString().orEmpty()
                                            return if (MjuLinks.allowedJwglOnly(u)) null else MjuLinks.forbiddenResponse()
                                        }

                                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                            handler?.cancel()
                                        }
                                    }
                                    loadUrl(targetUrl)
                                    webView = this
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_URL = "url"
    }
}
