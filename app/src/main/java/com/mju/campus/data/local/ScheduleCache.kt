package com.mju.campus.data.local

import android.content.Context
import com.mju.campus.data.Course
import com.mju.campus.data.CourseSource
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 单个学期的课表缓存快照。
 */
@Serializable
data class CachedSchedule(
    val xnm: Int = 0,
    val term: Int = 1,
    val fetchedAt: Long = 0L,
    val courses: List<Course> = emptyList(),
    val practiceCourses: List<PracticeCourse> = emptyList(),
    val firstWeekMonday: Long? = null,
    val importedWeekCount: Int = 0,
    val adjustments: ScheduleAdjustments = ScheduleAdjustments(),
    val periodTimesJson: String = ""
) {
    val termSpec: TermSpec get() = TermSpec(xnm, term)
}

/**
 * 每学期一份 JSON 文件的本地课表缓存（`schedule_terms/<xnm>_<term>.json`）。
 *
 * - 原子写（先写 `.tmp` 再 `ATOMIC_MOVE`），防止写一半断电损坏；
 * - 支持多学期并存，切换学期不覆盖历史；
 * - 支持从旧版全局 `courses_json` 迁移；
 * - `importMissing()` 供备份恢复使用，不覆盖已有学期。
 */
class ScheduleCache(directory: File) {

    constructor(context: Context) : this(context.filesDir)

    private val termsDir = File(directory, "schedule_terms")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var memoryByTerm: LinkedHashMap<Pair<Int, Int>, CachedSchedule>? = null

    @Synchronized
    fun save(schedule: CachedSchedule): Boolean {
        val map = ensureLoaded()
        val latest = load()
        val newerOrSame = TermCalculator.shouldReplaceLatest(
            latest?.let { TermSpec(it.xnm, it.term) },
            TermSpec(schedule.xnm, schedule.term)
        )
        val encoded = json.encodeToString(CachedSchedule.serializer(), schedule)
        writeAtomically(fileFor(schedule.xnm, schedule.term), encoded)
        map[schedule.xnm to schedule.term] = schedule
        return newerOrSame
    }

    /**
     * 教务同步保存：只替换 [CourseSource.JWGL] 课程，保留该学期用户手动添加/编辑的课程。
     */
    @Synchronized
    fun replaceSynced(
        term: TermSpec,
        jwglCourses: List<Course>,
        practiceCourses: List<PracticeCourse> = emptyList(),
        firstWeekMonday: Long? = null,
        fetchedAt: Long = System.currentTimeMillis()
    ): CachedSchedule {
        val existing = load(term)
        val manual = existing?.courses.orEmpty().filter { it.source != CourseSource.JWGL }
        val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
            fetchedAt = fetchedAt,
            courses = manual + jwglCourses,
            practiceCourses = practiceCourses,
            firstWeekMonday = firstWeekMonday ?: existing?.firstWeekMonday
        )
        save(updated)
        return updated
    }

    /**
     * 当旧版 DataStore 里已有课程、但 `schedule_terms` 为空时，自动迁移进对应学期缓存。
     */
    @Synchronized
    fun migrateLegacyIfEmpty(
        term: TermSpec,
        legacyCourses: List<Course>,
        firstWeekMonday: Long? = null
    ): Boolean {
        if (legacyCourses.isEmpty() || allSchedules().isNotEmpty()) return false
        save(
            CachedSchedule(
                xnm = term.xnm,
                term = term.term,
                fetchedAt = System.currentTimeMillis(),
                courses = legacyCourses,
                firstWeekMonday = firstWeekMonday
            )
        )
        return true
    }

    @Synchronized
    fun load(): CachedSchedule? =
        snapshots().maxByOrNull { TermSpec(it.xnm, it.term).rank }

    @Synchronized
    fun load(term: TermSpec): CachedSchedule? = ensureLoaded()[term.xnm to term.term]

    @Synchronized
    fun allSchedules(): List<CachedSchedule> =
        snapshots().sortedByDescending { TermSpec(it.xnm, it.term).rank }

    @Synchronized
    fun availableTerms(): List<TermSpec> =
        allSchedules().map { TermSpec(it.xnm, it.term) }

    @Synchronized
    fun importMissing(schedules: List<CachedSchedule>): Int {
        var imported = 0
        for (schedule in schedules) {
            if (load(TermSpec(schedule.xnm, schedule.term)) != null) continue
            save(schedule)
            imported++
        }
        return imported
    }

    @Synchronized
    fun clear() {
        memoryByTerm = LinkedHashMap()
        runCatching { termsDir.deleteRecursively() }
    }

    private fun ensureLoaded(): LinkedHashMap<Pair<Int, Int>, CachedSchedule> {
        memoryByTerm?.let { return it }
        val map = LinkedHashMap<Pair<Int, Int>, CachedSchedule>()
        termsDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "json" }
            .mapNotNull(::read)
            .forEach { map[it.xnm to it.term] = it }
        memoryByTerm = map
        return map
    }

    private fun snapshots(): List<CachedSchedule> = ensureLoaded().values.toList()

    private fun fileFor(xnm: Int, term: Int): File = File(termsDir, "${xnm}_${term}.json")

    private fun read(target: File): CachedSchedule? = runCatching {
        if (!target.exists()) null
        else json.decodeFromString(CachedSchedule.serializer(), target.readText())
    }.getOrNull()

    private fun writeAtomically(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
