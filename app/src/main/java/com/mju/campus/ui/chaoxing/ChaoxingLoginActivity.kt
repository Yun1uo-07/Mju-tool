package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.common.WebLoginScreen
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme

/**
 * 内嵌学习通登录：passport2.chaoxing.com → 登录后落到 i.chaoxing.com。
 * 抓 i.chaoxing.com + notice.chaoxing.com 的会话 Cookie 合并后回传。
 */
class ChaoxingLoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    WebLoginScreen(
                        startUrl = "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com",
                        title = "学习通登录",
                        hint = "用手机号 + 密码登录。只有短信登录的话，先在官方 App 里设置密码。",
                        cookieUrl = "https://i.chaoxing.com",
                        allowedUrl = MjuLinks::allowed,
                        onCancel = { finish() },
                        onCookieReady = { cookie ->
                            val noticeCookie = android.webkit.CookieManager
                                .getInstance()
                                .getCookie("https://notice.chaoxing.com")
                                .orEmpty()
                            val merged = mergeCookie(noticeCookie, cookie)
                            if (merged.contains("_uid") || merged.contains("uf=") || merged.contains("_d=")) {
                                setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_COOKIE, merged))
                            } else {
                                setResult(Activity.RESULT_CANCELED)
                            }
                            finish()
                        },
                        isLoggedIn = { url, cookie ->
                            url.contains("i.chaoxing.com") &&
                                !url.contains("passport") &&
                                (cookie.contains("_uid") || cookie.contains("uf=") || cookie.contains("_d="))
                        }
                    )
                }
            }
        }
    }

    private fun mergeCookie(a: String, b: String): String {
        val map = LinkedHashMap<String, String>()
        for (part in (a + "; " + b).split(";")) {
            val s = part.trim()
            if (s.isEmpty()) continue
            val i = s.indexOf('=')
            if (i > 0) map[s.substring(0, i)] = s
        }
        return map.values.joinToString("; ")
    }

    companion object {
        const val EXTRA_COOKIE = "cookie"
    }
}
