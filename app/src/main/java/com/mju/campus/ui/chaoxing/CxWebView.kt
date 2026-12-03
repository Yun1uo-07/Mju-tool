package com.mju.campus.ui.chaoxing

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.mju.campus.data.net.MjuLinks

private const val CX_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private val CX_COOKIE_HOSTS = listOf(
    "https://i.chaoxing.com",
    "https://notice.chaoxing.com",
    "https://mooc1.chaoxing.com",
    "https://mooc1-1.chaoxing.com",
    "https://mooc1-api.chaoxing.com",
    "https://mobilelearn.chaoxing.com",
    "https://passport2.chaoxing.com",
    "https://p.cldisk.com",
    "https://pan-yz.cldisk.com"
)

/**
 * 学习通内嵌浏览器（作业作答 / 签到 / 扫码提交共用）。
 *
 * 补的三件事，缺一个作业页就「看起来坏了」：
 *  1. `onShowFileChooser` —— 上传答题照片 / 附件；
 *  2. `onGeolocationPermissionsShowPrompt` —— 定位签到取坐标；
 *  3. `onPermissionRequest` —— 拍照签到 / 扫一扫要 `getUserMedia`。
 *
 * 另外 [MjuLinks] 已放行 `*.cldisk.com` 与 `*.ananas.chaoxing.com`，
 * 否则题图与附件会被 `shouldInterceptRequest` 拦成 403。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CxWebView(
    url: String,
    cookie: String,
    modifier: Modifier = Modifier,
    onProgress: (Int) -> Unit = {},
    onPageFinished: (String) -> Unit = {}
) {
    val context = LocalContext.current

    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var geoCallback by remember { mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null) }
    var permissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = fileCallback
        fileCallback = null
        cb?.onReceiveValue(
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants.values.any { it }
        geoCallback?.let { (origin, cb) ->
            cb.invoke(origin, granted, false)
            geoCallback = null
        }
        permissionRequest?.let { req ->
            if (granted) req.grant(req.resources) else req.deny()
            permissionRequest = null
        }
    }

    fun askPermissions() {
        permLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    Box(modifier.background(Color.White)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    MjuLinks.applyHardenedSettings(settings, CX_UA)
                    settings.apply {
                        // 作业页有富文本 / 公式 / 录音，缓存和媒体都得开
                        cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        allowFileAccess = true
                        allowContentAccess = true
                    }

                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    if (cookie.isNotBlank()) {
                        for (host in CX_COOKIE_HOSTS) {
                            for (part in cookie.split(";")) {
                                val s = part.trim()
                                if (s.isNotEmpty()) cm.setCookie(host, s)
                            }
                        }
                        cm.flush()
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, u: String?) {
                            super.onPageFinished(view, u)
                            CookieManager.getInstance().flush()
                            onPageFinished(u.orEmpty())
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
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            onProgress(newProgress)
                        }

                        override fun onShowFileChooser(
                            view: WebView,
                            callback: ValueCallback<Array<Uri>>,
                            params: FileChooserParams
                        ): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            return runCatching {
                                filePicker.launch(params.createIntent())
                                true
                            }.getOrElse {
                                fileCallback = null
                                false
                            }
                        }

                        override fun onGeolocationPermissionsShowPrompt(
                            origin: String,
                            callback: GeolocationPermissions.Callback
                        ) {
                            val fine = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_FINE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                            val coarse = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_COARSE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                            if (fine || coarse) {
                                callback.invoke(origin, true, false)
                            } else {
                                geoCallback = origin to callback
                                askPermissions()
                            }
                        }

                        override fun onPermissionRequest(request: PermissionRequest) {
                            val cam = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (cam) {
                                request.grant(request.resources)
                            } else {
                                permissionRequest = request
                                askPermissions()
                            }
                        }

                        override fun onPermissionRequestCanceled(request: PermissionRequest) {
                            if (permissionRequest === request) permissionRequest = null
                        }
                    }

                    if (url.isBlank()) {
                        loadDataWithBaseURL(
                            null,
                            "<html><body style='font-family:sans-serif;padding:24px;color:#666'>" +
                                "没有可打开的地址。</body></html>",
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
