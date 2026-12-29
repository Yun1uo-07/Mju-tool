package com.mju.campus.feature.academic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Deliberately not parcelable or a data class. A password must never appear in saved state or toString().
class LoginForm(
    val user: String, val pwd: String, val xnm: String, val xqm: String, val rememberPassword: Boolean
)

sealed interface LoginState {
    data object Idle : LoginState
    data object Authenticating : LoginState
    data object Importing : LoginState
    class Browser(val xnm: String, val xqm: String, internal val form: LoginForm? = null) : LoginState
    data class Finished(val ok: Boolean, val message: String) : LoginState
}

sealed interface LoginResult {
    data class Done(val ok: Boolean, val message: String) : LoginResult
    data object BrowserRequired : LoginResult
}

internal interface AcademicLoginPort {
    suspend fun direct(form: LoginForm): LoginResult
    suspend fun importCourseData(request: LoginState.Browser, cookie: String, json: String): LoginResult.Done
}

/** Scoped to a single navigation entry, including its browser round trips. */
class AcademicLogin internal constructor(
    private val source: AcademicLoginPort,
    private val scope: CoroutineScope,
    private val timeoutMs: Long = 22_000L
) {
    private val current = MutableStateFlow<LoginState>(LoginState.Idle)
    val state = current.asStateFlow()
    private var timeout: Job? = null
    private var launched = false
    private val busy get() = current.value !is LoginState.Finished && current.value != LoginState.Idle

    fun openPortal(year: String, term: String) {
        if (!busy) current.value = LoginState.Browser(year, term)
    }

    fun signIn(form: LoginForm) {
        if (busy) return
        if (form.user.isBlank() || form.pwd.isBlank()) {
            current.value = LoginState.Finished(false, "请填写学号和密码")
            return
        }
        current.value = LoginState.Authenticating
        scope.launch {
            when (val result = attempt { source.direct(form) }) {
                is LoginResult.Done -> current.value = LoginState.Finished(result.ok, result.message)
                LoginResult.BrowserRequired -> {
                    val request = LoginState.Browser(form.xnm, form.xqm, form)
                    current.value = request
                    timeout = scope.launch {
                        delay(timeoutMs)
                        manual(request)
                    }
                }
            }
        }
    }

    fun manual(request: LoginState.Browser) {
        if (current.value !== request || request.form == null) return
        timeout?.cancel()
        current.value = LoginState.Browser(request.xnm, request.xqm)
    }

    fun claimPortal(request: LoginState.Browser): Boolean {
        if (current.value !== request || request.form != null || launched) return false
        launched = true
        return true
    }

    fun fail(request: LoginState.Browser, message: String) {
        if (current.value !== request) return
        timeout?.cancel()
        launched = false
        current.value = LoginState.Finished(false, message)
    }

    fun receive(request: LoginState.Browser, cookie: String, json: String) {
        if (current.value !== request) return
        if (cookie.isBlank() && json.isBlank()) {
            fail(request, "没有拿到教务会话，请重新登录")
            return
        }
        timeout?.cancel()
        launched = false
        current.value = LoginState.Importing
        scope.launch {
            val result = try {
                source.importCourseData(request, cookie, json)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                LoginResult.Done(false, e.message ?: "课表导入失败")
            }
            current.value = LoginState.Finished(result.ok, result.message)
        }
    }

    private suspend fun attempt(action: suspend () -> LoginResult): LoginResult =
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            LoginResult.Done(false, e.message ?: "教务同步失败")
        }
}
