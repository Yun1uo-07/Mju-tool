package com.mju.sdk.jwgl

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JwglSdkTest {

    @Test
    fun termSpecAndWeeksParseCleanly() {
        val term = TermSpec.fromJwgl("2026-2027", "12")
        assertEquals(TermSpec(2026, 2), term)
        assertEquals("12", term.jwglXqm)
        assertEquals("2026_2", term.key)

        val auto = TermCalculator.autoTerm(LocalDate.of(2026, 10, 1))
        assertEquals(TermSpec(2026, 1), auto)

        val weeks = Weeks.parse("1-4周(单),6-8周")
        assertEquals(setOf(1, 3, 6, 7, 8), weeks)
        assertEquals("1,3,6-8", Weeks.format(weeks))
    }

    @Test
    fun gradeCalculatorSummarizesWeightedGpa() {
        val grades = listOf(
            Grade(courseName = "数据结构", credit = 4.0, scoreText = "90", scoreValue = 90.0, gradePoint = 4.0, passed = true),
            Grade(courseName = "高等数学", credit = 2.0, scoreText = "80", scoreValue = 80.0, gradePoint = null, passed = true),
            Grade(courseName = "形势与政策", credit = 1.0, scoreText = "合格", passed = true, includeInGpa = false)
        )
        val summary = GradeCalculator.summarize(grades, GpaFormula.byId(GpaFormula.PRESET_FIVE_LINEAR))
        assertEquals(3, summary.courseCount)
        assertEquals(7.0, summary.totalCredits, 0.001)
        assertEquals(6.0, summary.gpaCredits, 0.001)
        // (4.0*4 + 3.0*2) / 6 = 22/6 = 3.67
        assertEquals(3.67, summary.weightedGpa, 0.01)
    }

    @Test
    fun jwglxtClientParsesScheduleAndGrades() {
        val client = JwglxtClient()
        val scheduleJson = """
            {
              "__xnm": "2026",
              "__xqm": "3",
              "xsxx": {"XH": "3240000001", "XNM": "2026", "XQM": "3"},
              "kbList": [
                {
                  "kch": "CS101",
                  "kcmc": "操作系统",
                  "xqj": "2",
                  "jcs": "3-4",
                  "zcd": "1-16周",
                  "xm": "张老师",
                  "cdmc": "工科楼C201",
                  "xf": "3.5"
                }
              ],
              "sjkList": [
                {"kcmc": "课程设计", "jsxm": "李老师", "qsjsz": "17-18周", "xf": "2.0"}
              ]
            }
        """.trimIndent()
        val parsed = client.parseScheduleJson(scheduleJson, "2026", "3")
        assertEquals("3240000001", parsed.studentId)
        assertEquals(1, parsed.courses.size)
        assertEquals("操作系统", parsed.courses.first().name)
        assertEquals(3, parsed.courses.first().startPeriod)
        assertEquals(4, parsed.courses.first().endPeriod)
        assertEquals(1, parsed.practiceCourses.size)

        val gradesJson = """
            {
              "currentPage": 1,
              "totalResult": 1,
              "totalPage": 1,
              "items": [
                {"xnm": "2026", "xqm": "3", "kch": "CS101", "kcmc": "操作系统", "xf": "3.5", "cj": "92", "jd": "4.2"}
              ]
            }
        """.trimIndent()
        val grades = client.parseGradesJson(gradesJson, "2026", "3")
        assertEquals(1, grades.size)
        assertEquals(4.2, grades.first().gradePoint ?: 0.0, 0.001)
        assertTrue(grades.first().passed)
    }

    @Test
    fun classroomAndSelectionParsersWorkWithoutAndroid() {
        assertEquals(1 or 4, ClassroomClient.weekMask(setOf(1, 3)))
        assertEquals(1 shl 8 or (1 shl 9), ClassroomClient.periodMask(setOf(9, 10)))

        val rooms = ClassroomClient().parse(
            """{"currentPage":1,"totalResult":1,"totalPage":1,"items":[{"cdbh":"C201","cdmc":"工科楼C201","zws":"80"}]}"""
        )
        assertEquals(1, rooms.size)
        assertEquals(80, rooms.first().seats)

        assertThrows(AcademicQueryException.SignedOut::class.java) {
            parseAcademicPage("<html><title>统一身份认证</title></html>")
        }

        val outcome = CourseSelectionClient().parseSelectionOutcome("""{"flag":"1","msg":"选课成功"}""", "选课")
        assertTrue(outcome.success)
        assertFalse(outcome.uncertain)

        val tbOutcome = TextbookClient().parseOutcome("""{"status":"success","message":"预订成功"}""", "预订")
        assertTrue(tbOutcome.success)
    }
}
