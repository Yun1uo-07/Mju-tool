package com.mju.campus.data.repo

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.mju.campus.data.ChaoxingNotice
import com.mju.campus.data.Course
import com.mju.campus.data.Exam
import com.mju.campus.data.ExamRecord
import com.mju.campus.data.Note
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.data.WidgetStyleStore
import com.mju.campus.data.legacyExamHistory
import com.mju.campus.data.local.ScheduleCache
import kotlinx.serialization.json.Json

internal object RepoJson {
    val instance: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
}

internal object RepoKeys {
    val COURSES = stringPreferencesKey("courses_json")
    val NOTES = stringPreferencesKey("notes_json")
    val STUDENT_NAME = stringPreferencesKey("student_name")
    val WEEK_START = longPreferencesKey("week_start")
    val TOTAL_WEEKS = intPreferencesKey("total_weeks")
    val SHOW_WEEKEND = booleanPreferencesKey("show_weekend")
    val FILTER_BY_WEEK = booleanPreferencesKey("filter_by_week")
    val GPA_FORMULA_ID = stringPreferencesKey("gpa_formula_id")
    val GPA_OFFSET = stringPreferencesKey("gpa_offset")
    val GPA_DIVISOR = stringPreferencesKey("gpa_divisor")
    val GPA_MAX_POINT = stringPreferencesKey("gpa_max_point")
    val JW_USER = stringPreferencesKey("jw_user")
    val JW_XNM = stringPreferencesKey("jw_xnm")
    val JW_XQM = stringPreferencesKey("jw_xqm")
    fun timetableSync(term: TermSpec) = longPreferencesKey("jw_success_${term.key}")

    val CX_NOTICES = stringPreferencesKey("cx_notices_json")
    val CX_SIGN_TASKS = stringPreferencesKey("cx_sign_tasks_json")
    val CX_COURSES = stringPreferencesKey("cx_courses_json")
    val CX_WORKS = stringPreferencesKey("cx_works_json")
    val CX_EXAMS = stringPreferencesKey("cx_exams_json")
    val CX_QUESTIONS = stringPreferencesKey("cx_questions_json")
    val CX_STUDY_LAST_SYNC = longPreferencesKey("cx_study_last_sync")

    val GRADES = stringPreferencesKey("grades_json")
    val GRADES_LAST_SYNC = longPreferencesKey("grades_last_sync")
    val GRADE_STUDENT_ID = stringPreferencesKey("grade_student_id")
    val EXAMS = stringPreferencesKey("exams_json")
    val EXAM_HISTORY = stringPreferencesKey("exam_history_by_term")
    val EXAMS_LAST_SYNC = longPreferencesKey("exams_last_sync")
    val STUDENT_PROFILE = stringPreferencesKey("student_profile_json")
    val GRADE_DETAILS = stringPreferencesKey("grade_details_json")
    val ACADEMIC_PROGRESS = stringPreferencesKey("academic_progress_json")

    val PERIOD_TIMES_JSON = stringPreferencesKey("period_times_json")
    val SCHEDULE_PRESETS_JSON = stringPreferencesKey("schedule_presets_json")
    val SCHEDULE_TIMING_UNDO_JSON = stringPreferencesKey("schedule_timing_undo_json")
    val WIDGET_STYLE_JSON = stringPreferencesKey("widget_style_json")
    val APP_APPEARANCE_JSON = stringPreferencesKey("app_appearance_json")
    val AI_CONFIG_JSON = stringPreferencesKey("ai_config_json")
    val COMPREHENSIVE = stringPreferencesKey("comprehensive_json")

    val REMEMBER_JW_PWD = booleanPreferencesKey("remember_jw_pwd")
    val AUTO_CHECK_SCHEDULE = booleanPreferencesKey("auto_check_schedule")
    val REMIND_BEFORE_CLASS = booleanPreferencesKey("remind_before_class")
    val REMIND_BEFORE_MINUTES = intPreferencesKey("remind_before_minutes")
    val REMIND_AT_CLASS_START = booleanPreferencesKey("remind_at_class_start")
    val REMIND_EARLY_MORNING = booleanPreferencesKey("remind_early_morning")
    val REMINDER_STYLE = stringPreferencesKey("reminder_style")

    // 微后勤固定宿舍电费
    val WHQ_AREA_ID = stringPreferencesKey("whq_area_id")
    val WHQ_AREA_NAME = stringPreferencesKey("whq_area_name")
    val WHQ_BUILDING_ID = stringPreferencesKey("whq_building_id")
    val WHQ_BUILDING_NAME = stringPreferencesKey("whq_building_name")
    val WHQ_ROOM_ID = stringPreferencesKey("whq_room_id")
    val WHQ_ROOM_NAME = stringPreferencesKey("whq_room_name")
    val WHQ_THRESHOLD = stringPreferencesKey("whq_threshold")
    val WHQ_DAILY_CHECK = booleanPreferencesKey("whq_daily_check")
    val WHQ_LAST_BALANCE = stringPreferencesKey("whq_last_balance")
    val WHQ_LAST_CHECK = longPreferencesKey("whq_last_check")
    val WHQ_LAST_NOTIFIED = longPreferencesKey("whq_last_notified")

    // 亚都直饮水
    val WATER_USER_ID = intPreferencesKey("water_user_id")
    val WATER_UID = intPreferencesKey("water_uid")
    val WATER_NAME = stringPreferencesKey("water_name")
    val WATER_MOBILE = stringPreferencesKey("water_mobile")
    val WATER_SCHOOL = stringPreferencesKey("water_school")
    val WATER_LAST_BALANCE = stringPreferencesKey("water_last_balance")
    val WATER_LAST_CHECK = longPreferencesKey("water_last_check")
    val WATER_MEMBERS_ONLY = booleanPreferencesKey("water_members_only")

    // 小依宿舍洗衣机
    val XY_PHONE = stringPreferencesKey("xy_phone")
    val XY_NICKNAME = stringPreferencesKey("xy_nickname")
    val XY_DEVICE_NAME = stringPreferencesKey("xy_device_name")
    val XY_AREA_CODE = stringPreferencesKey("xy_area_code")
    val XY_AREA_NAME = stringPreferencesKey("xy_area_name")
    val XY_LAST_STATUS = intPreferencesKey("xy_last_status")
    val XY_LAST_LEFT_MIN = intPreferencesKey("xy_last_left_min")
    val XY_LAST_REMAIN_DAYS = intPreferencesKey("xy_last_remain_days")
    val XY_LAST_REMAIN_MONEY = stringPreferencesKey("xy_last_remain_money")
    val XY_LAST_CHECK = longPreferencesKey("xy_last_check")
    val XY_THREE = intPreferencesKey("xy_three")

    // 趣智校园洗浴 & 乐爽洗衣机
    val SHOWER_CONFIG_JSON = stringPreferencesKey("shower_config_json")
    val LESHUANG_CONFIG_JSON = stringPreferencesKey("leshuang_config_json")
    val WASHER_PLATFORM = stringPreferencesKey("washer_platform")

    // 引导页与旧凭据迁移
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val LEGACY_JW_PWD = stringPreferencesKey("jw_pwd_enc")
    val LEGACY_JW_COOKIE = stringPreferencesKey("jw_cookie_enc")
    val LEGACY_CX_COOKIE = stringPreferencesKey("cx_cookie_enc")
}

internal fun resolveSelectedTerm(p: Preferences, scheduleCache: ScheduleCache): TermSpec {
    val xnm = p[RepoKeys.JW_XNM].orEmpty()
    val xqm = p[RepoKeys.JW_XQM].orEmpty()
    if (xnm.isNotBlank() && xqm.isNotBlank()) {
        return TermSpec.fromJwgl(xnm, xqm)
    }
    return scheduleCache.load()?.termSpec ?: TermCalculator.autoTerm()
}

internal fun decodeCourses(p: Preferences): List<Course> =
    p[RepoKeys.COURSES]?.let { runCatching { RepoJson.instance.decodeFromString<List<Course>>(it) }.getOrDefault(emptyList()) }
        ?: emptyList()

internal fun decodeNotes(p: Preferences): List<Note> =
    p[RepoKeys.NOTES]?.let { runCatching { RepoJson.instance.decodeFromString<List<Note>>(it) }.getOrDefault(emptyList()) }
        ?: emptyList()

internal fun decodeNotices(p: Preferences): List<ChaoxingNotice> =
    p[RepoKeys.CX_NOTICES]?.let {
        runCatching { RepoJson.instance.decodeFromString<List<ChaoxingNotice>>(it) }.getOrDefault(emptyList())
    } ?: emptyList()

internal fun decodeExamHistory(p: Preferences): Map<String, ExamRecord> =
    p[RepoKeys.EXAM_HISTORY]?.let { encoded ->
        runCatching { RepoJson.instance.decodeFromString<Map<String, ExamRecord>>(encoded) }.getOrDefault(emptyMap())
    } ?: run {
        val legacy = runCatching { RepoJson.instance.decodeFromString<List<Exam>>(p[RepoKeys.EXAMS] ?: "[]") }
            .getOrDefault(emptyList())
        legacyExamHistory(legacy, p[RepoKeys.EXAMS_LAST_SYNC] ?: 0L)
    }

internal fun decodeWidgetStyleStore(p: Preferences): WidgetStyleStore =
    p[RepoKeys.WIDGET_STYLE_JSON]?.let {
        runCatching { RepoJson.instance.decodeFromString<WidgetStyleStore>(it) }.getOrNull()
    } ?: WidgetStyleStore()
