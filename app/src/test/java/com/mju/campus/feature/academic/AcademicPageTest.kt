package com.mju.campus.feature.academic

import com.mju.campus.data.Grade
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.*
import com.mju.sdk.jwgl.AcademicQueryException
import com.mju.campus.data.legacyExamHistory
import com.mju.campus.data.mergeGrades
import org.junit.Assert.*
import org.junit.Test

class AcademicPageTest {
    private val autumn = TermSpec(2026, 1)
    private val exams = JwglxtStudyClient()
    private val grades = JwglxtClient()

    @Test fun visibleSemestersAndLegacyValuesBecomeOfficialCodes() {
        for ((value, code) in listOf("1" to "3", "3" to "3", "2" to "12", "12" to "12", "16" to "16")) {
            val term = TermSpec.fromJwgl("2026-2027", value, TermSpec(2025, 2))
            assertEquals(2026, term.xnm)
            assertEquals(code, term.jwglXqm)
            assertTrue(StudentQuery.EXAMS.form(term, 1).startsWith("xnm=2026&xqm=$code&"))
            assertTrue(StudentQuery.GRADES.form(term, 1).startsWith("xnm=2026&xqm=$code&"))
        }
    }

    @Test fun gradeQueriesUseTheStudentMenuAndItsActualFields() {
        val query = StudentQuery.GRADES
        assertEquals("/jwglxt/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005", query.queryPath)
        assertEquals(
            "xnm=2026&xqm=3&sfzgcj=&cxbkjgcj=&kcbj=&pkey=&_search=false&nd=500" +
                "&queryModel.showCount=15&queryModel.currentPage=1&queryModel.sortName=+&queryModel.sortOrder=asc&time=0",
            query.form(autumn, 1, now = 500)
        )
        assertFalse(query.queryPath.contains("su="))
        assertTrue(query.form(autumn, 2).contains("currentPage=2&"))
    }

    @Test fun twoScoresParseAndTwoExamsSortAcrossTheNewYear() {
        val data = """{"totalResult":2,"items":[
            {"kcmc":"测试课程乙","kssj":"2027-01-07(9:00-11:00)","cdmc":"B203","zwh":"8","xnm":"2026","xqm":"3","xm":"学生"},
            {"kcmc":"测试课程甲","kssj":"2027-01-04(14:10-16:10)","cdmc":"A101","zwh":null,"xnm":"2026","xqm":"3"}
        ]}"""
        val list = exams.parseExamsJson(data, "2026", "3")
        assertEquals(listOf("测试课程甲", "测试课程乙"), list.map { it.courseName })
        assertEquals("09:00", list.last().startTime)
        assertEquals("16:10", list.first().endTime)
        assertEquals("", list.first().seat)
        assertEquals("", list.last().teacher)
        assertEquals("8", list.last().seat)
        assertEquals(2, legacyExamHistory(list, 20).getValue(autumn.key).exams.size)
        assertTrue(legacyExamHistory(emptyList(), 20).isEmpty())
        val scores = grades.parseGradesJson("""{"items":[{"kcmc":"甲","cj":"81"},{"kcmc":"乙","cj":"通过"}]}""", "2026", "3")
        assertEquals(2, scores.size)
        assertEquals(81.0, scores.first().scoreValue!!, 0.0)
    }

    @Test fun deniedQueriesAreNeverConvertedIntoEmptyLists() {
        for (body in listOf("\"没有访问权限!\"", """{"success":false,"message":"无权限","items":[]}""")) {
            assertThrows(AcademicQueryException.Denied::class.java) { grades.parseGradesJson(body) }
            assertThrows(AcademicQueryException.Denied::class.java) { exams.parseExamsJson(body) }
        }
        assertThrows(AcademicQueryException.SignedOut::class.java) { exams.parseExamsJson("<title>统一身份认证</title>") }
        assertThrows(AcademicQueryException.WrongTerm::class.java) {
            exams.parseExamsJson("""{"items":[{"kcmc":"甲","xqm":"12"}]}""", "2026", "3")
        }
    }

    @Test fun structuralErrorsMustNotReplacePreviouslyConfirmedData() {
        for (body in listOf(
            "{}", "not json", """{"ok":false,"items":[]}""", """{"items":[{"unknown":1}]}""",
            """{"items":[],"totalResult":2}""", """{"items":[{"kcmc":"甲"},{}]}""",
            """{"items":[null]}""", """{"items":[{"kcmc":null}]}"""
        )) {
            assertThrows(AcademicQueryException::class.java) { exams.parseExamsJson(body) }
            assertThrows(AcademicQueryException::class.java) { grades.parseGradesJson(body) }
        }
        assertTrue(exams.parseExamsJson("""{"totalResult":0,"totalPage":0,"items":[]}""").isEmpty())
        assertTrue(grades.parseGradesJson("""{"data":{"items":[]}}""").isEmpty())
    }

    @Test fun pagingChecksPageNumberAndDeclaredCounts() {
        fun page(n: Int) = """{"items":[{"id":$n}],"currentPage":$n,"totalPage":2,"totalResult":2}"""
        val result = collectAcademicPages(autumn, ::page) { it.toList() }
        assertEquals(2, result.size)
        assertThrows(AcademicQueryException.Incomplete::class.java) {
            collectAcademicPages(autumn, { page(1) }) { it.toList() }
        }
        assertThrows(AcademicQueryException.Incomplete::class.java) {
            collectAcademicPages(autumn, { page(it).replace("\"totalResult\":2", "\"totalResult\":3") }) { it.toList() }
        }
    }

    @Test fun refreshingATermPreservesManuallyEnteredAndPriorGrades() {
        val previous = Grade(id = "older", xnm = "2025", xqm = "12")
        val manual = Grade(id = "personal", source = "manual", xnm = "2026", xqm = "3")
        val old = Grade(id = "now", xnm = "2026", xqm = "3", scoreText = "68")
        val fresh = old.copy(scoreText = "71")
        assertEquals(listOf(fresh, previous, manual), mergeGrades(listOf(previous, manual, old), listOf(fresh), setOf(autumn)))
    }
}
