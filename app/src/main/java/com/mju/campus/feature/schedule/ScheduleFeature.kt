package com.mju.campus.feature.schedule

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.DayOverride
import com.mju.campus.data.JwglConfig
import com.mju.campus.data.LessonOverride
import com.mju.campus.data.MjuBackup
import com.mju.campus.data.MjuShareCodec
import com.mju.campus.data.Note
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleTimePreset
import com.mju.campus.data.ScheduleTiming
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.notify.CalendarSyncHelper
import com.mju.campus.notify.ClassReminders
import com.mju.campus.notify.NoteReminders
import com.mju.campus.widget.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScheduleFeature(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val courses = repo.courses.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val practiceCourses: StateFlow<List<PracticeCourse>> =
        repo.practiceCourses.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val selectedTerm: StateFlow<TermSpec> =
        repo.selectedTerm.stateIn(scope, SharingStarted.WhileSubscribed(5_000), TermCalculator.autoTerm())
    val availableTerms: StateFlow<List<TermSpec>> =
        repo.availableTerms.stateIn(scope, SharingStarted.WhileSubscribed(5_000), listOf(TermCalculator.autoTerm()))
    val notes = repo.notes.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val settings = repo.settings.stateIn(scope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val jwglConfig = repo.jwglConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), JwglConfig())

    val scheduleAdjustments: StateFlow<ScheduleAdjustments> = repo.scheduleAdjustments.stateIn(scope, SharingStarted.WhileSubscribed(5_000), ScheduleAdjustments())
    val scheduleTiming: StateFlow<ScheduleTiming> = repo.scheduleTiming.stateIn(scope, SharingStarted.WhileSubscribed(5_000), ScheduleTiming.mjuDefault())
    val schedulePresets: StateFlow<List<ScheduleTimePreset>> = repo.schedulePresets.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val canUndoTiming: StateFlow<Boolean> = repo.canUndoTiming.stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    fun nextReminder(courses: List<Course>, settings: AppSettings, timing: ScheduleTiming) =
        ClassReminders.nextReminderPreview(courses, settings, periodTimes = timing.toPairs())

    suspend fun syncCalendar(courses: List<Course>, settings: AppSettings, timing: ScheduleTiming) =
        withContext(Dispatchers.IO) {
            CalendarSyncHelper.syncCoursesToSystemCalendar(
                context = app,
                courses = courses,
                settings = settings,
                periodTimes = timing.toPairs(),
                remindBeforeMinutes = settings.resolvedRemindBeforeMinutes
            )
        }

    suspend fun clearCalendar() = withContext(Dispatchers.IO) {
        CalendarSyncHelper.clearSyncedEvents(app)
    }

    fun saveCourse(course: Course) = scope.launch {
        repo.upsertCourse(course)
        // 手加/改课也要让桌面组件看见，否则它要等到 30 分钟后的系统刷新
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }
    fun deleteCourse(id: String) = scope.launch {
        repo.deleteCourse(id)
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }
    fun saveNote(note: Note) = scope.launch {
        repo.addNote(note)
        NoteReminders.reschedule(app)
    }
    fun deleteNote(id: String) = scope.launch {
        repo.deleteNote(id)
        NoteReminders.reschedule(app)
    }
    fun switchTerm(term: TermSpec) = scope.launch {
        repo.switchTerm(term)
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }
    fun saveSettings(s: AppSettings) = scope.launch {
        val prev = repo.settings.first()
        repo.saveSettings(s)
        // 开学日期 / 周数变了，「下一节课」也要跟着变
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
        // 后台检查课表的开关变了 → 重排/取消闹钟
        if (prev.autoCheckSchedule != s.autoCheckSchedule) {
            com.mju.campus.sync.ScheduleBackgroundSync.rescheduleIfEnabled(
                app,
                s.autoCheckSchedule
            )
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val semesters = repo.allCachedSchedules()
        val curCourses = repo.courses.first()
        val allNotes = repo.notes.first()
        MjuBackup.create(semesters, curCourses, allNotes).encode()
    }

    fun importBackupJson(raw: String, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val backup = MjuBackup.decode(raw)
                    val imported = repo.restoreBackupSchedules(
                        semesters = backup.semesters,
                        manualCourses = backup.manualCourses,
                        notesList = backup.notes
                    )
                    "恢复成功：新增 $imported 个学期，笔记 ${backup.notes.size} 条"
                }
            }
            if (outcome.isSuccess) {
                WidgetRefresher.refresh(app)
                ClassReminders.reschedule(app)
                NoteReminders.reschedule(app)
                onDone(true, outcome.getOrThrow())
            } else {
                onDone(false, outcome.exceptionOrNull()?.message ?: "备份文件无效")
            }
        }
    }

    suspend fun exportShareCode(withBanner: Boolean = false): String = withContext(Dispatchers.IO) {
        val settings = repo.settings.first()
        val list = repo.courses.first()
        val shared = MjuShareCodec.from(settings.weekStartMillis, list)
        MjuShareCodec.encode(shared, withBanner = withBanner)
    }

    fun importShareCode(input: String, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val shared = MjuShareCodec.decode(input)
                    val term = shared.suggestedTerm()
                    val coursesList = shared.toCourses(term)
                    repo.importSharedSchedule(coursesList, shared.mondayMillis(), term)
                    "导入成功（${term.label}），共 ${coursesList.size} 个课块"
                }
            }
            if (outcome.isSuccess) {
                WidgetRefresher.refresh(app)
                ClassReminders.reschedule(app)
                onDone(true, outcome.getOrThrow())
            } else {
                onDone(false, outcome.exceptionOrNull()?.message ?: "课表口令无效")
            }
        }
    }

    /** 调课 / 停课操作 */
    fun saveDayOverride(override: DayOverride) = scope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.withDay(override))
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }

    fun removeDayOverride(date: String) = scope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.removeDay(date))
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }

    fun saveLessonOverride(override: LessonOverride) = scope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.withLesson(override))
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }

    fun removeLessonOverride(courseId: String, date: String) = scope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.removeLesson(courseId, date))
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
    }

    /** 作息预设与编辑 */
    fun applyScheduleTiming(timing: ScheduleTiming, onDone: ((Boolean, String) -> Unit)? = null) = scope.launch {
        val err = timing.validate(requireComplete = false)
        if (err != null) {
            onDone?.invoke(false, err)
            return@launch
        }
        repo.saveTermScheduleTiming(timing, recordUndo = true)
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
        onDone?.invoke(true, "已应用到当前学期")
    }

    fun undoScheduleTiming(onDone: ((Boolean, String) -> Unit)? = null) = scope.launch {
        val restored = repo.undoTermScheduleTiming()
        if (restored) {
            WidgetRefresher.refresh(app)
            ClassReminders.reschedule(app)
            onDone?.invoke(true, "已撤回上次作息更改")
        } else {
            onDone?.invoke(false, "没有可撤回的记录")
        }
    }

    fun saveSchedulePreset(name: String, timing: ScheduleTiming, onDone: (Boolean, String) -> Unit) = scope.launch {
        val trimmed = name.trim().take(ScheduleTiming.PRESET_NAME_LIMIT)
        if (trimmed.isBlank()) {
            onDone(false, "请输入预设名称")
            return@launch
        }
        val err = timing.validate(requireComplete = false)
        if (err != null) {
            onDone(false, err)
            return@launch
        }
        val current = repo.schedulePresets.first()
        if (current.size >= ScheduleTiming.MAX_PRESETS) {
            onDone(false, "最多保存 ${ScheduleTiming.MAX_PRESETS} 套作息预设")
            return@launch
        }
        repo.saveSchedulePresets(current + ScheduleTimePreset(name = trimmed, timing = timing))
        onDone(true, "已保存预设「$trimmed」")
    }

    fun deleteSchedulePreset(id: String) = scope.launch {
        val current = repo.schedulePresets.first()
        repo.saveSchedulePresets(current.filterNot { it.id == id })
    }
}
