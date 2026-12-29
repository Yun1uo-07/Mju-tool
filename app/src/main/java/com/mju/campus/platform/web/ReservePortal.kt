package com.mju.campus.platform.web

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.data.reserve.ReserveApi
import org.json.JSONObject
import org.json.JSONTokener

/** 只有明确选择图书馆登录时才接收同源结果。离开页面即停止等待。 */
internal class ReservePortal(
    private val loginOnly: Boolean,
    private val onComplete: (String) -> Unit
) {
    val startUrl: String get() = ReserveApi.OAUTH_AUTHORIZE_URL
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var page = 0L

    fun configure(view: WebView) {
        MjuLinks.applyHardenedSettings(view.settings)
        view.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
    }

    fun cancelPending() {
        page++
        handler.removeCallbacksAndMessages(null)
    }

    fun pageFinished(view: WebView, url: String?) {
        cancelPending()
        val active = page
        if (closed || !loginOnly || !MjuLinks.isReservePage(url)) return
        fun current() = !closed && active == page && MjuLinks.isReservePage(view.url)
        fun check() {
            if (!current()) return
            view.evaluateJavascript(EXTRACT_SESSION_JS) { raw ->
                if (!current()) return@evaluateJavascript
                val value = runCatching {
                    val text = JSONTokener(raw).nextValue() as? String ?: return@runCatching null
                    text.takeIf { JSONObject(it).optString("token").isNotBlank() }
                }.getOrNull()
                if (value != null) {
                    close()
                    onComplete(value)
                } else {
                    handler.postDelayed({ check() }, 800)
                }
            }
        }
        check()
    }

    fun close() {
        closed = true
        handler.removeCallbacksAndMessages(null)
    }
}

private const val EXTRACT_SESSION_JS = """
(function() {
  try {
    var t = localStorage.getItem('TOKEN') || '';
    if (!t) return '';
    return JSON.stringify({
      token: t,
      refreshToken: localStorage.getItem('REFRESHTOKEN') || '',
      userId: String(localStorage.getItem('USERID') || ''),
      userName: String(localStorage.getItem('USERNAME') || ''),
      realName: String(localStorage.getItem('REALNAME') || ''),
      roleName: String(localStorage.getItem('ROLEIDNAME') || ''),
      account: String(localStorage.getItem('ACCOUNT') || ''),
      uuid: String(localStorage.getItem('UUID') || '')
    });
  } catch (e) {
    return '';
  }
})();
"""
