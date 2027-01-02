package com.mju.campus.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.mju.campus.data.Course
import com.mju.campus.data.CourseSource
import com.mju.campus.data.Note
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleTimePreset
import com.mju.campus.data.ScheduleTiming
import com.mju.campus.data.Semester
import com.mju.campus.data.TermSpec
import com.mju.campus.data.local.CachedSchedule
import com.mju.campus.data.local.ScheduleCache
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

/** 课表、学期切换、调课、自定义作息、笔记与备份恢复存储。 */
internal class ScheduleRepository(
    private val store: DataStore<Preferences>,
    private val scheduleCache: ScheduleCache,
    private val cacheRevision: MutableStateFlow<Long>,
    private val bumpCache: () -> Unit
) {
    private val json = RepoJson.instance

    val selectedTerm: Flow<TermSpec> = combine(store.data, cacheRevision) { p, _ ->
        resolveSelectedTerm(p, scheduleCache)
    }

    val availableTerms: Flow<List<TermSpec>> = combine(store.data, cacheRevision) { p, _ ->
        val cur = resolveSelectedTerm(p, scheduleCache)
        val cached = scheduleCache.availableTerms()
        (listOf(cur) + cached).distinctBy { it.key }.sortedByDescending { it.rank }
    }

    val courses: Flow<List<Course>> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p, scheduleCache)
        val cached = scheduleCache.load(term)
        if (cached != null) {
            cached.courses
        } else {
            val legacy = decodeCourses(p)
            if (legacy.isNotEmpty() && scheduleCache.allSchedules().isEmpty()) legacy else emptyList()
        }
    }

    val practiceCourses: Flow<List<PracticeCourse>> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p, scheduleCache)
        scheduleCache.load(term)?.practiceCourses.orEmpty()
    }

    val notes: Flow<List<Note>> = store.data.map { p -> decodeNotes(p) }

    val scheduleAdjustments: Flow<ScheduleAdjustments> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p, scheduleCache)
        scheduleCache.load(term)?.adjustments ?: ScheduleAdjustments()
    }

    val scheduleTiming: Flow<ScheduleTiming> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p, scheduleCache)
        val termJson = scheduleCache.load(term)?.periodTimesJson.orEmpty()
        val fallback = p[RepoKeys.PERIOD_TIMES_JSON].orEmpty()
        ScheduleTiming.decodeOrDefault(termJson.ifBlank { fallback })
    }

    val schedulePresets: Flow<List<ScheduleTimePreset>> = store.data.map { p ->
        val raw = p[RepoKeys.SCHEDULE_PRESETS_JSON].orEmpty()
        if (raw.isBlank()) emptyList()
        else runCatching { json.decodeFromString<List<ScheduleTimePreset>>(raw) }.getOrDefault(emptyList())
    }

    val canUndoTiming: Flow<Boolean> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p, scheduleCache)
        val raw = p[RepoKeys.SCHEDULE_TIMING_UNDO_JSON].orEmpty()
        if (raw.isBlank()) false
        else runCatching {
            val map = json.decodeFromString<Map<String, String>>(raw)
            map.containsKey(term.key)
        }.getOrDefault(false)
    }

    suspend fun upsertCourse(course: Course) {
        store.edit { p ->
            val term = resolveSelectedTerm(p, scheduleCache)
            migrateLegacyLocked(p, term)
            val existing = scheduleCache.load(term)
            val list = (existing?.courses ?: decodeCourses(p)).toMutableList()
            val idx = list.indexOfFirst { it.id == course.id }
            if (idx >= 0) list[idx] = course else list.add(course)
            val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                courses = list,
                firstWeekMonday = existing?.firstWeekMonday ?: p[RepoKeys.WEEK_START]
            )
            scheduleCache.save(updated)
            p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(list)
        }
        bumpCache()
    }

    suspend fun deleteCourse(id: String) {
        store.edit { p ->
            val term = resolveSelectedTerm(p, scheduleCache)
            migrateLegacyLocked(p, term)
            val existing = scheduleCache.load(term)
            val list = (existing?.courses ?: decodeCourses(p)).filterNot { it.id == id }
            val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                courses = list,
                firstWeekMonday = existing?.firstWeekMonday ?: p[RepoKeys.WEEK_START],
                adjustments = existing?.adjustments?.withoutCourse(id) ?: ScheduleAdjustments()
            )
            scheduleCache.save(updated)
            p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(list)
        }
        bumpCache()
    }

    suspend fun addNote(note: Note) {
        store.edit { p ->
            val list = decodeNotes(p).toMutableList()
            val idx = list.indexOfFirst { it.id == note.id }
            if (idx >= 0) list[idx] = note else list.add(note)
            p[RepoKeys.NOTES] = json.encodeToString<List<Note>>(list)
        }
    }

    suspend fun deleteNote(id: String) {
        store.edit { p ->
            val list = decodeNotes(p).filterNot { it.id == id }
            p[RepoKeys.NOTES] = json.encodeToString<List<Note>>(list)
        }
    }

    suspend fun replaceNotes(notesList: List<Note>) {
        store.edit { p ->
            p[RepoKeys.NOTES] = json.encodeToString<List<Note>>(notesList)
        }
    }

    suspend fun replaceCourses(list: List<Course>) {
        store.edit { p ->
            val term = resolveSelectedTerm(p, scheduleCache)
            val existing = scheduleCache.load(term)
            scheduleCache.save(
                (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                    courses = list,
                    firstWeekMonday = existing?.firstWeekMonday ?: p[RepoKeys.WEEK_START]
                )
            )
            p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(list)
        }
        bumpCache()
    }

    suspend fun replaceSyncedSchedule(
        list: List<Course>,
        practiceCourses: List<PracticeCourse>,
        targetTerm: TermSpec,
        requireSelected: Boolean = false
    ): Boolean {
        if (list.isEmpty() && practiceCourses.isEmpty()) return false
        var savedResult = false
        store.edit { p ->
            val cur = resolveSelectedTerm(p, scheduleCache)
            if (requireSelected && cur != targetTerm) return@edit
            migrateLegacyLocked(p, cur)
            val weekStart = scheduleCache.load(targetTerm)?.firstWeekMonday
                ?: if (targetTerm == cur) p[RepoKeys.WEEK_START] else null
            val saved = scheduleCache.replaceSynced(
                term = targetTerm,
                jwglCourses = list,
                practiceCourses = practiceCourses,
                firstWeekMonday = weekStart
            )
            p[RepoKeys.JW_XNM] = targetTerm.xnm.toString()
            p[RepoKeys.JW_XQM] = targetTerm.jwglXqm
            p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(saved.courses)
            p[RepoKeys.timetableSync(targetTerm)] = saved.fetchedAt
            savedResult = true
            if (weekStart != null) {
                p[RepoKeys.WEEK_START] = weekStart
            } else if (targetTerm != cur) {
                p[RepoKeys.WEEK_START] = Semester.defaultWeekStart(targetTerm)
            }
        }
        if (savedResult) bumpCache()
        return savedResult
    }

    suspend fun switchTerm(term: TermSpec) {
        store.edit { p ->
            val cur = resolveSelectedTerm(p, scheduleCache)
            migrateLegacyLocked(p, cur)
            p[RepoKeys.JW_XNM] = term.xnm.toString()
            p[RepoKeys.JW_XQM] = term.jwglXqm
            val target = scheduleCache.load(term)
            p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(target?.courses.orEmpty())
            val start = target?.firstWeekMonday ?: Semester.defaultWeekStart(term)
            p[RepoKeys.WEEK_START] = start
        }
        bumpCache()
    }

    fun allCachedSchedules(): List<CachedSchedule> = scheduleCache.allSchedules()

    suspend fun importSharedSchedule(coursesList: List<Course>, firstWeekMondayMillis: Long, term: TermSpec) {
        store.edit { p ->
            val cur = resolveSelectedTerm(p, scheduleCache)
            migrateLegacyLocked(p, cur)
            val existing = scheduleCache.load(term)
            val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                fetchedAt = System.currentTimeMillis(),
                courses = coursesList,
                firstWeekMonday = firstWeekMondayMillis
            )
            scheduleCache.save(updated)
            p[RepoKeys.JW_XNM] = term.xnm.toString()
            p[RepoKeys.JW_XQM] = term.jwglXqm
            p[RepoKeys.WEEK_START] = firstWeekMondayMillis
            p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(coursesList)
        }
        bumpCache()
    }

    suspend fun restoreBackupSchedules(
        semesters: List<CachedSchedule>,
        manualCourses: List<Course>,
        notesList: List<Note>?,
        overwriteExisting: Boolean = false
    ): Int {
        val count = if (overwriteExisting) {
            semesters.forEach { scheduleCache.save(it) }
            semesters.size
        } else {
            scheduleCache.importMissing(semesters)
        }
        store.edit { p ->
            val cur = resolveSelectedTerm(p, scheduleCache)
            val target = scheduleCache.load(cur) ?: scheduleCache.load()
            if (target != null) {
                val mergedCourses = if (manualCourses.isNotEmpty() && target.courses.none { it.source == CourseSource.MANUAL }) {
                    target.courses + manualCourses
                } else {
                    target.courses
                }
                if (mergedCourses != target.courses) {
                    scheduleCache.save(target.copy(courses = mergedCourses))
                }
                p[RepoKeys.JW_XNM] = target.xnm.toString()
                p[RepoKeys.JW_XQM] = target.termSpec.jwglXqm
                p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(mergedCourses)
                target.firstWeekMonday?.let { p[RepoKeys.WEEK_START] = it }
            } else if (manualCourses.isNotEmpty()) {
                val created = CachedSchedule(
                    xnm = cur.xnm,
                    term = cur.term,
                    fetchedAt = System.currentTimeMillis(),
                    courses = manualCourses,
                    firstWeekMonday = p[RepoKeys.WEEK_START] ?: Semester.defaultWeekStart(cur)
                )
                scheduleCache.save(created)
                p[RepoKeys.COURSES] = json.encodeToString<List<Course>>(manualCourses)
            }
            if (!notesList.isNullOrEmpty()) {
                val existingNotes = decodeNotes(p)
                val byId = LinkedHashMap<String, Note>()
                for (n in existingNotes) byId[n.id] = n
                for (n in notesList) byId.putIfAbsent(n.id, n)
                p[RepoKeys.NOTES] = json.encodeToString<List<Note>>(byId.values.toList())
            }
        }
        bumpCache()
        return count
    }

    suspend fun saveScheduleAdjustments(adjustments: ScheduleAdjustments) {
        store.edit { p ->
            val term = resolveSelectedTerm(p, scheduleCache)
            val existing = scheduleCache.load(term) ?: CachedSchedule(xnm = term.xnm, term = term.term)
            scheduleCache.save(existing.copy(adjustments = adjustments))
        }
        bumpCache()
    }

    suspend fun saveTermScheduleTiming(timing: ScheduleTiming, recordUndo: Boolean = true) {
        val encoded = ScheduleTiming.encode(timing)
        store.edit { p ->
            val term = resolveSelectedTerm(p, scheduleCache)
            val existing = scheduleCache.load(term) ?: CachedSchedule(xnm = term.xnm, term = term.term)
            if (recordUndo) {
                val prevEncoded = existing.periodTimesJson.ifBlank { p[RepoKeys.PERIOD_TIMES_JSON].orEmpty() }
                val undoMap = runCatching {
                    val raw = p[RepoKeys.SCHEDULE_TIMING_UNDO_JSON].orEmpty()
                    if (raw.isBlank()) mutableMapOf()
                    else json.decodeFromString<Map<String, String>>(raw).toMutableMap()
                }.getOrDefault(mutableMapOf())
                undoMap[term.key] = prevEncoded
                p[RepoKeys.SCHEDULE_TIMING_UNDO_JSON] = json.encodeToString<Map<String, String>>(undoMap)
            }
            scheduleCache.save(existing.copy(periodTimesJson = encoded))
        }
        bumpCache()
    }

    suspend fun undoTermScheduleTiming(): Boolean {
        var restored = false
        store.edit { p ->
            val term = resolveSelectedTerm(p, scheduleCache)
            val raw = p[RepoKeys.SCHEDULE_TIMING_UNDO_JSON].orEmpty()
            if (raw.isBlank()) return@edit
            val undoMap = runCatching {
                json.decodeFromString<Map<String, String>>(raw).toMutableMap()
            }.getOrNull() ?: return@edit
            val prevEncoded = undoMap.remove(term.key) ?: return@edit
            val existing = scheduleCache.load(term) ?: CachedSchedule(xnm = term.xnm, term = term.term)
            scheduleCache.save(existing.copy(periodTimesJson = prevEncoded))
            p[RepoKeys.SCHEDULE_TIMING_UNDO_JSON] = json.encodeToString<Map<String, String>>(undoMap)
            restored = true
        }
        if (restored) bumpCache()
        return restored
    }

    suspend fun saveSchedulePresets(presets: List<ScheduleTimePreset>) {
        store.edit { p ->
            p[RepoKeys.SCHEDULE_PRESETS_JSON] = json.encodeToString<List<ScheduleTimePreset>>(
                presets.take(ScheduleTiming.MAX_PRESETS)
            )
        }
    }

    internal fun migrateLegacyLocked(p: Preferences, term: TermSpec) {
        val legacy = decodeCourses(p)
        if (legacy.isNotEmpty()) {
            scheduleCache.migrateLegacyIfEmpty(term, legacy, p[RepoKeys.WEEK_START])
        }
    }
}
