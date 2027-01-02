package com.mju.campus.ui.passcode

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.platform.web.CampusPageClient
import com.mju.campus.platform.web.PassCodePortal
import com.mju.design.components.CampusWebShell
import com.mju.design.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme

/**
 * 校园通行码网页认证与官方原网页兜底容器：
 * - [MODE_LOGIN]：统一身份认证网页登录，完成后提取真实浏览器 `wx-token` 与 Cookie 返回原生；
 * - [MODE_WEB]：完整官方通行码原网页（`http://doorwx.mju.edu.cn/wx/myQRCode?isNotScan=true`）。
 */
class PassCodeWebActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_WEB
        val seedToken = intent.getStringExtra(EXTRA_SEED_TOKEN).orEmpty()
        val seedCookie = intent.getStringExtra(EXTRA_SEED_COOKIE).orEmpty()
        if (mode == MODE_LOGIN) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            val lp = window.attributes
            lp.screenBrightness = 0.92f
            window.attributes = lp
        }
        enableEdgeToEdge()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    PassCodeWebContent(
                        loginOnly = mode == MODE_LOGIN,
                        seedToken = seedToken,
                        seedCookie = seedCookie,
                        onBack = { finish() },
                        onTokenCaptured = { wxToken, cookie ->
                            setResult(
                                Activity.RESULT_OK,
                                Intent()
                                    .putExtra(EXTRA_WX_TOKEN, wxToken)
                                    .putExtra(EXTRA_COOKIE, cookie)
                            )
                            finish()
                        }
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_LOGIN = "login"
        const val MODE_WEB = "web"
        const val EXTRA_TICKET = "cas_ticket"
        const val EXTRA_WX_TOKEN = "wx_token"
        const val EXTRA_COOKIE = "cookie_header"
        private const val EXTRA_SEED_TOKEN = "seed_token"
        private const val EXTRA_SEED_COOKIE = "seed_cookie"

        fun createLoginIntent(context: Context): Intent =
            Intent(context, PassCodeWebActivity::class.java).putExtra(EXTRA_MODE, MODE_LOGIN)

        fun createWebIntent(context: Context, seedToken: String = "", seedCookie: String = ""): Intent =
            Intent(context, PassCodeWebActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_WEB)
                .putExtra(EXTRA_SEED_TOKEN, seedToken)
                .putExtra(EXTRA_SEED_COOKIE, seedCookie)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PassCodeWebContent(
    loginOnly: Boolean,
    seedToken: String,
    seedCookie: String,
    onBack: () -> Unit,
    onTokenCaptured: (String, String) -> Unit
) {
    var progress by remember { mutableIntStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val portal = remember(loginOnly, seedToken, seedCookie) {
        PassCodePortal(
            loginOnly = loginOnly,
            seedToken = seedToken,
            seedCookie = seedCookie,
            onTokenCaptured = onTokenCaptured
        )
    }

    CampusWebShell(
        title = if (loginOnly) "通行码统一身份认证" else "校园通行码（原网页）",
        subtitle = if (loginOnly) "完成登录后自动获取加密会话并返回" else "doorwx.mju.edu.cn 官方页面",
        progress = progress,
        loadError = loadError,
        progressColor = Color(0xFF35AE81),
        onBack = onBack,
        onReloadClearError = { loadError = null },
        onDisposeExtra = { portal.close() }
    ) { ctx ->
        WebView(ctx).apply {
            portal.configure(this)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                }
            }
            webViewClient = object : CampusPageClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                    val u = request.url.toString()
                    if (!MjuLinks.allowedDoorPass(u)) {
                        portal.onBlockedExternalNavigation(view, u)
                        return true
                    }
                    return false
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    return if (request.isForMainFrame && !MjuLinks.allowedDoorPass(u)) {
                        MjuLinks.forbiddenResponse()
                    } else {
                        null
                    }
                }

                override fun loading(view: WebView, url: String?) {
                    loadError = null
                    portal.cancelPending()
                }

                override fun pageReady(view: WebView, url: String) {
                    portal.pageFinished(view, url)
                }

                override fun unavailable(view: WebView, status: Int?) {
                    portal.cancelPending()
                    loadError = when (status) {
                        403 -> "校园通行码系统拒绝了本次访问"
                        else -> "无法打开校园通行码页面，请检查网络连接"
                    }
                }
            }
            loadUrl(portal.startUrl)
        }
    }
}
