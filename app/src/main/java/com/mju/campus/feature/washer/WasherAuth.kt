package com.mju.campus.feature.washer

import com.mju.campus.data.AppRepository
import com.mju.campus.data.washer.WasherCaptcha
import com.mju.campus.data.washer.WasherHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LoginMode(val label: String) {
    PASSWORD("密码登录"), SMS("短信验证码"), TOKEN("Token 导入")
}

data class WasherAuthState(
    val captcha: WasherCaptcha? = null,
    val captchaLoading: Boolean = false,
    val sending: Boolean = false,
    val error: String? = null,
    val smsTip: String? = null
)

class WasherAuth internal constructor(private val repo: AppRepository, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(WasherAuthState())
    val state = current.asStateFlow()
    private var imageJob: Job? = null

    fun clearError() = current.update { it.copy(error = null) }

    fun reset() {
        imageJob?.cancel()
        current.value = WasherAuthState()
    }

    fun loadImage(renew: Boolean = true) {
        if (current.value.captchaLoading) return
        current.update { it.copy(captchaLoading = true) }
        val target = if (renew) null else current.value.captcha?.uuid
        imageJob = scope.launch {
            try {
                val next = withContext(Dispatchers.IO) { WasherHttpClient.fetchCaptcha(target) }
                current.update { it.copy(captcha = next) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                current.update { it.copy(error = e.message ?: "获取图形验证码失败") }
            } finally {
                current.update { it.copy(captchaLoading = false) }
            }
        }
    }

    fun sendCode(phone: String, captchaCode: String) {
        val image = current.value.captcha ?: return
        submit(refreshOnError = true) {
            val msg = withContext(Dispatchers.IO) {
                WasherHttpClient.sendSmsCode(phone, image.uuid, captchaCode)
            }
            current.update { it.copy(smsTip = msg) }
        }
    }

    fun login(mode: LoginMode, phone: String, password: String, code: String, sms: String, token: String) {
        val image = current.value.captcha
        submit(refreshOnError = mode == LoginMode.PASSWORD) {
            val result = withContext(Dispatchers.IO) {
                when (mode) {
                    LoginMode.PASSWORD -> {
                        requireNotNull(image) { "请先获取图形验证码" }
                        require(password.isNotBlank()) { "请输入密码" }
                        require(code.isNotBlank()) { "请输入图形验证码" }
                        WasherHttpClient.loginWithPassword(phone, password, image.uuid, code)
                    }
                    LoginMode.SMS -> {
                        requireNotNull(image) { "请先获取图形验证码并发送短信" }
                        require(sms.isNotBlank()) { "请输入短信验证码" }
                        WasherHttpClient.loginWithSms(phone, image.uuid, sms)
                    }
                    LoginMode.TOKEN -> {
                        require(token.length >= 16) { "请输入有效 Token" }
                        WasherHttpClient.autoLogin(phone, token)
                    }
                }
            }
            repo.saveWasherSession(result)
            reset()
        }
    }

    private fun submit(refreshOnError: Boolean, block: suspend () -> Unit) {
        if (current.value.sending || current.value.captchaLoading) return
        current.update { it.copy(sending = true, error = null) }
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                current.update { it.copy(error = e.message ?: "账号验证失败") }
                if (refreshOnError) loadImage(false)
            } finally {
                current.update { it.copy(sending = false) }
            }
        }
    }
}
