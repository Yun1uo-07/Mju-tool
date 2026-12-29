package com.mju.campus.platform.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.ui.pickup.PickupCaptchaActivity

private enum class CaptchaKind { JD, SF }

@Composable
internal fun PickupCaptchaLauncher(controller: PickupController, jdUrl: String?, sfOpen: Boolean) {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<CaptchaKind?>(null) }
    fun complete(value: String?) {
        val kind = pending ?: return
        pending = null
        when (kind) {
            CaptchaKind.JD -> if (value == null) controller.jdDismissCaptcha() else controller.jdOnCaptchaResult(value)
            CaptchaKind.SF -> if (value == null) controller.sfDismissCaptcha() else controller.sfOnCaptchaResult(value)
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        complete(if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(PickupCaptchaActivity.EXTRA_RESULT)
        } else null)
    }
    LaunchedEffect(jdUrl, sfOpen) {
        if (pending != null) return@LaunchedEffect
        val request = Intent(context, PickupCaptchaActivity::class.java)
        pending = when {
            jdUrl != null -> {
                request.putExtra(PickupCaptchaActivity.EXTRA_URL, jdUrl)
                CaptchaKind.JD
            }
            sfOpen -> {
                request.putExtra(PickupCaptchaActivity.EXTRA_ASSET, true)
                CaptchaKind.SF
            }
            else -> return@LaunchedEffect
        }
        runCatching { launcher.launch(request) }.onFailure { complete(null) }
    }
}

/** 由专用原生窗口承载验证页。页面回调只交给当前窗口。 */
@SuppressLint("SetJavaScriptEnabled")
internal fun pickupCaptchaPage(
    activity: Activity,
    isAsset: Boolean,
    url: String,
    onComplete: (String) -> Unit
): WebView {
    val webResources = if (isAsset) PickupWebResources(activity) else null

    return WebView(activity).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.userAgentString = settings.userAgentString.replace("; wv", "")
        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onCaptcha(dataJson: String) {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) onComplete(dataJson)
                    }
                }
            },
            "AndroidCaptcha"
        )
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? = webResources?.intercept(request)

            override fun onPageFinished(view: WebView, u: String) {
                if (!isAsset) {
                    view.evaluateJavascript(INJECT_JS, null)
                }
            }
        }
        webChromeClient = WebChromeClient()
        if (isAsset) {
            loadUrl("https://appassets.androidplatform.net/assets/sf_geetest.html?v=${System.currentTimeMillis()}")
        } else {
            loadUrl(url)
        }
    }
}

private val INJECT_JS =
    "try{window.__CAP_VT=null;" +
        "window.wx={miniProgram:{postMessage:function(m){" +
        "try{window.__CAP_MSG=m;" +
        "if(m&&m.data&&m.data.data&&m.data.data.vt)window.__CAP_VT=m.data.data.vt;" +
        "window.AndroidCaptcha&&window.AndroidCaptcha.onCaptcha(JSON.stringify(m&&m.data))" +
        "}catch(e){}}," +
        "navigateBack:function(){}}};}catch(e){}"
