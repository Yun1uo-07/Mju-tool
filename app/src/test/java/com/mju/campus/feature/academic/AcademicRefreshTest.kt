package com.mju.campus.feature.academic

import com.mju.campus.data.Course
import com.mju.campus.data.CourseSource
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.AcademicSessionLock
import com.mju.campus.data.jwglxt.JwglxtClient
import com.mju.campus.data.local.CachedSchedule
import com.mju.campus.data.withoutSyncedCourses
import com.mju.campus.platform.web.academicPage
import com.mju.campus.platform.web.decodeWebString
import com.mju.campus.platform.web.timetableScript
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AcademicRefreshTest {
    @Test fun aResponseFromThePreviousAccountCannotWriteAfterSwitch() = runBlocking {
        val lock = AcademicSessionLock()
        val waiting = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        var cache = "old"
        val jobs = async {
            val (version, _) = lock.read { cache }
            waiting.complete(Unit)
            proceed.await()
            runCatching { lock.commit(version) { cache = "late" } }.isFailure
        }
        waiting.await()
        val generation = lock.replace { cache = "new" }
        proceed.complete(Unit)
        assertTrue(jobs.await())
        assertEquals("new", cache)
        lock.commit(generation) { cache = "newer" }
        assertEquals("newer", cache)
    }

    @Test fun aSecondOutdatedLoginCannotReplaceTheNewerAccount() = runBlocking {
        val lock = AcademicSessionLock()
        val before = lock.generation
        lock.replace(before) {}
        var applied = false
        assertTrue(runCatching { lock.replace(before) { applied = true } }.isFailure)
        assertFalse(applied)
    }

    @Test fun failureDuringLocalReplacementInvalidatesStaleResults() = runBlocking {
        val lock = AcademicSessionLock()
        val old = lock.generation
        runCatching { lock.replace { error("write failed") } }
        assertNotEquals(old, lock.generation)
        assertTrue(runCatching { lock.commit(old) {} }.isFailure)
    }

    @Test fun failedRefreshDoesNotCauseARequestOnEveryResume() {
        val time = 100_000_000L
        assertTrue(SyncPolicy.shouldAutoSync(0L, time))
        assertFalse(SyncPolicy.shouldAutoSync(0L, time, time - SyncPolicy.MIN_GAP_MS + 1))
        assertTrue(SyncPolicy.shouldAutoSync(0L, time, time - SyncPolicy.MIN_GAP_MS))
        assertFalse(SyncPolicy.shouldAutoSync(time - SyncPolicy.TTL_MS + 1, time))
        assertTrue(SyncPolicy.shouldAutoSync(time - SyncPolicy.TTL_MS, time))
        assertFalse(SyncPolicy.shouldAutoSync(time - 1L, time, scheduled = true))
        assertTrue(SyncPolicy.shouldAutoSync(time - SyncPolicy.MIN_GAP_MS, time, scheduled = true))
        assertTrue(SyncPolicy.shouldAutoSync(time + 60000, time, time + 10))
    }

    @Test fun accountSwitchOnlyRemovesTheOldOnlineClasses() {
        val old = CachedSchedule(
            xnm = 2026, term = 1, fetchedAt = 1000,
            courses = listOf(Course(name = "本地"), Course(name = "同步", source = CourseSource.JWGL)),
            practiceCourses = listOf(PracticeCourse(name = "实训")),
            firstWeekMonday = 1234L, periodTimesJson = "[]"
        )
        val local = old.withoutSyncedCourses()
        assertEquals(listOf("本地"), local.courses.map { it.name })
        assertTrue(local.practiceCourses.isEmpty())
        assertEquals(0L, local.fetchedAt)
        assertEquals(old.firstWeekMonday, local.firstWeekMonday)
        assertEquals(old.periodTimesJson, local.periodTimesJson)
    }

    @Test fun portalQueriesExactlyTheSpecifiedTermEvenInAnotherCalendarYear() {
        val date = LocalDate.of(2027, 3, 15)
        val picked = TermCalculator.candidateJwglTerms("2026-2027", "1", date)
        assertEquals("2026" to "3", picked.first())
        val js = timetableScript(TermSpec.fromJwgl("2026-2027", "1"))
        assertTrue(js.contains("xnm=2026&xqm=3&"))
        assertFalse(js.contains("xqm=12"))
        assertFalse(js.contains("xqm=1&"))
        assertTrue(timetableScript(TermSpec(2026, 3)).contains("xqm=16&"))
        assertEquals("/jwglxt/xtgl/index_initMenu.html", academicPage("http://jwgl.mju.edu.cn/jwglxt/xtgl/index_initMenu.html"))
        assertNull(academicPage("https://other.mju.edu.cn/?u=jwgl.mju.edu.cn"))
    }

    @Test fun loginPageOrErrorEnvelopeIsNotASuccessfulEmptyTimetable() {
        val client = JwglxtClient()
        assertTrue(runCatching { client.parseScheduleJson("""{"msg":"无权限"}""") }.isFailure)
        assertTrue(runCatching { client.parseScheduleJson("<html></html>") }.isFailure)
        val data = client.parseScheduleJson("""{"kbList":[],"xsxx":{"xh":"demo"}}""")
        assertTrue(data.courses.isEmpty())
        assertEquals("demo", data.studentId)
        assertEquals("""{"k":"课表"}""", decodeWebString("\"{\\\"k\\\":\\\"课表\\\"}\""))
        assertEquals("", decodeWebString("null"))
    }
}
