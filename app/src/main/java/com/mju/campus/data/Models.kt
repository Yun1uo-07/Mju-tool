package com.mju.campus.data

import kotlinx.serialization.Serializable
import java.util.UUID

/** 学习通一条签到任务 */
@Serializable
data class SignTask(
    val id: String = "",
    val activeId: String = "",
    val courseId: String = "",
    val classId: String = "",
    val courseName: String = "",
    val title: String = "",
    val teacher: String = "",
    /** 0=未签到 1=已签到 2=已过期 */
    val state: Int = 0,
    /** 签到方式：normal=普通 / location=定位 / gesture=手势 / code=签到码 / qr=扫码 / photo=拍照 */
    val signType: String = "normal",
    val signTypeLabel: String = "普通签到",
    val startTime: String = "",
    val endTime: String = "",
    /** 该签到活动的精确详情地址；复杂签到（手势/拍照/二维码）直接开这一条，不再跳泛列表 */
    val url: String = "",
    /** 服务端下发的 enc，定位 / 扫码签到时必须原样带回 */
    val enc: String = "",
    /** 原始 activeType，出问题时用来对协议 */
    val activeType: String = "",
    val raw: String = ""
) {
    val stateLabel: String
        get() = when (state) {
            1 -> "已签到"
            2 -> "已过期"
            else -> "待签到"
        }

    /** 能否纯接口直签（普通 / 签到码 / 定位） */
    val canDirectSign: Boolean get() = signType == "normal" || signType == "code" || signType == "location"
}

/** 学习通课程（`backclazzdata` 解析结果），是作业/错题链路的入口 */
@Serializable
data class CxCourse(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val name: String = "",
    val teacher: String = "",
    val image: String = ""
) {
    /** 课程上下文唯一键，用于缓存与筛选 */
    val key: String get() = "$courseId|$classId|$cpi"
}

/** 一门课的上下文令牌（`stucoursemiddle` 隐藏表单里抠出来的） */
@Serializable
data class CxCourseToken(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val userId: String = "",
    val openc: String = "",
    val enc: String = "",
    val enc2: String = "",
    val workEnc: String = "",
    val examEnc: String = "",
    val t: String = ""
)

/** 课程作业 */
@Serializable
data class CxWork(
    val id: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val courseName: String = "",
    val title: String = "",
    /** 0=未完成 1=已完成 2=待批阅 3=已过期/未知 */
    val state: Int = 0,
    val statusText: String = "",
    val deadline: String = "",
    val url: String = ""
) {
    val done: Boolean get() = state == 1 || state == 2
    val stateLabel: String
        get() = statusText.ifBlank {
            when (state) {
                1 -> "已完成"
                2 -> "待批阅"
                3 -> "已过期"
                else -> "未完成"
            }
        }
}

/** 课程考试 */
@Serializable
data class CxExam(
    val id: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val courseName: String = "",
    val title: String = "",
    /** 0=未开始/进行中 1=已完成 2=待批阅 3=已结束（过期也保留在列表里） */
    val state: Int = 0,
    val statusText: String = "",
    val timeText: String = "",
    /** 考试得分（考试中心返回「分数: 40.0 分」时记下来） */
    val score: String = "",
    val url: String = ""
) {
    val done: Boolean get() = state == 1 || state == 2
    val ended: Boolean get() = state == 3
    val stateLabel: String
        get() = statusText.ifBlank {
            when (state) {
                1 -> "已完成"
                2 -> "待批阅"
                3 -> "已结束"
                else -> "未开始"
            }
        }
}

/** 错题 / 答卷复盘里的一道题 */
@Serializable
data class CxQuestion(
    val id: String = "",
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val courseName: String = "",
    /** 题号（答卷里的顺序号） */
    val num: Int = 0,
    /** 分值，如 "4.0" */
    val score: String = "",
    val typeLabel: String = "",
    val title: String = "",
    val options: List<String> = emptyList(),
    val myAnswer: String = "",
    val rightAnswer: String = "",
    val analysis: String = "",
    /** wrong=官方错题集 / paper=已批答卷 */
    val source: String = "wrong",
    /** 题目出处：哪次作业 / 哪场考试（官方错题集没有就留空） */
    val sourceTitle: String = "",
    /** work / exam / "" */
    val sourceKind: String = "",
    /** 出处时间（提交时间 / 考试时间），纯展示用 */
    val sourceTime: String = "",
    /** 对错：null=未知 true=对 false=错 */
    val correct: Boolean? = null,
    /** 本题实际得分（如 "0.0" / "2.0"），用于识别无标准答案但扣分的错题/半对题 */
    val earnedScore: String = "",
    /** 半对/扣分（非满分）标记 */
    val partialCorrect: Boolean = false,
    /** AI 生成的参考答案与解析（本地缓存，重扫不丢失） */
    val aiAnswer: String = "",
    /** 生成 AI 解答所用的模型名 */
    val aiModel: String = "",
    /** 用户手写笔记或补充答案（本地保存，重扫不丢失） */
    val userNote: String = "",
    /** 本地「已掌握」标记，服务端不提供 */
    val mastered: Boolean = false
) {
    val hasStandardAnswer: Boolean
        get() = rightAnswer.isNotBlank()

    val isWrongOrDeducted: Boolean
        get() = source == "wrong" || correct == false || partialCorrect

    val sourceLabel: String
        get() = when {
            sourceTitle.isNotBlank() && sourceKind == "exam" -> "考试 · $sourceTitle"
            sourceTitle.isNotBlank() && sourceKind == "work" -> "作业 · $sourceTitle"
            sourceTitle.isNotBlank() -> sourceTitle
            source == "paper" -> "已批答卷"
            else -> "官方错题集"
        }
}

/** 一间空闲教室 */
@Serializable
data class Classroom(
    val id: String = "",
    val code: String = "",
    val name: String = "",
    val campus: String = "",
    val category: String = "",
    val seats: Int = 0,
    val building: String = "",
    val note: String = ""
)

/** 课程来源：决定教务同步时能删谁、不能删谁 */
object CourseSource {
    /** 教务系统同步来的，每次同步整批替换 */
    const val JWGL = "jwgl"

    /** 用户手动添加/编辑的，同步时**必须保留** */
    const val MANUAL = "manual"
}

/**
 * 一门课。
 *
 * ⚠️ [source] 不是装饰：教务同步走 [AppRepository.replaceSyncedSchedule]，只替换
 * `source == jwgl` 的那批；手动加的课（[CourseSource.MANUAL]）永远保留。
 * 早期版本没有这个字段，同步一次就会把手加课静默清空。
 *
 * ⚠️ [id] 对教务课必须**稳定**（同一门课每次同步都得到同一个 id），
 * 否则笔记/组件引用会断。教务侧用 `jwgl|学年|学期|课程号|星期|节次` 生成。
 */
@Serializable
data class Course(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val dayOfWeek: Int = 1,   // 1=周一 … 7=周日
    val startPeriod: Int = 1, // 1..12
    val endPeriod: Int = 1,
    val weeks: String = "1-16",
    val colorIndex: Int = 0,
    /** 教务原始周次文本（如「1-16周」），便于界面展示 */
    val weekText: String = "",
    /** 见 [CourseSource]；老数据反序列化时默认 manual，保证不会被同步删掉 */
    val source: String = CourseSource.MANUAL,
    /** 学分（可选，供详情页展示） */
    val credit: String = "",
    /** 教学班（可选，供详情页展示） */
    val className: String = "",
    /** 校区（可选，供详情页展示） */
    val campus: String = ""
)

/** 实践教学课程（正方 `sjkList`，无固定星期/节次，不进周课表网格） */
@Serializable
data class PracticeCourse(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val weeksText: String = "",
    val credit: String = "",
    val category: String = "",
    val campus: String = ""
)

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
    /** 上课前 15 分钟提醒 */
    val remindBeforeClass: Boolean = false,
    /** 准点上课提醒 */
    val remindAtClassStart: Boolean = false,
    /** 前一天 22:00 提醒明天早八 */
    val remindEarlyMorning: Boolean = false,
    /** 提醒声音风格：vibrate（默认仅震动无声）/ silent / sound */
    val reminderStyle: String = ReminderStyle.VIBRATE.code,
    /** 自定义作息 JSON（空字符串表示使用内置默认作息） */
    val periodTimesJson: String = ""
) {
    val resolvedReminderStyle: ReminderStyle
        get() = ReminderStyle.fromCode(reminderStyle)

    val gpaFormula: GpaFormula
        get() = GpaFormula(
            id = gpaFormulaId,
            offset = gpaOffset,
            divisor = gpaDivisor,
            maxPoint = gpaMaxPoint
        )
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

/** 一条课程成绩（正方教务成绩查询结果） */
@Serializable
data class Grade(
    val id: String = UUID.randomUUID().toString(),
    val courseName: String = "",
    val courseNo: String = "",
    val credit: Double = 0.0,
    val scoreText: String = "",
    val scoreValue: Double? = null,
    val gradePoint: Double? = null,
    val courseType: String = "",
    val examType: String = "",
    val xnm: String = "",
    val xqm: String = "",
    val passed: Boolean = true,
    /** 是否计入平均学分绩点（“合格/通过”类考查课通常不计） */
    val includeInGpa: Boolean = true,
    /** 数据来源：jwgl=教务 / chaoxing=学习通 / manual=手动录入 */
    val source: String = "jwgl"
) {
    /** 例：2025-2026 第一学期 */
    val termLabel: String
        get() {
            val y = xnm.toIntOrNull()
            val half = when (xqm) {
                "3" -> "第一学期"
                "12" -> "第二学期"
                "16" -> "短学期"
                else -> if (xqm.isBlank()) "未知学期" else "学期$xqm"
            }
            return if (y != null) "$y-${y + 1} $half" else "$xnm $half".trim()
        }
}

/** 绩点汇总（全部课程 / 按学分加权） */
data class GradeSummary(
    val courseCount: Int = 0,
    val totalCredits: Double = 0.0,
    val earnedCredits: Double = 0.0,
    val weightedGpa: Double = 0.0,
    val weightedScore: Double = 0.0,
    val gpaCredits: Double = 0.0,
    val scoreCredits: Double = 0.0,
    val failedCount: Int = 0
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

/** 学习通一条通知（作业/考试/签到/公告） */
@Serializable
data class ChaoxingNotice(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val kind: String = "notice",     // work / exam / sign / notice
    val kindLabel: String = "通知",   // 作业 / 考试 / 签到 / 通知
    val sender: String = "",
    val time: String = "",
    /** 详情页地址，点卡片时用内嵌浏览器打开 */
    val url: String = "",
    /** 是否已读（点开过详情即标记，不再计入未读角标） */
    val read: Boolean = false,
    /** 是否已完成（作业/考试做完了，显示「已完成」而不是数字角标） */
    val done: Boolean = false
) {
    /** 是否需要用户处理：未读且未完成 */
    val pending: Boolean get() = !read && !done
}

/** 教务考试安排 */
@Serializable
data class Exam(
    val id: String = "",
    val courseName: String = "",
    val examTimeText: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val location: String = "",
    val seat: String = "",
    val campus: String = "",
    val college: String = "",
    val examName: String = "",
    val teacher: String = "",
    val xnm: String = "",
    val xqm: String = ""
)

/** 教务学籍 / 个人信息 */
@Serializable
data class StudentProfile(
    val studentId: String = "",
    val name: String = "",
    val department: String = "",
    val className: String = "",
    val grade: String = "",
    val major: String = "",
    val gender: String = ""
)

/** 成绩分项明细（平时 / 期中 / 期末 / 实验 / 实践） */
@Serializable
data class GradeDetail(
    val courseName: String = "",
    val courseNo: String = "",
    val sectionId: String = "",
    val regular: String = "",
    val midterm: String = "",
    val finalExam: String = "",
    val experiment: String = "",
    val practice: String = "",
    val total: String = "",
    val xnm: String = "",
    val xqm: String = ""
)

/** 单个课程类别的学业学分进度 */
@Serializable
data class AcademicCategoryProgress(
    val category: String = "",
    val requiredCredits: Double = 0.0,
    val earnedCredits: Double = 0.0,
    val remainingCredits: Double = 0.0,
    val passedCount: Int = 0,
    val totalCount: Int = 0
)

/** 总体成绩 / 学业完成情况 */
@Serializable
data class AcademicProgress(
    val totalRequiredCredits: Double = 0.0,
    val totalEarnedCredits: Double = 0.0,
    val averageGpa: String = "",
    val averageScore: String = "",
    val warningText: String = "",
    val categories: List<AcademicCategoryProgress> = emptyList(),
    val updatedAt: Long = 0L
)
