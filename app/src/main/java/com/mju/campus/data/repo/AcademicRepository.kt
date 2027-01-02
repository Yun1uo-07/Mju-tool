package com.mju.campus.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.mju.campus.data.AcademicProgress
import com.mju.campus.data.ComprehensiveRecord
import com.mju.campus.data.ExamRecord
import com.mju.campus.data.Grade
import com.mju.campus.data.GradeDetail
import com.mju.campus.data.JwglConfig
import com.mju.campus.data.SecurePrefsStore
import com.mju.campus.data.SecureStore
import com.mju.campus.data.StudentProfile
import com.mju.campus.data.TermSpec
import com.mju.campus.data.academicSessionPlan
import com.mju.campus.data.local.ScheduleCache
import com.mju.campus.data.mergeGrades
import com.mju.campus.data.withoutSyncedCourses
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

/** 教务会话、成绩、考试历史、学籍、学业进度与综测存储。 */
internal class AcademicRepository(
    private val store: DataStore<Preferences>,
    private val secure: SecurePrefsStore,
    private val scheduleCache: ScheduleCache,
    private val migrateLegacyLocked: (Preferences, TermSpec) -> Unit,
    private val bumpCache: () -> Unit
) {
    private val json = RepoJson.instance

    val jwglConfig: Flow<JwglConfig> = combine(
        store.data,
        secure.jwPasswordEnc,
        secure.jwCookieEnc
    ) { p, pwdEnc, cookieEnc ->
        val term = resolveSelectedTerm(p, scheduleCache)
        JwglConfig(
            username = p[RepoKeys.JW_USER] ?: "",
            passwordEnc = pwdEnc,
            cookieEnc = cookieEnc,
            xnm = term.xnm.toString(),
            xqm = term.jwglXqm,
            lastSync = p[RepoKeys.timetableSync(term)] ?: 0L,
            rememberPassword = p[RepoKeys.REMEMBER_JW_PWD] ?: false
        )
    }

    val grades: Flow<List<Grade>> = store.data.map { p ->
        p[RepoKeys.GRADES]?.let { runCatching { json.decodeFromString<List<Grade>>(it) }.getOrDefault(emptyList()) }
            ?: emptyList()
    }

    val gradesLastSync: Flow<Long> = store.data.map { p -> p[RepoKeys.GRADES_LAST_SYNC] ?: 0L }

    val gradeStudentId: Flow<String> = store.data.map { p -> p[RepoKeys.GRADE_STUDENT_ID] ?: "" }

    val examHistory: Flow<Map<String, ExamRecord>> = store.data.map(::decodeExamHistory)

    val studentProfile: Flow<StudentProfile> = store.data.map { p ->
        p[RepoKeys.STUDENT_PROFILE]?.let { runCatching { json.decodeFromString<StudentProfile>(it) }.getOrDefault(StudentProfile()) }
            ?: StudentProfile()
    }

    val gradeDetails: Flow<List<GradeDetail>> = store.data.map { p ->
        p[RepoKeys.GRADE_DETAILS]?.let { runCatching { json.decodeFromString<List<GradeDetail>>(it) }.getOrDefault(emptyList()) }
            ?: emptyList()
    }

    val academicProgress: Flow<AcademicProgress?> = store.data.map { p ->
        p[RepoKeys.ACADEMIC_PROGRESS]?.let { runCatching { json.decodeFromString<AcademicProgress>(it) }.getOrNull() }
    }

    val comprehensive: Flow<ComprehensiveRecord> = store.data.map { p ->
        p[RepoKeys.COMPREHENSIVE]?.let {
            runCatching { json.decodeFromString<ComprehensiveRecord>(it) }.getOrDefault(ComprehensiveRecord())
        } ?: ComprehensiveRecord()
    }

    suspend fun beginAcademicSession(username: String, cookieEnc: String, passwordEnc: String?) {
        val previous = store.data.first()
        val previousUser = previous[RepoKeys.JW_USER].orEmpty().ifBlank { previous[RepoKeys.GRADE_STUDENT_ID].orEmpty() }
        val oldCookie = secure.jwCookieEnc.first()
        val hasCookie = oldCookie.isNotBlank()
        val sameSession = hasCookie && (username.isBlank() || previousUser.isBlank()) && runCatching {
            val old = SecureStore.decrypt(oldCookie)
            old.isNotBlank() && old == SecureStore.decrypt(cookieEnc)
        }.getOrDefault(false)
        val plan = academicSessionPlan(previousUser, username, hasCookie, sameSession)
        val password = passwordEnc ?: if (plan.keepPassword) null else ""
        secure.setAcademicSession(cookieEnc, password)
        store.edit { p ->
            if (plan.clearSynced) {
                p[RepoKeys.EXAM_HISTORY] = "{}"
                p.remove(RepoKeys.EXAMS)
                p.remove(RepoKeys.GRADE_STUDENT_ID)
                p.remove(RepoKeys.GRADES_LAST_SYNC)
                p.remove(RepoKeys.STUDENT_PROFILE)
                p.remove(RepoKeys.GRADE_DETAILS)
                p.remove(RepoKeys.ACADEMIC_PROGRESS)
                val grades = p[RepoKeys.GRADES]?.let {
                    runCatching { json.decodeFromString<List<Grade>>(it) }.getOrNull()
                }.orEmpty()
                p[RepoKeys.GRADES] = json.encodeToString(grades.filter { it.source != "jwgl" })
                val selected = resolveSelectedTerm(p, scheduleCache)
                migrateLegacyLocked(p, selected)
                for (snapshot in scheduleCache.allSchedules()) {
                    p.remove(RepoKeys.timetableSync(snapshot.termSpec))
                    val local = snapshot.withoutSyncedCourses()
                    if (snapshot != local) scheduleCache.save(local)
                }
                val retained = scheduleCache.load(selected)?.courses.orEmpty()
                p[RepoKeys.COURSES] = json.encodeToString(retained)
            }
            p[RepoKeys.JW_USER] = plan.user
            if (password != null) p[RepoKeys.REMEMBER_JW_PWD] = password.isNotBlank()
        }
        if (plan.clearSynced) bumpCache()
    }

    suspend fun refreshJwglCookie(cookieEnc: String) {
        if (cookieEnc.isNotBlank()) secure.saveJwCookie(cookieEnc)
    }

    suspend fun addManualGrade(grade: Grade) {
        store.edit { p ->
            val current = json.decodeFromString<List<Grade>>(p[RepoKeys.GRADES] ?: "[]")
            p[RepoKeys.GRADES] = json.encodeToString(current + grade.copy(source = "manual"))
        }
    }

    suspend fun saveGradeStudentId(id: String) {
        store.edit { p -> p[RepoKeys.GRADE_STUDENT_ID] = id }
    }

    suspend fun saveExamRecord(term: TermSpec, record: ExamRecord) {
        store.edit { p ->
            val history = decodeExamHistory(p)
            p[RepoKeys.EXAM_HISTORY] = json.encodeToString(history + (term.key to record))
        }
    }

    suspend fun updateTermGrades(terms: Set<TermSpec>, incoming: List<Grade>) {
        store.edit { p ->
            val existing = json.decodeFromString<List<Grade>>(p[RepoKeys.GRADES] ?: "[]")
            p[RepoKeys.GRADES] = json.encodeToString(mergeGrades(existing, incoming, terms))
            p[RepoKeys.GRADES_LAST_SYNC] = System.currentTimeMillis()
        }
    }

    suspend fun saveStudentProfile(profile: StudentProfile) {
        store.edit { p ->
            p[RepoKeys.STUDENT_PROFILE] = json.encodeToString(profile)
        }
    }

    suspend fun replaceGradeDetails(list: List<GradeDetail>) {
        store.edit { p ->
            p[RepoKeys.GRADE_DETAILS] = json.encodeToString<List<GradeDetail>>(list)
        }
    }

    suspend fun saveAcademicProgress(progress: AcademicProgress) {
        store.edit { p ->
            p[RepoKeys.ACADEMIC_PROGRESS] = json.encodeToString(progress)
        }
    }

    suspend fun saveComprehensive(record: ComprehensiveRecord) {
        store.edit { p ->
            p[RepoKeys.COMPREHENSIVE] = json.encodeToString(record.copy(updatedAt = System.currentTimeMillis()))
        }
    }
}
