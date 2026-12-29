package com.mju.campus.feature.academic

import com.mju.campus.data.AppRepository
import com.mju.campus.data.Exam
import com.mju.campus.data.ExamRecord
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.AcademicQueryException
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.data.jwglxt.JwglxtStudyClient
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface ExamSource {
    suspend fun cached(term: TermSpec): ExamRecord?
    suspend fun fetch(term: TermSpec): List<Exam>
    suspend fun save(term: TermSpec, record: ExamRecord)
    suspend fun saveIfCurrent(owner: Long, term: TermSpec, record: ExamRecord) {
        if (generation() == owner) save(term, record)
    }
    fun generation(): Long = 0L
}

internal class UniversityExams(private val repo: AppRepository) : ExamSource {
    override fun generation() = JwglSessionManager.currentGeneration()
    override suspend fun cached(term: TermSpec) = repo.examHistory.first()[term.key]
    override suspend fun fetch(term: TermSpec) = withContext(Dispatchers.IO) {
        if (repo.jwglConfig.first().cookieEnc.isBlank()) throw AcademicQueryException.SignedOut()
        JwglSessionManager.withReadCookie(repo) { cookie -> JwglxtStudyClient().fetchExams(cookie, term) }
    }

    override suspend fun save(term: TermSpec, record: ExamRecord) = repo.saveExamRecord(term, record)
    override suspend fun saveIfCurrent(owner: Long, term: TermSpec, record: ExamRecord) {
        JwglSessionManager.commit(owner) { save(term, record) }
    }
}

private fun Exam.examDate() = if (date.isBlank()) null else runCatching { LocalDate.parse(date) }.getOrNull()

private fun String.asClock() = if (isBlank()) null else runCatching { LocalTime.parse(this) }.getOrNull()

internal fun daysUntilExam(exam: Exam, today: LocalDate): Long? =
    exam.examDate()?.let { ChronoUnit.DAYS.between(today, it) }

data class ExamState(
    val term: TermSpec,
    val record: ExamRecord? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val loginRequired: Boolean = false
) {
    val exams get() = record?.exams.orEmpty()

    /** 已结束的场次仍在列表中。日期待定的考试不占用下一场提醒。 */
    fun nextExam(nowMillis: Long): Exam? {
        val campusNow = Instant.ofEpochMilli(nowMillis).atZone(TermCalculator.campusZone)
        val today = campusNow.toLocalDate()
        val time = campusNow.toLocalTime()
        return exams.mapNotNull { exam ->
            val date = exam.examDate() ?: return@mapNotNull null
            if (date < today) return@mapNotNull null
            val start = exam.startTime.asClock()
            if (date == today) {
                val end = exam.endTime.asClock()
                if (end != null && (start == null || end >= start) && time >= end) return@mapNotNull null
            }
            exam to date.atTime(start ?: LocalTime.MAX)
        }.minByOrNull { it.second }?.first
    }

    val confirmedEmpty get() = record != null && exams.isEmpty() && !loading && error == null
}

/**
 * The exam term belongs to this destination. Opening a different schedule must not silently
 * change an exam search. Refresh on entry/resume; a manual refresh always bypasses the cache.
 */
class ExamSchedule internal constructor(
    private val source: ExamSource,
    private val scope: CoroutineScope,
    initial: TermSpec = TermCalculator.autoTerm(),
    private val now: () -> Long = System::currentTimeMillis
) {
    private val current = MutableStateFlow(ExamState(initial))
    val state = current.asStateFlow()
    private var request: Job? = null
    private var lastFailure: Long? = null
    private var owner = source.generation()

    fun select(term: TermSpec) {
        if (term == current.value.term) return
        request?.cancel()
        request = null
        lastFailure = null
        current.value = ExamState(term)
        refresh()
    }

    fun onVisible() = refresh(manual = false)

    fun refresh(manual: Boolean = true) {
        val generation = source.generation()
        if (owner != generation) {
            request?.cancel()
            owner = generation
            current.value = ExamState(current.value.term)
            lastFailure = null
        }
        if (request?.isActive == true) return
        if (!manual && lastFailure?.let { now() - it in 0 until RETRY_AFTER_MS } == true) return
        val term = current.value.term
        current.value = current.value.copy(loading = true, error = null, loginRequired = false)
        request = scope.launch {
            try {
                val cache = source.cached(term)
                ensureActive()
                if (source.generation() != generation) return@launch resetForAccountChange(term)
                val fresh = cache != null && cache.checkedAt > 0 && now() - cache.checkedAt in 0 until TTL_MS
                val query = manual || !fresh || lastFailure != null
                current.value = ExamState(term, cache, loading = query)
                if (!query) return@launch
                val exams = source.fetch(term)
                ensureActive()
                if (source.generation() != generation) return@launch resetForAccountChange(term)
                val updated = ExamRecord(now(), exams)
                source.saveIfCurrent(generation, term, updated)
                ensureActive()
                if (source.generation() != generation) return@launch resetForAccountChange(term)
                lastFailure = null
                current.value = ExamState(term, updated)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                if (source.generation() != generation) return@launch resetForAccountChange(term)
                lastFailure = now()
                val needsLogin = error is AcademicQueryException.SignedOut ||
                    error.message.orEmpty().contains("没有教务会话")
                val message = when {
                    needsLogin -> "请先登录教务系统，再同步考试安排"
                    error is AcademicQueryException -> error.message
                    error is IOException -> "网络连接失败，请稍后重试"
                    else -> "考试安排更新失败，请稍后重试"
                }
                current.value = current.value.copy(loading = false, error = message, loginRequired = needsLogin)
            }
        }
    }

    private fun resetForAccountChange(term: TermSpec) {
        current.value = ExamState(term, error = "教务账号已变化，请重新同步")
    }

    companion object {
        const val TTL_MS = 5 * 60_000L
        const val RETRY_AFTER_MS = 60_000L
    }
}
