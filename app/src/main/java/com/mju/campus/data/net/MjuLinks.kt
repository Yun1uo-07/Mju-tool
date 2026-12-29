package com.mju.campus.data.net

import android.annotation.SuppressLint
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.Locale

/**
 * 闽江校园 WebView URL 白名单与安全基线。
 *
 * 原则：
 * - `jwgl.mju.edu.cn` 允许 HTTP 与 HTTPS（学校教务目前仅开放 80 端口）；
 * - 其余校内域名（`authserver.mju.edu.cn` 等 `*.mju.edu.cn`）与学习通域名（`*.chaoxing.com`）仅允许 HTTPS；
 * - 拒绝 `file://`、`content://`、`javascript:` 等非 HTTP(S) 导航及带 `@` 的权威段伪造；
 * - 允许 `about:blank` 与内联图片 `data:image/`（验证码/占位图）。
 */
object MjuLinks {

    const val JWGL_HOST = "jwgl.mju.edu.cn"
    const val RESERVE_HOST = "reserve.mju.edu.cn"

    private val explicitChaoxingHosts = setOf(
        "passport2.chaoxing.com",
        "notice.chaoxing.com",
        "i.chaoxing.com",
        "m.chaoxing.com",
        "mooc1.chaoxing.com",
        "mooc1-1.chaoxing.com",
        "mobilelearn.chaoxing.com"
    )

    fun allowed(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed == "about:blank") return true
        if (inlineImage(trimmed)) return true
        val uri = parse(trimmed) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority?.lowercase(Locale.ROOT) ?: return false
        if (authority.contains("@")) return false

        val isMjuJwgl = host == JWGL_HOST
        val isMjuDomain = host == "mju.edu.cn" || host.endsWith(".mju.edu.cn")
        val isChaoxing = host in explicitChaoxingHosts ||
            host == "chaoxing.com" || host.endsWith(".chaoxing.com")
        // 学习通的题图 / 云盘附件不走 chaoxing.com 主域：
        // 图片在 *.ananas.chaoxing.com，附件上传在 p.cldisk.com / pan-yz.cldisk.com。
        // 不放行这两个域，作业页会「图片裂、附件传不上去」，看起来像页面坏了。
        val isChaoxingAsset = host == "cldisk.com" || host.endsWith(".cldisk.com") ||
            host == "ananas.chaoxing.com" || host.endsWith(".ananas.chaoxing.com")

        return when (scheme) {
            "http" -> isMjuJwgl && (authority == host || authority == "$host:80")
            "https" -> (authority == host || authority == "$host:443") &&
                (isMjuDomain || isChaoxing || isChaoxingAsset)
            else -> false
        }
    }

    fun allowedJwglOnly(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed == "about:blank" || inlineImage(trimmed)) return true
        val uri = parse(trimmed) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority?.lowercase(Locale.ROOT) ?: return false
        if (authority.contains("@")) return false
        val isMjuDomain = host == "mju.edu.cn" || host.endsWith(".mju.edu.cn")
        return when (scheme) {
            "http" -> host == JWGL_HOST && (authority == host || authority == "$host:80")
            "https" -> (authority == host || authority == "$host:443") && isMjuDomain
            else -> false
        }
    }

    /** 图书馆预约白名单：放行 reserve.mju.edu.cn:7090 明文与校内 HTTPS（统一身份认证）。 */
    fun allowedReserve(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed == "about:blank" || inlineImage(trimmed)) return true
        val uri = parse(trimmed) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority?.lowercase(Locale.ROOT) ?: return false
        if (authority.contains("@")) return false
        val isMjuDomain = host == "mju.edu.cn" || host.endsWith(".mju.edu.cn")
        return when (scheme) {
            "http" -> host == RESERVE_HOST && (authority == host || authority == "$host:7090")
            "https" -> isMjuDomain && (authority == host || authority == "$host:443")
            else -> false
        }
    }

    fun isReservePage(url: String?): Boolean = url != null && allowedReserve(url) &&
        parse(url)?.host.equals(RESERVE_HOST, ignoreCase = true)

    fun isClassroomPage(url: String?): Boolean {
        if (url == null || !allowedJwglOnly(url)) return false
        val uri = parse(url) ?: return false
        return uri.host.equals(JWGL_HOST, ignoreCase = true) &&
            uri.path == "/jwglxt/cdjy/cdjy_cxKxcdlb.html"
    }

    fun inlineImage(url: String): Boolean =
        url.startsWith("data:image/jpeg;base64,", ignoreCase = true) ||
            url.startsWith("data:image/png;base64,", ignoreCase = true) ||
            url.startsWith("data:image/gif;base64,", ignoreCase = true) ||
            url.startsWith("data:image/webp;base64,", ignoreCase = true)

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

    private fun parse(url: String): URI? = runCatching { URI(url) }.getOrNull()
}
