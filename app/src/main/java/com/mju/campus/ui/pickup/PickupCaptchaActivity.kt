package com.mju.campus.ui.pickup

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.mju.campus.platform.web.pickupCaptchaPage

/**
 * 京东滑块 / 顺丰极验 v4 安全验证原生 Activity。
 * 使用纯 View Activity 承载 WebView，避免部分设备 Compose 弹窗内 WebView 不出帧（白屏）。
 * 成功结果交给发起验证的页面，关闭窗口默认返回取消。
 */
class PickupCaptchaActivity : Activity() {

    companion object {
        const val EXTRA_URL = "url"
        /** 顺丰使用随应用打包的验证页。 */
        const val EXTRA_ASSET = "asset"
        const val EXTRA_RESULT = "captcha_result"
    }

    private var webView: WebView? = null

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

        val wv = pickupCaptchaPage(this, isAsset, url) { json ->
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, json))
            finish()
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

    override fun onDestroy() {
        webView?.removeJavascriptInterface("AndroidCaptcha")
        webView?.stopLoading()
        webView?.destroy()
        webView = null
        super.onDestroy()
    }
}
