package com.mju.sdk.jwgl

import kotlinx.serialization.Serializable
import java.util.UUID

/** 一间空闲教室。 */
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

/** 课程来源：决定教务同步时能删谁、不能删谁。 */
object CourseSource {
    /** 教务系统同步来的，每次同步整批替换。 */
    const val JWGL = "jwgl"

    /** 用户手动添加/编辑的，同步时必须保留。 */
    const val MANUAL = "manual"
}

/**
 * 一门课。
 *
 * - [source] 决定教务同步时是否可被整批替换；手动课（[CourseSource.MANUAL]）永远保留。
 * - [id] 对教务课保持稳定（`jwgl|学年|学期|课程号|星期|节次|周次`），避免笔记与组件引用断开。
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
    /** 教务原始周次文本（如「1-16周」），便于界面展示。 */
    val weekText: String = "",
    /** 见 [CourseSource]；老数据反序列化时默认 manual，保证不会被同步删掉。 */
    val source: String = CourseSource.MANUAL,
    /** 学分（可选，供详情页展示）。 */
    val credit: String = "",
    /** 教学班（可选，供详情页展示）。 */
    val className: String = "",
    /** 校区（可选，供详情页展示）。 */
    val campus: String = ""
)

/** 实践教学课程（正方 `sjkList`，无固定星期/节次，不进周课表网格）。 */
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

/** 一条课程成绩（正方教务成绩查询结果）。 */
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
    /** 是否计入平均学分绩点（“合格/通过”类考查课通常不计）。 */
    val includeInGpa: Boolean = true,
    /** 数据来源：jwgl=教务 / chaoxing=学习通 / manual=手动录入。 */
    val source: String = "jwgl"
) {
    /** 例：2025-2026 第一学期。 */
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

/** 绩点汇总（全部课程 / 按学分加权）。 */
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

/** 教务考试安排。 */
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

/** 教务学籍 / 个人信息。 */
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

/** 成绩分项明细（平时 / 期中 / 期末 / 实验 / 实践）。 */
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

/** 单个课程类别的学业学分进度。 */
@Serializable
data class AcademicCategoryProgress(
    val category: String = "",
    val requiredCredits: Double = 0.0,
    val earnedCredits: Double = 0.0,
    val remainingCredits: Double = 0.0,
    val passedCount: Int = 0,
    val totalCount: Int = 0
)

/** 总体成绩 / 学业完成情况。 */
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
