package com.mju.campus.feature.academic

import com.mju.campus.data.jwglxt.AcademicQueryException
import com.mju.campus.data.jwglxt.JwglxtClient
import org.junit.Assert.*
import org.junit.Test

class TimetableTermTest {
    private val client = JwglxtClient()

    @Test fun wrongTermAndMixedTermsCannotReplaceTheChosenSchedule() {
        val mixed = """{"kbList":[{"xnm":"2026","xqm":"3"},{"xnm":"2026","xqm":"12"}]}"""
        val mismatch = """{"kbList":[],"__xnm":"2025","__xqm":"3"}"""
        val student = """{"xsxx":{"XNM":"2026","XQM":"12"},"kbList":[]}"""
        for (response in listOf(mixed, mismatch, student)) {
            assertThrows(AcademicQueryException.WrongTerm::class.java) {
                client.parseScheduleJson(response, "2026", "3")
            }
        }
    }

    @Test fun nestedResponsesCanStillBeReadAndAcceptTheVisibleTermNumber() {
        val raw = """{"result":{"data":{"xsxx":{"XH":"student","XNM":"2026","XQM":"1"},"kbList":[]}}}"""
        val records = client.parseScheduleJson(raw, "2026", "3")
        assertEquals("student", records.studentId)
        assertEquals("3", records.xqm)
    }

    @Test fun invalidRowsCannotBeSilentlyTreatedAsAnEmptySchedule() {
        for (raw in listOf("""{"kbList":[null]}""", """{"kbList":[],"sjkList":"error"}""")) {
            assertThrows(AcademicQueryException::class.java) { client.parseScheduleJson(raw, "2026", "3") }
        }
    }
}
