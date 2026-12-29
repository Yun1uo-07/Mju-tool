package com.mju.campus.feature.academic

import com.mju.campus.data.AcademicProgress
import com.mju.campus.data.AppRepository
import com.mju.campus.data.ComprehensiveRecord
import com.mju.campus.data.Exam
import com.mju.campus.data.Grade
import com.mju.campus.data.GradeDetail
import com.mju.campus.data.StudentProfile
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.data.jwglxt.JwglxtClient
import com.mju.campus.data.jwglxt.JwglxtStudyClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AcademicRecords(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val grades: StateFlow<List<Grade>> = repo.grades.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val gradesLastSync: StateFlow<Long> = repo.gradesLastSync.stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0L)
    val gradeStudentId: StateFlow<String> = repo.gradeStudentId.stateIn(scope, SharingStarted.WhileSubscribed(5_000), "")
    val exams: StateFlow<List<Exam>> = repo.examHistory
        .map { it[TermCalculator.autoTerm().key]?.exams.orEmpty() }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun newExamSchedule(owner: CoroutineScope) = ExamSchedule(UniversityExams(repo), owner)

    val studentProfile: StateFlow<StudentProfile> = repo.studentProfile.stateIn(scope, SharingStarted.WhileSubscribed(5_000), StudentProfile())
    val gradeDetails: StateFlow<List<GradeDetail>> = repo.gradeDetails.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val academicProgress: StateFlow<AcademicProgress?> = repo.academicProgress.stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    val comprehensive: StateFlow<ComprehensiveRecord> =
        repo.comprehensive.stateIn(scope, SharingStarted.WhileSubscribed(5_000), ComprehensiveRecord())

    fun saveGradeStudentId(id: String) = scope.launch { repo.saveGradeStudentId(id) }
    fun saveComprehensive(record: ComprehensiveRecord) = scope.launch { repo.saveComprehensive(record) }

    /** 手动录入一条成绩（学习通只给综合成绩、教务不提供绩点时用）。 */
    fun addManualGrade(grade: Grade) = scope.launch {
        repo.addManualGrade(grade)
    }

    fun syncGrades(term: TermSpec, allTerms: Boolean, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val generation = JwglSessionManager.currentGeneration()
            val terms = if (!allTerms) listOf(term) else buildList {
                add(term)
                for (year in term.xnm downTo term.xnm - 3) {
                    add(TermSpec(year, 1))
                    add(TermSpec(year, 2))
                }
            }.distinct()
            try {
                val list = withContext(Dispatchers.IO) {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        JwglxtClient().fetchGrades(cookie, terms)
                    }
                }
                ensureActive()
                check(generation == JwglSessionManager.currentGeneration()) { "教务账号已变化，请重新查询" }
                if (list.isEmpty()) {
                    val label = if (allTerms) "所选学年及前三学年" else term.label
                    onDone(true, "${label}未返回成绩，已保留本地记录")
                    return@launch
                }
                // A term with no returned marks may not be released yet. Never delete earlier grades for it.
                val populated = terms.filter { selected ->
                    list.any { it.xnm == selected.xnm.toString() && it.xqm == selected.jwglXqm }
                }
                JwglSessionManager.commit(generation) { repo.updateTermGrades(populated.toSet(), list) }
                onDone(true, "已同步 ${list.size} 条成绩")
                syncGradeDetails(populated.take(6), generation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                onDone(false, e.message ?: "成绩更新失败，请稍后重试")
            }
        }
    }

    private fun syncGradeDetails(terms: List<TermSpec>, generation: Long) {
        scope.launch(Dispatchers.IO) {
            try {
                val cookie = JwglSessionManager.ensureCookie(repo) ?: return@launch
                val client = JwglxtStudyClient()
                val details = terms.flatMap { term ->
                    ensureActive()
                    if (generation != JwglSessionManager.currentGeneration()) return@launch
                    client.fetchGradeDetails(cookie, term.xnm.toString(), term.jwglXqm)
                }
                ensureActive()
                if (details.isNotEmpty() && generation == JwglSessionManager.currentGeneration()) {
                    JwglSessionManager.commit(generation) { repo.replaceGradeDetails(details) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Optional component scores are independent of the confirmed course marks.
            }
        }
    }

    /** 学业完成情况同步（P1 只读） */
    fun syncAcademicProgress(onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val generation = JwglSessionManager.currentGeneration()
                    val config = repo.jwglConfig.first()
                    val sid = repo.gradeStudentId.first().ifBlank { config.username }
                    val progress = JwglSessionManager.withReadCookie(repo) { cookie ->
                        JwglxtStudyClient().fetchAcademicProgress(cookie, sid)
                    }
                    if (progress == null) {
                        false to "学校暂未返回学业完成情况"
                    } else {
                        JwglSessionManager.commit(generation) { repo.saveAcademicProgress(progress) }
                        true to "已更新学业完成情况"
                    }
                }
            }
            outcome.fold(
                onSuccess = { (ok, msg) -> onDone(ok, msg) },
                onFailure = { e -> onDone(false, e.message ?: "查询失败") }
            )
        }
    }
}
