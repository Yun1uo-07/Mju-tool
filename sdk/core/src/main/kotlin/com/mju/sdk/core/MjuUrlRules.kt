package com.mju.sdk.core

import java.net.URI
import java.util.Locale

/**
 * 闽江校园网 URL 安全白名单（纯 JVM 实现，无 Android 依赖）。
 *
 * - `jwgl.mju.edu.cn`、`reserve.mju.edu.cn:7090`、`doorwx(oa).mju.edu.cn` 按各校内服务实测放行明文 HTTP；
 * - 其余 `*.mju.edu.cn` 与学习通域强制 HTTPS；
 * - 拒绝 `file://`、`content://`、`javascript:` 等非 HTTP(S) 导航及带 `@` 的权威段伪造。
 */
object MjuUrlRules {

    const val JWGL_HOST = "jwgl.mju.edu.cn"
    const val RESERVE_HOST = "reserve.mju.edu.cn"
    const val DOOR_HOST = "doorwx.mju.edu.cn"
    const val DOOR_OA_HOST = "doorwxoa.mju.edu.cn"
    const val AUTH_HOST = "authserver.mju.edu.cn"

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
        if (trimmed == "about:blank" || inlineImage(trimmed)) return true
        val uri = parse(trimmed) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority?.lowercase(Locale.ROOT) ?: return false
        if (authority.contains("@")) return false

        val isMjuJwgl = host == JWGL_HOST
        val isMjuDomain = isMjuHost(host)
        val isChaoxing = host in explicitChaoxingHosts ||
            host == "chaoxing.com" || host.endsWith(".chaoxing.com")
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
        return when (scheme) {
            "http" -> host == JWGL_HOST && (authority == host || authority == "$host:80")
            "https" -> (authority == host || authority == "$host:443") && isMjuHost(host)
            else -> false
        }
    }

    fun allowedReserve(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed == "about:blank" || inlineImage(trimmed)) return true
        val uri = parse(trimmed) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority?.lowercase(Locale.ROOT) ?: return false
        if (authority.contains("@")) return false
        return when (scheme) {
            "http" -> host == RESERVE_HOST && (authority == host || authority == "$host:7090")
            "https" -> isMjuHost(host) && (authority == host || authority == "$host:443")
            else -> false
        }
    }

    fun isReservePage(url: String?): Boolean = url != null && allowedReserve(url) &&
        parse(url)?.host.equals(RESERVE_HOST, ignoreCase = true)

    fun allowedDoorPass(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed == "about:blank" || inlineImage(trimmed)) return true
        val uri = parse(trimmed) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val authority = uri.rawAuthority?.lowercase(Locale.ROOT) ?: return false
        if (authority.contains("@")) return false
        val isDoorHost = host == DOOR_HOST || host == DOOR_OA_HOST
        val isAuthHost = host == AUTH_HOST
        return when (scheme) {
            "http" -> (isDoorHost || isAuthHost) && (authority == host || authority == "$host:80")
            "https" -> isMjuHost(host) && (authority == host || authority == "$host:443")
            else -> false
        }
    }

    fun isDoorPassPage(url: String?): Boolean {
        if (url == null || !allowedDoorPass(url)) return false
        val host = parse(url)?.host?.lowercase(Locale.ROOT) ?: return false
        return host == DOOR_HOST || host == DOOR_OA_HOST
    }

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

    private fun isMjuHost(host: String): Boolean = host == "mju.edu.cn" || host.endsWith(".mju.edu.cn")

    private fun parse(url: String): URI? = runCatching { URI(url) }.getOrNull()
}
