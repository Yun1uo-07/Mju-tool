package com.mju.campus.feature.academic

import com.mju.campus.data.Exam
import com.mju.campus.data.ExamRecord
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ExamClockTest {
    private val first = Exam(id = "a", date = "2026-01-07", startTime = "09:00", endTime = "11:00")
    private val later = first.copy(id = "b", startTime = "14:00", endTime = "16:00")
    private val pending = Exam(id = "pending")
    private val state = ExamState(TermSpec(2025, 1), ExamRecord(1, listOf(pending, later, first)))

    @Test fun nearestSessionUsesTheCampusTimeAndIgnoresUnknownDates() {
        assertEquals(first, state.nextExam(Instant.parse("2026-01-07T00:30:00Z").toEpochMilli()))
        assertEquals(first, state.nextExam(Instant.parse("2026-01-07T02:59:59Z").toEpochMilli()))
        assertEquals(later, state.nextExam(Instant.parse("2026-01-07T03:00:00Z").toEpochMilli()))
        assertNull(state.nextExam(Instant.parse("2026-01-07T08:00:00Z").toEpochMilli()))
        assertEquals(3, state.exams.size)
    }

    @Test fun overnightRolloverDoesNotDropUnknownExamTimes() {
        val incomplete = first.copy(startTime = "", endTime = "")
        val exam = state.copy(record = ExamRecord(1, listOf(incomplete, pending)))
        val midnight = LocalDate.parse("2026-01-08").atStartOfDay(TermCalculator.campusZone).toInstant().toEpochMilli()
        assertEquals(incomplete, exam.nextExam(midnight - 1))
        assertNull(exam.nextExam(midnight))
        assertNull(daysUntilExam(pending, LocalDate.parse("2026-01-07")))
    }
}
