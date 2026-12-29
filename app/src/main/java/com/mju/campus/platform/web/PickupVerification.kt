package com.mju.campus.platform.web

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.data.pickup.model.Credential
import kotlinx.coroutines.delay

/** 只观察本次验证带来的登录变化。保留教务等其他服务的 WebView 会话。 */
internal class PickupVerification(val verifyUrl: String, private val controller: PickupController) {
    var browser: WebView? = null
    private val original = credential()?.token
    var delivered = false
        private set

    private fun credential(): Credential? {
        val raw = CookieManager.getInstance().getCookie(verifyUrl).orEmpty()
        val cookies = raw.split(';').mapNotNull { part ->
            val key = part.substringBefore('=').trim()
            if (key.isEmpty() || '=' !in part) null else key to part.substringAfter('=').trim()
        }.toMap()
        return controller.pddDetectLogin(cookies)
    }

    fun check() {
        if (delivered || browser == null || controller.loginState.value.pddVerifyUrl != verifyUrl) return
        val current = credential() ?: return
        if (current.token == original) return
        delivered = true
        controller.onPddWebViewCredential(current)
    }

    fun confirm() {
        browser?.evaluateJavascript(
            "(function(){var b=document.querySelector('.btn-submit')||document.querySelector('[class*=\"submit\" i]');if(b)b.click();})()",
            null
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PickupVerificationBrowser(holder: PickupVerification, modifier: Modifier) {
    val verifyUrl = holder.verifyUrl
    LaunchedEffect(holder) {
        while (!holder.delivered) {
            delay(1_000)
            holder.check()
        }
    }
    AndroidView(
        modifier = modifier,
        onRelease = { view ->
            if (holder.browser === view) holder.browser = null
            view.stopLoading()
            view.destroy()
        },
        factory = { ctx ->
            val webView = WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                settings.userAgentString =
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val s = request.url.scheme
                        return s != "http" && s != "https"
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        holder.check()
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(msg: ConsoleMessage): Boolean = true
                }
                loadUrl(verifyUrl)
            }
            holder.browser = webView
            webView
        }
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TaobaoVerificationBrowser(
    controller: PickupController,
    riskUrl: String,
    modifier: Modifier
) {
    val handler = remember { Handler(Looper.getMainLooper()) }
    DisposableEffect(Unit) {
        onDispose { handler.removeCallbacksAndMessages(null) }
    }
    AndroidView(
        modifier = modifier,
        onRelease = { it.stopLoading(); it.destroy() },
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                val state = controller.loginState.value
                if (state.tbRiskUrl == riskUrl) {
                    state.tbWebviewCookies.forEach { (url, cookie) -> cm.setCookie(url, cookie) }
                }
                cm.flush()

                fun unbOf(ck: String): String? =
                    Regex("(?:^|; )unb=([^;]*)").find(ck)?.groupValues?.get(1)

                val baselineUnb = unbOf(cm.getCookie("https://www.taobao.com/") ?: "")
                var pageLeftRisk = false
                var delivered = false

                fun pass() {
                    if (delivered) return
                    delivered = true
                    handler.removeCallbacksAndMessages(null)
                    val ck = cm.getCookie("https://www.taobao.com/") ?: ""
                    if (controller.loginState.value.tbRiskUrl == riskUrl) controller.tbRiskCheckPassed(ck)
                }

                val poll = object : Runnable {
                    override fun run() {
                        if (delivered) return
                        val ck = cm.getCookie("https://www.taobao.com/") ?: ""
                        val unb = unbOf(ck)
                        val hasCookie2 = Regex("(?:^|; )cookie2=").containsMatchIn(ck)
                        if (hasCookie2 && !unb.isNullOrBlank() && unb != baselineUnb) {
                            pass()
                            return
                        }
                        if (pageLeftRisk) {
                            pass()
                            return
                        }
                        handler.postDelayed(this, 1500)
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        handler.removeCallbacks(poll)
                        if (url.contains("login.m.taobao.com") || url.contains("/iv/")) {
                            handler.postDelayed(poll, 1500)
                        } else {
                            pageLeftRisk = true
                            handler.postDelayed(poll, 500)
                        }
                    }
                }
                loadUrl(riskUrl)
                handler.postDelayed(poll, 3000)
            }
        }
    )
}
