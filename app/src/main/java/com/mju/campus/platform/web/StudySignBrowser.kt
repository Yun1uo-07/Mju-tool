package com.mju.campus.platform.web

import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.net.MjuLinks
import kotlinx.coroutines.delay
import org.json.JSONTokener

/** 网页仅在学习通活动页加载完成后读取列表。页面跳转或退出会取消待执行的读取。 */
@Composable
internal fun StudySignBrowser(
    reload: Int,
    onProgress: (Float) -> Unit,
    onReading: () -> Unit,
    onResult: (String) -> Unit
) {
    if (!studentSessionReady(StudentSite.ACTIVITIES)) return
    var active by remember { mutableStateOf<WebView?>(null) }
    var busy by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(active, reload) {
        val browser = active ?: return@LaunchedEffect
        if (busy || finished) return@LaunchedEffect
        delay(1200)
        if (browser !== active || !StudyOrigin.isActivityPage(browser.url.orEmpty())) return@LaunchedEffect
        busy = true
        onReading()
        browser.evaluateJavascript(signListScript()) { value ->
            busy = false
            if (active === browser && !finished && StudyOrigin.isActivityPage(browser.url.orEmpty())) {
                finished = true
                val json = runCatching { JSONTokener(value).nextValue() as? String }.getOrNull()
                onResult(json.orEmpty())
            }
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        onRelease = { view ->
            active = null
            view.stopLoading()
            view.destroy()
        },
        factory = { context ->
            WebView(context).apply {
                MjuLinks.applyHardenedSettings(settings, CX_UA)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, icon: android.graphics.Bitmap?) {
                        active = null
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (StudyOrigin.isActivityPage(url.orEmpty())) active = view
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        !MjuLinks.allowed(request.url.toString())

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        if (MjuLinks.allowed(request.url.toString())) null else MjuLinks.forbiddenResponse()
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                        onProgress(newProgress / 100f)
                    }
                }
                loadUrl("https://mobilelearn.chaoxing.com/page/active/list")
            }
        }
    )
}
