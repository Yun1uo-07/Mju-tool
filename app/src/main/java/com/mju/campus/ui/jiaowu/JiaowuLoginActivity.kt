package com.mju.campus.ui.jiaowu

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.jwglxt.JwglxtClient
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.common.WebLoginController
import com.mju.campus.ui.common.WebLoginScreen
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 内嵌教务门户登录：jwgl/sso/zfiotlogin → 统一身份认证「账号登录」→ 票据回教务。
 *
 * 三层兜底，确保「跳转教务后不用再手动点查询」：
 *  1. SSO 成功 → 自动把 WebView 跳到课表查询页；
 *  2. 在课表页里用 **同源同步 XHR** 直接取课表 JSON（Cookie/Referer 天然正确，最可靠）；
 *  3. WebView 取不到再用 OkHttp 按浏览器顺序重试一次。
 */
class JiaowuLoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    Box(Modifier.fillMaxSize()) {
                        LoginContent(
                            onFinish = { cookie, json ->
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent()
                                        .putExtra(EXTRA_COOKIE, cookie)
                                        .putExtra(EXTRA_COURSE_JSON, json)
                                )
                                finish()
                            },
                            onCancel = { finish() }
                        )
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun LoginContent(onFinish: (String, String) -> Unit, onCancel: () -> Unit) {
        var status by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var jumped by remember { mutableStateOf(false) }
        var triedWebView by remember { mutableStateOf(false) }
        val controller = remember { WebLoginController() }
        val scope = rememberCoroutineScope()

        fun verifyWithOkHttp(cookie: String) {
            if (cookie.isBlank()) {
                busy = false
                status = "还没拿到教务 Cookie：请在网页里完成登录后再点「完成」"
                return
            }
            val autoTerm = TermCalculator.autoTerm()
            busy = true
            status = "正在用会话重新拉取课表…"
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching { JwglxtClient().fetchKbSsoAuto(cookie, autoTerm.xnm.toString(), autoTerm.jwglXqm) }
                }
                busy = false
                val list = outcome.getOrNull()
                if (list != null && list.isNotEmpty()) {
                    onFinish(cookie, "")
                } else {
                    status = outcome.exceptionOrNull()?.message
                        ?: "会话可用但课表为空，请确认学年/学期（${autoTerm.label}）"
                    status += " ｜ 可在网页里打开「课表查询」后再点底部完成"
                }
            }
        }

        // 在课表页里直接取数据（同源，Cookie 一定对）
        fun fetchInWebView(cookie: String) {
            if (triedWebView) return
            triedWebView = true
            busy = true
            status = "正在从课表页直接读取数据…"

            val js = buildSyncXhrJs()
            controller.evaluate(js) { raw ->
                val json = unquote(raw)
                if (json.startsWith("{") && json.contains("kbList")) {
                    busy = false
                    onFinish(cookie, json)
                } else {
                    // 兜底走 OkHttp
                    verifyWithOkHttp(cookie)
                }
            }
        }

        WebLoginScreen(
            startUrl = "http://jwgl.mju.edu.cn/sso/zfiotlogin",
            title = "教务登录",
            hint = "点『账号登录』，用学号 + 密码登录。进入教务后自动打开课表并读取数据。",
            cookieUrl = "http://jwgl.mju.edu.cn",
            statusText = status,
            busy = busy,
            controller = controller,
            allowedUrl = MjuLinks::allowedJwglOnly,
            onCancel = onCancel,
            onCookieReady = { cookie -> verifyWithOkHttp(cookie) },
            onPageFinished = { url ->
                // 已停在课表查询页 → 直接抓
                if (url.contains("xskbcx_cxXskbcxIndex") && !triedWebView) {
                    val cookie = android.webkit.CookieManager
                        .getInstance()
                        .getCookie("http://jwgl.mju.edu.cn")
                        .orEmpty()
                    fetchInWebView(cookie)
                }
            },
            isLoggedIn = { url, cookie ->
                val onJwgl = url.contains("jwgl.mju.edu.cn")
                val isIndex = url.contains("index_initMenu") || url.contains("xsMain") ||
                    url.contains("xtgl/index") || url.contains("/jwglxt/xtgl/index")
                val notLogin = !url.contains("login_slogin") &&
                    !url.contains("sso/zfiotlogin") &&
                    !url.contains("authserver")
                val ok = onJwgl && isIndex && notLogin && cookie.contains("JSESSIONID")
                if (ok && !jumped) {
                    jumped = true
                    status = "已进入教务，正在打开课表查询页…"
                    controller.loadUrl(
                        "http://jwgl.mju.edu.cn/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
                    )
                }
                ok
            }
        )
    }

    companion object {
        const val EXTRA_COOKIE = "cookie"
        const val EXTRA_COURSE_JSON = "course_json"

        /**
         * 在课表查询页内执行的同步 XHR：依次试几个学期，返回第一个含 kbList 的 JSON。
         * 同源请求，Cookie / Referer 由 WebView 自动带上，不会出现会话不匹配。
         */
        fun buildSyncXhrJs(preferredXnm: String = "", preferredXqm: String = ""): String {
            val candidates = TermCalculator.candidateJwglTerms(preferredXnm, preferredXqm)
            val termsJs = candidates.joinToString(",") { (xn, xq) -> "['$xn','$xq']" }
            return """
            (function () {
              var terms = [$termsJs];
              var body = function (xnm, xqm) {
                return 'xnm=' + xnm + '&xqm=' + xqm + '&kzlx=ck&xsdm=&kclbdm=&kclxdm=' +
                  '&_search=false&nd=' + Date.now() +
                  '&queryModel.showCount=300&queryModel.currentPage=1' +
                  '&queryModel.sortName=&queryModel.sortOrder=asc&time=0';
              };
              for (var i = 0; i < terms.length; i++) {
                try {
                  var x = new XMLHttpRequest();
                  x.open('POST', '/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151', false);
                  x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
                  x.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
                  x.send(body(terms[i][0], terms[i][1]));
                  var t = x.responseText || '';
                  if (t.indexOf('kbList') >= 0) {
                    var o = JSON.parse(t);
                    if (o && ((o.kbList && o.kbList.length > 0) || (o.sjkList && o.sjkList.length > 0))) {
                      o.__xnm = terms[i][0];
                      o.__xqm = terms[i][1];
                      return JSON.stringify(o);
                    }
                  }
                } catch (e) {}
              }
              return '';
            })()
        """.trimIndent()
        }

        /** evaluateJavascript 的返回值是 JSON 编码过的字符串，这里还原。 */
        fun unquote(raw: String): String {
            var s = raw.trim()
            if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
                s = s.substring(1, s.length - 1)
                s = s.replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .replace("\\n", "\n")
                    .replace("\\r", "\r")
                    .replace("\\t", "\t")
                    .replace("\\u003c", "<")
                    .replace("\\u003e", ">")
                    .replace("\\u0026", "&")
            }
            if (s == "null") return ""
            return s
        }
    }
}
