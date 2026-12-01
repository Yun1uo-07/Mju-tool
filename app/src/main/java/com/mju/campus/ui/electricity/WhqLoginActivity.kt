package com.mju.campus.ui.electricity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mju.campus.ui.common.WebLoginScreen
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme

/**
 * 微后勤「网页账号」登录（试用入口）。
 *
 * 正元智慧的 web 侧有独立的用户名 + 密码 + 图形验证码登录页：
 * `https://www.weihouqin.cn/agent/web/index.php?c=user&a=login`
 *
 * 如果学校给学生的账号能在这里登录，登录后 CookieManager 里的 PHPSESSID
 * 可能同时具备 H5 电费模块的查询权限。该页面由 WebView 原生处理 RSA 加密、
 * 图形验证码和指纹，不需要 App 自己实现登录协议。
 *
 * 登录成功后把 `www.weihouqin.cn` 的 Cookie 回传给电费页；电费页会再用
 * `getelec` 验证一次。若该账号只是后台操作员账号、不能查电费，页面会明确
 * 提示，不影响原来的 HAR / Cookie 导入方式。
 */
class WhqLoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    WebLoginScreen(
                        startUrl = "https://www.weihouqin.cn/agent/web/index.php?c=user&a=login",
                        title = "微后勤网页登录",
                        hint = "用微后勤网页账号登录（用户名 + 密码 + 图形验证码）。登录成功后回到 App 即完成授权。",
                        cookieUrl = "https://www.weihouqin.cn",
                        allowedUrl = ::allowedUrl,
                        onCancel = { finish() },
                        onCookieReady = { cookie ->
                            if (cookie.contains("PHPSESSID")) {
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent().putExtra(EXTRA_COOKIE, cookie)
                                )
                            } else {
                                setResult(Activity.RESULT_CANCELED)
                            }
                            finish()
                        },
                        isLoggedIn = { url, cookie ->
                            val leftLogin = !url.contains("c=user&a=login", ignoreCase = true)
                            leftLogin && cookie.contains("PHPSESSID")
                        }
                    )
                }
            }
        }
    }

    /** WebView 需要加载正元/微后勤的静态资源与微信 JS-SDK。 */
    private fun allowedUrl(url: String): Boolean {
        if (url == "about:blank") return true
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull().orEmpty()
        return host == "weihouqin.cn" || host.endsWith(".weihouqin.cn") ||
            host == "epay100.cn" || host.endsWith(".epay100.cn") ||
            host == "qq.com" || host.endsWith(".qq.com") ||
            host == "weixin.qq.com" || host.endsWith(".weixin.qq.com")
    }

    companion object {
        const val EXTRA_COOKIE = "cookie"
    }
}
