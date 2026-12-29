package com.mju.campus.platform.web

import android.Manifest
import android.annotation.SuppressLint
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

internal const val CX_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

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
    modifier: Modifier = Modifier,
    onProgress: (Int) -> Unit = {},
    onPageFinished: (String) -> Unit = {}
) {
    val context = LocalContext.current
    if (!studentSessionReady(StudentSite.STUDY)) return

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

    val geoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        geoCallback?.let { (origin, callback) -> callback.invoke(origin, grants.values.any { it }, false) }
        geoCallback = null
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { allowed ->
        permissionRequest?.let { request ->
            if (allowed) request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else request.deny()
        }
        permissionRequest = null
    }

    Box(modifier.background(Color.White)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            onRelease = { view ->
                fileCallback?.onReceiveValue(null)
                fileCallback = null
                geoCallback?.let { (origin, callback) -> callback.invoke(origin, false, false) }
                geoCallback = null
                permissionRequest?.deny()
                permissionRequest = null
                view.stopLoading()
                view.destroy()
            },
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

                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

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
                            if (!StudyOrigin.allowsDeviceAccess(origin) || geoCallback != null) {
                                callback.invoke(origin, false, false)
                                return
                            }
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
                                geoLauncher.launch(arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                ))
                            }
                        }

                        override fun onPermissionRequest(request: PermissionRequest) {
                            if (!StudyOrigin.allowsDeviceAccess(request.origin.toString()) ||
                                PermissionRequest.RESOURCE_VIDEO_CAPTURE !in request.resources ||
                                permissionRequest != null
                            ) {
                                request.deny()
                                return
                            }
                            val cam = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (cam) {
                                request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                            } else {
                                permissionRequest = request
                                cameraLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }

                        override fun onPermissionRequestCanceled(request: PermissionRequest) {
                            if (permissionRequest === request) permissionRequest = null
                        }
                    }

                    if (url.isBlank() || !MjuLinks.allowed(url)) {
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
