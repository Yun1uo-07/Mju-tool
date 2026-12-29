package com.mju.campus.feature.academic

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.Course
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.SecureStore
import com.mju.campus.data.StudentProfile
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.data.jwglxt.JwglxtClient
import com.mju.campus.data.jwglxt.JwglxtStudyClient
import com.mju.campus.data.jwglxt.MjuCasClient
import com.mju.campus.notify.ClassReminders
import com.mju.campus.widget.WidgetRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AcademicSync(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) : AcademicLoginPort {
    fun autoSyncIfStale() {
        scope.launch {
            val changes = TimetableRefresh.run(repo, scheduled = false) ?: return@launch
            if (changes.isNotEmpty()) {
                WidgetRefresher.refresh(app)
                ClassReminders.reschedule(app)
            }
        }
    }

    fun newLogin(owner: CoroutineScope) = AcademicLogin(this, owner)

    suspend fun initialForm(): LoginForm = withContext(Dispatchers.IO) {
        val config = repo.jwglConfig.first()
        val pwd = if (!config.rememberPassword || config.passwordEnc.isBlank()) ""
        else runCatching { SecureStore.decrypt(config.passwordEnc) }.getOrDefault("")
        LoginForm(config.username, pwd, config.xnm, config.xqm, config.rememberPassword)
    }

    override suspend fun direct(form: LoginForm): LoginResult = withContext(Dispatchers.IO) {
        val owner = JwglSessionManager.currentGeneration()
        val term = TermSpec.fromJwgl(form.xnm, form.xqm)
        val (cookie, fetched) = try {
            val session = MjuCasClient().login(form.user, form.pwd)
            session to JwglxtClient().fetchScheduleWithSession(session, term.xnm.toString(), term.jwglXqm)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: MjuCasClient.CasException) {
            return@withContext when (e.reason) {
                MjuCasClient.Reason.CAPTCHA_REQUIRED, MjuCasClient.Reason.PROTOCOL_CHANGED,
                MjuCasClient.Reason.UNKNOWN -> LoginResult.BrowserRequired
                else -> LoginResult.Done(false, e.message ?: "登录失败")
            }
        } catch (_: Exception) {
            return@withContext LoginResult.BrowserRequired
        }
        ensureActive()
        persist(fetched.courses, fetched.practiceCourses, fetched.cookie.ifBlank { cookie },
            term, form, fetched.studentId, owner)
    }

    override suspend fun importCourseData(
        request: LoginState.Browser, cookie: String, json: String
    ): LoginResult.Done = withContext(Dispatchers.IO) {
        val owner = JwglSessionManager.currentGeneration()
        val term = TermSpec.fromJwgl(request.xnm, request.xqm)
        val client = JwglxtClient()
        if (json.isBlank()) {
            val data = client.fetchScheduleWithSession(cookie, term.xnm.toString(), term.jwglXqm)
            ensureActive()
            persist(data.courses, data.practiceCourses, data.cookie.ifBlank { cookie },
                term, request.form, data.studentId, owner)
        } else {
            val data = client.parseScheduleJson(json, term.xnm.toString(), term.jwglXqm)
            ensureActive()
            persist(data.courses, data.practiceCourses, cookie, term, request.form, data.studentId, owner)
        }
    }

    private suspend fun persist(
        courses: List<Course>,
        practice: List<PracticeCourse>,
        cookie: String,
        term: TermSpec,
        form: LoginForm?,
        studentId: String,
        owner: Long
    ): LoginResult.Done {
        if (cookie.isBlank()) return LoginResult.Done(false, "没有取得教务会话，请重新登录")
        val knownUser = form?.user?.trim().orEmpty().ifBlank { studentId }
        if (studentId.isNotBlank() && knownUser != studentId) {
            return LoginResult.Done(false, "当前教务网页与填写的账号不一致，请确认登录账号")
        }
        // 只在网页没有返回学号时提前读取本人资料，避免用旧账号的学号查询。
        val profile = if (knownUser.isEmpty()) readProfile(cookie, "") else null
        val username = knownUser.ifBlank { profile?.studentId.orEmpty() }
        val password = form?.let { if (it.rememberPassword) SecureStore.encrypt(it.pwd) else "" }
        val encrypted = SecureStore.encrypt(cookie)
        val hasClasses = courses.isNotEmpty() || practice.isNotEmpty()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val generation = JwglSessionManager.changeAccount(owner) {
            withContext(NonCancellable) {
                repo.beginAcademicSession(username, encrypted, password)
                if (hasClasses) repo.replaceSyncedSchedule(courses, practice, term)
                if (profile != null) repo.saveStudentProfile(profile)
            }
        }
        if (profile == null && username.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                val next = readProfile(cookie, username) ?: return@launch
                runCatching { JwglSessionManager.commit(generation) { repo.saveStudentProfile(next) } }
            }
        }
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
        return if (hasClasses) {
            LoginResult.Done(true, "已同步${term.label}，导入 ${courses.size} 个课块、${practice.size} 项实践教学")
        } else {
            LoginResult.Done(false, "已登录，${term.label}未返回课程，请核对学期")
        }
    }

    private fun readProfile(cookie: String, student: String): StudentProfile? =
        runCatching { JwglxtStudyClient().fetchStudentProfile(cookie, student) }.getOrNull()
}
