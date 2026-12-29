package com.mju.campus.feature.academic

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class AcademicLoginTest {
    private val form = LoginForm("demo", "dummy", "2026", "3", false)
    private class Fake(private val action: suspend () -> LoginResult) : AcademicLoginPort {
        var calls = 0
        var imports = 0
        override suspend fun direct(form: LoginForm): LoginResult {
            calls++
            return action()
        }
        override suspend fun importCourseData(
            request: LoginState.Browser, cookie: String, json: String
        ): LoginResult.Done {
            imports++
            return LoginResult.Done(true, "done")
        }
    }

    @Test fun businessErrorDoesNotRelaunchAuth() = runBlocking {
        val api = Fake { LoginResult.Done(false, "需更正信息") }
        val login = AcademicLogin(api, this)
        login.signIn(form)
        yield()
        assertEquals(LoginState.Finished(false, "需更正信息"), login.state.value)
        assertEquals(1, api.calls)
    }

    @Test fun onlyOneRequestAtATime() = runBlocking {
        val answer = CompletableDeferred<LoginResult>()
        val api = Fake { answer.await() }
        val login = AcademicLogin(api, this)
        login.signIn(form)
        login.signIn(form)
        login.openPortal("other", "other")
        yield()
        assertEquals(1, api.calls)
        answer.complete(LoginResult.Done(true, "done"))
        yield()
        assertEquals(LoginState.Finished(true, "done"), login.state.value)
    }

    @Test fun staleSilentCompletionCannotOverwriteManualLogin() = runBlocking {
        val api = Fake { LoginResult.BrowserRequired }
        val login = AcademicLogin(api, this)
        login.signIn(form)
        yield()
        val silent = login.state.value as LoginState.Browser
        assertFalse(login.claimPortal(silent))
        login.manual(silent)
        val manual = login.state.value as LoginState.Browser
        assertNull(manual.form)
        assertTrue(login.claimPortal(manual))
        assertFalse(login.claimPortal(manual))
        login.receive(silent, "old", "")
        login.receive(manual, "", "{}")
        login.receive(manual, "", "{}")
        yield()
        assertEquals(1, api.imports)
        assertEquals(LoginState.Finished(true, "done"), login.state.value)
    }

    @Test fun timeoutOpensPortalOnceWithoutRetainingForm() = runBlocking {
        val login = AcademicLogin(Fake { LoginResult.BrowserRequired }, this, timeoutMs = 0L)
        login.signIn(form)
        yield()
        yield()
        val request = login.state.value as LoginState.Browser
        assertNull(request.form)
        assertTrue(login.claimPortal(request))
        assertFalse(login.claimPortal(request))
    }

    @Test fun invalidFormOrEmptyBrowserResultIsNotSubmitted() = runBlocking {
        val api = Fake { LoginResult.BrowserRequired }
        val login = AcademicLogin(api, this)
        login.signIn(LoginForm("", "", "2026", "3", false))
        assertEquals(0, api.calls)
        login.openPortal("2026", "3")
        login.receive(login.state.value as LoginState.Browser, "", "")
        assertEquals(0, api.imports)
        assertFalse((login.state.value as LoginState.Finished).ok)
    }
}
