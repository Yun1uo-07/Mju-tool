package com.mju.campus.platform.web

import android.webkit.CookieManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.feature.study.StudyFeature
import com.mju.campus.feature.study.StudySession
import kotlinx.coroutines.launch

@Composable
internal fun StudyLoginPage(learning: StudyFeature, finish: (Boolean) -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    WebLoginScreen(
        startUrl = "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com",
        title = "学习通登录",
        hint = "请在学习通官方页面完成登录",
        cookieUrl = "https://i.chaoxing.com",
        allowedUrl = MjuLinks::allowed,
        isLoggedIn = StudySession::loginComplete,
        onCancel = { finish(false) },
        busy = busy,
        statusText = error,
        onCookieReady = { main ->
            if (!busy) {
                busy = true
                val notice = CookieManager.getInstance().getCookie("https://notice.chaoxing.com").orEmpty()
                scope.launch {
                    val accepted = learning.acceptLogin(notice, main)
                    busy = false
                    if (accepted) finish(true) else error = "未能保存学习通会话，请确认登录状态后重试"
                }
            }
        }
    )
}
