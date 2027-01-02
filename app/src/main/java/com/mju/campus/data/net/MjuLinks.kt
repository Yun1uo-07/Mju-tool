package com.mju.campus.data.net

import android.annotation.SuppressLint
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import com.mju.sdk.core.MjuUrlRules
import java.io.ByteArrayInputStream

/**
 * 闽江校园 WebView URL 白名单与安全基线。
 * 纯 URL 规则已下沉至 `:sdk:core` 的 [MjuUrlRules]，此处仅承载 Android WebView 特有配置。
 */
object MjuLinks {

    const val JWGL_HOST = MjuUrlRules.JWGL_HOST
    const val RESERVE_HOST = MjuUrlRules.RESERVE_HOST
    const val DOOR_HOST = MjuUrlRules.DOOR_HOST
    const val DOOR_OA_HOST = MjuUrlRules.DOOR_OA_HOST

    fun allowed(url: String): Boolean = MjuUrlRules.allowed(url)
    fun allowedJwglOnly(url: String): Boolean = MjuUrlRules.allowedJwglOnly(url)
    fun allowedReserve(url: String): Boolean = MjuUrlRules.allowedReserve(url)
    fun isReservePage(url: String?): Boolean = MjuUrlRules.isReservePage(url)
    fun allowedDoorPass(url: String): Boolean = MjuUrlRules.allowedDoorPass(url)
    fun isDoorPassPage(url: String?): Boolean = MjuUrlRules.isDoorPassPage(url)
    fun isClassroomPage(url: String?): Boolean = MjuUrlRules.isClassroomPage(url)
    fun inlineImage(url: String): Boolean = MjuUrlRules.inlineImage(url)

    fun forbiddenResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Forbidden",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0))
    )

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun applyHardenedSettings(settings: WebSettings, userAgent: String = MjuHttp.UA) {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            userAgentString = userAgent
        }
    }
}
