package com.mju.campus.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mju.campus.data.local.CachedSchedule
import com.mju.campus.data.local.ScheduleCache
import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterUser
import com.mju.campus.data.washer.WasherBalance
import com.mju.campus.data.leshuang.LeshuangConfig
import com.mju.campus.data.shower.ShowerConfig
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherLoginResult
import com.mju.campus.data.whq.WhqConfig
import com.mju.campus.data.whq.WhqRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mju_prefs")

class AppRepository private constructor(context: Context) {
    private val store = context.dataStore
    private val filesDir = context.filesDir

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * 凭据单独存一个 DataStore 文件（`mju_secure`），**不进云备份**。
     *
     * 理由见 [SecurePrefsStore] 的类注释：密文由 Android Keystore 的密钥加密，
     * 而 Keystore 密钥不随备份走，备份过去也解不开；同时它确实离开了设备。
     * 拆开之后课表/成绩/笔记可以正常云备份，凭据不会。
     */
    private val secure = SecurePrefsStore.get(context)
    private val scheduleCache = ScheduleCache(filesDir)
    private val cacheRevision = MutableStateFlow(0L)

    private object Keys {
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

        // 亚都直饮水个人账号绑定
        val WATER_USER_ID = intPreferencesKey("water_user_id")
        val WATER_UID = intPreferencesKey("water_uid")
        val WATER_NAME = stringPreferencesKey("water_name")
        val WATER_MOBILE = stringPreferencesKey("water_mobile")
        val WATER_SCHOOL = stringPreferencesKey("water_school")
        val WATER_LAST_BALANCE = stringPreferencesKey("water_last_balance")
        val WATER_LAST_CHECK = longPreferencesKey("water_last_check")
        /** 绑定账号以纯直饮水用户 ID 方式保存（无独立水卡档案）时为 true。 */
        val WATER_MEMBERS_ONLY = booleanPreferencesKey("water_members_only")

        // 小依宿舍洗衣机（登录 Token 密文存在 SecurePrefsStore，不入云备份）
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

        // 趣智校园宿舍洗浴（登录会话密文存在 SecurePrefsStore，不入云备份）
        val SHOWER_CONFIG_JSON = stringPreferencesKey("shower_config_json")

        // 乐爽洗衣机（userId/token 密文存在 SecurePrefsStore，不入云备份）
        val LESHUANG_CONFIG_JSON = stringPreferencesKey("leshuang_config_json")
        /** 宿舍洗衣机上次选中的平台："xiaoyi" 或 "leshuang" */
        val WASHER_PLATFORM = stringPreferencesKey("washer_platform")

        /** 是否已完成初次设置引导（未设置时对已有课表/教务/生活配置的老用户自动免打扰） */
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")

        /** 旧版本把凭据存在主 DataStore 里，迁移时要用这几个 key */
        val LEGACY_JW_PWD = stringPreferencesKey("jw_pwd_enc")
        val LEGACY_JW_COOKIE = stringPreferencesKey("jw_cookie_enc")
        val LEGACY_CX_COOKIE = stringPreferencesKey("cx_cookie_enc")
    }

    val selectedTerm: Flow<TermSpec> = combine(store.data, cacheRevision) { p, _ ->
        resolveSelectedTerm(p)
    }

    val availableTerms: Flow<List<TermSpec>> = combine(store.data, cacheRevision) { p, _ ->
        val cur = resolveSelectedTerm(p)
        val cached = scheduleCache.availableTerms()
        (listOf(cur) + cached).distinctBy { it.key }.sortedByDescending { it.rank }
    }

    val courses: Flow<List<Course>> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p)
        val cached = scheduleCache.load(term)
        if (cached != null) {
            cached.courses
        } else {
            val legacy = decodeCourses(p)
            if (legacy.isNotEmpty() && scheduleCache.allSchedules().isEmpty()) legacy else emptyList()
        }
    }

    val practiceCourses: Flow<List<PracticeCourse>> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p)
        scheduleCache.load(term)?.practiceCourses.orEmpty()
    }

    val notes: Flow<List<Note>> = store.data.map { p ->
        p[Keys.NOTES]?.let {
            runCatching { json.decodeFromString<List<Note>>(it) }.getOrDefault(emptyList())
        } ?: emptyList()
    }

    val settings: Flow<AppSettings> = store.data.map { p ->
        val term = resolveSelectedTerm(p)
        AppSettings(
            studentName = p[Keys.STUDENT_NAME] ?: "",
            weekStartMillis = p[Keys.WEEK_START] ?: Semester.defaultWeekStart(term),
            totalWeeks = p[Keys.TOTAL_WEEKS] ?: Semester.DEFAULT_TOTAL_WEEKS,
            showWeekend = p[Keys.SHOW_WEEKEND] ?: false,
            filterByWeek = p[Keys.FILTER_BY_WEEK] ?: true,
            gpaFormulaId = p[Keys.GPA_FORMULA_ID] ?: GpaFormula.PRESET_FIVE_LINEAR,
            gpaOffset = p[Keys.GPA_OFFSET]?.toDoubleOrNull() ?: 50.0,
            gpaDivisor = p[Keys.GPA_DIVISOR]?.toDoubleOrNull() ?: 10.0,
            gpaMaxPoint = p[Keys.GPA_MAX_POINT]?.toDoubleOrNull() ?: 5.0,
            rememberJwglPassword = p[Keys.REMEMBER_JW_PWD] ?: false,
            autoCheckSchedule = p[Keys.AUTO_CHECK_SCHEDULE] ?: false,
            remindBeforeClass = p[Keys.REMIND_BEFORE_CLASS] ?: false,
            remindAtClassStart = p[Keys.REMIND_AT_CLASS_START] ?: false,
            remindEarlyMorning = p[Keys.REMIND_EARLY_MORNING] ?: false,
            reminderStyle = p[Keys.REMINDER_STYLE] ?: ReminderStyle.VIBRATE.code,
            periodTimesJson = p[Keys.PERIOD_TIMES_JSON] ?: ""
        )
    }

    val jwglConfig: Flow<JwglConfig> = combine(
        store.data,
        secure.jwPasswordEnc,
        secure.jwCookieEnc
    ) { p, pwdEnc, cookieEnc ->
        // Older versions accepted both the visible number (1, 2) and the server code (3, 12).
        val term = resolveSelectedTerm(p)
        JwglConfig(
            username = p[Keys.JW_USER] ?: "",
            passwordEnc = pwdEnc,
            cookieEnc = cookieEnc,
            xnm = term.xnm.toString(),
            xqm = term.jwglXqm,
            lastSync = p[Keys.timetableSync(term)] ?: 0L,
            rememberPassword = p[Keys.REMEMBER_JW_PWD] ?: false
        )
    }

    val cxNotices: Flow<List<ChaoxingNotice>> = store.data
        .map { it[Keys.CX_NOTICES] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { runCatching { json.decodeFromString<List<ChaoxingNotice>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    /** 桌面小组件液态玻璃样式配置（全局默认 + 单组件覆盖）。 */
    val widgetStyleStore: Flow<WidgetStyleStore> = store.data.map { p ->
        decodeWidgetStyleStore(p)
    }

    val appearance: Flow<AppAppearanceConfig> = store.data.map { p ->
        p[Keys.APP_APPEARANCE_JSON]?.let {
            runCatching { json.decodeFromString<AppAppearanceConfig>(it).normalized() }
                .getOrNull()
        } ?: AppAppearanceConfig()
    }

    val aiConfig: Flow<com.mju.campus.data.ai.AiSolverConfig> = combine(
        store.data.map { it[Keys.AI_CONFIG_JSON] }.distinctUntilChanged(),
        secure.aiApiKeyEnc.distinctUntilChanged()
    ) { raw, keyEnc ->
        val cfg = raw?.let {
            runCatching { json.decodeFromString<com.mju.campus.data.ai.AiSolverConfig>(it).normalized() }
                .getOrNull()
        } ?: com.mju.campus.data.ai.AiSolverConfig()
        cfg.copy(hasApiKey = keyEnc.isNotBlank())
    }.flowOn(Dispatchers.Default)

    val aiApiKeyEnc: Flow<String> = secure.aiApiKeyEnc

    /** 微后勤固定宿舍电费配置（查询免登录免 Cookie，只需保存三级房间 ID 与提醒阈值）。 */
    val whqConfig: Flow<WhqConfig> = store.data.map { p ->
        WhqConfig(
            areaId = p[Keys.WHQ_AREA_ID] ?: "",
            areaName = p[Keys.WHQ_AREA_NAME] ?: "",
            buildingId = p[Keys.WHQ_BUILDING_ID] ?: "",
            buildingName = p[Keys.WHQ_BUILDING_NAME] ?: "",
            roomId = p[Keys.WHQ_ROOM_ID] ?: "",
            roomName = p[Keys.WHQ_ROOM_NAME] ?: "",
            threshold = p[Keys.WHQ_THRESHOLD]?.toDoubleOrNull() ?: 20.0,
            dailyCheck = p[Keys.WHQ_DAILY_CHECK] ?: false,
            lastBalance = p[Keys.WHQ_LAST_BALANCE]?.toDoubleOrNull(),
            lastCheck = p[Keys.WHQ_LAST_CHECK] ?: 0L,
            lastNotifiedAt = p[Keys.WHQ_LAST_NOTIFIED] ?: 0L
        )
    }

    /** 亚都直饮水绑定账号与最近缓存余额。 */
    val waterConfig: Flow<WaterConfig> = store.data.map { p ->
        WaterConfig(
            userId = p[Keys.WATER_USER_ID] ?: 0,
            uid = p[Keys.WATER_UID] ?: 0,
            name = p[Keys.WATER_NAME] ?: "",
            mobile = p[Keys.WATER_MOBILE] ?: "",
            school = p[Keys.WATER_SCHOOL] ?: "",
            lastBalance = p[Keys.WATER_LAST_BALANCE]?.toDoubleOrNull(),
            lastCheck = p[Keys.WATER_LAST_CHECK] ?: 0L,
            membersOnly = p[Keys.WATER_MEMBERS_ONLY] ?: false
        )
    }

    /** 学习通会话 Cookie（加密），用于打开通知详情页时保持登录态。 */
    val cxCookie: Flow<String> = secure.cxCookieEnc

    /** 学习通可选记住密码密文（仅存在独立 mju_secure）。 */
    val cxSavedPwdEnc: Flow<String> = secure.cxSavedPwdEnc

    /** 小依洗衣机绑定配置与最近缓存状态。 */
    val washerConfig: Flow<WasherConfig> = store.data.map { p ->
        WasherConfig(
            phone = p[Keys.XY_PHONE] ?: "",
            nickname = p[Keys.XY_NICKNAME] ?: "",
            deviceName = p[Keys.XY_DEVICE_NAME] ?: "",
            areaCode = p[Keys.XY_AREA_CODE] ?: "",
            areaName = p[Keys.XY_AREA_NAME] ?: "",
            lastStatusCode = p[Keys.XY_LAST_STATUS] ?: -1,
            lastLeftMinutes = p[Keys.XY_LAST_LEFT_MIN] ?: 0,
            lastRemainDays = p[Keys.XY_LAST_REMAIN_DAYS] ?: 0,
            lastRemainMoney = p[Keys.XY_LAST_REMAIN_MONEY]?.toDoubleOrNull() ?: 0.0,
            lastCheck = p[Keys.XY_LAST_CHECK] ?: 0L,
            three = p[Keys.XY_THREE] ?: 0
        )
    }

    /** 小依登录会话 Token（Keystore 加密存储在独立的 mju_secure）。 */
    val washerTokenEnc: Flow<String> = secure.xyTokenEnc

    /** 趣智校园洗浴配置与非敏感快照（常用设备、活跃订单、最近余额等）。 */
    val showerConfig: Flow<ShowerConfig> = store.data.map { p ->
        p[Keys.SHOWER_CONFIG_JSON]?.let {
            runCatching { json.decodeFromString<ShowerConfig>(it) }.getOrNull()
        } ?: ShowerConfig()
    }

    /** 趣智校园登录会话密文（Keystore 加密存储在独立的 mju_secure）。 */
    val qzxySessionEnc: Flow<String> = secure.qzxySessionEnc

    /** 乐爽洗衣配置与非敏感快照。 */
    val leshuangConfig: Flow<LeshuangConfig> = store.data.map { p ->
        p[Keys.LESHUANG_CONFIG_JSON]?.let {
            runCatching { json.decodeFromString<LeshuangConfig>(it) }.getOrNull()
        } ?: LeshuangConfig()
    }

    /** 乐爽凭据密文（userId + cachedToken，独立存在 mju_secure）。 */
    val leshuangCredEnc: Flow<String> = secure.leshuangCredEnc

    /** 宿舍洗衣机上次选择的平台（默认小依）。 */
    val washerPlatform: Flow<String> = store.data.map { p ->
        p[Keys.WASHER_PLATFORM] ?: "xiaoyi"
    }

    /** 学习通签到任务列表。 */
    val signTasks: Flow<List<SignTask>> = store.data
        .map { it[Keys.CX_SIGN_TASKS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let {
                runCatching { json.decodeFromString<List<SignTask>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    /** 学习通课程（作业/错题的维度）。 */
    val cxCourses: Flow<List<CxCourse>> = store.data
        .map { it[Keys.CX_COURSES] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let {
                runCatching { json.decodeFromString<List<CxCourse>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    /** 学习通作业（跨课程聚合）。 */
    val cxWorks: Flow<List<CxWork>> = store.data
        .map { it[Keys.CX_WORKS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let {
                runCatching { json.decodeFromString<List<CxWork>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    /** 学习通考试。 */
    val cxExams: Flow<List<CxExam>> = store.data
        .map { it[Keys.CX_EXAMS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let {
                runCatching { json.decodeFromString<List<CxExam>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    /** 错题 / 答卷复盘（带本地「已掌握」标记，后台线程解码并按 Key 去重，不阻塞主线程）。 */
    val cxQuestions: Flow<List<CxQuestion>> = store.data
        .map { it[Keys.CX_QUESTIONS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let {
                runCatching {
                    json.decodeFromString<List<CxQuestion>>(it).map { q ->
                        val cleanAnalysis = com.mju.campus.data.chaoxing.ChaoxingStudyClient.sanitizeTextField(q.analysis)
                        val cleanMy = com.mju.campus.data.chaoxing.ChaoxingStudyClient.sanitizeTextField(q.myAnswer)
                        val cleanRight = com.mju.campus.data.chaoxing.ChaoxingStudyClient.sanitizeTextField(q.rightAnswer)
                        if (cleanAnalysis == q.analysis && cleanMy == q.myAnswer && cleanRight == q.rightAnswer) {
                            q
                        } else {
                            q.copy(analysis = cleanAnalysis, myAnswer = cleanMy, rightAnswer = cleanRight)
                        }
                    }
                }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxStudyLastSync: Flow<Long> = store.data.map { p -> p[Keys.CX_STUDY_LAST_SYNC] ?: 0L }

    val grades: Flow<List<Grade>> = store.data.map { p ->
        p[Keys.GRADES]?.let { runCatching { json.decodeFromString<List<Grade>>(it) }.getOrDefault(emptyList()) }
            ?: emptyList()
    }

    val gradesLastSync: Flow<Long> = store.data.map { p -> p[Keys.GRADES_LAST_SYNC] ?: 0L }

    val gradeStudentId: Flow<String> = store.data.map { p -> p[Keys.GRADE_STUDENT_ID] ?: "" }

    private fun decodeExamHistory(p: Preferences): Map<String, ExamRecord> =
        p[Keys.EXAM_HISTORY]?.let { encoded ->
            runCatching { json.decodeFromString<Map<String, ExamRecord>>(encoded) }.getOrDefault(emptyMap())
        } ?: run {
            val legacy = runCatching { json.decodeFromString<List<Exam>>(p[Keys.EXAMS] ?: "[]") }
                .getOrDefault(emptyList())
            legacyExamHistory(legacy, p[Keys.EXAMS_LAST_SYNC] ?: 0L)
        }

    val examHistory: Flow<Map<String, ExamRecord>> = store.data.map(::decodeExamHistory)

    val studentProfile: Flow<StudentProfile> = store.data.map { p ->
        p[Keys.STUDENT_PROFILE]?.let { runCatching { json.decodeFromString<StudentProfile>(it) }.getOrDefault(StudentProfile()) }
            ?: StudentProfile()
    }

    val gradeDetails: Flow<List<GradeDetail>> = store.data.map { p ->
        p[Keys.GRADE_DETAILS]?.let { runCatching { json.decodeFromString<List<GradeDetail>>(it) }.getOrDefault(emptyList()) }
            ?: emptyList()
    }

    val academicProgress: Flow<AcademicProgress?> = store.data.map { p ->
        p[Keys.ACADEMIC_PROGRESS]?.let { runCatching { json.decodeFromString<AcademicProgress>(it) }.getOrNull() }
    }

    val scheduleAdjustments: Flow<ScheduleAdjustments> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p)
        scheduleCache.load(term)?.adjustments ?: ScheduleAdjustments()
    }

    val scheduleTiming: Flow<ScheduleTiming> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p)
        val termJson = scheduleCache.load(term)?.periodTimesJson.orEmpty()
        val fallback = p[Keys.PERIOD_TIMES_JSON].orEmpty()
        ScheduleTiming.decodeOrDefault(termJson.ifBlank { fallback })
    }

    val schedulePresets: Flow<List<ScheduleTimePreset>> = store.data.map { p ->
        val raw = p[Keys.SCHEDULE_PRESETS_JSON].orEmpty()
        if (raw.isBlank()) emptyList()
        else runCatching { json.decodeFromString<List<ScheduleTimePreset>>(raw) }.getOrDefault(emptyList())
    }

    val canUndoTiming: Flow<Boolean> = combine(store.data, cacheRevision) { p, _ ->
        val term = resolveSelectedTerm(p)
        val raw = p[Keys.SCHEDULE_TIMING_UNDO_JSON].orEmpty()
        if (raw.isBlank()) false
        else runCatching {
            val map = json.decodeFromString<Map<String, String>>(raw)
            map.containsKey(term.key)
        }.getOrDefault(false)
    }

    val comprehensive: Flow<ComprehensiveRecord> = store.data.map { p ->
        p[Keys.COMPREHENSIVE]?.let {
            runCatching { json.decodeFromString<ComprehensiveRecord>(it) }.getOrDefault(ComprehensiveRecord())
        } ?: ComprehensiveRecord()
    }

    suspend fun upsertCourse(course: Course) {
        store.edit { p ->
            val term = resolveSelectedTerm(p)
            migrateLegacyLocked(p, term)
            val existing = scheduleCache.load(term)
            val list = (existing?.courses ?: decodeCourses(p)).toMutableList()
            val idx = list.indexOfFirst { it.id == course.id }
            if (idx >= 0) list[idx] = course else list.add(course)
            val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                courses = list,
                firstWeekMonday = existing?.firstWeekMonday ?: p[Keys.WEEK_START]
            )
            scheduleCache.save(updated)
            p[Keys.COURSES] = json.encodeToString<List<Course>>(list)
        }
        bumpCache()
    }

    suspend fun deleteCourse(id: String) {
        store.edit { p ->
            val term = resolveSelectedTerm(p)
            migrateLegacyLocked(p, term)
            val existing = scheduleCache.load(term)
            val list = (existing?.courses ?: decodeCourses(p)).filterNot { it.id == id }
            val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                courses = list,
                firstWeekMonday = existing?.firstWeekMonday ?: p[Keys.WEEK_START],
                adjustments = existing?.adjustments?.withoutCourse(id) ?: ScheduleAdjustments()
            )
            scheduleCache.save(updated)
            p[Keys.COURSES] = json.encodeToString<List<Course>>(list)
        }
        bumpCache()
    }

    suspend fun addNote(note: Note) {
        store.edit { p ->
            val list = decodeNotes(p).toMutableList()
            val idx = list.indexOfFirst { it.id == note.id }
            if (idx >= 0) list[idx] = note else list.add(note)
            p[Keys.NOTES] = json.encodeToString<List<Note>>(list)
        }
    }

    suspend fun deleteNote(id: String) {
        store.edit { p ->
            val list = decodeNotes(p).filterNot { it.id == id }
            p[Keys.NOTES] = json.encodeToString<List<Note>>(list)
        }
    }

    suspend fun replaceNotes(notesList: List<Note>) {
        store.edit { p ->
            p[Keys.NOTES] = json.encodeToString<List<Note>>(notesList)
        }
    }

    suspend fun saveSettings(s: AppSettings) {
        store.edit { p ->
            p[Keys.STUDENT_NAME] = s.studentName
            p[Keys.WEEK_START] = s.weekStartMillis
            p[Keys.TOTAL_WEEKS] = s.totalWeeks
            p[Keys.SHOW_WEEKEND] = s.showWeekend
            p[Keys.FILTER_BY_WEEK] = s.filterByWeek
            p[Keys.GPA_FORMULA_ID] = s.gpaFormulaId
            p[Keys.GPA_OFFSET] = s.gpaOffset.toString()
            p[Keys.GPA_DIVISOR] = s.gpaDivisor.toString()
            p[Keys.GPA_MAX_POINT] = s.gpaMaxPoint.toString()
            p[Keys.AUTO_CHECK_SCHEDULE] = s.autoCheckSchedule
            p[Keys.REMIND_BEFORE_CLASS] = s.remindBeforeClass
            p[Keys.REMIND_AT_CLASS_START] = s.remindAtClassStart
            p[Keys.REMIND_EARLY_MORNING] = s.remindEarlyMorning
            p[Keys.REMINDER_STYLE] = s.reminderStyle
            val term = resolveSelectedTerm(p)
            scheduleCache.load(term)?.let { cached ->
                if (cached.firstWeekMonday != s.weekStartMillis) {
                    scheduleCache.save(cached.copy(firstWeekMonday = s.weekStartMillis))
                }
            }
        }
        bumpCache()
    }

    suspend fun clearAll() {
        scheduleCache.clear()
        store.edit { it.clear() }
        secure.clearAll()
        bumpCache()
    }

    /**
     * 把老版本存在主 DataStore 里的凭据搬到 `mju_secure`。
     *
     * 为什么需要：v0.10 之前 `jw_pwd_enc` / `jw_cookie_enc` / `cx_cookie_enc`
     * 和课表混在同一个文件里。升级后如果不管，用户会"看起来还登录着，但一同步就说过期"。
     * 迁移完成后把旧 key 从主文件删掉——否则它们仍会跟着云备份走，拆分的意义就没了。
     *
     * 幂等：secure 里已有值时不覆盖。
     */
    suspend fun migrateLegacyCredentials() {
        val legacy = store.data.first()
        val oldPwd = legacy[Keys.LEGACY_JW_PWD].orEmpty()
        val oldJwCookie = legacy[Keys.LEGACY_JW_COOKIE].orEmpty()
        val oldCxCookie = legacy[Keys.LEGACY_CX_COOKIE].orEmpty()
        if (oldPwd.isBlank() && oldJwCookie.isBlank() && oldCxCookie.isBlank()) return

        if (oldPwd.isNotBlank() && secure.jwPasswordEnc.first().isBlank()) secure.saveJwPassword(oldPwd)
        if (oldJwCookie.isNotBlank() && secure.jwCookieEnc.first().isBlank()) secure.saveJwCookie(oldJwCookie)
        if (oldCxCookie.isNotBlank() && secure.cxCookieEnc.first().isBlank()) secure.saveCxCookie(oldCxCookie)

        store.edit { p ->
            p.remove(Keys.LEGACY_JW_PWD)
            p.remove(Keys.LEGACY_JW_COOKIE)
            p.remove(Keys.LEGACY_CX_COOKIE)
        }
    }

    suspend fun replaceCourses(list: List<Course>) {
        store.edit { p ->
            val term = resolveSelectedTerm(p)
            val existing = scheduleCache.load(term)
            scheduleCache.save(
                (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                    courses = list,
                    firstWeekMonday = existing?.firstWeekMonday ?: p[Keys.WEEK_START]
                )
            )
            p[Keys.COURSES] = json.encodeToString<List<Course>>(list)
        }
        bumpCache()
    }

    /** 手动登录可选中新学期。自动同步只更新发起查询时仍在显示的学期。 */
    suspend fun replaceSyncedSchedule(
        list: List<Course>,
        practiceCourses: List<PracticeCourse>,
        targetTerm: TermSpec,
        requireSelected: Boolean = false
    ): Boolean {
        if (list.isEmpty() && practiceCourses.isEmpty()) return false
        var savedResult = false
        store.edit { p ->
            val cur = resolveSelectedTerm(p)
            if (requireSelected && cur != targetTerm) return@edit
            migrateLegacyLocked(p, cur)
            val weekStart = scheduleCache.load(targetTerm)?.firstWeekMonday
                ?: if (targetTerm == cur) p[Keys.WEEK_START] else null
            val saved = scheduleCache.replaceSynced(
                term = targetTerm,
                jwglCourses = list,
                practiceCourses = practiceCourses,
                firstWeekMonday = weekStart
            )
            p[Keys.JW_XNM] = targetTerm.xnm.toString()
            p[Keys.JW_XQM] = targetTerm.jwglXqm
            p[Keys.COURSES] = json.encodeToString<List<Course>>(saved.courses)
            p[Keys.timetableSync(targetTerm)] = saved.fetchedAt
            savedResult = true
            if (weekStart != null) {
                p[Keys.WEEK_START] = weekStart
            } else if (targetTerm != cur) {
                p[Keys.WEEK_START] = Semester.defaultWeekStart(targetTerm)
            }
        }
        if (savedResult) bumpCache()
        return savedResult
    }

    /** 切换当前展示的学期。 */
    suspend fun switchTerm(term: TermSpec) {
        store.edit { p ->
            val cur = resolveSelectedTerm(p)
            migrateLegacyLocked(p, cur)
            p[Keys.JW_XNM] = term.xnm.toString()
            p[Keys.JW_XQM] = term.jwglXqm
            val target = scheduleCache.load(term)
            p[Keys.COURSES] = json.encodeToString<List<Course>>(target?.courses.orEmpty())
            val start = target?.firstWeekMonday ?: Semester.defaultWeekStart(term)
            p[Keys.WEEK_START] = start
        }
        bumpCache()
    }

    fun allCachedSchedules(): List<CachedSchedule> = scheduleCache.allSchedules()

    suspend fun importSharedSchedule(coursesList: List<Course>, firstWeekMondayMillis: Long, term: TermSpec) {
        store.edit { p ->
            val cur = resolveSelectedTerm(p)
            migrateLegacyLocked(p, cur)
            val existing = scheduleCache.load(term)
            val updated = (existing ?: CachedSchedule(xnm = term.xnm, term = term.term)).copy(
                fetchedAt = System.currentTimeMillis(),
                courses = coursesList,
                firstWeekMonday = firstWeekMondayMillis
            )
            scheduleCache.save(updated)
            p[Keys.JW_XNM] = term.xnm.toString()
            p[Keys.JW_XQM] = term.jwglXqm
            p[Keys.WEEK_START] = firstWeekMondayMillis
            p[Keys.COURSES] = json.encodeToString<List<Course>>(coursesList)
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
            val cur = resolveSelectedTerm(p)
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
                p[Keys.JW_XNM] = target.xnm.toString()
                p[Keys.JW_XQM] = target.termSpec.jwglXqm
                p[Keys.COURSES] = json.encodeToString<List<Course>>(mergedCourses)
                target.firstWeekMonday?.let { p[Keys.WEEK_START] = it }
            } else if (manualCourses.isNotEmpty()) {
                val created = CachedSchedule(
                    xnm = cur.xnm,
                    term = cur.term,
                    fetchedAt = System.currentTimeMillis(),
                    courses = manualCourses,
                    firstWeekMonday = p[Keys.WEEK_START] ?: Semester.defaultWeekStart(cur)
                )
                scheduleCache.save(created)
                p[Keys.COURSES] = json.encodeToString<List<Course>>(manualCourses)
            }
            if (!notesList.isNullOrEmpty()) {
                val existingNotes = decodeNotes(p)
                val byId = LinkedHashMap<String, Note>()
                for (n in existingNotes) byId[n.id] = n
                for (n in notesList) byId.putIfAbsent(n.id, n)
                p[Keys.NOTES] = json.encodeToString<List<Note>>(byId.values.toList())
            }
        }
        bumpCache()
        return count
    }

    /** 登录和读课表的时间戳分开。仅在确定同一账号时保留先前的可选密码。 */
    internal suspend fun beginAcademicSession(username: String, cookieEnc: String, passwordEnc: String?) {
        val previous = store.data.first()
        val previousUser = previous[Keys.JW_USER].orEmpty().ifBlank { previous[Keys.GRADE_STUDENT_ID].orEmpty() }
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
                p[Keys.EXAM_HISTORY] = "{}"
                p.remove(Keys.EXAMS)
                p.remove(Keys.GRADE_STUDENT_ID)
                p.remove(Keys.GRADES_LAST_SYNC)
                p.remove(Keys.STUDENT_PROFILE)
                p.remove(Keys.GRADE_DETAILS)
                p.remove(Keys.ACADEMIC_PROGRESS)
                val grades = p[Keys.GRADES]?.let {
                    runCatching { json.decodeFromString<List<Grade>>(it) }.getOrNull()
                }.orEmpty()
                p[Keys.GRADES] = json.encodeToString(grades.filter { it.source != "jwgl" })
                val selected = resolveSelectedTerm(p)
                migrateLegacyLocked(p, selected)
                for (snapshot in scheduleCache.allSchedules()) {
                    p.remove(Keys.timetableSync(snapshot.termSpec))
                    val local = snapshot.withoutSyncedCourses()
                    if (snapshot != local) scheduleCache.save(local)
                }
                val retained = scheduleCache.load(selected)?.courses.orEmpty()
                p[Keys.COURSES] = json.encodeToString(retained)
            }
            p[Keys.JW_USER] = plan.user
            if (password != null) p[Keys.REMEMBER_JW_PWD] = password.isNotBlank()
        }
        if (plan.clearSynced) bumpCache()
    }

    /** 延续已有教务会话不改变课表学期与最后成功时间。 */
    suspend fun refreshJwglCookie(cookieEnc: String) {
        if (cookieEnc.isNotBlank()) secure.saveJwCookie(cookieEnc)
    }

    suspend fun replaceCxNotices(list: List<ChaoxingNotice>) {
        store.edit { p ->
            // 同步时保留已有的已读 / 已完成状态
            val old = decodeNotices(p).associateBy { it.id }
            val merged = list.map { n ->
                val prev = old[n.id]
                if (prev == null) n else n.copy(read = prev.read, done = prev.done)
            }
            p[Keys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(merged)
        }
    }

    /** 标记单条通知已读。 */
    suspend fun markNoticeRead(id: String, read: Boolean = true) {
        store.edit { p ->
            val list = decodeNotices(p).map { if (it.id == id) it.copy(read = read) else it }
            p[Keys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(list)
        }
    }

    /** 标记单条通知已完成（作业/考试做完）。 */
    suspend fun markNoticeDone(id: String, done: Boolean = true) {
        store.edit { p ->
            val list = decodeNotices(p).map {
                if (it.id == id) it.copy(done = done, read = if (done) true else it.read) else it
            }
            p[Keys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(list)
        }
    }

    /** 全部标为已读。 */
    suspend fun markAllNoticesRead() {
        store.edit { p ->
            val list = decodeNotices(p).map { it.copy(read = true) }
            p[Keys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(list)
        }
    }

    suspend fun saveCxCookie(cookieEnc: String) {
        secure.saveCxCookie(cookieEnc)
    }

    suspend fun saveCxSavedPwdEnc(enc: String) {
        secure.saveCxSavedPwd(enc)
    }

    private fun Preferences.isSelectedRoom(room: WhqRoom): Boolean =
        this[Keys.WHQ_AREA_ID] == room.areaId && this[Keys.WHQ_BUILDING_ID] == room.buildingId &&
            this[Keys.WHQ_ROOM_ID] == room.roomId

    suspend fun saveWhqRoom(room: WhqRoom, expected: WhqRoom? = null): Boolean {
        var saved = false
        store.edit { p ->
            if (expected != null && !p.isSelectedRoom(expected)) return@edit
            if (!p.isSelectedRoom(room)) {
                p.remove(Keys.WHQ_LAST_BALANCE)
                p.remove(Keys.WHQ_LAST_CHECK)
                p.remove(Keys.WHQ_LAST_NOTIFIED)
            }
            p[Keys.WHQ_AREA_ID] = room.areaId
            p[Keys.WHQ_AREA_NAME] = room.areaName
            p[Keys.WHQ_BUILDING_ID] = room.buildingId
            p[Keys.WHQ_BUILDING_NAME] = room.buildingName
            p[Keys.WHQ_ROOM_ID] = room.roomId
            p[Keys.WHQ_ROOM_NAME] = room.roomName
            saved = true
        }
        return saved
    }

    suspend fun saveWhqSettings(threshold: Double, dailyCheck: Boolean) {
        store.edit { p ->
            p[Keys.WHQ_THRESHOLD] = threshold.toString()
            p[Keys.WHQ_DAILY_CHECK] = dailyCheck
        }
    }

    /** A late response must never update a different room or an older background reminder. */
    suspend fun saveWhqReading(
        room: WhqRoom,
        balance: Double,
        checkedAt: Long,
        daily: Boolean = false
    ): Boolean {
        var saved = false
        store.edit { p ->
            if (!p.isSelectedRoom(room) || (p[Keys.WHQ_LAST_CHECK] ?: 0) > checkedAt) return@edit
            if (daily && p[Keys.WHQ_DAILY_CHECK] != true) return@edit
            p[Keys.WHQ_LAST_BALANCE] = balance.toString()
            p[Keys.WHQ_LAST_CHECK] = checkedAt
            saved = true
        }
        return saved
    }

    suspend fun markWhqNotified(room: WhqRoom, now: Long) {
        store.edit { p ->
            if (p.isSelectedRoom(room)) p[Keys.WHQ_LAST_NOTIFIED] = now
        }
    }

    suspend fun saveBoundWaterAccount(user: WaterUser, checkedAt: Long = System.currentTimeMillis()) {
        store.edit { p ->
            p[Keys.WATER_USER_ID] = user.id
            // 流水按直饮水用户 ID 查询；无水卡档案时 uid 即为 id
            p[Keys.WATER_UID] = user.lookupUid
            p[Keys.WATER_NAME] = user.name.orEmpty()
            p[Keys.WATER_MOBILE] = user.mobile.orEmpty()
            p[Keys.WATER_SCHOOL] = user.school.orEmpty()
            user.balance?.let { p[Keys.WATER_LAST_BALANCE] = it.toString() }
            p[Keys.WATER_LAST_CHECK] = checkedAt
            p[Keys.WATER_MEMBERS_ONLY] = user.source == com.mju.campus.data.water.WaterSource.MEMBERS
        }
    }

    suspend fun clearBoundWaterAccount() {
        store.edit { p ->
            p.remove(Keys.WATER_USER_ID)
            p.remove(Keys.WATER_UID)
            p.remove(Keys.WATER_NAME)
            p.remove(Keys.WATER_MOBILE)
            p.remove(Keys.WATER_SCHOOL)
            p.remove(Keys.WATER_LAST_BALANCE)
            p.remove(Keys.WATER_LAST_CHECK)
            p.remove(Keys.WATER_MEMBERS_ONLY)
        }
    }

    suspend fun saveWasherSession(result: WasherLoginResult) {
        val enc = runCatching { SecureStore.encrypt(result.token) }.getOrDefault("")
        secure.saveXyToken(enc)
        store.edit { p ->
            p[Keys.XY_PHONE] = result.phone
            if (result.nickname.isNotBlank()) p[Keys.XY_NICKNAME] = result.nickname
            if (result.areaCode.isNotBlank()) p[Keys.XY_AREA_CODE] = result.areaCode
            if (result.areaName.isNotBlank()) p[Keys.XY_AREA_NAME] = result.areaName
        }
    }

    suspend fun updateWasherSnapshot(
        device: WasherDevice?,
        balance: WasherBalance?,
        checkedAt: Long = System.currentTimeMillis()
    ) {
        store.edit { p ->
            if (device != null) {
                if (device.name.isNotBlank()) p[Keys.XY_DEVICE_NAME] = device.name
                if (device.areaCode.isNotBlank()) p[Keys.XY_AREA_CODE] = device.areaCode
                if (device.areaName.isNotBlank()) p[Keys.XY_AREA_NAME] = device.areaName
                p[Keys.XY_LAST_STATUS] = device.statusCode
                p[Keys.XY_LAST_LEFT_MIN] = device.leftMinutes
                p[Keys.XY_LAST_REMAIN_DAYS] = device.remainDays
                p[Keys.XY_THREE] = device.three
            }
            if (balance != null) {
                if (balance.nickname.isNotBlank()) p[Keys.XY_NICKNAME] = balance.nickname
                if (balance.areaCode.isNotBlank()) p[Keys.XY_AREA_CODE] = balance.areaCode
                if (balance.areaName.isNotBlank()) p[Keys.XY_AREA_NAME] = balance.areaName
                p[Keys.XY_LAST_REMAIN_MONEY] = balance.remainMoney.toString()
                if (balance.deviceRemainDays > 0) p[Keys.XY_LAST_REMAIN_DAYS] = balance.deviceRemainDays
            }
            p[Keys.XY_LAST_CHECK] = checkedAt
        }
    }

    suspend fun clearWasherSession() {
        secure.saveXyToken("")
        store.edit { p ->
            p.remove(Keys.XY_PHONE)
            p.remove(Keys.XY_NICKNAME)
            p.remove(Keys.XY_DEVICE_NAME)
            p.remove(Keys.XY_AREA_CODE)
            p.remove(Keys.XY_AREA_NAME)
            p.remove(Keys.XY_LAST_STATUS)
            p.remove(Keys.XY_LAST_LEFT_MIN)
            p.remove(Keys.XY_LAST_REMAIN_DAYS)
            p.remove(Keys.XY_LAST_REMAIN_MONEY)
            p.remove(Keys.XY_LAST_CHECK)
            p.remove(Keys.XY_THREE)
        }
    }

    suspend fun replaceSignTasks(list: List<SignTask>) {
        store.edit { p ->
            p[Keys.CX_SIGN_TASKS] = json.encodeToString<List<SignTask>>(list)
        }
    }

    /** 课程 / 作业 / 考试 一次性写入（同一次同步的产物，分开写会有半截状态）。 */
    suspend fun replaceCxStudy(
        courses: List<CxCourse>,
        works: List<CxWork>,
        exams: List<CxExam>
    ) {
        store.edit { p ->
            p[Keys.CX_COURSES] = json.encodeToString<List<CxCourse>>(courses)
            p[Keys.CX_WORKS] = json.encodeToString<List<CxWork>>(works)
            p[Keys.CX_EXAMS] = json.encodeToString<List<CxExam>>(exams)
            p[Keys.CX_STUDY_LAST_SYNC] = System.currentTimeMillis()
        }
    }

    /**
     * 错题合并写入：保留本地的「已掌握」标记。
     * 服务端每次返回的都是全量错题，直接覆盖会把用户标记清空。
     */
    suspend fun replaceCxQuestions(list: List<CxQuestion>) {
        store.edit { p ->
            val old = p[Keys.CX_QUESTIONS]?.let {
                runCatching { json.decodeFromString<List<CxQuestion>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            val oldById = old.associateBy { it.id }
            // 兜底按「课程 + 题干归一化」找回旧记录，防止题号变动或模板更新导致 AI 解答/已掌握/笔记丢失
            val oldByStem = old.associateBy { q ->
                "${q.courseId}|${q.title.replace(Regex("""\s+"""), "").take(64)}"
            }
            val merged = list.map { item ->
                val prev = oldById[item.id]
                    ?: oldByStem["${item.courseId}|${item.title.replace(Regex("""\s+"""), "").take(64)}"]
                if (prev == null) item
                else item.copy(
                    mastered = item.mastered || prev.mastered,
                    aiAnswer = item.aiAnswer.ifBlank { prev.aiAnswer },
                    aiModel = item.aiModel.ifBlank { prev.aiModel },
                    userNote = item.userNote.ifBlank { prev.userNote }
                )
            }
            p[Keys.CX_QUESTIONS] = json.encodeToString<List<CxQuestion>>(merged)
        }
    }

    /** 切换单题的「已掌握」。 */
    suspend fun setQuestionMastered(id: String, mastered: Boolean) {
        updateQuestion(id) { it.copy(mastered = mastered) }
    }

    /** 一次性后台清理旧磁盘缓存里残留的 JS 脚本垃圾，永久瘦身 mju_prefs，避免每次解码都背着几十 KB 脏脚本。 */
    suspend fun cleanDirtyCxQuestionsOnDisk() {
        store.edit { p ->
            val raw = p[Keys.CX_QUESTIONS] ?: return@edit
            val decoded = runCatching { json.decodeFromString<List<CxQuestion>>(raw) }.getOrNull() ?: return@edit
            var changed = false
            val cleaned = decoded.map { q ->
                val a = com.mju.campus.data.chaoxing.ChaoxingStudyClient.sanitizeTextField(q.analysis)
                val m = com.mju.campus.data.chaoxing.ChaoxingStudyClient.sanitizeTextField(q.myAnswer)
                val r = com.mju.campus.data.chaoxing.ChaoxingStudyClient.sanitizeTextField(q.rightAnswer)
                if (a == q.analysis && m == q.myAnswer && r == q.rightAnswer) {
                    q
                } else {
                    changed = true
                    q.copy(analysis = a, myAnswer = m, rightAnswer = r)
                }
            }
            if (changed) {
                p[Keys.CX_QUESTIONS] = json.encodeToString<List<CxQuestion>>(cleaned)
            }
        }
    }

    /** 缓存单题的 AI 参考解答与模型名。 */
    suspend fun saveQuestionAiAnswer(id: String, aiAnswer: String, aiModel: String) {
        updateQuestion(id) { it.copy(aiAnswer = aiAnswer, aiModel = aiModel) }
    }

    /** 保存单题的个人笔记或补充答案。 */
    suspend fun saveQuestionNote(id: String, note: String) {
        updateQuestion(id) { it.copy(userNote = note.trim()) }
    }

    private suspend fun updateQuestion(id: String, transform: (CxQuestion) -> CxQuestion) {
        store.edit { p ->
            val list = p[Keys.CX_QUESTIONS]?.let {
                runCatching { json.decodeFromString<List<CxQuestion>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            p[Keys.CX_QUESTIONS] = json.encodeToString<List<CxQuestion>>(
                list.map { if (it.id == id) transform(it) else it }
            )
        }
    }

    suspend fun saveAiConfig(config: com.mju.campus.data.ai.AiSolverConfig, newApiKeyEnc: String? = null) {
        val clean = config.normalized().copy(hasApiKey = false)
        store.edit { p ->
            p[Keys.AI_CONFIG_JSON] = json.encodeToString(clean)
        }
        if (newApiKeyEnc != null) {
            secure.saveAiApiKey(newApiKeyEnc)
        }
    }

    /** 手动新增与成绩同步在同一个 DataStore 事务中合并，不提前网站更新时间。 */
    suspend fun addManualGrade(grade: Grade) {
        store.edit { p ->
            val current = json.decodeFromString<List<Grade>>(p[Keys.GRADES] ?: "[]")
            p[Keys.GRADES] = json.encodeToString(current + grade.copy(source = "manual"))
        }
    }

    suspend fun saveGradeStudentId(id: String) {
        store.edit { p -> p[Keys.GRADE_STUDENT_ID] = id }
    }

    suspend fun saveExamRecord(term: TermSpec, record: ExamRecord) {
        store.edit { p ->
            val history = decodeExamHistory(p)
            p[Keys.EXAM_HISTORY] = json.encodeToString(history + (term.key to record))
        }
    }

    suspend fun updateTermGrades(terms: Set<TermSpec>, incoming: List<Grade>) {
        store.edit { p ->
            val existing = json.decodeFromString<List<Grade>>(p[Keys.GRADES] ?: "[]")
            p[Keys.GRADES] = json.encodeToString(mergeGrades(existing, incoming, terms))
            p[Keys.GRADES_LAST_SYNC] = System.currentTimeMillis()
        }
    }

    suspend fun saveStudentProfile(profile: StudentProfile) {
        store.edit { p ->
            p[Keys.STUDENT_PROFILE] = json.encodeToString(profile)
        }
    }

    suspend fun replaceGradeDetails(list: List<GradeDetail>) {
        store.edit { p ->
            p[Keys.GRADE_DETAILS] = json.encodeToString<List<GradeDetail>>(list)
        }
    }

    suspend fun saveAcademicProgress(progress: AcademicProgress) {
        store.edit { p ->
            p[Keys.ACADEMIC_PROGRESS] = json.encodeToString(progress)
        }
    }

    suspend fun saveScheduleAdjustments(adjustments: ScheduleAdjustments) {
        store.edit { p ->
            val term = resolveSelectedTerm(p)
            val existing = scheduleCache.load(term) ?: CachedSchedule(xnm = term.xnm, term = term.term)
            scheduleCache.save(existing.copy(adjustments = adjustments))
        }
        bumpCache()
    }

    suspend fun saveTermScheduleTiming(timing: ScheduleTiming, recordUndo: Boolean = true) {
        val encoded = ScheduleTiming.encode(timing)
        store.edit { p ->
            val term = resolveSelectedTerm(p)
            val existing = scheduleCache.load(term) ?: CachedSchedule(xnm = term.xnm, term = term.term)
            if (recordUndo) {
                val prevEncoded = existing.periodTimesJson.ifBlank { p[Keys.PERIOD_TIMES_JSON].orEmpty() }
                val undoMap = runCatching {
                    val raw = p[Keys.SCHEDULE_TIMING_UNDO_JSON].orEmpty()
                    if (raw.isBlank()) mutableMapOf()
                    else json.decodeFromString<Map<String, String>>(raw).toMutableMap()
                }.getOrDefault(mutableMapOf())
                undoMap[term.key] = prevEncoded
                p[Keys.SCHEDULE_TIMING_UNDO_JSON] = json.encodeToString<Map<String, String>>(undoMap)
            }
            scheduleCache.save(existing.copy(periodTimesJson = encoded))
        }
        bumpCache()
    }

    suspend fun undoTermScheduleTiming(): Boolean {
        var restored = false
        store.edit { p ->
            val term = resolveSelectedTerm(p)
            val raw = p[Keys.SCHEDULE_TIMING_UNDO_JSON].orEmpty()
            if (raw.isBlank()) return@edit
            val undoMap = runCatching {
                json.decodeFromString<Map<String, String>>(raw).toMutableMap()
            }.getOrNull() ?: return@edit
            val prevEncoded = undoMap.remove(term.key) ?: return@edit
            val existing = scheduleCache.load(term) ?: CachedSchedule(xnm = term.xnm, term = term.term)
            scheduleCache.save(existing.copy(periodTimesJson = prevEncoded))
            p[Keys.SCHEDULE_TIMING_UNDO_JSON] = json.encodeToString<Map<String, String>>(undoMap)
            restored = true
        }
        if (restored) bumpCache()
        return restored
    }

    suspend fun saveSchedulePresets(presets: List<ScheduleTimePreset>) {
        store.edit { p ->
            p[Keys.SCHEDULE_PRESETS_JSON] = json.encodeToString<List<ScheduleTimePreset>>(
                presets.take(ScheduleTiming.MAX_PRESETS)
            )
        }
    }

    suspend fun saveComprehensive(record: ComprehensiveRecord) {
        store.edit { p ->
            p[Keys.COMPREHENSIVE] = json.encodeToString(record.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun saveAppearance(config: AppAppearanceConfig) {
        val clean = config.normalized()
        store.edit { p ->
            p[Keys.APP_APPEARANCE_JSON] = json.encodeToString(clean)
        }
    }

    /** 将当前 App 主题主色与柔和度一键同步到桌面小组件全局默认样式（保留小组件独立排版与自定义照片）。 */
    suspend fun syncAppearanceToWidgets(config: AppAppearanceConfig, isDark: Boolean) {
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val patchedGlobal = config.toWidgetStylePatch(current.global, isDark)
            val updated = current.copy(global = patchedGlobal)
            p[Keys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun saveGlobalWidgetStyle(config: WidgetStyleConfig) {
        val clean = config.normalized()
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val updated = current.copy(global = clean)
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[Keys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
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
            p[Keys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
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
            p[Keys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    /** 将样式设为全局默认，并清空全部单组件覆盖，让所有桌面小组件立刻统一。 */
    suspend fun applyStyleToAllWidgets(config: WidgetStyleConfig) {
        val clean = config.normalized()
        var stalePaths: List<String> = emptyList()
        store.edit { p ->
            val current = decodeWidgetStyleStore(p)
            val updated = WidgetStyleStore(global = clean, overrides = emptyMap())
            stalePaths = findOrphanedWidgetPhotos(current, updated)
            p[Keys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    /** 启动器删除小组件实例时顺手清理它的独立样式与孤立背景图。 */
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
            p[Keys.WIDGET_STYLE_JSON] = json.encodeToString(updated)
        }
        deleteWidgetPhotos(stalePaths)
    }

    private fun decodeWidgetStyleStore(p: Preferences): WidgetStyleStore =
        p[Keys.WIDGET_STYLE_JSON]?.let {
            runCatching { json.decodeFromString<WidgetStyleStore>(it) }.getOrNull()
        } ?: WidgetStyleStore()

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
        val dir = java.io.File(filesDir, "widget_bg").canonicalFile
        paths.forEach { raw ->
            runCatching {
                val f = java.io.File(raw).canonicalFile
                if (f.parentFile == dir && f.exists()) f.delete()
            }
        }
    }

    private fun resolveSelectedTerm(p: Preferences): TermSpec {
        val xnm = p[Keys.JW_XNM].orEmpty()
        val xqm = p[Keys.JW_XQM].orEmpty()
        if (xnm.isNotBlank() && xqm.isNotBlank()) {
            return TermSpec.fromJwgl(xnm, xqm)
        }
        return scheduleCache.load()?.termSpec ?: TermCalculator.autoTerm()
    }

    private fun migrateLegacyLocked(p: Preferences, term: TermSpec) {
        val legacy = decodeCourses(p)
        if (legacy.isNotEmpty()) {
            scheduleCache.migrateLegacyIfEmpty(term, legacy, p[Keys.WEEK_START])
        }
    }

    private fun bumpCache() {
        cacheRevision.value = System.nanoTime()
    }

    private fun decodeCourses(p: Preferences): List<Course> =
        p[Keys.COURSES]?.let { runCatching { json.decodeFromString<List<Course>>(it) }.getOrDefault(emptyList()) }
            ?: emptyList()

    private fun decodeNotes(p: Preferences): List<Note> =
        p[Keys.NOTES]?.let { runCatching { json.decodeFromString<List<Note>>(it) }.getOrDefault(emptyList()) }
            ?: emptyList()

    private fun decodeNotices(p: Preferences): List<ChaoxingNotice> =
        p[Keys.CX_NOTICES]?.let {
            runCatching { json.decodeFromString<List<ChaoxingNotice>>(it) }.getOrDefault(emptyList())
        } ?: emptyList()

    suspend fun saveQzxySessionEnc(enc: String) {
        secure.saveQzxySession(enc)
    }

    val qzxySavedPwdEnc: Flow<String> = secure.qzxySavedPwdEnc

    suspend fun saveQzxySavedPwdEnc(enc: String) {
        secure.saveQzxySavedPwd(enc)
    }

    suspend fun updateShowerConfig(transform: (ShowerConfig) -> ShowerConfig) {
        store.edit { p ->
            val current = p[Keys.SHOWER_CONFIG_JSON]?.let {
                runCatching { json.decodeFromString<ShowerConfig>(it) }.getOrNull()
            } ?: ShowerConfig()
            val updated = transform(current)
            p[Keys.SHOWER_CONFIG_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearShowerLocalData() {
        secure.saveQzxySession("")
        secure.saveQzxySavedPwd("")
        store.edit { p -> p.remove(Keys.SHOWER_CONFIG_JSON) }
    }

    suspend fun saveLeshuangCredEnc(enc: String) {
        secure.saveLeshuangCred(enc)
    }

    suspend fun updateLeshuangConfig(transform: (LeshuangConfig) -> LeshuangConfig) {
        store.edit { p ->
            val current = p[Keys.LESHUANG_CONFIG_JSON]?.let {
                runCatching { json.decodeFromString<LeshuangConfig>(it) }.getOrNull()
            } ?: LeshuangConfig()
            p[Keys.LESHUANG_CONFIG_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun clearLeshuangLocalData() {
        secure.saveLeshuangCred("")
        store.edit { p -> p.remove(Keys.LESHUANG_CONFIG_JSON) }
    }

    val onboardingCompleted: Flow<Boolean> = combine(
        store.data,
        courses
    ) { p, courseList ->
        val explicit = p[Keys.ONBOARDING_COMPLETED]
        if (explicit != null) {
            explicit
        } else {
            // 老用户升级免打扰：已导入课表或已配置教务/宿舍电费/洗浴即视为已完成初次配置
            courseList.isNotEmpty() ||
                !p[Keys.JW_USER].isNullOrBlank() ||
                !p[Keys.WHQ_ROOM_ID].isNullOrBlank() ||
                !p[Keys.SHOWER_CONFIG_JSON].isNullOrBlank()
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        store.edit { p -> p[Keys.ONBOARDING_COMPLETED] = completed }
    }

    val pickupCredsEnc: Flow<String> = secure.pickupCredsEnc

    suspend fun savePickupCredsEnc(enc: String) {
        secure.savePickupCreds(enc)
    }

    val reserveAuthEnc: Flow<String> = secure.reserveAuthEnc

    suspend fun saveReserveAuthEnc(enc: String) {
        secure.saveReserveAuth(enc)
    }

    val chargerAuthEnc: Flow<String> = secure.chargerAuthEnc

    suspend fun saveChargerAuthEnc(enc: String) {
        secure.saveChargerAuth(enc)
    }

    suspend fun saveWasherPlatform(platform: String) {
        store.edit { p -> p[Keys.WASHER_PLATFORM] = platform }
    }

    companion object {
        @Volatile
        private var INSTANCE: AppRepository? = null

        fun get(context: Context): AppRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppRepository(context.applicationContext).also { INSTANCE = it }
            }
    }
}
