package com.mju.campus.platform.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.TermSpec
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.feature.academic.AcademicLogin
import com.mju.campus.feature.academic.LoginForm
import com.mju.campus.feature.academic.LoginState
import com.mju.campus.ui.jiaowu.JiaowuLoginActivity

@Composable
internal fun AcademicBrowser(login: AcademicLogin, request: LoginState.Browser?) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = login.state.value as? LoginState.Browser ?: return@rememberLauncherForActivityResult
        if (pending.form != null) return@rememberLauncherForActivityResult
        if (result.resultCode != Activity.RESULT_OK) login.fail(pending, "已取消登录")
        else login.receive(
            pending,
            result.data?.getStringExtra(JiaowuLoginActivity.EXTRA_COOKIE).orEmpty(),
            result.data?.getStringExtra(JiaowuLoginActivity.EXTRA_COURSE_JSON).orEmpty()
        )
    }
    if (request == null) return
    val form = request.form
    if (form == null) {
        LaunchedEffect(request) {
            if (login.claimPortal(request)) {
                val intent = Intent(context, JiaowuLoginActivity::class.java)
                    .putExtra(JiaowuLoginActivity.EXTRA_YEAR, request.xnm)
                    .putExtra(JiaowuLoginActivity.EXTRA_TERM, request.xqm)
                runCatching { launcher.launch(intent) }
                    .onFailure { login.fail(request, "无法打开认证页面") }
            }
        }
    } else key(request) {
        SilentJwglLoginRunner(
            req = form,
            onSuccess = { cookie, json -> login.receive(request, cookie, json) },
            onError = { login.fail(request, it) },
            onNeedManual = { login.manual(request) }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SilentJwglLoginRunner(
    req: LoginForm,
    onSuccess: (String, String) -> Unit,
    onError: (String) -> Unit,
    onNeedManual: (String) -> Unit
) {
    AndroidView(
        modifier = Modifier
            .size(1.dp)
            .alpha(0f),
        onRelease = { it.stopLoading(); it.destroy() },
        factory = { ctx ->
            var submitted = false
            var jumpedToKb = false
            var fetchedCourses = false
            var formTries = 0
            WebView(ctx).apply {
                MjuLinks.applyHardenedSettings(
                    settings,
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)

                fun tryCasAutoSubmit(view: WebView) {
                    val current = view.url.orEmpty()
                    val uri = runCatching { java.net.URI(current) }.getOrNull() ?: return
                    if (!view.isAttachedToWindow || !MjuLinks.allowedJwglOnly(current) ||
                        uri.host != "authserver.mju.edu.cn" || uri.scheme != "https"
                    ) return
                    val uEsc = org.json.JSONObject.quote(req.user)
                    val pEsc = org.json.JSONObject.quote(req.pwd)
                    val js = """
                        (function() {
                          var errSel = ['#msg','#errormsg','.errors','#showErrorTip','.auth_error','.error-tip'];
                          for (var i = 0; i < errSel.length; i++) {
                            var e = document.querySelector(errSel[i]);
                            if (e && e.offsetParent !== null && (e.innerText || '').trim()) {
                              return 'ERR:' + e.innerText.trim();
                            }
                          }
                          var capSel = ['#kaptcha','img[src*="captcha"]','.yidun','.nc-container','input[name="captcha"]','input[name="authcode"]'];
                          for (var j = 0; j < capSel.length; j++) {
                            var c = document.querySelector(capSel[j]);
                            if (c && c.offsetParent !== null) {
                              var r = c.getBoundingClientRect();
                              if (r.width > 12 && r.height > 12) return 'CAPTCHA';
                            }
                          }
                          if (${if (submitted) "true" else "false"}) return 'WAIT';
                          var tabs = document.querySelectorAll('a,li,div,span');
                          for (var t = 0; t < tabs.length; t++) {
                            var txt = (tabs[t].innerText || '').trim();
                            if (txt === '账号登录' && tabs[t].click) { tabs[t].click(); break; }
                          }
                          var u = document.querySelector('#username, input[name="username"]');
                          // 线上 CAS 可见密码框是 #ppassword（#password 是放 RSA 密文的隐藏域），必须填可见框再点 #dl 触发 checkForm()
                          var p = document.querySelector('#ppassword') || document.querySelector('#password, input[name="password"]');
                          if (!u || !p) return 'NO_FORM';
                          if (p.id === 'ppassword' && (typeof Modulus === 'undefined' || !Modulus)) {
                            return 'WAIT_KEY';
                          }
                          var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                          setter.call(u, $uEsc);
                          u.dispatchEvent(new Event('input', { bubbles: true }));
                          u.dispatchEvent(new Event('change', { bubbles: true }));
                          setter.call(p, $pEsc);
                          p.dispatchEvent(new Event('input', { bubbles: true }));
                          p.dispatchEvent(new Event('change', { bubbles: true }));
                          setTimeout(function() {
                            var btn = document.querySelector('#dl, #login_submit, button[type="submit"], input[type="submit"], .auth_login_btn, a.login_btn');
                            if (btn) btn.click();
                            else if (typeof checkForm === 'function') checkForm();
                            else if (p.form) p.form.submit();
                          }, 220);
                          return 'SUBMITTED';
                        })()
                    """.trimIndent()
                    view.evaluateJavascript(js) { raw ->
                        val res = decodeWebString(raw)
                        when {
                            res.startsWith("ERR:") -> onError(res.removePrefix("ERR:").trim())
                            res == "CAPTCHA" -> onNeedManual("需要验证码或滑块验证")
                            res == "SUBMITTED" -> submitted = true
                            (res == "NO_FORM" || res == "WAIT_KEY") && formTries < 8 -> {
                                formTries++
                                view.postDelayed({ tryCasAutoSubmit(view) }, 450)
                            }
                            res == "NO_FORM" || res == "WAIT_KEY" -> onNeedManual("认证页公钥或表单未就绪")
                        }
                    }
                }

                webViewClient = object : CampusPageClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean = !MjuLinks.allowedJwglOnly(request.url.toString())

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val target = request?.url?.toString().orEmpty()
                        if (target.isNotBlank() && !MjuLinks.allowedJwglOnly(target)) {
                            return MjuLinks.forbiddenResponse()
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?
                    ) {
                        handler?.cancel()
                    }

                    override fun unavailable(view: WebView, status: Int?) {
                        if (view.isAttachedToWindow) onNeedManual("教务登录页面加载失败")
                    }

                    override fun pageReady(view: WebView, url: String) {
                        val u = url
                        CookieManager.getInstance().flush()
                        val path = academicPage(u)
                        val onJwgl = path != null && path.startsWith("/jwglxt/") && !path.contains("login_slogin")
                        if (onJwgl && !jumpedToKb && !path.orEmpty().contains("xskbcx_cxXskbcxIndex")) {
                            jumpedToKb = true
                            view.loadUrl(TIMETABLE_PAGE)
                        } else if (onJwgl && path.orEmpty().contains("xskbcx_cxXskbcxIndex") && !fetchedCourses) {
                            fetchedCourses = true
                            view.postDelayed({
                                if (!view.isAttachedToWindow ||
                                    academicPage(view.url.orEmpty())?.contains("xskbcx_cxXskbcxIndex") != true
                                ) return@postDelayed
                                view.evaluateJavascript(
                                    timetableScript(TermSpec.fromJwgl(req.xnm, req.xqm))
                                ) { raw ->
                                    val json = decodeWebString(raw)
                                    val liveCookie = CookieManager.getInstance()
                                        .getCookie("http://jwgl.mju.edu.cn")
                                        .orEmpty()
                                    if (liveCookie.isNotBlank() || json.startsWith("{")) {
                                        onSuccess(liveCookie, json)
                                    } else {
                                        onNeedManual("未取到教务课表数据")
                                    }
                                }
                            }, 400)
                        } else if (u.contains("authserver") || u.contains("login_slogin")) {
                            view.postDelayed({ tryCasAutoSubmit(view) }, 300)
                        }
                    }
                }

                loadUrl("http://jwgl.mju.edu.cn/sso/zfiotlogin")
            }
        }
    )
}
