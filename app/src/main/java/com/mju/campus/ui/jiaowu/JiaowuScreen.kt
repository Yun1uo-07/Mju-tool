package com.mju.campus.ui.jiaowu

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.R
import com.mju.campus.data.SecureStore
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.delay

@Composable
fun JiaowuScreen(vm: MainViewModel, onBack: () -> Unit) {
    val config by vm.jwglConfig.collectAsState()
    val courses by vm.courses.collectAsState()
    val context = LocalContext.current

    val autoTerm = remember { TermCalculator.autoTerm() }
    var user by remember { mutableStateOf("") }
    var pwd by remember { mutableStateOf("") }
    var xnm by remember { mutableStateOf(autoTerm.xnm.toString()) }
    var xqm by remember { mutableStateOf(autoTerm.jwglXqm) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }
    var inited by remember { mutableStateOf(false) }
    var silentLoginReq by remember { mutableStateOf<SilentLoginReq?>(null) }
    /**
     * 是否记住密码。**默认关**。
     *
     * 闽江的教务没有独立密码，用的就是统一身份认证的学校主密码——
     * 学生改不了、也不该为了我们的 App 去改。所以默认只存会话票据，
     * 过期就重新登录一次；愿意用便利换风险的用户再自己打开。
     */
    var rememberPwd by remember { mutableStateOf(false) }

    LaunchedEffect(config) {
        if (!inited) {
            if (config.username.isNotBlank()) user = config.username
            xnm = config.xnm
            xqm = config.xqm
            rememberPwd = config.rememberPassword
            if (config.passwordEnc.isNotBlank()) {
                pwd = runCatching { SecureStore.decrypt(config.passwordEnc) }.getOrDefault("")
            }
            inited = true
        }
    }

    val ssoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val cookie = res.data?.getStringExtra(JiaowuLoginActivity.EXTRA_COOKIE).orEmpty()
            val courseJson = res.data?.getStringExtra(JiaowuLoginActivity.EXTRA_COURSE_JSON).orEmpty()
            if (cookie.isNotBlank() || courseJson.isNotBlank()) {
                loading = true
                success = false
                status = "已获取教务会话，正在导入课表…"
                vm.syncWithCookie(cookie, courseJson, xnm.trim(), xqm.trim()) { ok, msg ->
                    loading = false
                    success = ok
                    status = msg
                }
            } else {
                success = false
                status = "没有拿到教务会话，请重新登录"
            }
        } else {
            success = false
            status = "已取消登录"
        }
    }

    LaunchedEffect(silentLoginReq?.id) {
        val req = silentLoginReq ?: return@LaunchedEffect
        delay(22_000)
        if (silentLoginReq?.id == req.id) {
            silentLoginReq = null
            loading = false
            success = false
            status = "后台自动登录超时，正在打开认证页…"
            runCatching {
                ssoLauncher.launch(Intent(context, JiaowuLoginActivity::class.java))
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "教务同步",
                subtitle = if (courses.isEmpty()) "正方教务 · 课表 / 成绩" else "已导入 ${courses.size} 个课块",
                onBack = onBack
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 推荐方式
            GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(LiquidColors.Blue.copy(alpha = 0.92f), LiquidColors.Indigo.copy(alpha = 0.78f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("①", style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("统一身份认证登录", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "推荐 · 支持滑块与短信",
                            style = MaterialTheme.typography.labelSmall,
                            color = LiquidColors.Blue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "进入后点『账号登录』，用学号 + 密码登录。App 会等你真正进入教务首页后自动抓会话、导入课表。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                GlassButton(
                    text = "打开门户登录",
                    onClick = { ssoLauncher.launch(Intent(context, JiaowuLoginActivity::class.java)) },
                    primary = true,
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                // 「官网 → 教务系统 → 课表查询」三层点击，每次都要点一遍。
                // 给个桌面快捷方式，长按图标或一键添加都能直达。
                GlassButton(
                    text = "添加「教务课表」到桌面",
                    onClick = { pinJwglShortcut(context) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 学期
            GlassCard(contentPadding = PaddingValues(18.dp)) {
                Text("学期参数", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassTextField(
                        value = xnm, onValueChange = { xnm = it },
                        label = "学年", modifier = Modifier.weight(1f)
                    )
                    GlassTextField(
                        value = xqm, onValueChange = { xqm = it },
                        label = "学期", modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "学年=${autoTerm.xnm}；学期 3=第一学期（秋）、12=第二学期（春）、16=暑期。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 推荐：统一身份认证（CAS）纯 HTTP 直连，不需要开网页
            GlassCard(contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("②", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("统一身份认证一键直连", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "推荐 · 直连失败时自动在后台静默认证并同步",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                GlassTextField(
                    value = user, onValueChange = { user = it },
                    label = "学号", modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = pwd, onValueChange = { pwd = it },
                    label = "统一身份认证密码",
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                // 「记住密码」——默认关。打开后用密码自动续期，关了只存会话票据。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { rememberPwd = !rememberPwd }
                        .padding(vertical = 2.dp)
                ) {
                    Checkbox(
                        checked = rememberPwd,
                        onCheckedChange = { rememberPwd = it },
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            "记住密码（会话过期时自动续期）",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "关闭时只保存加密后的会话票据，过期需重新登录",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                GlassButton(
                    text = "登录并同步",
                    onClick = {
                        if (loading) return@GlassButton
                        if (user.isBlank() || pwd.isBlank()) {
                            success = false
                            status = "请填写学号和密码"
                            return@GlassButton
                        }
                        loading = true
                        success = false
                        status = "正在登录统一身份认证…"
                        vm.loginAndSync(
                            user = user.trim(),
                            pwd = pwd,
                            xnm = xnm.trim(),
                            xqm = xqm.trim(),
                            rememberPassword = rememberPwd
                        ) { ok, msg, needWebView ->
                            if (ok) {
                                loading = false
                                success = true
                                status = msg
                            } else if (needWebView) {
                                // 直连受限或未完全过 SSO → 自动切后台隐藏 WebView 原地完成 CAS 登录并同步课表/空教室，无需跳转网页
                                status = "正在后台自动完成统一身份认证并同步…"
                                silentLoginReq = SilentLoginReq(
                                    user = user.trim(),
                                    pwd = pwd,
                                    xnm = xnm.trim().ifBlank { autoTerm.xnm.toString() },
                                    xqm = xqm.trim().ifBlank { autoTerm.jwglXqm },
                                    rememberPassword = rememberPwd
                                )
                            } else {
                                loading = false
                                success = false
                                status = msg
                            }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (rememberPwd) {
                        "密码经 Android Keystore 加密后存本机，不随云备份上传；可在「我的」里清空。"
                    } else {
                        "本次输入的密码不会被保存，只保存加密后的会话票据。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = loading, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LiquidColors.Blue
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("处理中…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (status.isNotBlank()) {
                GlassCard(
                    contentPadding = PaddingValues(14.dp),
                    tint = if (success) LiquidColors.Mint else LiquidColors.Red
                ) {
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (success) LiquidColors.Mint else MaterialTheme.colorScheme.error
                    )
                }
            }

            Text(
                "同步成功会覆盖「课表」页课程，并同时预热空闲教室与成绩会话。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    // 隐藏后台 WebView 一键认证：运行真实 CAS 页面 JS 填表登录 -> 进教务拉课表 & 回写 Cookie
    silentLoginReq?.let { req ->
        key(req.id) {
            SilentJwglLoginRunner(
                req = req,
                onSuccess = { cookie, courseJson ->
                    silentLoginReq = null
                    vm.saveJwglCredentials(
                        user = req.user,
                        pwd = req.pwd,
                        xnm = req.xnm,
                        xqm = req.xqm,
                        rememberPassword = req.rememberPassword
                    )
                    status = "认证成功，正在导入课表并初始化空闲教室…"
                    vm.syncWithCookie(cookie, courseJson, req.xnm, req.xqm) { ok2, msg2 ->
                        loading = false
                        success = ok2
                        status = msg2
                    }
                },
                onError = { err ->
                    silentLoginReq = null
                    loading = false
                    success = false
                    status = err
                },
                onNeedManual = { reason ->
                    silentLoginReq = null
                    loading = false
                    success = false
                    status = "$reason，正在打开认证页面…"
                    runCatching { ssoLauncher.launch(Intent(context, JiaowuLoginActivity::class.java)) }
                }
            )
        }
    }
}

private data class SilentLoginReq(
    val id: Long = System.nanoTime(),
    val user: String,
    val pwd: String,
    val xnm: String,
    val xqm: String,
    val rememberPassword: Boolean
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SilentJwglLoginRunner(
    req: SilentLoginReq,
    onSuccess: (String, String) -> Unit,
    onError: (String) -> Unit,
    onNeedManual: (String) -> Unit
) {
    AndroidView(
        modifier = Modifier
            .size(1.dp)
            .alpha(0f),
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
                        val res = JiaowuLoginActivity.unquote(raw)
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

                webViewClient = object : WebViewClient() {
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

                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        val u = url.orEmpty()
                        CookieManager.getInstance().flush()
                        val onJwgl = u.contains("jwgl.mju.edu.cn") &&
                            !u.contains("sso/zfiotlogin") &&
                            !u.contains("authserver") &&
                            !u.contains("login_slogin")

                        if (onJwgl && !jumpedToKb && !u.contains("xskbcx_cxXskbcxIndex")) {
                            jumpedToKb = true
                            view.loadUrl(
                                "http://jwgl.mju.edu.cn/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
                            )
                        } else if (u.contains("xskbcx_cxXskbcxIndex") && !fetchedCourses) {
                            fetchedCourses = true
                            view.postDelayed({
                                view.evaluateJavascript(
                                    JiaowuLoginActivity.buildSyncXhrJs(req.xnm, req.xqm)
                                ) { raw ->
                                    val json = JiaowuLoginActivity.unquote(raw)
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

/**
 * 把「教务课表」钉到桌面。
 *
 * 静态快捷方式（长按图标）只在 API 25+ 的启动器里显示，而且很多人不知道。
 * `requestPinShortcut` 是让用户**一键添加**到桌面，更直观。
 * 不支持的启动器（少数国产 ROM）会返回 false，此时提示用户长按图标即可。
 */
private fun pinJwglShortcut(context: android.content.Context) {
    val mgr = context.getSystemService(ShortcutManager::class.java)
    if (mgr == null || !mgr.isRequestPinShortcutSupported) {
        Toast.makeText(context, "当前桌面不支持一键添加，可长按 App 图标选择「教务课表」", Toast.LENGTH_LONG).show()
        return
    }
    val shortcut = ShortcutInfo.Builder(context, "jwgl_schedule_pinned")
        .setShortLabel("教务课表")
        .setLongLabel("直接打开教务课表（统一身份认证）")
        .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(
            Intent(context, com.mju.campus.MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(com.mju.campus.MainActivity.EXTRA_OPEN, "jwgl_login")
        )
        .build()
    runCatching { mgr.requestPinShortcut(shortcut, null) }
        .onFailure {
            Toast.makeText(context, "添加失败，可长按 App 图标选择「教务课表」", Toast.LENGTH_LONG).show()
        }
}
