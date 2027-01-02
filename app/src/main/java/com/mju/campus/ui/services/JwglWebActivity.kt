package com.mju.campus.ui.services

import android.annotation.SuppressLint
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.platform.web.StudentSite
import com.mju.campus.platform.web.studentSessionReady
import com.mju.campus.ui.theme.MjuCampusTheme
import com.mju.design.components.CampusWebShell
import com.mju.design.theme.LiquidBackground
import com.mju.design.theme.LiquidColors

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

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    var progress by remember { mutableIntStateOf(0) }
                    val sessionReady = studentSessionReady(StudentSite.ACADEMIC)

                    CampusWebShell(
                        title = title,
                        subtitle = "校内教务服务页面",
                        progress = progress,
                        loadError = null,
                        progressColor = LiquidColors.Blue,
                        ready = sessionReady,
                        onBack = { finish() },
                        onReloadClearError = {}
                    ) { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            MjuLinks.applyHardenedSettings(settings)
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                                    !MjuLinks.allowedJwglOnly(request?.url?.toString().orEmpty())

                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val u = request?.url?.toString().orEmpty()
                                    return if (MjuLinks.allowedJwglOnly(u)) null else MjuLinks.forbiddenResponse()
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                }
                            }
                            loadUrl(targetUrl)
                        }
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
