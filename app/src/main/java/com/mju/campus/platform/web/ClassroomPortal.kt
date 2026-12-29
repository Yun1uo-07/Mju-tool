package com.mju.campus.platform.web

import android.content.Context
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.mju.campus.data.net.MjuLinks

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/** 只有教务空教室页面能执行查询。认证跳转、窗口关闭后不复用旧的定时任务。 */
internal class ClassroomPortal(
    private val year: String,
    private val term: String,
    private val zcd: Int,
    private val jcd: Int,
    private val xqj: Int,
    private val keyword: String,
    private val minSeats: Int,
    private val buildingId: String,
    private val categoryId: String,
    private val seedCookie: String = "",
    private val onProgress: (Int) -> Unit = {},
    private val onQuery: () -> Unit = {},
    private val onUnavailable: (Int?) -> Unit,
    private val onNeedLogin: () -> Unit,
    private val onResult: (String, String) -> Unit
) {
    private var current: WebView? = null
    private var finished = false
    private var requested = false
    private var canQuery = false
    private var reloadNeeded = false
    private var pending: Runnable? = null

    private fun cancelPending(view: WebView) {
        pending?.let { view.removeCallbacks(it) }
        pending = null
    }

    fun retry(): Boolean {
        val view = current ?: return false
        if (finished) return false
        if (reloadNeeded) {
            reloadNeeded = false
            view.reload()
            return true
        }
        if (!canQuery || !MjuLinks.isClassroomPage(view.url)) return false
        cancelPending(view)
        requested = true
        onQuery()
        val script = classroomPageScript(year, term, zcd, jcd, xqj, keyword, minSeats, buildingId, categoryId)
        view.evaluateJavascript(script, null)
        return true
    }

    private fun afterPage(view: WebView, url: String?) {
        if (current !== view || finished || view.url != url) return
        cancelPending(view)
        CookieManager.getInstance().flush()
        val isPage = MjuLinks.isClassroomPage(url)
        canQuery = isPage
        val login = url != null && (url.contains("authserver") || url.contains("login_slogin"))
        if ((!isPage && !login) || requested) return
        val action = Runnable {
            if (current !== view || finished || view.url != url || requested) return@Runnable
            if (isPage) retry() else onNeedLogin()
        }
        pending = action
        view.postDelayed(action, if (isPage) 800L else 2500L)
    }

    fun createView(context: Context): WebView = WebView(context).apply {
        current = this
        canQuery = false
        reloadNeeded = false
        finished = false
        requested = false
        MjuLinks.applyHardenedSettings(settings, UA)
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(this, true)
        if (seedCookie.isNotBlank()) {
            seedCookie.split(";").map { it.trim() }.filter { it.contains("=") }.forEach {
                cookies.setCookie(ORIGIN, it)
            }
            cookies.flush()
        }
        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onJson(json: String) {
                    post {
                        if (current !== this@apply || finished || !requested ||
                            !MjuLinks.isClassroomPage(url)) return@post
                        if (json.isBlank()) {
                            requested = false
                            onUnavailable(null)
                        } else {
                            finished = true
                            onResult(json, cookies.getCookie(ORIGIN).orEmpty())
                        }
                    }
                }
            },
            "MjuBridge"
        )
        webViewClient = object : CampusPageClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !MjuLinks.allowedJwglOnly(request.url.toString())

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (MjuLinks.allowedJwglOnly(request.url.toString())) null else MjuLinks.forbiddenResponse()

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
            }

            override fun loading(view: WebView, url: String?) {
                canQuery = false
                reloadNeeded = false
                if (view === current) {
                    cancelPending(view)
                    requested = false
                }
            }

            override fun unavailable(view: WebView, status: Int?) {
                if (view !== current || finished) return
                cancelPending(view)
                canQuery = false
                requested = false
                reloadNeeded = true
                onUnavailable(status)
            }

            override fun pageReady(view: WebView, url: String) = afterPage(view, url)
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (current === view) onProgress(newProgress)
            }
        }
        loadUrl("$ORIGIN/jwglxt/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default")
    }

    fun release(view: WebView) {
        if (view === current) {
            cancelPending(view)
            current = null
        }
        view.removeJavascriptInterface("MjuBridge")
        view.stopLoading()
        view.destroy()
    }

    private companion object {
        const val ORIGIN = "http://jwgl.mju.edu.cn"
    }
}
