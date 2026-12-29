package com.mju.campus.feature.academic

import com.mju.campus.data.Exam
import com.mju.campus.data.ExamRecord
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.AcademicQueryException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ExamScheduleTest {
    private val autumn = TermSpec(2026, 1)
    private val spring = TermSpec(2026, 2)
    private val courses = listOf(Exam(courseName = "甲"), Exam(courseName = "乙"))
    private var now = 1_800_000_000_000L

    private inner class Fake : ExamSource {
        val records = mutableMapOf<TermSpec, ExamRecord>()
        var calls = 0
        var fail: Exception? = null
        var account = 1L
        var pending: CompletableDeferred<Unit>? = null
        override fun generation() = account
        override suspend fun cached(term: TermSpec) = records[term]
        override suspend fun fetch(term: TermSpec): List<Exam> {
            calls++
            if (term == autumn) withContext(NonCancellable) { pending?.await() }
            fail?.let { throw it }
            return if (term == autumn) courses else emptyList()
        }
        override suspend fun save(term: TermSpec, record: ExamRecord) { records[term] = record }
    }

    @Test fun openResumeAndManualRefreshHaveDifferentFreshnessRules() = runBlocking {
        val api = Fake()
        val exams = ExamSchedule(api, this, autumn) { now }
        exams.onVisible()
        yield()
        assertEquals(courses, exams.state.value.exams)
        now += ExamSchedule.TTL_MS - 1
        exams.onVisible()
        yield()
        assertEquals(1, api.calls)
        now++
        exams.onVisible()
        yield()
        assertEquals(2, api.calls)
        exams.refresh()
        yield()
        assertEquals(3, api.calls)
    }

    @Test fun failedRefreshKeepsBothTheLastGoodDataAndItsTimestamp() = runBlocking {
        val api = Fake()
        val exams = ExamSchedule(api, this, autumn) { now }
        exams.refresh()
        yield()
        val first = exams.state.value.record
        api.fail = AcademicQueryException.Denied()
        now += 50_000
        exams.refresh()
        yield()
        assertEquals(first, exams.state.value.record)
        assertNotNull(exams.state.value.error)
        assertFalse(exams.state.value.confirmedEmpty)
        exams.onVisible()
        yield()
        assertEquals(2, api.calls)
        api.fail = null
        exams.refresh()
        yield()
        assertEquals(now, exams.state.value.record!!.checkedAt)
        assertNull(exams.state.value.error)
    }

    @Test fun aConfirmedEmptySemesterDoesNotEraseTheOtherSemester() = runBlocking {
        val api = Fake()
        val exams = ExamSchedule(api, this, autumn) { now }
        exams.refresh()
        yield()
        exams.select(spring)
        yield()
        assertTrue(exams.state.value.confirmedEmpty)
        assertTrue(api.records.getValue(spring).exams.isEmpty())
        assertEquals(courses, api.records.getValue(autumn).exams)
        assertEquals(2, api.records.size)
    }

    @Test fun switchingTermsOrAccountsRejectsDelayedResults() = runBlocking {
        for (changeAccount in listOf(false, true)) {
            val api = Fake().apply { pending = CompletableDeferred() }
            val exams = ExamSchedule(api, this, autumn) { now }
            exams.refresh()
            yield()
            exams.refresh()
            assertEquals(1, api.calls)
            if (changeAccount) api.account++ else exams.select(spring)
            api.pending!!.complete(Unit)
            yield()
            yield()
            assertTrue(exams.state.value.exams.isEmpty())
            assertFalse(api.records.containsKey(autumn))
            if (changeAccount) assertNotNull(exams.state.value.error)
            else assertTrue(exams.state.value.confirmedEmpty)
        }
    }

    @Test fun noSessionExplainsLoginInsteadOfClaimingNoExams() = runBlocking {
        val api = Fake().apply { fail = AcademicQueryException.SignedOut() }
        val exams = ExamSchedule(api, this, autumn) { now }
        exams.onVisible()
        yield()
        assertTrue(exams.state.value.loginRequired)
        assertFalse(exams.state.value.confirmedEmpty)
        assertTrue(api.records.isEmpty())
    }
}
