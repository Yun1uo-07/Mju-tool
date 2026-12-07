package com.mju.campus.ui.pickup

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.WebViewAssetLoader
import com.mju.campus.data.pickup.api.AppLog
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 京东滑块 / 顺丰极验 v4 安全验证原生 Activity。
 * 使用纯 View Activity 承载 WebView，避免部分设备 Compose 弹窗内 WebView 不出帧（白屏）。
 * 结果通过 [onResult] 回传：null 表示用户取消；非 null 为前端桥回传 JSON。
 */
class PickupCaptchaActivity : Activity() {

    companion object {
        const val EXTRA_URL = "url"
        /** true=本地 assets 页（顺丰极验 sf_geetest.html，需 AssetLoader + 极验 JSONP 代理绕过 ORB） */
        const val EXTRA_ASSET = "asset"
        var onResult: ((String?) -> Unit)? = null
    }

    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isAsset = intent.getBooleanExtra(EXTRA_ASSET, false)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (!isAsset && url.isBlank()) {
            finish()
            return
        }

        val dm = resources.displayMetrics
        val dp = dm.density

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#88000000"))
            setOnClickListener { finish() }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 20 * dp
            }
        }
        val header = TextView(this).apply {
            text = if (isAsset) "顺丰安全验证" else "安全验证"
            setTextColor(Color.parseColor("#16181D"))
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding((24 * dp).toInt(), (18 * dp).toInt(), (24 * dp).toInt(), (4 * dp).toInt())
        }
        val subtitle = TextView(this).apply {
            text = "完成验证后将自动发送短信验证码"
            setTextColor(Color.parseColor("#60646C"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding((24 * dp).toInt(), 0, (24 * dp).toInt(), (10 * dp).toInt())
        }

        val assetLoader = if (isAsset) {
            WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
                .build()
        } else {
            null
        }

        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onCaptcha(dataJson: String) {
                        runOnUiThread {
                            AppLog.d("PickupCaptcha", "captcha result: ${dataJson.take(180)}")
                            val cb = onResult
                            onResult = null
                            cb?.invoke(dataJson)
                            finish()
                        }
                    }
                },
                "AndroidCaptcha"
            )
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    assetLoader?.shouldInterceptRequest(request.url)?.let { return it }
                    val host = request.url.host ?: return null
                    if (request.method == "GET" &&
                        (host.endsWith("gcaptcha4.geetest.com") || host.endsWith("gstatic.geetest.com"))
                    ) {
                        return try {
                            val u = request.url.toString()
                            val conn = URL(u).openConnection() as HttpURLConnection
                            conn.connectTimeout = 8000
                            conn.readTimeout = 8000
                            conn.requestMethod = request.method
                            val code = conn.responseCode
                            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.readBytes()
                            if (body == null) return null
                            WebResourceResponse(
                                conn.contentType?.substringBefore(';') ?: "text/javascript",
                                "utf-8",
                                ByteArrayInputStream(body)
                            )
                        } catch (e: Exception) {
                            AppLog.w("SfGeetest", "proxy fail: $e")
                            null
                        }
                    }
                    return null
                }

                override fun onPageFinished(view: WebView, u: String) {
                    if (!isAsset) {
                        view.evaluateJavascript(INJECT_JS, null)
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                    AppLog.d("PickupCaptcha", "console[${msg.messageLevel()}] ${msg.message()}")
                    return true
                }
            }
            if (isAsset) {
                loadUrl("https://appassets.androidplatform.net/assets/sf_geetest.html?v=${System.currentTimeMillis()}")
            } else {
                loadUrl(url)
            }
        }
        webView = wv

        card.addView(header)
        card.addView(subtitle)
        card.addView(
            wv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (dm.heightPixels * 0.44f).toInt()
            ).apply { setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (16 * dp).toInt()) }
        )
        root.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER
                setMargins((20 * dp).toInt(), 0, (20 * dp).toInt(), 0)
            }
        )
        setContentView(root)
    }

    override fun finish() {
        val cb = onResult
        onResult = null
        cb?.invoke(null)
        super.finish()
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    private val INJECT_JS =
        "try{window.__CAP_VT=null;" +
            "window.wx={miniProgram:{postMessage:function(m){" +
            "try{window.__CAP_MSG=m;" +
            "if(m&&m.data&&m.data.data&&m.data.data.vt)window.__CAP_VT=m.data.data.vt;" +
            "window.AndroidCaptcha&&window.AndroidCaptcha.onCaptcha(JSON.stringify(m&&m.data))" +
            "}catch(e){}}," +
            "navigateBack:function(){}}};}catch(e){}"
}
