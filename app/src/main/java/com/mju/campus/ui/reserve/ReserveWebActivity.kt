package com.mju.campus.ui.reserve

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.platform.web.CampusPageClient
import com.mju.campus.platform.web.ReservePortal
import com.mju.design.components.CampusWebShell
import com.mju.design.theme.LiquidBackground
import com.mju.design.theme.LiquidColors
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
    var progress by remember { mutableIntStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val portal = remember(loginOnly) { ReservePortal(loginOnly, onSessionCaptured) }

    CampusWebShell(
        title = if (loginOnly) "统一身份认证登录" else "图书馆预约（官方页）",
        subtitle = if (loginOnly) "登录完成后自动同步加密令牌并返回" else "支持座位平面图与研讨/特色空间申请表上传",
        progress = progress,
        loadError = loadError,
        progressColor = LiquidColors.Blue,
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

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    onOpenFileChooser(filePathCallback)
                    return true
                }
            }
            webViewClient = object : CampusPageClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean =
                    !MjuLinks.allowedReserve(request.url.toString())

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    return if (request.isForMainFrame && !MjuLinks.allowedReserve(u)) {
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
                        403 -> "图书馆预约系统拒绝了本次访问"
                        else -> "无法打开图书馆预约页，请确认已连接校园网或校内 VPN"
                    }
                }
            }
            loadUrl(portal.startUrl)
        }
    }
}
