package com.mju.campus.platform.web

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import com.mju.campus.data.net.MjuLinks
import com.mju.sdk.passcode.PassCodeClient
import org.json.JSONTokener

/**
 * 校园通行码网页认证与官方 H5 备用容器控制器。
 *
 * - `loginOnly = true`：让 WebView 完整走完统一身份认证 → `doorwx.mju.edu.cn/wxCas/index?ticket=...` →
 *   学校前端自带 axios（带真实浏览器 CookieJar）完成 302 换票并写入 `localStorage['wx-token']`
 *   及 `SESSION` / `JSESSIONID` Cookie，再将真实会话提取回原生，彻底与纯 HTTP 换票链解耦；
 * - 若学校前端在登录后因缺少微信 openId 试图跳往 `open.weixin.qq.com`，会拦截外跳并立刻触发一次提取；
 * - `loginOnly = false`：官方通行证网页兜底模式，若原生已有 `wx-token` / Cookie 会预先写入，
 *   直开 `http://doorwx.mju.edu.cn/wx/myQRCode?isNotScan=true`。
 */
internal class PassCodePortal(
    private val loginOnly: Boolean,
    private val seedToken: String = "",
    private val seedCookie: String = "",
    private val onTokenCaptured: (wxToken: String, cookieHeader: String) -> Unit
) {
    val startUrl: String
        get() = if (loginOnly) PassCodeClient.CAS_LOGIN_WEB_URL else PassCodeClient.PAGE_URL

    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var page = 0L

    fun configure(view: WebView) {
        MjuLinks.applyHardenedSettings(view.settings)
        view.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(view, true)
        if (!loginOnly && seedCookie.isNotBlank()) {
            seedCookie.split(";").forEach { part ->
                val trimmed = part.trim()
                if (trimmed.isNotBlank()) {
                    cm.setCookie(PassCodeClient.BASE_URL, trimmed)
                }
            }
            cm.flush()
        }
    }

    /**
     * 当学校前端 `acceptCasLogin` 刚写入 `wx-token` 就尝试跳 `open.weixin.qq.com` 绑定微信时，
     * 拦截掉外跳并立刻提取已写入的 `wx-token` + Cookie。
     */
    fun onBlockedExternalNavigation(view: WebView?, url: String) {
        if (!loginOnly || closed || view == null) return
        if (url.contains("open.weixin.qq.com", ignoreCase = true)) {
            extractSessionNow(view)
        }
    }

    fun cancelPending() {
        page++
        handler.removeCallbacksAndMessages(null)
    }

    fun pageFinished(view: WebView, url: String?) {
        cancelPending()
        val active = page
        if (closed || !MjuLinks.isDoorPassPage(url)) return

        // 官方原网页备用模式：若页面还没拿到 token 且原生已有有效 wx-token，注入到 localStorage 避免二次登录
        if (!loginOnly && seedToken.isNotBlank()) {
            val safeToken = seedToken.replace("\\", "\\\\").replace("'", "\\'")
            view.evaluateJavascript(
                "(function(){try{if(!localStorage.getItem('wx-token')){localStorage.setItem('wx-token','$safeToken');location.reload();}}catch(e){}})();",
                null
            )
            return
        }

        if (!loginOnly) return
        fun current() = !closed && active == page && MjuLinks.isDoorPassPage(view.url)
        fun poll() {
            if (!current()) return
            extractSessionNow(view) { captured ->
                if (!captured && current()) {
                    handler.postDelayed({ poll() }, 600)
                }
            }
        }
        poll()
    }

    private fun extractSessionNow(view: WebView, onDone: ((Boolean) -> Unit)? = null) {
        if (closed) {
            onDone?.invoke(false)
            return
        }
        view.evaluateJavascript(EXTRACT_WX_TOKEN_JS) { raw ->
            if (closed) {
                onDone?.invoke(false)
                return@evaluateJavascript
            }
            val token = runCatching {
                (JSONTokener(raw).nextValue() as? String)?.trim()
            }.getOrNull().orEmpty()
            val cm = CookieManager.getInstance()
            val cookie = runCatching { cm.getCookie(PassCodeClient.BASE_URL).orEmpty() }.getOrDefault("")
            val cookieMap = parseBrowserCookie(cookie)
            val effectiveToken = token.takeIf { it.isNotBlank() && !it.equals("deleteMe", ignoreCase = true) }
                ?: cookieMap["JSESSIONID"]?.takeIf { it.isNotBlank() && !it.equals("deleteMe", ignoreCase = true) }
                    .orEmpty()
            // 必须已拿到有效 wx-token 且最好伴随 SESSION（或前端已写入 localStorage['wx-token']）
            if (effectiveToken.isNotBlank() && (token.isNotBlank() || cookieMap.containsKey("SESSION"))) {
                cm.flush()
                close()
                onTokenCaptured(effectiveToken, cookie)
                onDone?.invoke(true)
            } else {
                onDone?.invoke(false)
            }
        }
    }

    fun close() {
        closed = true
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        internal fun extractTicket(url: String): String? {
            if (url.isBlank()) return null
            val raw = Regex("[?&]ticket=(ST-[^&#]+)").find(url)?.groupValues?.getOrNull(1) ?: return null
            return runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                .takeIf { it.isNotBlank() }
        }

        internal fun parseBrowserCookie(cookieHeader: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            cookieHeader.split(";").forEach { part ->
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    out[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
                }
            }
            return out
        }
    }
}

private const val EXTRACT_WX_TOKEN_JS = """
(function() {
  try {
    return localStorage.getItem('wx-token') || '';
  } catch (e) {
    return '';
  }
})();
"""
