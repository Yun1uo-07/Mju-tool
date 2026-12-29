package com.mju.campus.data

import com.mju.campus.data.local.CachedSchedule
import kotlinx.serialization.Serializable

@Serializable
data class ExamRecord(
    val checkedAt: Long,
    val exams: List<Exam>
)

/** The old cache had no term for empty lists. An empty legacy list is not a successful check. */
internal fun legacyExamHistory(rows: List<Exam>, checkedAt: Long): Map<String, ExamRecord> =
    rows.filter { it.xnm.isNotBlank() && it.xqm.isNotBlank() }
        .groupBy { TermSpec.fromJwgl(it.xnm, it.xqm).key }
        .mapValues { ExamRecord(checkedAt, it.value) }

/** A refresh of one semester must not erase other semesters or locally entered grades. */
internal fun mergeGrades(existing: List<Grade>, incoming: List<Grade>, terms: Set<TermSpec>): List<Grade> {
    val kept = existing.filter { grade ->
        grade.source != "jwgl" || terms.none { term ->
            grade.xnm == term.xnm.toString() && grade.xqm == term.jwglXqm
        }
    }
    return (incoming + kept).distinctBy { it.id }
}

/** 切换教务账号时仅剔除先前在线同步的数据，保留本地课程、作息与调课设置。 */
internal fun CachedSchedule.withoutSyncedCourses() = copy(
    fetchedAt = 0L,
    courses = courses.filter { it.source != CourseSource.JWGL },
    practiceCourses = emptyList()
)

internal data class AcademicSessionPlan(
    val user: String,
    val clearSynced: Boolean,
    val keepPassword: Boolean
)

/**
 * 未识别出学号并不表示换了账号。先核对原会话，无法确定时不覆盖旧记录。
 * 首次关联账号也不应该清理本地导入的历史学期。
 */
internal fun academicSessionPlan(
    previousUser: String,
    incomingUser: String,
    hadSession: Boolean,
    sameSession: Boolean
): AcademicSessionPlan {
    val before = previousUser.trim()
    val incoming = incomingUser.trim()
    val user = incoming.ifEmpty { if (sameSession) before else "" }
    val hadOwner = before.isNotEmpty() || hadSession
    check(user.isNotEmpty() || !hadOwner || sameSession) {
        "教务暂未返回学号，无法确认登录账号，已保留原数据。请重新登录"
    }
    val sameUser = before.isNotEmpty() && before == user
    val unchanged = sameUser || (before.isEmpty() && sameSession)
    return AcademicSessionPlan(user, clearSynced = hadOwner && !unchanged, keepPassword = sameUser)
}
