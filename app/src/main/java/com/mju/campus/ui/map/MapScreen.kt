package com.mju.campus.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.mju.campus.ui.theme.GlassIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import com.mju.campus.BuildConfig
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.Weeks
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.resume

/**
 * 校园地图：assets/web 下是离线可用的 MapLibre 应用。
 * 用 WebViewAssetLoader 走 https 源，规避 file:// 的跨域限制。
 *
 * ## Android WebView 与桌面 Chrome 的差异（这次踩的坑）
 *
 * 1. **CSS `inset` 简写要 Chrome 87+**。`#map{position:fixed;inset:0}` 在旧 WebView 上
 *    整条声明被丢弃 → 容器高度 0 → MapLibre 画到 0×0 画布 → **一片空白**。
 *    桌面和 DevTools 手机模拟都是新 Chrome，所以"看着能跑"。
 *    修法：CSS 里显式写 top/right/bottom/left/width/height，另外 index.html
 *    里再加一段脚本按窗口尺寸兜底。
 *
 * 2. **WebView 的 HTTP 缓存按 URL 走**。APK 升级后 `appassets.androidplatform.net`
 *    下面的 `app.js` 还是同一个 URL，可能命中旧缓存 → 换了地图却不生效。
 *    修法：版本号变化时 `clearCache(true)`。
 *
 * 3. **没有 WebChromeClient 就收不到 console / JS 报错**。出问题时只能看到白屏。
 *    修法：挂一个，把错误回传给原生层并显示在界面上。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapScreen(
    courses: List<Course> = emptyList(),
    settings: AppSettings = AppSettings(),
    termLabel: String = "本学期",
    pendingRoom: String? = null,
    onConsumePendingRoom: () -> Unit = {},
    onNavStateChanged: (NavLiveState?) -> Unit = {},
    stopNavTrigger: Int = 0,
    openRouteTrigger: Int = 0,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var indoorOpen by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var askedNotif by remember { mutableStateOf(false) }
    var pendingGeo by remember { mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null) }
    // 页面每加载完一次就 +1：地图 WebView 重建 / 重新加载后靠它重新注入课表，
    // 不再只依赖「进页面时那一次」注入
    var pageGen by remember { mutableStateOf(0) }
    val currentWeek = remember(settings.weekStartMillis, settings.totalWeeks) {
        Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks)
    }
    val scheduleJson = remember(courses, termLabel, currentWeek, settings.totalWeeks) {
        coursesToJson(
            courses = courses,
            termLabel = termLabel,
            currentWeek = currentWeek,
            totalWeeks = settings.totalWeeks
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val geoOk = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        pendingGeo?.let { (origin, cb) ->
            cb.invoke(origin, geoOk, false)
            pendingGeo = null
        }
    }

    LaunchedEffect(stopNavTrigger) {
        if (stopNavTrigger > 0) {
            webView?.evaluateJavascript("window.MJU && window.MJU.clearRoute()", null)
            onNavStateChanged(null)
            NavNotificationHelper.cancel(context)
        }
    }

    LaunchedEffect(openRouteTrigger) {
        if (openRouteTrigger > 0) {
            webView?.evaluateJavascript("window.MJU && window.MJU.showTab('route')", null)
        }
    }

    BackHandler(enabled = indoorOpen) {
        webView?.evaluateJavascript("window.MJU && window.MJU.exitIndoor()", null)
        indoorOpen = false
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val assetLoader = WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                    .build()

                // 升级或更新 Web 资产后清一次缓存：否则 WebView 会继续用旧 URL 下的旧 JS/CSS
                val prefs = ctx.getSharedPreferences("mju_map", android.content.Context.MODE_PRIVATE)
                val assetStamp = "${BuildConfig.VERSION_CODE}-7"
                val cachedStamp = prefs.getString("asset_stamp", "")

                WebView(ctx).apply {
                    setBackgroundColor(AndroidColor.parseColor("#0a1020"))
                    // 明确要求硬件层：WebGL 需要它
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    if (cachedStamp != assetStamp) {
                        clearCache(true)
                        prefs.edit().putString("asset_stamp", assetStamp).apply()
                    }
                    if (BuildConfig.DEBUG) {
                        WebView.setWebContentsDebuggingEnabled(true)
                    }

                    this.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        setGeolocationEnabled(true)
                        allowFileAccess = true
                        allowContentAccess = true
                        mediaPlaybackRequiresUserGesture = false
                        // 资产是打包在 APK 里的，禁用 HTTP 缓存确保更新后立刻生效
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    }

                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onIndoorChanged(open: Boolean) {
                            post { indoorOpen = open }
                        }

                        /** 导航进度推送：同时驱动 App 顶部灵动岛胶囊与系统实时进度通知。 */
                        @JavascriptInterface
                        fun onNavigationUpdate(json: String) {
                            val st = NavLiveState.parse(json)
                            post {
                                onNavStateChanged(st)
                                if (st != null && Build.VERSION.SDK_INT >= 33 && !askedNotif &&
                                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    askedNotif = true
                                    permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                                }
                                NavNotificationHelper.update(ctx, st)
                            }
                        }

                        /** JS 侧的异常 / 超时都从这里回来，直接显示在界面上，不用抓 logcat。 */
                        @JavascriptInterface
                        fun log(msg: String) {
                            post { errorText = msg }
                        }
                    }, "MjuHost")

                    webChromeClient = object : WebChromeClient() {
                        override fun onGeolocationPermissionsShowPrompt(
                            origin: String,
                            callback: GeolocationPermissions.Callback,
                        ) {
                            val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (fine || coarse) {
                                callback.invoke(origin, true, false)
                            } else {
                                pendingGeo = origin to callback
                                val perms = mutableListOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                                if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
                                permLauncher.launch(perms.toTypedArray())
                            }
                        }

                        override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                            val text = "${cm.message()} (${cm.sourceId()}:${cm.lineNumber()})"
                            if (cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR &&
                                !isBenignConsoleError(cm.message())
                            ) {
                                post { errorText = "JS: " + cm.message() }
                            }
                            android.util.Log.d("MapWebView", text)
                            return true
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            view.post { pageGen++ }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: android.webkit.WebResourceError,
                        ) {
                            if (request.isForMainFrame) {
                                post { errorText = "页面加载失败: ${error.description}" }
                            }
                        }
                    }

                    loadUrl("https://appassets.androidplatform.net/assets/web/index.html?v=${BuildConfig.VERSION_CODE}-6")
                    webView = this
                }
            },
            update = { webView = it },
        )

        // 从校园页或课表教室进入时，左上角提供悬浮液态玻璃返回按钮
        if (onBack != null) {
            GlassIconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 10.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // 出错时盖一层提示：不然用户只看到黑屏，什么都不知道
        errorText?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF2B3261E))
                    .padding(12.dp)
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }

    LaunchedEffect(webView, scheduleJson, pendingRoom, pageGen) {
        val wv = webView ?: return@LaunchedEffect
        var ready = false
        var tries = 0
        // 24 秒上限：低端机上 MapLibre 初始化 + geojson 解析确实可能十几秒
        while (!ready && tries < 200) {
            ready = evalJs(wv, "!!(window.MJU && window.MJU.ready())") == "true"
            if (!ready) delay(120)
            tries++
        }
        if (!ready) return@LaunchedEffect
        errorText = null
        evalJs(wv, "window.MJU.importSchedule($scheduleJson)")
        if (!pendingRoom.isNullOrBlank()) {
            val q = JsonPrimitive(pendingRoom).toString()
            evalJs(wv, "window.MJU.navigateToRoom($q)")
            onConsumePendingRoom()
        }
    }
}

/**
 * Chromium / 部分 OEM WebView（vivo OriginOS 等）在页面滚动或系统手势期间会打这条
 * 控制台错误：它是浏览器自己的“不能取消 touchmove”提示，不影响地图手势。
 * 把这类已知噪音过滤掉，不能让它盖住真正的地图异常。
 */
private fun isBenignConsoleError(message: String): Boolean {
    val lower = message.lowercase()
    return lower.contains("ignored attempt to cancel a touchmove event") ||
        lower.contains("unable to preventdefault inside passive event listener")
}

private suspend fun evalJs(wv: WebView, script: String): String =
    suspendCancellableCoroutine { cont ->
        wv.post {
            wv.evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(value.orEmpty())
            }
        }
    }

private fun coursesToJson(
    courses: List<Course>,
    termLabel: String,
    currentWeek: Int,
    totalWeeks: Int
): String {
    val arr = buildJsonArray {
        for (c in courses) {
            add(buildJsonObject {
                put("id", c.id)
                put("name", c.name)
                put("teacher", c.teacher)
                put("room", c.location)
                // 0 在部分数据源里代表周日，统一折成 7，别让周日课整列消失
                put("day", if (c.dayOfWeek == 0) 7 else c.dayOfWeek)
                put("startSection", c.startPeriod)
                put("endSection", c.endPeriod)
                put("weeks", c.weeks)
                // 周次集合由 Kotlin 侧 Weeks.parse 算好下发，前端不再自己解析文本
                put("activeWeeks", buildJsonArray {
                    Weeks.parse(c.weeks).sorted().forEach { add(JsonPrimitive(it)) }
                })
                put("weekText", c.weekText)
                put("colorIndex", c.colorIndex)
            })
        }
    }
    val maxSection = courses.maxOfOrNull { maxOf(it.startPeriod, it.endPeriod) } ?: 12
    return buildJsonObject {
        put("term", termLabel.ifBlank { "本学期" })
        put("currentWeek", currentWeek)
        put("totalWeeks", totalWeeks.coerceAtLeast(1))
        put("maxSection", maxSection.coerceIn(12, 14))
        put("stamp", System.currentTimeMillis())
        put("courses", arr)
    }.toString()
}
