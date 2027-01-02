package com.mju.campus.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.campus.data.leshuang.LeshuangConfig
import com.mju.campus.data.local.CachedSchedule
import com.mju.campus.data.local.ScheduleCache
import com.mju.campus.data.repo.AcademicRepository
import com.mju.campus.data.repo.AppearanceWidgetRepository
import com.mju.campus.data.repo.CampusServicesRepository
import com.mju.campus.data.repo.ChaoxingRepository
import com.mju.campus.data.repo.ScheduleRepository
import com.mju.campus.data.shower.ShowerConfig
import com.mju.campus.data.washer.WasherBalance
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherLoginResult
import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterUser
import com.mju.campus.data.whq.WhqConfig
import com.mju.campus.data.whq.WhqRoom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mju_prefs")

/**
 * 应用统一数据仓库门面（Facade）。
 *
 * 内部已按业务域拆分为 5 个独立存储协作者（位于 `data/repo/`）：
 * - [ScheduleRepository]：课表、多学期切换、调课、作息与笔记
 * - [AcademicRepository]：教务会话、成绩、考试、学籍、学业进度与综测
 * - [ChaoxingRepository]：学习通通知、签到、学习任务、错题本与 AI 解题配置
 * - [CampusServicesRepository]：电费、直饮水、洗衣机、洗浴与各类校内加密凭据
 * - [AppearanceWidgetRepository]：应用设置、外观主题、桌面小组件样式与旧凭据迁移
 *
 * 凭据密文一律隔离存储在不入云备份的 [SecurePrefsStore]（`mju_secure`）。
 */
class AppRepository private constructor(context: Context) {
    private val store = context.dataStore
    private val filesDir = context.filesDir
    private val secure = SecurePrefsStore.get(context)
    private val scheduleCache = ScheduleCache(filesDir)
    private val cacheRevision = MutableStateFlow(0L)

    private fun bumpCache() {
        cacheRevision.value = System.nanoTime()
    }

    private val scheduleRepo = ScheduleRepository(
        store = store,
        scheduleCache = scheduleCache,
        cacheRevision = cacheRevision,
        bumpCache = ::bumpCache
    )
    private val academicRepo = AcademicRepository(
        store = store,
        secure = secure,
        scheduleCache = scheduleCache,
        migrateLegacyLocked = scheduleRepo::migrateLegacyLocked,
        bumpCache = ::bumpCache
    )
    private val chaoxingRepo = ChaoxingRepository(store = store, secure = secure)
    private val servicesRepo = CampusServicesRepository(store = store, secure = secure)
    private val appearanceRepo = AppearanceWidgetRepository(
        store = store,
        secure = secure,
        filesDir = filesDir,
        scheduleCache = scheduleCache,
        courses = scheduleRepo.courses,
        bumpCache = ::bumpCache
    )

    // ==================== 课表、作息与笔记 ====================

    val selectedTerm: Flow<TermSpec> get() = scheduleRepo.selectedTerm
    val availableTerms: Flow<List<TermSpec>> get() = scheduleRepo.availableTerms
    val courses: Flow<List<Course>> get() = scheduleRepo.courses
    val practiceCourses: Flow<List<PracticeCourse>> get() = scheduleRepo.practiceCourses
    val notes: Flow<List<Note>> get() = scheduleRepo.notes
    val scheduleAdjustments: Flow<ScheduleAdjustments> get() = scheduleRepo.scheduleAdjustments
    val scheduleTiming: Flow<ScheduleTiming> get() = scheduleRepo.scheduleTiming
    val schedulePresets: Flow<List<ScheduleTimePreset>> get() = scheduleRepo.schedulePresets
    val canUndoTiming: Flow<Boolean> get() = scheduleRepo.canUndoTiming

    suspend fun upsertCourse(course: Course) = scheduleRepo.upsertCourse(course)
    suspend fun deleteCourse(id: String) = scheduleRepo.deleteCourse(id)
    suspend fun addNote(note: Note) = scheduleRepo.addNote(note)
    suspend fun deleteNote(id: String) = scheduleRepo.deleteNote(id)
    suspend fun replaceNotes(notesList: List<Note>) = scheduleRepo.replaceNotes(notesList)
    suspend fun replaceCourses(list: List<Course>) = scheduleRepo.replaceCourses(list)

    suspend fun replaceSyncedSchedule(
        list: List<Course>,
        practiceCourses: List<PracticeCourse>,
        targetTerm: TermSpec,
        requireSelected: Boolean = false
    ): Boolean = scheduleRepo.replaceSyncedSchedule(list, practiceCourses, targetTerm, requireSelected)

    suspend fun switchTerm(term: TermSpec) = scheduleRepo.switchTerm(term)
    fun allCachedSchedules(): List<CachedSchedule> = scheduleRepo.allCachedSchedules()

    suspend fun importSharedSchedule(coursesList: List<Course>, firstWeekMondayMillis: Long, term: TermSpec) =
        scheduleRepo.importSharedSchedule(coursesList, firstWeekMondayMillis, term)

    suspend fun restoreBackupSchedules(
        semesters: List<CachedSchedule>,
        manualCourses: List<Course>,
        notesList: List<Note>?,
        overwriteExisting: Boolean = false
    ): Int = scheduleRepo.restoreBackupSchedules(semesters, manualCourses, notesList, overwriteExisting)

    suspend fun saveScheduleAdjustments(adjustments: ScheduleAdjustments) =
        scheduleRepo.saveScheduleAdjustments(adjustments)

    suspend fun saveTermScheduleTiming(timing: ScheduleTiming, recordUndo: Boolean = true) =
        scheduleRepo.saveTermScheduleTiming(timing, recordUndo)

    suspend fun undoTermScheduleTiming(): Boolean = scheduleRepo.undoTermScheduleTiming()
    suspend fun saveSchedulePresets(presets: List<ScheduleTimePreset>) = scheduleRepo.saveSchedulePresets(presets)

    // ==================== 教务、成绩、考试与综测 ====================

    val jwglConfig: Flow<JwglConfig> get() = academicRepo.jwglConfig
    val grades: Flow<List<Grade>> get() = academicRepo.grades
    val gradesLastSync: Flow<Long> get() = academicRepo.gradesLastSync
    val gradeStudentId: Flow<String> get() = academicRepo.gradeStudentId
    val examHistory: Flow<Map<String, ExamRecord>> get() = academicRepo.examHistory
    val studentProfile: Flow<StudentProfile> get() = academicRepo.studentProfile
    val gradeDetails: Flow<List<GradeDetail>> get() = academicRepo.gradeDetails
    val academicProgress: Flow<AcademicProgress?> get() = academicRepo.academicProgress
    val comprehensive: Flow<ComprehensiveRecord> get() = academicRepo.comprehensive

    internal suspend fun beginAcademicSession(username: String, cookieEnc: String, passwordEnc: String?) =
        academicRepo.beginAcademicSession(username, cookieEnc, passwordEnc)

    suspend fun refreshJwglCookie(cookieEnc: String) = academicRepo.refreshJwglCookie(cookieEnc)
    suspend fun addManualGrade(grade: Grade) = academicRepo.addManualGrade(grade)
    suspend fun saveGradeStudentId(id: String) = academicRepo.saveGradeStudentId(id)
    suspend fun saveExamRecord(term: TermSpec, record: ExamRecord) = academicRepo.saveExamRecord(term, record)
    suspend fun updateTermGrades(terms: Set<TermSpec>, incoming: List<Grade>) = academicRepo.updateTermGrades(terms, incoming)
    suspend fun saveStudentProfile(profile: StudentProfile) = academicRepo.saveStudentProfile(profile)
    suspend fun replaceGradeDetails(list: List<GradeDetail>) = academicRepo.replaceGradeDetails(list)
    suspend fun saveAcademicProgress(progress: AcademicProgress) = academicRepo.saveAcademicProgress(progress)
    suspend fun saveComprehensive(record: ComprehensiveRecord) = academicRepo.saveComprehensive(record)

    // ==================== 学习通与 AI 错题解答 ====================

    val cxNotices: Flow<List<ChaoxingNotice>> get() = chaoxingRepo.cxNotices
    val cxCookie: Flow<String> get() = chaoxingRepo.cxCookie
    val cxSavedPwdEnc: Flow<String> get() = chaoxingRepo.cxSavedPwdEnc
    val signTasks: Flow<List<SignTask>> get() = chaoxingRepo.signTasks
    val cxCourses: Flow<List<CxCourse>> get() = chaoxingRepo.cxCourses
    val cxWorks: Flow<List<CxWork>> get() = chaoxingRepo.cxWorks
    val cxExams: Flow<List<CxExam>> get() = chaoxingRepo.cxExams
    val cxQuestions: Flow<List<CxQuestion>> get() = chaoxingRepo.cxQuestions
    val cxStudyLastSync: Flow<Long> get() = chaoxingRepo.cxStudyLastSync
    val aiConfig: Flow<AiSolverConfig> get() = chaoxingRepo.aiConfig
    val aiApiKeyEnc: Flow<String> get() = chaoxingRepo.aiApiKeyEnc

    suspend fun replaceCxNotices(list: List<ChaoxingNotice>) = chaoxingRepo.replaceCxNotices(list)
    suspend fun markNoticeRead(id: String, read: Boolean = true) = chaoxingRepo.markNoticeRead(id, read)
    suspend fun markNoticeDone(id: String, done: Boolean = true) = chaoxingRepo.markNoticeDone(id, done)
    suspend fun markAllNoticesRead() = chaoxingRepo.markAllNoticesRead()
    suspend fun saveCxCookie(cookieEnc: String) = chaoxingRepo.saveCxCookie(cookieEnc)
    suspend fun saveCxSavedPwdEnc(enc: String) = chaoxingRepo.saveCxSavedPwdEnc(enc)
    suspend fun replaceSignTasks(list: List<SignTask>) = chaoxingRepo.replaceSignTasks(list)
    suspend fun replaceCxStudy(courses: List<CxCourse>, works: List<CxWork>, exams: List<CxExam>) =
        chaoxingRepo.replaceCxStudy(courses, works, exams)

    suspend fun replaceCxQuestions(list: List<CxQuestion>) = chaoxingRepo.replaceCxQuestions(list)
    suspend fun setQuestionMastered(id: String, mastered: Boolean) = chaoxingRepo.setQuestionMastered(id, mastered)
    suspend fun cleanDirtyCxQuestionsOnDisk() = chaoxingRepo.cleanDirtyCxQuestionsOnDisk()
    suspend fun saveQuestionAiAnswer(id: String, aiAnswer: String, aiModel: String) =
        chaoxingRepo.saveQuestionAiAnswer(id, aiAnswer, aiModel)

    suspend fun saveQuestionNote(id: String, note: String) = chaoxingRepo.saveQuestionNote(id, note)
    suspend fun saveAiConfig(config: AiSolverConfig, newApiKeyEnc: String? = null) =
        chaoxingRepo.saveAiConfig(config, newApiKeyEnc)

    // ==================== 校园生活服务与独立凭据 ====================

    val whqConfig: Flow<WhqConfig> get() = servicesRepo.whqConfig
    val waterConfig: Flow<WaterConfig> get() = servicesRepo.waterConfig
    val washerConfig: Flow<WasherConfig> get() = servicesRepo.washerConfig
    val washerTokenEnc: Flow<String> get() = servicesRepo.washerTokenEnc
    val showerConfig: Flow<ShowerConfig> get() = servicesRepo.showerConfig
    val qzxySessionEnc: Flow<String> get() = servicesRepo.qzxySessionEnc
    val qzxySavedPwdEnc: Flow<String> get() = servicesRepo.qzxySavedPwdEnc
    val leshuangConfig: Flow<LeshuangConfig> get() = servicesRepo.leshuangConfig
    val leshuangCredEnc: Flow<String> get() = servicesRepo.leshuangCredEnc
    val washerPlatform: Flow<String> get() = servicesRepo.washerPlatform
    val pickupCredsEnc: Flow<String> get() = servicesRepo.pickupCredsEnc
    val reserveAuthEnc: Flow<String> get() = servicesRepo.reserveAuthEnc
    val chargerAuthEnc: Flow<String> get() = servicesRepo.chargerAuthEnc
    val passCodeAuthEnc: Flow<String> get() = servicesRepo.passCodeAuthEnc

    suspend fun saveWhqRoom(room: WhqRoom, expected: WhqRoom? = null): Boolean = servicesRepo.saveWhqRoom(room, expected)
    suspend fun saveWhqSettings(threshold: Double, dailyCheck: Boolean) = servicesRepo.saveWhqSettings(threshold, dailyCheck)
    suspend fun saveWhqReading(room: WhqRoom, balance: Double, checkedAt: Long, daily: Boolean = false): Boolean =
        servicesRepo.saveWhqReading(room, balance, checkedAt, daily)

    suspend fun markWhqNotified(room: WhqRoom, now: Long) = servicesRepo.markWhqNotified(room, now)
    suspend fun saveBoundWaterAccount(user: WaterUser, checkedAt: Long = System.currentTimeMillis()) =
        servicesRepo.saveBoundWaterAccount(user, checkedAt)

    suspend fun clearBoundWaterAccount() = servicesRepo.clearBoundWaterAccount()
    suspend fun saveWasherSession(result: WasherLoginResult) = servicesRepo.saveWasherSession(result)
    suspend fun updateWasherSnapshot(device: WasherDevice?, balance: WasherBalance?, checkedAt: Long = System.currentTimeMillis()) =
        servicesRepo.updateWasherSnapshot(device, balance, checkedAt)

    suspend fun clearWasherSession() = servicesRepo.clearWasherSession()
    suspend fun saveQzxySessionEnc(enc: String) = servicesRepo.saveQzxySessionEnc(enc)
    suspend fun saveQzxySavedPwdEnc(enc: String) = servicesRepo.saveQzxySavedPwdEnc(enc)
    suspend fun updateShowerConfig(transform: (ShowerConfig) -> ShowerConfig) = servicesRepo.updateShowerConfig(transform)
    suspend fun clearShowerLocalData() = servicesRepo.clearShowerLocalData()
    suspend fun saveLeshuangCredEnc(enc: String) = servicesRepo.saveLeshuangCredEnc(enc)
    suspend fun updateLeshuangConfig(transform: (LeshuangConfig) -> LeshuangConfig) = servicesRepo.updateLeshuangConfig(transform)
    suspend fun clearLeshuangLocalData() = servicesRepo.clearLeshuangLocalData()
    suspend fun savePickupCredsEnc(enc: String) = servicesRepo.savePickupCredsEnc(enc)
    suspend fun saveReserveAuthEnc(enc: String) = servicesRepo.saveReserveAuthEnc(enc)
    suspend fun saveChargerAuthEnc(enc: String) = servicesRepo.saveChargerAuthEnc(enc)
    suspend fun savePassCodeAuthEnc(enc: String) = servicesRepo.savePassCodeAuthEnc(enc)
    suspend fun saveWasherPlatform(platform: String) = servicesRepo.saveWasherPlatform(platform)

    // ==================== 设置、外观、小组件与全局清理 ====================

    val settings: Flow<AppSettings> get() = appearanceRepo.settings
    val widgetStyleStore: Flow<WidgetStyleStore> get() = appearanceRepo.widgetStyleStore
    val appearance: Flow<AppAppearanceConfig> get() = appearanceRepo.appearance
    val onboardingCompleted: Flow<Boolean> get() = appearanceRepo.onboardingCompleted

    suspend fun saveSettings(s: AppSettings) = appearanceRepo.saveSettings(s)
    suspend fun setOnboardingCompleted(completed: Boolean) = appearanceRepo.setOnboardingCompleted(completed)
    suspend fun migrateLegacyCredentials() = appearanceRepo.migrateLegacyCredentials()
    suspend fun saveAppearance(config: AppAppearanceConfig) = appearanceRepo.saveAppearance(config)
    suspend fun syncAppearanceToWidgets(config: AppAppearanceConfig, isDark: Boolean) =
        appearanceRepo.syncAppearanceToWidgets(config, isDark)

    suspend fun saveGlobalWidgetStyle(config: WidgetStyleConfig) = appearanceRepo.saveGlobalWidgetStyle(config)
    suspend fun saveWidgetOverride(widgetId: Int, config: WidgetStyleConfig) = appearanceRepo.saveWidgetOverride(widgetId, config)
    suspend fun clearWidgetOverride(widgetId: Int) = appearanceRepo.clearWidgetOverride(widgetId)
    suspend fun applyStyleToAllWidgets(config: WidgetStyleConfig) = appearanceRepo.applyStyleToAllWidgets(config)
    suspend fun pruneDeletedWidgets(deletedIds: IntArray) = appearanceRepo.pruneDeletedWidgets(deletedIds)

    suspend fun clearAll() {
        scheduleCache.clear()
        store.edit { it.clear() }
        secure.clearAll()
        bumpCache()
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
