package com.mju.campus.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mju.campus.data.AcademicProgress
import com.mju.campus.data.AppRepository
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Classroom
import com.mju.campus.data.ComprehensiveRecord
import com.mju.campus.data.Course
import com.mju.campus.data.CxCourse
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.CxWork
import com.mju.campus.data.DayOverride
import com.mju.campus.data.Exam
import com.mju.campus.data.Grade
import com.mju.campus.data.GradeDetail
import com.mju.campus.data.JwglConfig
import com.mju.campus.data.LessonOverride
import com.mju.campus.data.MjuBackup
import com.mju.campus.data.MjuShareCodec
import com.mju.campus.data.Note
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleTimePreset
import com.mju.campus.data.ScheduleTiming
import com.mju.campus.data.SecureStore
import com.mju.campus.data.SignTask
import com.mju.campus.data.StudentProfile
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.data.AppAppearanceConfig
import com.mju.campus.data.ai.AiSolverClient
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.data.WidgetStyleStore
import com.mju.campus.widget.WidgetRefresher
import com.mju.campus.data.charger.ChargerController
import com.mju.campus.data.chaoxing.ChaoxingClient
import com.mju.campus.data.chaoxing.ChaoxingLoginClient
import com.mju.campus.data.chaoxing.ChaoxingLoginResult
import com.mju.campus.data.chaoxing.ChaoxingStudyClient
import com.mju.campus.data.chaoxing.SavedChaoxingPassword
import com.mju.campus.data.chaoxing.SignClient
import com.mju.campus.data.jwglxt.ClassroomClient
import com.mju.campus.data.jwglxt.CourseFilterOption
import com.mju.campus.data.jwglxt.CourseOffer
import com.mju.campus.data.jwglxt.CourseScope
import com.mju.campus.data.jwglxt.CourseSection
import com.mju.campus.data.jwglxt.CourseSelectionClient
import com.mju.campus.data.jwglxt.CourseSelectionContext
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.data.jwglxt.JwglxtClient
import com.mju.campus.data.jwglxt.JwglxtStudyClient
import com.mju.campus.data.jwglxt.MjuCasClient
import com.mju.campus.data.jwglxt.TextbookClient
import com.mju.campus.data.jwglxt.TextbookItem
import com.mju.campus.data.jwglxt.TextbookPage
import com.mju.campus.data.jwglxt.SelectedCourse
import com.mju.campus.data.jwglxt.SelectionOutcome
import com.mju.campus.data.leshuang.LeshuangConfig
import com.mju.campus.data.leshuang.LeshuangController
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.data.reserve.ReserveController
import com.mju.campus.data.shower.ShowerConfig
import com.mju.campus.data.shower.ShowerController
import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterUser
import com.mju.campus.data.washer.WasherBalance
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherLoginResult
import com.mju.campus.data.whq.WhqConfig
import com.mju.campus.data.whq.WhqDayUsage
import com.mju.campus.data.whq.WhqElecClient
import com.mju.campus.data.whq.WhqQueryState
import com.mju.campus.data.whq.WhqRoom
import com.mju.campus.data.whq.WhqRoomCatalog
import com.mju.campus.notify.ClassReminders
import com.mju.campus.notify.NoteReminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = AppRepository.get(app)

    init {
        // 老版本把凭据存在主 DataStore 里，升级后搬到 mju_secure（幂等）
        viewModelScope.launch { runCatching { repo.migrateLegacyCredentials() } }
    }

    val courses = repo.courses.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val practiceCourses: StateFlow<List<PracticeCourse>> =
        repo.practiceCourses.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val selectedTerm: StateFlow<TermSpec> =
        repo.selectedTerm.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TermCalculator.autoTerm())
    val availableTerms: StateFlow<List<TermSpec>> =
        repo.availableTerms.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), listOf(TermCalculator.autoTerm()))
    val notes = repo.notes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val jwglConfig = repo.jwglConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JwglConfig())
    val cxNotices = repo.cxNotices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val cxCookie: StateFlow<String> = repo.cxCookie.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val signTasks: StateFlow<List<SignTask>> =
        repo.signTasks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxCourses: StateFlow<List<CxCourse>> =
        repo.cxCourses.stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxWorks: StateFlow<List<CxWork>> =
        repo.cxWorks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxExams: StateFlow<List<CxExam>> =
        repo.cxExams.stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxQuestions: StateFlow<List<CxQuestion>> =
        repo.cxQuestions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxStudyLastSync: StateFlow<Long> =
        repo.cxStudyLastSync.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    val grades: StateFlow<List<Grade>> = repo.grades.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val gradesLastSync: StateFlow<Long> = repo.gradesLastSync.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    val gradeStudentId: StateFlow<String> = repo.gradeStudentId.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val exams: StateFlow<List<Exam>> = repo.exams.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val examsLastSync: StateFlow<Long> = repo.examsLastSync.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    val studentProfile: StateFlow<StudentProfile> = repo.studentProfile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudentProfile())
    val gradeDetails: StateFlow<List<GradeDetail>> = repo.gradeDetails.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val academicProgress: StateFlow<AcademicProgress?> = repo.academicProgress.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val scheduleAdjustments: StateFlow<ScheduleAdjustments> = repo.scheduleAdjustments.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleAdjustments())
    val scheduleTiming: StateFlow<ScheduleTiming> = repo.scheduleTiming.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleTiming.mjuDefault())
    val schedulePresets: StateFlow<List<ScheduleTimePreset>> = repo.schedulePresets.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val canUndoTiming: StateFlow<Boolean> = repo.canUndoTiming.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val widgetStyleStore: StateFlow<WidgetStyleStore> =
        repo.widgetStyleStore.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WidgetStyleStore())

    val appearance: StateFlow<AppAppearanceConfig> =
        repo.appearance.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppAppearanceConfig())
    val aiConfig: StateFlow<AiSolverConfig> =
        repo.aiConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSolverConfig())
    val comprehensive: StateFlow<ComprehensiveRecord> =
        repo.comprehensive.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComprehensiveRecord())

    private val selectionClient by lazy { CourseSelectionClient() }
    private val textbookClient by lazy { TextbookClient() }
    val whqConfig: StateFlow<WhqConfig> =
        repo.whqConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WhqConfig())

    val waterConfig: StateFlow<WaterConfig> =
        repo.waterConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WaterConfig())

    val washerConfig: StateFlow<WasherConfig> =
        repo.washerConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WasherConfig())

    val washerTokenEnc: StateFlow<String> =
        repo.washerTokenEnc.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val showerConfig: StateFlow<ShowerConfig> =
        repo.showerConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShowerConfig())

    val showerController: ShowerController by lazy {
        ShowerController(getApplication(), repo, viewModelScope)
    }

    val leshuangConfig: StateFlow<LeshuangConfig> =
        repo.leshuangConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LeshuangConfig())

    val washerPlatform: StateFlow<String> =
        repo.washerPlatform.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "xiaoyi")

    val leshuangController: LeshuangController by lazy {
        LeshuangController(repo)
    }

    val pickupController: PickupController by lazy {
        PickupController(getApplication(), repo, viewModelScope)
    }

    val reserveController: ReserveController by lazy {
        ReserveController(repo, viewModelScope)
    }

    val chargerController: ChargerController by lazy {
        ChargerController(getApplication(), repo, viewModelScope)
    }

    /** null 表示 DataStore 尚未加载完成，避免闪现初次设置页 */
    val onboardingCompleted: StateFlow<Boolean?> =
        repo.onboardingCompleted.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun completeOnboarding() {
        viewModelScope.launch { repo.setOnboardingCompleted(true) }
    }

    fun resetOnboarding() {
        viewModelScope.launch { repo.setOnboardingCompleted(false) }
    }

    fun setWasherPlatform(platform: String) {
        viewModelScope.launch { repo.saveWasherPlatform(platform) }
    }

    private val _whqQuery = MutableStateFlow<WhqQueryState>(WhqQueryState.Idle)
    val whqQuery: StateFlow<WhqQueryState> = _whqQuery

    private val _whqDays = MutableStateFlow<List<WhqDayUsage>>(emptyList())
    val whqDays: StateFlow<List<WhqDayUsage>> = _whqDays

    fun saveCourse(course: Course) = viewModelScope.launch {
        repo.upsertCourse(course)
        // 手加/改课也要让桌面组件看见，否则它要等到 30 分钟后的系统刷新
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }
    fun deleteCourse(id: String) = viewModelScope.launch {
        repo.deleteCourse(id)
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }
    fun saveNote(note: Note) = viewModelScope.launch {
        repo.addNote(note)
        NoteReminders.reschedule(getApplication())
    }
    fun deleteNote(id: String) = viewModelScope.launch {
        repo.deleteNote(id)
        NoteReminders.reschedule(getApplication())
    }
    fun switchTerm(term: TermSpec) = viewModelScope.launch {
        repo.switchTerm(term)
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }
    fun saveSettings(s: AppSettings) = viewModelScope.launch {
        val prev = repo.settings.first()
        repo.saveSettings(s)
        // 开学日期 / 周数变了，「下一节课」也要跟着变
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
        // 后台检查课表的开关变了 → 重排/取消闹钟
        if (prev.autoCheckSchedule != s.autoCheckSchedule) {
            com.mju.campus.sync.ScheduleBackgroundSync.rescheduleIfEnabled(
                getApplication(),
                s.autoCheckSchedule
            )
        }
    }
    fun clearAll() = viewModelScope.launch {
        JwglSessionManager.invalidate()
        repo.clearAll()
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
        NoteReminders.reschedule(getApplication())
        com.mju.campus.notify.WasherReminders.cancel(getApplication())
        com.mju.campus.sync.ElectricityDailyCheck.cancel(getApplication())
    }

    // ---------------- 宿舍电费 ----------------

    fun saveWhqRoom(room: WhqRoom) = viewModelScope.launch {
        repo.saveWhqRoom(room)
        refreshWhqBalance()
    }

    fun saveBoundWaterAccount(user: WaterUser) = viewModelScope.launch {
        repo.saveBoundWaterAccount(user)
    }

    fun clearBoundWaterAccount() = viewModelScope.launch {
        repo.clearBoundWaterAccount()
    }

    // ---------------- 宿舍洗衣机 ----------------

    fun saveWasherSession(result: WasherLoginResult) = viewModelScope.launch {
        repo.saveWasherSession(result)
    }

    fun updateWasherSnapshot(device: WasherDevice?, balance: WasherBalance?) = viewModelScope.launch {
        repo.updateWasherSnapshot(device, balance)
    }

    fun clearWasherSession() = viewModelScope.launch {
        com.mju.campus.notify.WasherReminders.cancel(getApplication())
        repo.clearWasherSession()
    }

    fun saveWhqSettings(threshold: Double, dailyCheck: Boolean) = viewModelScope.launch {
        val prev = repo.whqConfig.first()
        repo.saveWhqSettings(threshold.coerceIn(1.0, 9999.0), dailyCheck)
        if (prev.dailyCheck != dailyCheck) {
            com.mju.campus.sync.ElectricityDailyCheck.rescheduleIfEnabled(getApplication(), dailyCheck)
        }
    }

    /**
     * 查一次余额（并顺带拉取最近 30 天日用量）。界面打开或切换房间后自动调用。
     * 接口已验证免登录免 Cookie，选定宿舍后即可直接请求。
     */
    fun refreshWhqBalance() = viewModelScope.launch {
        val config = repo.whqConfig.first()
        if (!config.hasRoom) {
            _whqDays.value = emptyList()
            _whqQuery.value = WhqQueryState.Idle
            return@launch
        }
        _whqQuery.value = WhqQueryState.Loading
        val configuredRoom = WhqRoom(
            areaId = config.areaId,
            areaName = config.areaName,
            buildingId = config.buildingId,
            buildingName = config.buildingName,
            roomId = config.roomId,
            roomName = config.roomName
        )
        // 兼容旧版本可能保存的错误 room_id：按楼栋名 + 房间名找回正确 ID。
        val room = WhqRoomCatalog.resolve(
            context = getApplication(),
            areaId = configuredRoom.areaId,
            buildingId = configuredRoom.buildingId,
            roomId = configuredRoom.roomId,
            buildingName = configuredRoom.buildingName,
            roomName = configuredRoom.roomName
        ) ?: configuredRoom
        if (room != configuredRoom) {
            repo.saveWhqRoom(room)
        }
        val outcome = withContext(Dispatchers.IO) {
            runCatching { WhqElecClient.query(room) }
        }
        outcome.fold(
            onSuccess = { reading ->
                repo.saveWhqReading(reading.balance, reading.checkedAt)
                _whqQuery.value = WhqQueryState.Success(reading)
                // 顺便拉取最近 30 天用量（失败不影响余额展示）
                val days = withContext(Dispatchers.IO) {
                    runCatching { WhqElecClient.queryDays(room) }.getOrDefault(emptyList())
                }
                _whqDays.value = days
            },
            onFailure = { error ->
                _whqQuery.value = WhqQueryState.Error(error.message ?: "查询失败")
            }
        )
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val semesters = repo.allCachedSchedules()
        val curCourses = repo.courses.first()
        val allNotes = repo.notes.first()
        MjuBackup.create(semesters, curCourses, allNotes).encode()
    }

    fun importBackupJson(raw: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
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
                com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
                ClassReminders.reschedule(getApplication())
                NoteReminders.reschedule(getApplication())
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
        viewModelScope.launch {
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
                com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
                ClassReminders.reschedule(getApplication())
                onDone(true, outcome.getOrThrow())
            } else {
                onDone(false, outcome.exceptionOrNull()?.message ?: "课表口令无效")
            }
        }
    }
    fun saveGradeStudentId(id: String) = viewModelScope.launch { repo.saveGradeStudentId(id) }
    fun saveComprehensive(record: ComprehensiveRecord) = viewModelScope.launch { repo.saveComprehensive(record) }
    fun markNoticeRead(id: String, read: Boolean = true) = viewModelScope.launch { repo.markNoticeRead(id, read) }
    fun markNoticeDone(id: String, done: Boolean = true) = viewModelScope.launch { repo.markNoticeDone(id, done) }
    fun markAllNoticesRead() = viewModelScope.launch { repo.markAllNoticesRead() }

    /** 手动录入一条成绩（学习通只给综合成绩、教务不提供绩点时用）。 */
    fun addManualGrade(grade: Grade) = viewModelScope.launch {
        val current = repo.grades.first()
        repo.replaceGrades(current + grade)
    }

    /**
     * 回到前台时按需自动同步课表（静默，不弹窗）。
     *
     * 只在同时满足三个条件时才真的联网：
     *  1. 有已保存的教务会话 Cookie（否则用户还没登录过，静默同步必然失败）；
     *  2. 距上次同步超过 [SyncPolicy.TTL_MS]（12 小时）；
     *  3. 距上次尝试超过 [SyncPolicy.MIN_GAP_MS]（3 分钟，防连点/防循环）。
     *
     * 失败**不打扰用户**：会话过期是常态，等用户自己进教务页时会看到明确的重新登录提示。
     * 这里刷新的目的是"让课表慢慢变新"，不是"替用户处理错误"。
     *
     * ⚠️ 不能读 `jwglConfig.value`：那个 StateFlow 是 `WhileSubscribed` 的，
     * 没人订阅时 value 永远是初始空值，读它会得出"没登录过"的错误结论。
     * 必须直接 `repo.jwglConfig.first()` 取一次真实值。
     */
    fun autoSyncIfStale() {
        if (autoSyncInFlight) return
        autoSyncInFlight = true

        viewModelScope.launch {
            try {
                val config = repo.jwglConfig.first()
                if (config.cookieEnc.isBlank()) return@launch
                if (!SyncPolicy.shouldAutoSync(config.lastSync)) return@launch

                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val cookie = SecureStore.decrypt(config.cookieEnc)
                        var activeCookie = cookie
                        var fetched = if (cookie.isBlank()) {
                            null
                        } else {
                            runCatching {
                                val res = JwglxtClient().fetchScheduleWithSession(cookie, config.xnm, config.xqm)
                                if (res.cookie.isNotBlank()) activeCookie = res.cookie
                                res
                            }.getOrNull()
                        }

                        // 会话过期 → 走单飞管理器续期（带 Mutex + 60s 冷却）
                        if ((fetched == null || (fetched.courses.isEmpty() && fetched.practiceCourses.isEmpty())) &&
                            config.passwordEnc.isNotBlank()
                        ) {
                            val fresh = JwglSessionManager.ensureCookie(repo, forceRefresh = true)
                            if (!fresh.isNullOrBlank()) {
                                val res = JwglxtClient().fetchScheduleWithSession(fresh, config.xnm, config.xqm)
                                activeCookie = res.cookie.ifBlank { fresh }
                                fetched = res
                            }
                        }

                        if (fetched == null || (fetched.courses.isEmpty() && fetched.practiceCourses.isEmpty())) {
                            0
                        } else {
                            val warmed = runCatching {
                                ClassroomClient().warmUpSessionWithCookie(activeCookie, config.xnm, config.xqm)
                            }.getOrDefault("")
                            val finalCookie = warmed.ifBlank { activeCookie }
                            if (finalCookie.isNotBlank()) {
                                repo.saveJwglCookie(SecureStore.encrypt(finalCookie), config.xnm, config.xqm)
                            }
                            repo.replaceSyncedSchedule(
                                list = fetched.courses,
                                practiceCourses = fetched.practiceCourses,
                                xnm = config.xnm,
                                xqm = config.xqm
                            )
                            repo.markJwglSynced()
                            fetched.courses.size
                        }
                    }.getOrDefault(0)
                }
                if (result > 0) {
                    com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
                    ClassReminders.reschedule(getApplication())
                }
            } finally {
                autoSyncInFlight = false
            }
        }
    }

    @Volatile
    private var autoSyncInFlight = false

    /**
     * 教务登录 + 拉课表 + 入库（纯 HTTP，不开 WebView）。
     *
     * 登录走的是**统一身份认证（CAS）**，不是正方本地密码：
     * 闽江的教务入口 `jwgl/sso/zfiotlogin` 会 302 到 authserver，
     * 本地密码登录基本已经不通了。
     *
     * 失败时区分两类：
     *  - 业务失败（密码错、账号锁定）→ 直接告诉用户，不要开 WebView 让人再试一遍；
     *  - 协议失败（需要验证码、页面结构变了）→ 回 [needWebView] = true，
     *    由界面自动拉起网页登录兜底。这是刻意保留的第二条路。
     *
     * @param onDone (success, message, needWebView)
     */
    fun loginAndSync(
        user: String,
        pwd: String,
        xnm: String,
        xqm: String,
        rememberPassword: Boolean = false,
        onDone: (Boolean, String, Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val cookie = MjuCasClient().login(user, pwd)
                    val fetched = JwglxtClient().fetchScheduleWithSession(cookie, xnm, xqm)
                    val activeCookie = fetched.cookie.ifBlank { cookie }
                    if (fetched.courses.isEmpty() && fetched.practiceCourses.isEmpty()) {
                        repo.saveJwglCookie(SecureStore.encrypt(activeCookie), xnm, xqm)
                        Triple(false, "登录成功，但课表为空：请确认学年/学期（$xnm / $xqm），或该学期课表尚未发布", false)
                    } else {
                        repo.replaceSyncedSchedule(
                            list = fetched.courses,
                            practiceCourses = fetched.practiceCourses,
                            xnm = xnm,
                            xqm = xqm
                        )
                        // 默认不存密码：只留会话票据。用户显式勾选"记住密码"才加密保存。
                        repo.saveJwglAccount(
                            user = user,
                            passwordEnc = SecureStore.encrypt(pwd),
                            xnm = xnm,
                            xqm = xqm,
                            rememberPassword = rememberPassword
                        )
                        // 顺手把空闲教室的会话也预热好，并回写刷新后的最新 JSESSIONID。
                        // 用户第一次打开「空闲教室」就能直接出结果，不用再点一次网页版。
                        val warmed = runCatching {
                            ClassroomClient().warmUpSessionWithCookie(activeCookie, xnm, xqm)
                        }.getOrDefault("")
                        val finalCookie = warmed.ifBlank { activeCookie }
                        JwglSessionManager.invalidate()
                        repo.saveJwglCookie(SecureStore.encrypt(finalCookie), xnm, xqm)
                        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
                        ClassReminders.reschedule(getApplication())
                        syncStudentProfileSilent(finalCookie, user)
                        Triple(true, "同步成功，导入 ${fetched.courses.size} 门课程", false)
                    }
                } catch (e: MjuCasClient.CasException) {
                    // 需要验证码 / 协议对不上 → 让界面切到后台 WebView 自动登录 / 网页兜底
                    val fallback = e.reason == MjuCasClient.Reason.CAPTCHA_REQUIRED ||
                        e.reason == MjuCasClient.Reason.PROTOCOL_CHANGED ||
                        e.reason == MjuCasClient.Reason.UNKNOWN
                    Triple(false, e.message ?: "登录失败", fallback)
                } catch (e: Exception) {
                    // 课表接口报“未完全登录 / 未返回 JSON”等异常也允许自动切到隐藏 WebView 兜底
                    Triple(false, e.message ?: "同步失败", true)
                }
            }
            onDone(result.first, result.second, result.third)
        }
    }

    /** 静默 WebView 一键登录成功后保存账号设置（同样只在勾选记住密码时保存加密密码）。 */
    fun saveJwglCredentials(
        user: String,
        pwd: String,
        xnm: String,
        xqm: String,
        rememberPassword: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveJwglAccount(
                user = user,
                passwordEnc = SecureStore.encrypt(pwd),
                xnm = xnm,
                xqm = xqm,
                rememberPassword = rememberPassword
            )
        }
    }

    /**
     * ⚠️ 已删除「正方本地密码登录」路径。
     *
     * 闽江的教务**没有独立密码**：`jwgl/sso/zfiotlogin` 一律 302 到
     * `authserver.mju.edu.cn`（统一身份认证）。所谓"教务密码"其实就是学校主密码，
     * 学生没有第二套凭据，也不该为了某个第三方 App 去改。
     *
     * 所以这里只保留两条真正的路：
     *  1. [loginAndSync]：纯 HTTP 复刻统一身份认证（不走 WebView）；
     *  2. [syncWithCookie]：WebView 里用户自己登录，我们只拿会话票据。
     */

    /** SSO/网页登录拿到 jwgl 会话 Cookie 后，用它拉课表并入库。 */
    fun syncWithCookie(rawCookie: String, xnm: String, xqm: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val client = JwglxtClient()
                    val fetched = client.fetchScheduleAutoWithSession(rawCookie, xnm, xqm)
                    val activeCookie = fetched.cookie.ifBlank { rawCookie }
                    if (fetched.courses.isEmpty() && fetched.practiceCourses.isEmpty()) {
                        false to "已登录，但课表为空：请确认学年/学期（$xnm/$xqm），或该学期确无课"
                    } else {
                        val resolvedXnm = fetched.xnm.ifBlank { xnm }
                        val resolvedXqm = fetched.xqm.ifBlank { xqm }
                        repo.replaceSyncedSchedule(
                            list = fetched.courses,
                            practiceCourses = fetched.practiceCourses,
                            xnm = resolvedXnm,
                            xqm = resolvedXqm
                        )
                        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
                        ClassReminders.reschedule(getApplication())
                        val warmed = runCatching {
                            ClassroomClient().warmUpSessionWithCookie(activeCookie, resolvedXnm, resolvedXqm)
                        }.getOrDefault("")
                        val finalCookie = warmed.ifBlank { activeCookie }
                        JwglSessionManager.invalidate()
                        repo.saveJwglCookie(SecureStore.encrypt(finalCookie), resolvedXnm, resolvedXqm)
                        syncStudentProfileSilent(finalCookie)
                        true to "同步成功，导入 ${fetched.courses.size} 个课块"
                    }
                } catch (e: Exception) {
                    false to (e.message ?: "同步失败")
                }
            }
            onDone(result.first, result.second)
        }
    }

    /**
     * SSO 登录后带回的课表 JSON（WebView 同源取到），直接解析入库，不再二次请求。
     * courseJson 为空时退回用 Cookie 拉取。
     */
    fun syncWithCookie(
        rawCookie: String,
        courseJson: String,
        xnm: String,
        xqm: String,
        onDone: (Boolean, String) -> Unit
    ) {
        if (courseJson.isBlank()) {
            syncWithCookie(rawCookie, xnm, xqm, onDone)
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val client = JwglxtClient()
                    val parsed = client.parseScheduleJson(courseJson)
                    if (parsed.courses.isEmpty() && parsed.practiceCourses.isEmpty()) {
                        false to "课表 JSON 已取到但解析为空，请把日志发我"
                    } else {
                        val resolvedXnm = parsed.xnm.ifBlank { xnm }
                        val resolvedXqm = parsed.xqm.ifBlank { xqm }
                        repo.replaceSyncedSchedule(
                            list = parsed.courses,
                            practiceCourses = parsed.practiceCourses,
                            xnm = resolvedXnm,
                            xqm = resolvedXqm
                        )
                        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
                        ClassReminders.reschedule(getApplication())
                        if (rawCookie.isNotBlank()) {
                            // WebView 同步完课表后也立即在后台预热空闲教室菜单，避免第一次查空教室要手动开网页
                            val warmed = runCatching {
                                ClassroomClient().warmUpSessionWithCookie(rawCookie, resolvedXnm, resolvedXqm)
                            }.getOrDefault("")
                            val finalCookie = warmed.ifBlank { rawCookie }
                            JwglSessionManager.invalidate()
                            repo.saveJwglCookie(SecureStore.encrypt(finalCookie), resolvedXnm, resolvedXqm)
                            syncStudentProfileSilent(finalCookie)
                        }
                        true to "同步成功，导入 ${parsed.courses.size} 个课块"
                    }
                } catch (e: Exception) {
                    false to (e.message ?: "课表解析失败")
                }
            }
            onDone(result.first, result.second)
        }
    }

    /** 学习通：用 WebView 登录拿到的 Cookie 拉通知/作业/签到/考试，入库。 */
    fun syncChaoxing(cookie: String, year: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val list = ChaoxingClient().fetchNotices(cookie, year)
                    if (list.isEmpty()) {
                        false to "未获取到通知（可能筛选年度无记录）"
                    } else {
                        repo.replaceCxNotices(list)
                        repo.saveCxCookie(SecureStore.encrypt(cookie))
                        true to "同步成功，共 ${list.size} 条通知"
                    }
                } catch (e: Exception) {
                    false to (e.message ?: "同步失败")
                }
            }
            onDone(result.first, result.second)
        }
    }

    /** 成绩：用已保存的教务会话 Cookie 拉取成绩并入库。allTerms=true 时拉取近 4 年。 */
    fun syncGrades(xnm: String, xqm: String, studentId: String, allTerms: Boolean, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val client = JwglxtClient()
                    val studyClient = JwglxtStudyClient()
                    val sid = studentId.trim()
                    val list = JwglSessionManager.withReadCookie(repo) { cookie ->
                        if (allTerms) client.fetchGradesAuto(cookie, xnm, xqm, sid)
                        else client.fetchGrades(cookie, xnm, xqm, sid)
                    }
                    if (list.isEmpty()) {
                        false to "未查询到成绩：可能成绩尚未发布，或接口需要填写学号"
                    } else {
                        repo.replaceGrades(list)
                        if (sid.isNotBlank()) repo.saveGradeStudentId(sid)
                        // 静默附带同步分项成绩（学校未开放时返回空，不影响主流程）
                        runCatching {
                            val cookie = JwglSessionManager.ensureCookie(repo).orEmpty()
                            if (cookie.isNotBlank()) {
                                val details = if (allTerms) {
                                    list.map { it.xnm to it.xqm }
                                        .filter { it.first.isNotBlank() && it.second.isNotBlank() }
                                        .distinct()
                                        .take(6)
                                        .flatMap { (xn, xq) ->
                                            runCatching { studyClient.fetchGradeDetails(cookie, xn, xq, sid) }.getOrDefault(emptyList())
                                        }
                                } else {
                                    studyClient.fetchGradeDetails(cookie, xnm, xqm, sid)
                                }
                                if (details.isNotEmpty()) repo.replaceGradeDetails(details)
                            }
                        }
                        true to "同步成功，共 ${list.size} 条成绩"
                    }
                } catch (e: Exception) {
                    false to (e.message ?: "同步失败")
                }
            }
            onDone(result.first, result.second)
        }
    }

    /** 考试安排同步（P0 只读） */
    fun syncExams(xnm: String, xqm: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val config = repo.jwglConfig.first()
                    val sid = repo.gradeStudentId.first().ifBlank { config.username }
                    val xn = xnm.ifBlank { config.xnm }
                    val xq = xqm.ifBlank { config.xqm }
                    val list = JwglSessionManager.withReadCookie(repo) { cookie ->
                        JwglxtStudyClient().fetchExams(cookie, xn, xq, sid)
                    }
                    repo.replaceExams(list)
                    if (list.isEmpty()) "该学期暂无考试安排"
                    else "已同步 ${list.size} 场考试"
                }
            }
            result.fold(
                onSuccess = { msg -> onDone(true, msg) },
                onFailure = { e -> onDone(false, e.message ?: "查询考试安排失败") }
            )
        }
    }

    /** 学业完成情况同步（P1 只读） */
    fun syncAcademicProgress(onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val config = repo.jwglConfig.first()
                    val sid = repo.gradeStudentId.first().ifBlank { config.username }
                    val progress = JwglSessionManager.withReadCookie(repo) { cookie ->
                        JwglxtStudyClient().fetchAcademicProgress(cookie, sid)
                    }
                    if (progress == null) {
                        false to "学校暂未返回学业完成情况"
                    } else {
                        repo.saveAcademicProgress(progress)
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

    /** 静默拉取个人学籍信息（失败不打扰用户） */
    private fun syncStudentProfileSilent(cookie: String, fallbackId: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val sid = fallbackId.ifBlank { repo.jwglConfig.first().username }
                val profile = JwglxtStudyClient().fetchStudentProfile(cookie, sid) ?: return@runCatching
                repo.saveStudentProfile(profile)
            }
        }
    }

    /** 调课 / 停课操作 */
    fun saveDayOverride(override: DayOverride) = viewModelScope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.withDay(override))
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }

    fun removeDayOverride(date: String) = viewModelScope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.removeDay(date))
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }

    fun saveLessonOverride(override: LessonOverride) = viewModelScope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.withLesson(override))
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }

    fun removeLessonOverride(courseId: String, date: String) = viewModelScope.launch {
        val current = repo.scheduleAdjustments.first()
        repo.saveScheduleAdjustments(current.removeLesson(courseId, date))
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
    }

    /** 作息预设与编辑 */
    fun applyScheduleTiming(timing: ScheduleTiming, onDone: ((Boolean, String) -> Unit)? = null) = viewModelScope.launch {
        val err = timing.validate(requireComplete = false)
        if (err != null) {
            onDone?.invoke(false, err)
            return@launch
        }
        repo.saveTermScheduleTiming(timing, recordUndo = true)
        com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
        ClassReminders.reschedule(getApplication())
        onDone?.invoke(true, "已应用到当前学期")
    }

    fun undoScheduleTiming(onDone: ((Boolean, String) -> Unit)? = null) = viewModelScope.launch {
        val restored = repo.undoTermScheduleTiming()
        if (restored) {
            com.mju.campus.widget.WidgetRefresher.refresh(getApplication())
            ClassReminders.reschedule(getApplication())
            onDone?.invoke(true, "已撤回上次作息更改")
        } else {
            onDone?.invoke(false, "没有可撤回的记录")
        }
    }

    fun saveSchedulePreset(name: String, timing: ScheduleTiming, onDone: (Boolean, String) -> Unit) = viewModelScope.launch {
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

    fun deleteSchedulePreset(id: String) = viewModelScope.launch {
        val current = repo.schedulePresets.first()
        repo.saveSchedulePresets(current.filterNot { it.id == id })
    }

    /** 自主选课（P2） */
    fun loadSelectionContext(onDone: (Boolean, CourseSelectionContext?, String) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val config = repo.jwglConfig.first()
                    val sid = repo.gradeStudentId.first().ifBlank { config.username }
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.loadContext(cookie, sid)
                    }
                }
            }
            res.fold(
                onSuccess = { ctx -> onDone(true, ctx, ctx.message) },
                onFailure = { e -> onDone(false, null, e.message ?: "加载选课状态失败") }
            )
        }
    }

    fun listSelectionOffers(
        scope: CourseScope,
        keyword: String,
        filters: Map<String, String> = emptyMap(),
        onDone: (Boolean, List<CourseOffer>, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.listAllOffers(cookie, scope, keyword, filters)
                    }
                }
            }
            res.fold(
                onSuccess = { list -> onDone(true, list, "") },
                onFailure = { e -> onDone(false, emptyList(), e.message ?: "加载可选课程失败") }
            )
        }
    }

    /** 选课筛选下拉项：开课学院 / 年级 / 学院 / 有无余量。 */
    fun loadSelectionFilters(onDone: (Boolean, Map<String, List<CourseFilterOption>>, String) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.loadFilterOptions(cookie)
                    }
                }
            }
            res.fold(
                onSuccess = { map -> onDone(true, map, "") },
                onFailure = { e -> onDone(false, emptyMap(), e.message ?: "加载筛选项失败") }
            )
        }
    }

    /** 教材预订：按学年学期拉列表。 */
    fun loadTextbooks(
        xnm: String,
        xqm: String,
        keyword: String,
        onDone: (Boolean, TextbookPage, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        // 纯数字/字母当课程号查 kch，其余当教材名查 jcmc，
                        // 避免一个关键词同时套两个字段导致查不到
                        val isCode = keyword.matches(Regex("[A-Za-z0-9]{4,}"))
                        textbookClient.load(
                            cookie,
                            xnm,
                            xqm,
                            courseKeyword = if (isCode) keyword else "",
                            bookKeyword = if (isCode) "" else keyword
                        )
                    }
                }
            }
            res.fold(
                onSuccess = { page -> onDone(true, page, "") },
                onFailure = { e -> onDone(false, TextbookPage(emptyList(), 0), e.message ?: "加载教材失败") }
            )
        }
    }

    fun bookTextbook(item: TextbookItem, onDone: (SelectionOutcome) -> Unit) {
        viewModelScope.launch {
            val out = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        textbookClient.book(cookie, item, confirmed = true)
                    }
                }.getOrElse { e -> SelectionOutcome(false, true, "网络异常，结果未知：${e.message.orEmpty()}") }
            }
            onDone(out)
        }
    }

    fun unbookTextbook(item: TextbookItem, onDone: (SelectionOutcome) -> Unit) {
        viewModelScope.launch {
            val out = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        textbookClient.unbook(cookie, item, confirmed = true)
                    }
                }.getOrElse { e -> SelectionOutcome(false, true, "网络异常，结果未知：${e.message.orEmpty()}") }
            }
            onDone(out)
        }
    }

    fun listSelectionSections(offer: CourseOffer, onDone: (Boolean, List<CourseSection>, String) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.listSections(cookie, offer)
                    }
                }
            }
            res.fold(
                onSuccess = { list -> onDone(true, list, "") },
                onFailure = { e -> onDone(false, emptyList(), e.message ?: "加载教学班失败") }
            )
        }
    }

    fun listSelectedCourses(context: CourseSelectionContext, onDone: (Boolean, List<SelectedCourse>, String) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    JwglSessionManager.withReadCookie(repo) { cookie ->
                        selectionClient.listSelected(cookie, context)
                    }
                }
            }
            res.fold(
                onSuccess = { list -> onDone(true, list, "") },
                onFailure = { e -> onDone(false, emptyList(), e.message ?: "加载已选课程失败") }
            )
        }
    }

    fun submitSelectCourse(offer: CourseOffer, section: CourseSection, confirmed: Boolean, onDone: (SelectionOutcome) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val cookie = JwglSessionManager.ensureCookie(repo)
                if (cookie.isNullOrBlank()) {
                    SelectionOutcome(false, false, "没有有效教务会话，请先重新登录")
                } else {
                    selectionClient.selectCourse(cookie, offer, section, confirmed)
                }
            }
            onDone(outcome)
        }
    }

    fun submitDropCourse(course: SelectedCourse, confirmed: Boolean, onDone: (SelectionOutcome) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val cookie = JwglSessionManager.ensureCookie(repo)
                if (cookie.isNullOrBlank()) {
                    SelectionOutcome(false, false, "没有有效教务会话，请先重新登录")
                } else {
                    selectionClient.dropCourse(cookie, course, confirmed)
                }
            }
            onDone(outcome)
        }
    }

    /** 回写网页模式 / 静默 WebView 查询刷新后的教务会话 Cookie，避免下次再过期。 */
    fun saveRefreshedJwglCookie(rawCookie: String, xnm: String = "", xqm: String = "") {
        val c = rawCookie.trim()
        if (c.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val config = repo.jwglConfig.first()
            JwglSessionManager.invalidate()
            repo.saveJwglCookie(
                SecureStore.encrypt(c),
                xnm.ifBlank { config.xnm },
                xqm.ifBlank { config.xqm }
            )
            syncStudentProfileSilent(c)
        }
    }

    /** 异步读取已解密的教务 Cookie，供空闲教室静默兜底注入 WebView 使用。 */
    fun getSavedJwglCookie(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val c = withContext(Dispatchers.IO) {
                val config = repo.jwglConfig.first()
                runCatching { SecureStore.decrypt(config.cookieEnc) }.getOrDefault("")
            }
            onReady(c)
        }
    }

    /** 空闲教室查询：用已保存的教务会话 Cookie 调用 cdjy 接口（通过单飞管理器自动续期）。 */
    fun queryClassrooms(
        year: String,
        term: String,
        weeks: Set<Int>,
        periods: Set<Int>,
        dayOfWeek: Int,
        keyword: String,
        minSeats: Int,
        buildingId: String = "",
        categoryId: String = "",
        onDone: (Boolean, String, List<Classroom>) -> Unit
    ) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val config = repo.jwglConfig.first()
                    val y = year.ifBlank { config.xnm }
                    val t = term.ifBlank { config.xqm }
                    val cc = ClassroomClient()
                    val (resList, refreshedCookie) = JwglSessionManager.withReadCookie(repo) { cookie ->
                        cc.queryWithSession(
                            cookie = cookie,
                            year = y,
                            term = t,
                            weeks = weeks,
                            periods = periods,
                            dayOfWeek = dayOfWeek,
                            keyword = keyword,
                            minSeats = minSeats,
                            buildingId = buildingId,
                            categoryId = categoryId
                        )
                    }
                    if (refreshedCookie.isNotBlank()) {
                        repo.saveJwglCookie(SecureStore.encrypt(refreshedCookie), y, t)
                    }
                    resList
                }
            }
            val list = outcome.getOrNull()
            if (list == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "查询失败", emptyList())
            } else if (list.isEmpty()) {
                onDone(false, "该时段没有空闲教室，换个周次 / 节次试试", emptyList())
            } else {
                onDone(true, "共 ${list.size} 间空闲教室", list)
            }
        }
    }

    /** 拉取空闲教室的楼栋字典，用于界面筛选。 */
    fun loadClassroomBuildings(onDone: (List<Pair<String, String>>) -> Unit) {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    val cc = ClassroomClient()
                    val cookie = JwglSessionManager.ensureCookie(repo) ?: return@runCatching emptyList()
                    val fetched = cc.fetchBuildings(cookie)
                    if (fetched.isNotEmpty()) fetched
                    else {
                        val fresh = JwglSessionManager.ensureCookie(repo, forceRefresh = true)
                        if (!fresh.isNullOrBlank()) cc.fetchBuildings(fresh) else emptyList()
                    }
                }.getOrDefault(emptyList())
            }
            onDone(list)
        }
    }

    /** 学习通原生直连登录（AES-128-CBC 协议），成功后保存加密会话与可选记住密码。 */
    fun loginChaoxingNative(
        phone: String,
        password: String,
        rememberPassword: Boolean,
        onDone: (ok: Boolean, msg: String, cookie: String?, suggestWeb: Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                ChaoxingLoginClient().login(phone, password)
            }
            when (res) {
                is ChaoxingLoginResult.Success -> {
                    withContext(Dispatchers.IO) {
                        repo.saveCxCookie(SecureStore.encrypt(res.cookie))
                        if (rememberPassword) {
                            val raw = kotlinx.serialization.json.Json.encodeToString(
                                SavedChaoxingPassword.serializer(),
                                SavedChaoxingPassword(res.phone, password)
                            )
                            repo.saveCxSavedPwdEnc(SecureStore.encrypt(raw))
                        } else {
                            repo.saveCxSavedPwdEnc("")
                        }
                    }
                    onDone(true, "学习通登录成功", res.cookie, false)
                }
                is ChaoxingLoginResult.Failure -> {
                    onDone(false, res.message, null, res.suggestWebFallback)
                }
            }
        }
    }

    /** 读取本机加密记住的学习通账号密码（用于原生登录弹窗自动回填）。 */
    suspend fun loadSavedChaoxingLogin(): SavedChaoxingPassword? = withContext(Dispatchers.IO) {
        runCatching {
            val enc = repo.cxSavedPwdEnc.first()
            if (enc.isBlank()) return@runCatching null
            val raw = SecureStore.decrypt(enc)
            if (raw.isBlank()) return@runCatching null
            kotlinx.serialization.json.Json.decodeFromString(SavedChaoxingPassword.serializer(), raw)
        }.getOrNull()
    }

    /** 学习通签到：拉取待签到活动列表并入库。 */
    fun syncSignTasks(onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = repo.cxCookie.first()
                    val cookie = SecureStore.decrypt(enc)
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    SignClient().fetchSignTasks(cookie)
                }
            }
            val list = outcome.getOrNull()
            if (list == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "拉取签到列表失败")
            } else {
                repo.replaceSignTasks(list)
                val pending = list.count { it.state == 0 }
                onDone(true, "共 ${list.size} 个签到活动，其中 $pending 个待签到")
            }
        }
    }

    /** 把 WebView 取回的签到 JSON 解析入库。 */
    fun replaceSignTasks(list: List<SignTask>) {
        viewModelScope.launch { repo.replaceSignTasks(list) }
    }

    /** 执行普通签到 / 签到码签到。 */
    fun doSign(activeId: String, courseId: String, classId: String, signCode: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = repo.cxCookie.first()
                    val cookie = SecureStore.decrypt(enc)
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    SignClient().doSign(cookie, activeId, courseId, classId, signCode)
                }
            }
            val ok = result.getOrNull() == true
            if (ok) {
                // 本地状态改成已签到
                val tasks = repo.signTasks.first().map {
                    if (it.activeId == activeId) it.copy(state = 1) else it
                }
                repo.replaceSignTasks(tasks)
                onDone(true, "签到成功")
            } else {
                onDone(false, result.exceptionOrNull()?.message ?: "签到失败：可能需要定位 / 手势 / 扫码，请用网页版完成")
            }
        }
    }

    /**
     * 定位签到：把真实经纬度直传 `stuSignajax`。
     *
     * 老师若额外开了拍照 / 人脸二次校验，接口会返回失败，这时上层会退化成
     * 打开该活动自带的 url（WebView 里相机可用），不会卡在这里。
     */
    fun signWithLocation(
        task: SignTask,
        latitude: Double,
        longitude: Double,
        address: String,
        onDone: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    SignClient().doSign(
                        cookie = cookie,
                        activeId = task.activeId,
                        courseId = task.courseId,
                        classId = task.classId,
                        signCode = "",
                        latitude = latitude,
                        longitude = longitude,
                        address = address,
                        enc = task.enc
                    )
                }
            }
            val ok = result.getOrNull() == true
            if (ok) {
                val tasks = repo.signTasks.first().map { if (it.activeId == task.activeId) it.copy(state = 1) else it }
                repo.replaceSignTasks(tasks)
                onDone(true, "定位签到成功")
            } else {
                onDone(false, result.exceptionOrNull()?.message ?: "定位签到被拒：可能需要拍照/人脸，已为你打开网页版")
            }
        }
    }

    /** 扫码签到的提交地址（由 WebView 带着会话打开）。 */
    fun qrSignUrl(scanned: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val url = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话")
                    SignClient().qrSignUrl(cookie, scanned)
                }.getOrNull()
            }
            onDone(url)
        }
    }

    /**
     * 课程 / 作业 / 考试全量同步。
     *
     * 课程列表 → 每门课拿令牌 → 作业 + 考试。四门一批并发，
     * 全局 client 已经按主机 300ms 节流，这里只控制并发度。
     */
    fun syncChaoxingStudy(onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    val client = ChaoxingStudyClient()
                    val courses = client.fetchCourses(cookie)
                    if (courses.isEmpty()) error("没有拉到课程，可能会话已失效")
                    val works = java.util.Collections.synchronizedList(ArrayList<CxWork>())
                    val exams = java.util.Collections.synchronizedList(ArrayList<CxExam>())
                    coroutineScope {
                        courses.chunked(4).forEach { group ->
                            group.map { c ->
                                async(Dispatchers.IO) {
                                    runCatching {
                                        val token = client.fetchToken(cookie, c)
                                        works.addAll(client.fetchWorks(cookie, c, token))
                                        exams.addAll(client.fetchExams(cookie, c, token))
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                    val nameById = courses.associate { it.courseId to it.name }
                    val centerExams = runCatching { client.fetchExamCenter(cookie) }
                        .getOrDefault(emptyList())
                        .map { e ->
                            e.copy(courseName = e.courseName.ifBlank { nameById[e.courseId].orEmpty() })
                        }
                    repo.replaceCxStudy(
                        courses,
                        works.toList(),
                        // 课程页里的考试 + 考试中心的全量考试（含已结束、跨课程）
                        (exams.toList() + centerExams)
                            .distinctBy { "${it.courseId}|${it.title}|${it.timeText}" }
                    )
                    Triple(courses.size, works.size, exams.size)
                }
            }
            val t = outcome.getOrNull()
            if (t == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "同步失败")
            } else {
                val pending = repo.cxWorks.first().count { !it.done }
                onDone(true, "${t.first} 门课 · 作业 ${t.second} 条（未完成 $pending）· 考试 ${t.third} 条")
            }
        }
    }

    /**
     * 错题本：按「答卷」收题。
     *
     * 之前的实现只调官方错题集（`wrong-collection`），那个接口给的是题库视角的题，
     * 不告诉你来自哪次作业/考试，而且经常不同步测验。
     * 现在改成扫所有已批作业 + 已结束考试，逐份拉 `reVersionPaperMarkContentNew`，
     * 只留答错的题，并带上「哪门课 / 哪次作业或考试 / 第几题 / 分值」。
     */
    fun syncWrongBook(onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    val client = ChaoxingStudyClient()
                    val courses = repo.cxCourses.first()
                    val works = repo.cxWorks.first()
                    val exams = repo.cxExams.first()
                    val papers = ArrayList<PaperRef>()
                    val seenPaperUrls = HashSet<String>()

                    // 1. 作业答卷：不再因为列表 URL 缺 answerId 就直接跳过，允许对已完成/已过期作业跟随 302 补拿答卷
                    for (w in works) {
                        if (w.url.isBlank()) continue
                        val hasDirectId = queryOf(w.url, "answerId").isNotBlank() ||
                            queryOf(w.url, "id").isNotBlank() ||
                            w.url.contains("/work/view", ignoreCase = true)
                        if (!hasDirectId && !w.done && w.state != 3) continue
                        val course = CxCourse(w.courseId, w.classId, w.cpi, w.courseName)
                        val resolvedUrl = client.resolveWorkPaperUrl(cookie, w.url)
                        if (resolvedUrl.isBlank() || !seenPaperUrls.add(resolvedUrl)) continue
                        papers.add(PaperRef(course, resolvedUrl, w.title, "work", w.deadline))
                    }

                    // 2. 考试答卷：按课程取本课 openc，跟随 transfer 落地页拿真 examAnswerId
                    val opencByCourse = HashMap<String, String>()
                    for (e in exams) {
                        if (e.url.isBlank()) continue
                        val openc = opencByCourse.getOrPut(e.courseId) {
                            runCatching {
                                client.fetchToken(
                                    cookie,
                                    CxCourse(e.courseId, e.classId, e.cpi, e.courseName)
                                ).openc
                            }.getOrDefault("")
                        }
                        val paperUrl = client.resolveExamPaperUrl(cookie, e.url, openc) ?: continue
                        if (!seenPaperUrls.add(paperUrl)) continue
                        val course = CxCourse(e.courseId, e.classId, e.cpi, e.courseName)
                        papers.add(PaperRef(course, paperUrl, e.title, "exam", e.timeText))
                    }

                    // 3. 官方错题集：补齐未在作业/考试列表中出现的章节测验与课程错题
                    val officialCourses = LinkedHashMap<String, CxCourse>().apply {
                        courses.forEach { put(it.key, it) }
                        works.forEach { w ->
                            val c = CxCourse(w.courseId, w.classId, w.cpi, w.courseName)
                            if (c.courseId.isNotBlank() && c.classId.isNotBlank()) putIfAbsent(c.key, c)
                        }
                        exams.forEach { e ->
                            val c = CxCourse(e.courseId, e.classId, e.cpi, e.courseName)
                            if (c.courseId.isNotBlank() && c.classId.isNotBlank()) putIfAbsent(c.key, c)
                        }
                    }.values.toList()

                    if (papers.isEmpty() && officialCourses.isEmpty()) {
                        error("没有可复盘的课程、作业或考试：先点「同步」拉一次课程，再收错题")
                    }

                    val paperAcc = java.util.Collections.synchronizedList(ArrayList<CxQuestion>())
                    val officialAcc = java.util.Collections.synchronizedList(ArrayList<CxQuestion>())
                    val total = java.util.concurrent.atomic.AtomicInteger(0)
                    val failed = java.util.concurrent.atomic.AtomicInteger(0)
                    val dump = java.util.concurrent.atomic.AtomicReference("")

                    coroutineScope {
                        papers.chunked(3).forEach { group ->
                            group.map { p ->
                                async(Dispatchers.IO) {
                                    runCatching {
                                        val qs = client.fetchPaperByUrl(
                                            cookie = cookie,
                                            url = p.url,
                                            course = p.course,
                                            sourceTitle = p.title,
                                            sourceKind = p.kind,
                                            sourceTime = p.time
                                        )
                                        total.addAndGet(qs.size)
                                        // 命中错/半对标记或得分低于满分即收（含无标准答案的错题/主观题）
                                        paperAcc.addAll(qs.filter { it.isWrongOrDeducted })
                                        val needsDump = qs.isEmpty() ||
                                            qs.all { it.myAnswer.isBlank() && it.rightAnswer.isBlank() && it.earnedScore.isBlank() }
                                        if (needsDump && dump.get().isBlank()) {
                                            val html = runCatching { client.rawHtml(cookie, p.url) }
                                                .getOrDefault("")
                                            if (html.isNotBlank()) dump.set(savePaperDump(p.title, p.url, html))
                                        }
                                    }.onFailure { failed.incrementAndGet() }
                                }
                            }.awaitAll()
                        }

                        officialCourses.chunked(3).forEach { group ->
                            group.map { c ->
                                async(Dispatchers.IO) {
                                    runCatching {
                                        val qs = client.fetchAllWrongQuestionsForCourse(cookie, c)
                                        total.addAndGet(qs.size)
                                        officialAcc.addAll(qs)
                                    }
                                }
                            }.awaitAll()
                        }
                    }

                    // 合并去重：优先保留带答卷出处/分值的答卷错题，再用官方错题集补漏
                    val merged = LinkedHashMap<String, CxQuestion>()
                    fun dedupKey(q: CxQuestion): String =
                        "${q.courseId}|${q.title.replace(Regex("""\s+"""), "").take(72)}"
                    paperAcc.forEach { q -> merged[dedupKey(q)] = q }
                    officialAcc.forEach { q ->
                        val k = dedupKey(q)
                        val existing = merged[k]
                        if (existing == null) {
                            merged[k] = q
                        } else if (existing.rightAnswer.isBlank() && q.rightAnswer.isNotBlank()) {
                            merged[k] = existing.copy(
                                rightAnswer = q.rightAnswer,
                                analysis = existing.analysis.ifBlank { q.analysis }
                            )
                        }
                    }
                    val finalList = merged.values.toList()
                    repo.replaceCxQuestions(finalList)
                    val noStd = finalList.count { !it.hasStandardAnswer }
                    WrongReport(
                        papers = papers.size,
                        officialCourses = officialCourses.size,
                        questions = total.get(),
                        wrong = finalList.size,
                        noStdCount = noStd,
                        failed = failed.get(),
                        dumpPath = dump.get()
                    )
                }
            }
            val r = outcome.getOrNull()
            if (r == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "错题同步失败")
            } else {
                val base = "扫了 ${r.papers} 份答卷 + ${r.officialCourses} 门课错题集 · 收 ${r.wrong} 道错题" +
                    (if (r.noStdCount > 0) "（含无标答 ${r.noStdCount} 道）" else "") +
                    (if (r.failed > 0) " · 失败 ${r.failed}" else "")
                val tail = if (r.wrong == 0 && r.papers > 0 && r.dumpPath.isNotBlank()) {
                    "（没收到错题，已存诊断页：${r.dumpPath}）"
                } else ""
                onDone(true, base + tail)
            }
        }
    }

    private data class PaperRef(
        val course: CxCourse,
        val url: String,
        val title: String,
        val kind: String,
        val time: String
    )

    private data class WrongReport(
        val papers: Int,
        val officialCourses: Int,
        val questions: Int,
        val wrong: Int,
        val noStdCount: Int,
        val failed: Int,
        val dumpPath: String
    )

    /** 解析不出题时把原始页面存到 App 外部目录，方便用户回传结构。 */
    private fun savePaperDump(title: String, url: String, html: String): String = runCatching {
        val dir = getApplication<Application>().getExternalFilesDir("debug") ?: return ""
        dir.mkdirs()
        val safe = title.replace(Regex("""[\\/:*?"<>|]"""), "_").take(24).ifBlank { "paper" }
        val stamp = System.currentTimeMillis()
        val file = java.io.File(dir, "paper_${safe}_$stamp.html")
        file.writeText(html)
        java.io.File(dir, "paper_${safe}_$stamp.url.txt").writeText(url)
        file.absolutePath
    }.getOrDefault("")

    /**
     * 从一份已批作业 / 答卷里补收错题（官方错题集有时不同步测验）。
     * `answerId` / `examId` 从作业直达链接的参数里取。
     */
    fun syncPaperQuestions(work: CxWork, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话")
                    val course = CxCourse(
                        courseId = work.courseId,
                        classId = work.classId,
                        cpi = work.cpi,
                        name = work.courseName
                    )
                    val client = ChaoxingStudyClient()
                    val answerId = queryOf(work.url, "answerId").ifBlank { queryOf(work.url, "id") }
                    val examId = queryOf(work.url, "examId")
                    val url = when {
                        work.url.isNotBlank() -> client.resolveWorkPaperUrl(cookie, work.url)
                        answerId.isNotBlank() -> client.paperUrl(course, answerId, examId)
                        else -> ""
                    }
                    if (url.isBlank()) error("这条记录里没有可解析的答卷链接，请点「打开」查看网页")
                    val questions = client.fetchPaperByUrl(
                        cookie = cookie,
                        url = url,
                        course = course,
                        sourceTitle = work.title,
                        sourceKind = "work",
                        sourceTime = work.deadline
                    )
                    if (questions.isEmpty()) error("答卷里没有解析出题目（可能老师未开放查看或需网页登录）")
                    val wrongOnly = questions.filter { it.isWrongOrDeducted }.ifEmpty { questions }
                    val existing = repo.cxQuestions.first().filterNot { q -> wrongOnly.any { it.id == q.id } }
                    repo.replaceCxQuestions(existing + wrongOnly)
                    wrongOnly.size to questions.size
                }
            }
            val res = outcome.getOrNull()
            if (res == null) onDone(false, outcome.exceptionOrNull()?.message ?: "复盘失败")
            else onDone(true, "解析 ${res.second} 题 · 收录 ${res.first} 题进错题本")
        }
    }

    /** 已结束 / 已批阅的考试：补拿本课 openc + 跟随 302 解析答卷，把错题/扣分题收进错题本。 */
    fun syncPaperForExam(exam: CxExam, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话")
                    val course = CxCourse(
                        courseId = exam.courseId,
                        classId = exam.classId,
                        cpi = exam.cpi,
                        name = exam.courseName
                    )
                    val client = ChaoxingStudyClient()
                    val openc = runCatching { client.fetchToken(cookie, course).openc }.getOrDefault("")
                    val resolvedUrl = client.resolveExamPaperUrl(cookie, exam.url, openc)
                    val questions = if (!resolvedUrl.isNullOrBlank()) {
                        client.fetchPaperByUrl(
                            cookie = cookie,
                            url = resolvedUrl,
                            course = course,
                            sourceTitle = exam.title,
                            sourceKind = "exam",
                            sourceTime = exam.timeText
                        )
                    } else {
                        val answerId = queryOf(exam.url, "examAnswerId")
                            .ifBlank { queryOf(exam.url, "answerId") }
                            .ifBlank { queryOf(exam.url, "id") }
                        val examId = queryOf(exam.url, "examId").ifBlank { answerId }
                        if (answerId.isBlank()) error("这场考试未开放答卷查看或缺少答卷 id，请点「打开」看网页")
                        client.fetchPaperQuestions(
                            cookie = cookie,
                            course = course,
                            answerId = answerId,
                            examId = examId,
                            openc = openc,
                            sourceTitle = exam.title,
                            sourceKind = "exam",
                            sourceTime = exam.timeText
                        )
                    }
                    if (questions.isEmpty()) error("答卷里没有解析出题目（可能学校设置了禁止查看答卷）")
                    val wrongOnly = questions.filter { it.isWrongOrDeducted }.ifEmpty { questions }
                    val existing = repo.cxQuestions.first().filterNot { q -> wrongOnly.any { it.id == q.id } }
                    repo.replaceCxQuestions(existing + wrongOnly)
                    wrongOnly.size to questions.size
                }
            }
            val res = outcome.getOrNull()
            if (res == null) onDone(false, outcome.exceptionOrNull()?.message ?: "复盘失败")
            else onDone(true, "解析 ${res.second} 题 · 收录 ${res.first} 题进错题本")
        }
    }

    /** 本地「已掌握 / 仍需复习」。 */
    fun setQuestionMastered(id: String, mastered: Boolean) {
        viewModelScope.launch { repo.setQuestionMastered(id, mastered) }
    }

    fun saveQuestionNote(id: String, note: String) {
        viewModelScope.launch { repo.saveQuestionNote(id, note) }
    }

    fun saveAiConfig(
        config: AiSolverConfig,
        plainApiKey: String?,
        clearKey: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            val enc: String? = when {
                clearKey -> ""
                !plainApiKey.isNullOrBlank() -> withContext(Dispatchers.IO) {
                    SecureStore.encrypt(plainApiKey.trim())
                }
                else -> null
            }
            repo.saveAiConfig(config, enc)
            onDone?.invoke()
        }
    }

    fun testAiConnection(
        config: AiSolverConfig,
        plainApiKey: String?,
        onDone: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val key = plainApiKey?.trim()?.takeIf { it.isNotBlank() }
                        ?: SecureStore.decrypt(repo.aiApiKeyEnc.first())
                    AiSolverClient().testConnection(config.normalized(), key)
                }
            }
            val msg = result.getOrNull()
            if (msg != null) onDone(true, msg)
            else onDone(false, result.exceptionOrNull()?.message ?: "连接测试失败")
        }
    }

    fun solveQuestionWithAi(question: CxQuestion, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = repo.aiConfig.first()
                    val key = SecureStore.decrypt(repo.aiApiKeyEnc.first())
                    if (key.isBlank() || cfg.baseUrl.isBlank() || cfg.model.isBlank()) {
                        error("请先点击「AI 配置」填写接口地址、模型和 API Key")
                    }
                    val solved = AiSolverClient().solveQuestion(cfg, key, question)
                    repo.saveQuestionAiAnswer(question.id, solved.answerText, solved.modelUsed)
                    solved
                }
            }
            val r = result.getOrNull()
            if (r != null) onDone(true, "AI 解答完成（${r.modelUsed} · ${r.elapsedMs / 1000.0}s）")
            else onDone(false, result.exceptionOrNull()?.message ?: "AI 解答失败")
        }
    }

    /** 批量并发（2 路）给指定错题列表生成 AI 解答，每完成一题立即落盘缓存，支持取消。 */
    fun batchSolveQuestionsWithAi(
        targets: List<CxQuestion>,
        onProgress: (done: Int, total: Int, okCount: Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ): kotlinx.coroutines.Job = viewModelScope.launch {
        if (targets.isEmpty()) {
            onDone(false, "当前没有需要 AI 补答的题目")
            return@launch
        }
        val cfg = repo.aiConfig.first()
        val key = withContext(Dispatchers.IO) { SecureStore.decrypt(repo.aiApiKeyEnc.first()) }
        if (key.isBlank() || cfg.baseUrl.isBlank() || cfg.model.isBlank()) {
            onDone(false, "请先点击「AI 配置」填写接口地址、模型和 API Key")
            return@launch
        }

        val total = targets.size
        val doneCount = java.util.concurrent.atomic.AtomicInteger(0)
        val okCount = java.util.concurrent.atomic.AtomicInteger(0)
        val lastErr = java.util.concurrent.atomic.AtomicReference("")
        val client = AiSolverClient()
        onProgress(0, total, 0)

        try {
            withContext(Dispatchers.IO) {
                targets.chunked(2).forEach { pair ->
                    coroutineScope {
                        pair.map { q ->
                            async {
                                runCatching {
                                    val solved = client.solveQuestion(cfg, key, q)
                                    repo.saveQuestionAiAnswer(q.id, solved.answerText, solved.modelUsed)
                                    okCount.incrementAndGet()
                                }.onFailure { e ->
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    lastErr.set(e.message.orEmpty())
                                }
                                val d = doneCount.incrementAndGet()
                                val o = okCount.get()
                                withContext(Dispatchers.Main) { onProgress(d, total, o) }
                            }
                        }.awaitAll()
                    }
                }
            }
            val okNum = okCount.get()
            val failNum = total - okNum
            val msg = if (failNum == 0) {
                "批量 AI 解答完成：共 $okNum 题"
            } else {
                val tail = lastErr.get().takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                "批量 AI 解答结束：成功 $okNum 题，失败 $failNum 题$tail"
            }
            onDone(okNum > 0, msg)
        } catch (_: kotlinx.coroutines.CancellationException) {
            onDone(okCount.get() > 0, "已停止批量解答（已保存 ${okCount.get()} 题）")
        }
    }

    fun saveAppearance(config: AppAppearanceConfig) {
        viewModelScope.launch { repo.saveAppearance(config) }
    }

    fun syncAppearanceToWidgets(config: AppAppearanceConfig, isDark: Boolean, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            repo.syncAppearanceToWidgets(config, isDark)
            WidgetRefresher.refreshNow(getApplication())
            onDone?.invoke()
        }
    }

    fun saveGlobalWidgetStyle(config: WidgetStyleConfig, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            repo.saveGlobalWidgetStyle(config)
            WidgetRefresher.refreshNow(getApplication())
            onDone?.invoke()
        }
    }

    fun saveWidgetOverride(widgetId: Int, config: WidgetStyleConfig, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            repo.saveWidgetOverride(widgetId, config)
            WidgetRefresher.refreshNow(getApplication())
            onDone?.invoke()
        }
    }

    fun clearWidgetOverride(widgetId: Int, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            repo.clearWidgetOverride(widgetId)
            WidgetRefresher.refreshNow(getApplication())
            onDone?.invoke()
        }
    }

    fun applyStyleToAllWidgets(config: WidgetStyleConfig, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            repo.applyStyleToAllWidgets(config)
            WidgetRefresher.refreshNow(getApplication())
            onDone?.invoke()
        }
    }

    private fun queryOf(url: String, key: String): String {
        val q = url.substringAfter('?', "")
        if (q.isBlank()) return ""
        return q.split('&').firstOrNull { it.substringBefore('=') == key }?.substringAfter('=', "")
            .orEmpty()
    }

    override fun onCleared() {
        runCatching { showerController.release() }
        super.onCleared()
    }
}
