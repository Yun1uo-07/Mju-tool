package com.mju.campus.data

import kotlinx.serialization.Serializable
import java.util.UUID

/** 学习通通知、签到、课程、作业、考试与错题纯数据模型已下沉至 `:sdk:chaoxing`。 */
typealias SignTask = com.mju.sdk.chaoxing.SignTask
typealias CxCourse = com.mju.sdk.chaoxing.CxCourse
typealias CxCourseToken = com.mju.sdk.chaoxing.CxCourseToken
typealias CxWork = com.mju.sdk.chaoxing.CxWork
typealias CxExam = com.mju.sdk.chaoxing.CxExam
typealias CxQuestion = com.mju.sdk.chaoxing.CxQuestion
typealias ChaoxingNotice = com.mju.sdk.chaoxing.ChaoxingNotice

/** 教务课表、空教室、成绩、考试与学籍纯数据模型已下沉至 `:sdk:jwgl`。 */
typealias Classroom = com.mju.sdk.jwgl.Classroom
typealias CourseSource = com.mju.sdk.jwgl.CourseSource
typealias Course = com.mju.sdk.jwgl.Course
typealias PracticeCourse = com.mju.sdk.jwgl.PracticeCourse
typealias Grade = com.mju.sdk.jwgl.Grade
typealias GradeSummary = com.mju.sdk.jwgl.GradeSummary
typealias Exam = com.mju.sdk.jwgl.Exam
typealias StudentProfile = com.mju.sdk.jwgl.StudentProfile
typealias GradeDetail = com.mju.sdk.jwgl.GradeDetail
typealias AcademicCategoryProgress = com.mju.sdk.jwgl.AcademicCategoryProgress
typealias AcademicProgress = com.mju.sdk.jwgl.AcademicProgress

enum class NoteType { HOMEWORK, NOTE, EXAM }

/** 一条课程笔记 */
@Serializable
data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val type: NoteType = NoteType.NOTE,
    val courseName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val remindAt: Long? = null,
    val done: Boolean = false
)

/** 提醒声音风格（默认仅震动无声横幅，避免教室响铃尴尬） */
enum class ReminderStyle(val code: String, val label: String, val subtitle: String) {
    VIBRATE("vibrate", "仅震动横幅", "无声轻震 + 顶部横幅，教室不尴尬"),
    SILENT("silent", "纯静音横幅", "无声无震 + 顶部横幅，图书馆零打扰"),
    SOUND("sound", "响铃 + 震动", "系统提示音 + 震动，防早八睡过头");

    companion object {
        fun fromCode(code: String?): ReminderStyle =
            entries.firstOrNull { it.code == code } ?: VIBRATE
    }
}

/** 应用设置 */
data class AppSettings(
    val studentName: String = "",
    val weekStartMillis: Long = 0L,
    val totalWeeks: Int = 16,
    val showWeekend: Boolean = false,
    /** 只看当前周的课（关闭则显示全部周次） */
    val filterByWeek: Boolean = true,
    /** 绩点换算公式 id（见 GpaFormula.PRESETS） */
    val gpaFormulaId: String = GpaFormula.PRESET_FIVE_LINEAR,
    /** 线性公式的偏移量（自定义时生效） */
    val gpaOffset: Double = 50.0,
    /** 线性公式的除数（自定义时生效） */
    val gpaDivisor: Double = 10.0,
    /** 满绩 */
    val gpaMaxPoint: Double = 5.0,
    /**
     * 是否记住教务密码（用于会话过期后自动续期）。
     *
     * **默认关闭**。闽江的教务没有独立密码，用的就是统一身份认证的学校主密码——
     * 这个密码用户改不了、也不该为了某个第三方 App 去改。所以默认只存会话票据，
     * 过期就让用户重新登录一次；愿意换取便利的用户再显式打开这一项。
     */
    val rememberJwglPassword: Boolean = false,
    /**
     * 后台每 3 小时检查一次课表变动，有变化发通知。
     *
     * 需要 [rememberJwglPassword] 才有意义（否则会话过期后没法重新登录）。
     * 默认关闭：这是个会联网、会发通知的功能，应当由用户主动开启。
     */
    val autoCheckSchedule: Boolean = false,
    /** 上课前提前提醒开关 */
    val remindBeforeClass: Boolean = false,
    /** 课前提前提醒分钟数（1..120，默认 15 分钟；同时作用于 App 内提醒与系统日历同步） */
    val remindBeforeMinutes: Int = DEFAULT_REMIND_BEFORE_MINUTES,
    /** 准点上课提醒 */
    val remindAtClassStart: Boolean = false,
    /** 前一天 22:00 提醒明天早八 */
    val remindEarlyMorning: Boolean = false,
    /** 提醒声音风格：vibrate（默认仅震动无声）/ silent / sound */
    val reminderStyle: String = ReminderStyle.VIBRATE.code,
    /** 自定义作息 JSON（空字符串表示使用内置默认作息） */
    val periodTimesJson: String = ""
) {
    val resolvedRemindBeforeMinutes: Int
        get() = remindBeforeMinutes.coerceIn(MIN_REMIND_BEFORE_MINUTES, MAX_REMIND_BEFORE_MINUTES)

    val resolvedReminderStyle: ReminderStyle
        get() = ReminderStyle.fromCode(reminderStyle)

    val gpaFormula: GpaFormula
        get() = GpaFormula(
            id = gpaFormulaId,
            offset = gpaOffset,
            divisor = gpaDivisor,
            maxPoint = gpaMaxPoint
        )

    companion object {
        const val DEFAULT_REMIND_BEFORE_MINUTES = 15
        const val MIN_REMIND_BEFORE_MINUTES = 1
        const val MAX_REMIND_BEFORE_MINUTES = 120
        val REMIND_BEFORE_PRESETS = listOf(5, 10, 15, 20, 30, 45, 60)
    }
}

/** 教务绑定配置（密码/会话均以密文存储） */
data class JwglConfig(
    val username: String = "",
    val passwordEnc: String = "",
    val cookieEnc: String = "",
    val xnm: String = TermCalculator.autoTerm().xnm.toString(),
    val xqm: String = TermCalculator.autoTerm().jwglXqm,
    val lastSync: Long = 0L,
    /** 用户是否显式允许记住密码（默认 false，只存会话） */
    val rememberPassword: Boolean = false
)

/** 综测加分/扣分条目 */
@Serializable
data class ScoreItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val value: Double = 0.0
)

/**
 * 综测计算配置，按《闽江大学本科学生综合素质测评实施办法（修订）》
 * 与 2025 版学院量化细则的五育结构建模：
 *
 * 德育 F1 = (基本分 A1 + 日常表现 A2 + 奖励分 A3 - 扣罚分 A4) × 20%
 * 智育 F2 = (学习成绩 B1 × 80% + 奖励分 B2 - 扣罚分 B3) × 65%
 * 体育 F3 = (基本分 C1 + 奖励分 C2 - 扣罚分 C3) × 5%
 * 美育 F4 = (基本分 D1 + 奖励分 D2 - 扣罚分 D3) × 5%
 * 劳育 F5 = (基本分 E1 + 奖励分 E2) × 5%
 * 总分 F = F1 + F2 + F3 + F4 + F5
 */
@Serializable
data class ComprehensiveRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "${TermCalculator.autoTerm().academicYearLabel} 学年综测",
    val term: String = "",
    // 德育
    val moralBase: Double = 50.0,
    val moralDaily: Double = 20.0,
    val moralBonus: Double = 0.0,
    val moralPenalty: Double = 0.0,
    // 智育
    val academicScore: Double = 80.0,
    val academicBonus: Double = 0.0,
    val academicPenalty: Double = 0.0,
    // 体育
    val physicalBase: Double = 50.0,
    val physicalBonus: Double = 0.0,
    val physicalPenalty: Double = 0.0,
    // 美育
    val aestheticBase: Double = 50.0,
    val aestheticBonus: Double = 0.0,
    val aestheticPenalty: Double = 0.0,
    // 劳育
    val laborBase: Double = 50.0,
    val laborBonus: Double = 0.0,
    // 权重（2025 细则口径）
    val moralWeight: Double = 20.0,
    val academicWeight: Double = 65.0,
    val physicalWeight: Double = 5.0,
    val aestheticWeight: Double = 5.0,
    val laborWeight: Double = 5.0,
    val updatedAt: Long = System.currentTimeMillis()
)

/** 综测计算结果：raw 为各育原始分，score 为折算后的 F1–F5 */
data class ComprehensiveResult(
    val moralRaw: Double = 0.0,
    val academicRaw: Double = 0.0,
    val physicalRaw: Double = 0.0,
    val aestheticRaw: Double = 0.0,
    val laborRaw: Double = 0.0,
    val moralScore: Double = 0.0,
    val academicScore: Double = 0.0,
    val physicalScore: Double = 0.0,
    val aestheticScore: Double = 0.0,
    val laborScore: Double = 0.0,
    val total: Double = 0.0,
    val weightSum: Double = 0.0
)
