package com.mju.campus.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.mju.campus.data.AppAppearanceConfig
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.GpaFormula
import com.mju.campus.data.ReminderStyle
import com.mju.campus.data.SecurePrefsStore
import com.mju.campus.data.Semester
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.data.WidgetStyleStore
import com.mju.campus.data.local.ScheduleCache
import com.mju.campus.data.toWidgetStylePatch
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

/** 应用设置、外观主题、桌面小组件样式、初次引导与旧版凭据迁移存储。 */
internal class AppearanceWidgetRepository(
    private val store: DataStore<Preferences>,
    private val secure: SecurePrefsStore,
    private val filesDir: File,
    private val scheduleCache: ScheduleCache,
    private val courses: Flow<List<Course>>,
    private val bumpCache: () -> Unit
) {
    private val json = RepoJson.instance

    val settings: Flow<AppSettings> = store.data.map { p ->
        val term = resolveSelectedTerm(p, scheduleCache)
        AppSettings(
            studentName = p[RepoKeys.STUDENT_NAME] ?: "",
            weekStartMillis = p[RepoKeys.WEEK_START] ?: Semester.defaultWeekStart(term),
            totalWeeks = p[RepoKeys.TOTAL_WEEKS] ?: Semester.DEFAULT_TOTAL_WEEKS,
            showWeekend = p[RepoKeys.SHOW_WEEKEND] ?: false,
            filterByWeek = p[RepoKeys.FILTER_BY_WEEK] ?: true,
            gpaFormulaId = p[RepoKeys.GPA_FORMULA_ID] ?: GpaFormula.PRESET_FIVE_LINEAR,
            gpaOffset = p[RepoKeys.GPA_OFFSET]?.toDoubleOrNull() ?: 50.0,
            gpaDivisor = p[RepoKeys.GPA_DIVISOR]?.toDoubleOrNull() ?: 10.0,
            gpaMaxPoint = p[RepoKeys.GPA_MAX_POINT]?.toDoubleOrNull() ?: 5.0,
            rememberJwglPassword = p[RepoKeys.REMEMBER_JW_PWD] ?: false,
            autoCheckSchedule = p[RepoKeys.AUTO_CHECK_SCHEDULE] ?: false,
            remindBeforeClass = p[RepoKeys.REMIND_BEFORE_CLASS] ?: false,
            remindBeforeMinutes = (p[RepoKeys.REMIND_BEFORE_MINUTES] ?: AppSettings.DEFAULT_REMIND_BEFORE_MINUTES)
                .coerceIn(AppSettings.MIN_REMIND_BEFORE_MINUTES, AppSettings.MAX_REMIND_BEFORE_MINUTES),
            remindAtClassStart = p[RepoKeys.REMIND_AT_CLASS_START] ?: false,
            remindEarlyMorning = p[RepoKeys.REMIND_EARLY_MORNING] ?: false,
            reminderStyle = p[RepoKeys.REMINDER_STYLE] ?: ReminderStyle.VIBRATE.code,
            periodTimesJson = p[RepoKeys.PERIOD_TIMES_JSON] ?: ""
        )
    }

    val widgetStyleStore: Flow<WidgetStyleStore> = store.data.map(::decodeWidgetStyleStore)

    val appearance: Flow<AppAppearanceConfig> = store.data.map { p ->
        p[RepoKeys.APP_APPEARANCE_JSON]?.let {
            runCatching { json.decodeFromString<AppAppearanceConfig>(it).normalized() }.getOrNull()
        } ?: AppAppearanceConfig()
    }

    val onboardingCompleted: Flow<Boolean> = combine(store.data, courses) { p, courseList ->
        val explicit = p[RepoKeys.ONBOARDING_COMPLETED]
        explicit ?: (
            courseList.isNotEmpty() ||
                !p[RepoKeys.JW_USER].isNullOrBlank() ||
                !p[RepoKeys.WHQ_ROOM_ID].isNullOrBlank() ||
                !p[RepoKeys.SHOWER_CONFIG_JSON].isNullOrBlank()
            )
    }

    suspend fun saveSettings(s: AppSettings) {
        store.edit { p ->
            p[RepoKeys.STUDENT_NAME] = s.studentName
            p[RepoKeys.WEEK_START] = s.weekStartMillis
            p[RepoKeys.TOTAL_WEEKS] = s.totalWeeks
            p[RepoKeys.SHOW_WEEKEND] = s.showWeekend
            p[RepoKeys.FILTER_BY_WEEK] = s.filterByWeek
            p[RepoKeys.GPA_FORMULA_ID] = s.gpaFormulaId
            p[RepoKeys.GPA_OFFSET] = s.gpaOffset.toString()
            p[RepoKeys.GPA_DIVISOR] = s.gpaDivisor.toString()
            p[RepoKeys.GPA_MAX_POINT] = s.gpaMaxPoint.toString()
            p[RepoKeys.AUTO_CHECK_SCHEDULE] = s.autoCheckSchedule
            p[RepoKeys.REMIND_BEFORE_CLASS] = s.remindBeforeClass
            p[RepoKeys.REMIND_BEFORE_MINUTES] = s.resolvedRemindBeforeMinutes
            p[RepoKeys.REMIND_AT_CLASS_START] = s.remindAtClassStart
            p[RepoKeys.REMIND_EARLY_MORNING] = s.remindEarlyMorning
            p[RepoKeys.REMINDER_STYLE] = s.reminderStyle
            val term = resolveSelectedTerm(p, scheduleCache)
            scheduleCache.load(term)?.let { cached ->
                if (cached.firstWeekMonday != s.weekStartMillis) {
                    scheduleCache.save(cached.copy(firstWeekMonday = s.weekStartMillis))
                }
            }
        }
        bumpCache()
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        store.edit { p -> p[RepoKeys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun migrateLegacyCredentials() {
        val legacy = store.data.first()
        val oldPwd = legacy[RepoKeys.LEGACY_JW_PWD].orEmpty()
        val oldJwCookie = legacy[RepoKeys.LEGACY_JW_COOKIE].orEmpty()
        val oldCxCookie = legacy[RepoKeys.LEGACY_CX_COOKIE].orEmpty()
        if (oldPwd.isBlank() && oldJwCookie.isBlank() && oldCxCookie.isBlank()) return

        if (oldPwd.isNotBlank() && secure.jwPasswordEnc.first().isBlank()) secure.saveJwPassword(oldPwd)
        if (oldJwCookie.isNotBlank() && secure.jwCookieEnc.first().isBlank()) secure.saveJwCookie(oldJwCookie)
        if (oldCxCookie.isNotBlank() && secure.cxCookieEnc.first().isBlank()) secure.saveCxCookie(oldCxCookie)

        store.edit { p ->
            p.remove(RepoKeys.LEGACY_JW_PWD)
            p.remove(RepoKeys.LEGACY_JW_COOKIE)
            p.remove(RepoKeys.LEGACY_CX_COOKIE)
        }
    }

    suspend fun saveAppearance(config: AppAppearanceConfig) {
        val clean = config.normalized()
        store.edit { p ->
            p[RepoKeys.APP_APPEARANCE_JSON] = json.encodeToString(clean)
        }
    }

    suspend fun syncAppearanceToWidgets(config: AppAppearanceConfig, isDark: Boolean) {
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val patchedGlobal = config.toWidgetStylePatch(current.global, isDark)
            val updated = current.copy(global = patchedGlobal)
            p[RepoKeys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun saveGlobalWidgetStyle(config: WidgetStyleConfig) {
        val clean = config.normalized()
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val updated = current.copy(global = clean)
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[RepoKeys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    suspend fun saveWidgetOverride(widgetId: Int, config: WidgetStyleConfig) {
        val clean = config.normalized()
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val nextOverrides = current.overrides.toMutableMap().apply { put(widgetId, clean) }
            val updated = current.copy(overrides = nextOverrides)
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[RepoKeys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    suspend fun clearWidgetOverride(widgetId: Int) {
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            if (!current.overrides.containsKey(widgetId)) return@edit
            val updated = current.copy(overrides = current.overrides - widgetId)
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[RepoKeys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    suspend fun applyStyleToAllWidgets(config: WidgetStyleConfig) {
        val clean = config.normalized()
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val updated = WidgetStyleStore(global = clean, overrides = emptyMap())
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[RepoKeys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    suspend fun pruneDeletedWidgets(deletedIds: IntArray) {
        if (deletedIds.isEmpty()) return
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val nextOverrides = current.overrides.toMutableMap()
            var changed = false
            deletedIds.forEach { id ->
                if (nextOverrides.remove(id) != null) changed = true
            }
            if (!changed) return@edit
            val updated = current.copy(overrides = nextOverrides)
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[RepoKeys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    private fun findOrphanedWidgetPhotos(
        before: WidgetStyleStore,
        after: WidgetStyleStore
    ): List<String> {
        val oldPaths = buildSet {
            if (before.global.customPhotoPath.isNotBlank()) add(before.global.customPhotoPath)
            before.overrides.values.forEach { if (it.customPhotoPath.isNotBlank()) add(it.customPhotoPath) }
        }
        val newPaths = buildSet {
            if (after.global.customPhotoPath.isNotBlank()) add(after.global.customPhotoPath)
            after.overrides.values.forEach { if (it.customPhotoPath.isNotBlank()) add(it.customPhotoPath) }
        }
        return (oldPaths - newPaths).toList()
    }

    private fun deleteWidgetPhotos(paths: List<String>) {
        if (paths.isEmpty()) return
        val dir = File(filesDir, "widget_bg").canonicalFile
        paths.forEach { raw ->
            runCatching {
                val f = File(raw).canonicalFile
                if (f.parentFile == dir && f.exists()) f.delete()
            }
        }
    }
}
