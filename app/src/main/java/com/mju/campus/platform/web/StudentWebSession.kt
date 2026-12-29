package com.mju.campus.platform.web

import android.webkit.CookieManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal enum class StudentSite(val origins: List<String>) {
    ACADEMIC(listOf("http://jwgl.mju.edu.cn")),
    STUDY(listOf(
        "https://i.chaoxing.com", "https://notice.chaoxing.com", "https://mooc1.chaoxing.com",
        "https://mooc1-1.chaoxing.com", "https://mooc1-api.chaoxing.com",
        "https://mobilelearn.chaoxing.com", "https://passport2.chaoxing.com"
    )),
    ACTIVITIES(listOf(
        "https://mobilelearn.chaoxing.com", "https://i.chaoxing.com", "https://notice.chaoxing.com",
        "https://mooc1.chaoxing.com", "https://passport2.chaoxing.com"
    ))
}

/** 先准备所需站点的会话，再发出首个页面请求。页面和 Intent 只见到就绪状态。 */
@Composable
internal fun studentSessionReady(site: StudentSite): Boolean {
    val app = LocalContext.current.applicationContext
    var ready by remember(app, site) { mutableStateOf(false) }
    LaunchedEffect(app, site) {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        try {
            withContext(Dispatchers.IO) {
                val repo = AppRepository.get(app)
                val encrypted = when (site) {
                    StudentSite.ACADEMIC -> repo.jwglConfig.first().cookieEnc
                    StudentSite.STUDY, StudentSite.ACTIVITIES -> repo.cxCookie.first()
                }
                val saved = SecureStore.decrypt(encrypted)
                if (saved.isBlank()) return@withContext
                val parts = saved.split(';').map { it.trim() }.filter { it.indexOf('=') > 0 }
                for (origin in site.origins) {
                    for (part in parts) cookies.setCookie(origin, part)
                }
                cookies.flush()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 本地凭据不可用时仍允许打开官方登录页面。
        }
        ready = true
    }
    return ready
}
