package com.mju.campus.platform.web

import android.webkit.CookieManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mju.campus.data.TermSpec
import com.mju.campus.data.net.MjuLinks
import java.net.URI

private const val ORIGIN = "http://jwgl.mju.edu.cn"
internal const val TIMETABLE_PAGE =
    "$ORIGIN/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"

internal fun academicPage(url: String): String? {
    if (!MjuLinks.allowedJwglOnly(url)) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    return uri.path?.takeIf { uri.host.equals(MjuLinks.JWGL_HOST, ignoreCase = true) }
}

@Composable
internal fun AcademicPortal(
    term: TermSpec,
    onFinish: (String, String) -> Unit,
    onCancel: () -> Unit
) {
    val controller = remember { WebLoginController() }
    var jumped by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun deliver(cookie: String, result: String = "") {
        if (done) return
        busy = false
        if (cookie.isBlank()) {
            status = "请在学校网页完成登录后再点「完成」"
            return
        }
        done = true
        // 过大的课表由业务层用当前会话重读，避免超出 Android Activity 返回值大小限制。
        onFinish(cookie, result.takeIf { it.length <= 200_000 }.orEmpty())
    }

    WebLoginScreen(
        startUrl = "$ORIGIN/sso/zfiotlogin",
        title = "教务登录",
        hint = "在学校页面登录后自动读取${term.label}课表。",
        cookieUrl = ORIGIN,
        statusText = status,
        busy = busy,
        controller = controller,
        allowedUrl = MjuLinks::allowedJwglOnly,
        onCancel = onCancel,
        onCookieReady = { cookie ->
            if (!busy && academicPage(controller.currentUrl())?.startsWith("/jwglxt/") == true) {
                deliver(cookie)
            } else if (!busy) status = "请等待统一认证返回教务系统"
        },
        // 页面跳转与取课表共用一个回调，避免到达首页时同时发起两次请求。
        isLoggedIn = { _, _ -> false },
        onPageFinished = page@{ url ->
            if (busy || done) return@page
            val path = academicPage(url) ?: return@page
            val cookie = CookieManager.getInstance().getCookie(ORIGIN).orEmpty()
            if (path.contains("xskbcx_cxXskbcxIndex")) {
                busy = true
                status = "正在读取${term.label}课表…"
                controller.evaluate(timetableScript(term)) { raw ->
                    val latest = CookieManager.getInstance().getCookie(ORIGIN).orEmpty()
                    deliver(latest.ifBlank { cookie }, decodeWebString(raw))
                }
            } else if (!jumped && cookie.contains("JSESSIONID") &&
                (path.contains("/xtgl/index") || path.contains("xsMain"))
            ) {
                jumped = true
                status = "已进入教务，正在打开课表查询页…"
                controller.loadUrl(TIMETABLE_PAGE)
            }
        }
    )
}
