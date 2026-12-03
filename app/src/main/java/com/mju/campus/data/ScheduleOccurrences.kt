package com.mju.campus.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 整天停课或调休补课规则。
 *
 * - [teachingDate] 为空：表示 [date] 当天停课；
 * - [teachingDate] 非空（`yyyy-MM-dd`）：表示 [date] 当天改上 [teachingDate] 原有的课程。
 */
@Serializable
data class DayOverride(
    val date: String,
    val teachingDate: String = "",
    val note: String = ""
)

/**
 * 单节课调课 / 停课规则（按 `courseId + 原日期` 绑定）。
 */
@Serializable
data class LessonOverride(
    val courseId: String,
    val date: String,
    val cancelled: Boolean = false,
    val targetDate: String = date,
    val startPeriod: Int? = null,
    val endPeriod: Int? = null,
    val location: String? = null
)

@Serializable
data class ScheduleAdjustments(
    val days: List<DayOverride> = emptyList(),
    val lessons: List<LessonOverride> = emptyList()
) {
    val isEmpty: Boolean get() = days.isEmpty() && lessons.isEmpty()

    fun withDay(override: DayOverride): ScheduleAdjustments =
        copy(days = (days.filterNot { it.date == override.date } + override).sortedBy { it.date })

    fun removeDay(date: String): ScheduleAdjustments =
        copy(days = days.filterNot { it.date == date })

    fun withLesson(override: LessonOverride): ScheduleAdjustments =
        copy(lessons = lessons.filterNot { it.courseId == override.courseId && it.date == override.date } + override)

    fun removeLesson(courseId: String, date: String): ScheduleAdjustments =
        copy(lessons = lessons.filterNot { it.courseId == courseId && it.date == date })

    fun withoutCourse(courseId: String): ScheduleAdjustments =
        copy(lessons = lessons.filterNot { it.courseId == courseId })
}

data class ScheduleOccurrence(
    val course: Course,
    val date: LocalDate,
    val originalDate: LocalDate,
    val week: Int,
    val startAtMillis: Long,
    val endAtMillis: Long,
    val isAdjusted: Boolean = false
)

/**
 * 唯一的「周次 + 星期 + 节次 + 调休/停课」真实日期展开器。
 * 课表渲染、下一节课、上课提醒、桌面小组件、ICS 导出统一走这一套逻辑。
 */
object ScheduleOccurrences {

    fun parseDate(text: String): LocalDate? =
        runCatching { LocalDate.parse(text.trim()) }.getOrNull()

    fun dateOfWeekDay(weekStartMillis: Long, week: Int, dayOfWeek: Int, zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
        if (weekStartMillis <= 0L || week < 1 || dayOfWeek !in 1..7) return null
        val weekOneMonday = Instant.ofEpochMilli(weekStartMillis).atZone(zone).toLocalDate()
        return weekOneMonday.plusWeeks((week - 1).toLong()).plusDays((dayOfWeek - 1).toLong())
    }

    fun weekIndexOf(weekStartMillis: Long, totalWeeks: Int, date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int {
        if (weekStartMillis <= 0L) return 0
        val start = Instant.ofEpochMilli(weekStartMillis).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(start, date)
        if (days < 0) return 0
        val week = (days / 7L).toInt() + 1
        return if (week in 1..totalWeeks) week else 0
    }

    /**
     * 计算指定公历日期 [targetDate] 上最终要上的课程列表（已套用整天停课/调休和单节调课）。
     */
    fun coursesOnDate(
        courses: List<Course>,
        weekStartMillis: Long,
        totalWeeks: Int,
        targetDate: LocalDate,
        adjustments: ScheduleAdjustments = ScheduleAdjustments(),
        filterByWeek: Boolean = true,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Course> {
        if (courses.isEmpty()) return emptyList()
        if (weekStartMillis <= 0L) {
            val dow = targetDate.dayOfWeek.value
            return courses.filter { it.dayOfWeek == dow }
                .sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod })
        }

        val targetStr = targetDate.toString()
        val dayRules = adjustments.days.associateBy { it.date }
        val lessonRules = adjustments.lessons

        // 1) 确定“今天原本对应的教学来源日期”
        val dayRule = dayRules[targetStr]
        val sourceDate: LocalDate? = when {
            dayRule == null -> targetDate
            dayRule.teachingDate.isBlank() -> null // 整天停课
            else -> parseDate(dayRule.teachingDate)
        }

        val result = ArrayList<Course>()
        val suppressedIds = HashSet<String>()

        // 2) 若来源日有效，取来源日原始课表并应用原日期为 sourceDate 的单节规则
        if (sourceDate != null) {
            val srcStr = sourceDate.toString()
            val srcWeek = weekIndexOf(weekStartMillis, totalWeeks, sourceDate, zone)
            val srcDow = sourceDate.dayOfWeek.value
            val baseCourses = if (srcWeek > 0) {
                courses.filter { c ->
                    c.dayOfWeek == srcDow && (!filterByWeek || Weeks.isActive(c, srcWeek))
                }
            } else {
                emptyList()
            }
            for (c in baseCourses) {
                val lessonRule = lessonRules.firstOrNull { it.courseId == c.id && it.date == srcStr }
                if (lessonRule != null) {
                    if (lessonRule.cancelled || lessonRule.targetDate != srcStr) {
                        suppressedIds.add(c.id)
                        continue
                    }
                    result.add(
                        c.copy(
                            dayOfWeek = targetDate.dayOfWeek.value,
                            startPeriod = lessonRule.startPeriod ?: c.startPeriod,
                            endPeriod = lessonRule.endPeriod ?: c.endPeriod,
                            location = lessonRule.location ?: c.location
                        )
                    )
                } else {
                    result.add(c.copy(dayOfWeek = targetDate.dayOfWeek.value))
                }
            }
        }

        // 3) 若有单节课从其他日期调到 targetDate，补进来
        for (rule in lessonRules) {
            if (rule.cancelled || rule.targetDate != targetStr) continue
            // 若上面步骤 2 已在同一天就地改过，避免重复添加
            val srcIsToday = sourceDate?.toString() == rule.date
            if (srcIsToday && rule.courseId !in suppressedIds) continue
            val originDate = parseDate(rule.date) ?: continue
            val originWeek = weekIndexOf(weekStartMillis, totalWeeks, originDate, zone)
            if (originWeek <= 0) continue
            val baseCourse = courses.firstOrNull { it.id == rule.courseId } ?: continue
            if (baseCourse.dayOfWeek != originDate.dayOfWeek.value) continue
            if (filterByWeek && !Weeks.isActive(baseCourse, originWeek)) continue
            result.add(
                baseCourse.copy(
                    dayOfWeek = targetDate.dayOfWeek.value,
                    startPeriod = rule.startPeriod ?: baseCourse.startPeriod,
                    endPeriod = rule.endPeriod ?: baseCourse.endPeriod,
                    location = rule.location ?: baseCourse.location
                )
            )
        }

        return result.sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod })
    }

    /**
     * 展开整个学期的真实上课事件列表（主要用于 ICS 导出）。
     */
    fun resolveSemester(
        courses: List<Course>,
        weekStartMillis: Long,
        totalWeeks: Int,
        timing: ScheduleTiming = ScheduleTiming.mjuDefault(),
        adjustments: ScheduleAdjustments = ScheduleAdjustments(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<ScheduleOccurrence> {
        if (courses.isEmpty() || weekStartMillis <= 0L) return emptyList()
        val start = Instant.ofEpochMilli(weekStartMillis).atZone(zone).toLocalDate()
        val totalDays = totalWeeks.coerceIn(1, 40) * 7L
        val extraDates = adjustments.days.mapNotNull { parseDate(it.date) } +
            adjustments.lessons.mapNotNull { parseDate(it.targetDate) }
        val allDates = LinkedHashSet<LocalDate>()
        for (offset in 0 until totalDays) {
            allDates.add(start.plusDays(offset))
        }
        allDates.addAll(extraDates)

        val pairs = timing.toPairs()
        val out = ArrayList<ScheduleOccurrence>()
        for (day in allDates.sorted()) {
            val week = weekIndexOf(weekStartMillis, totalWeeks, day, zone).let { if (it > 0) it else 1 }
            val dayCourses = coursesOnDate(
                courses = courses,
                weekStartMillis = weekStartMillis,
                totalWeeks = totalWeeks,
                targetDate = day,
                adjustments = adjustments,
                filterByWeek = true,
                zone = zone
            )
            for (c in dayCourses) {
                val startClock = parseLocalTime(pairs.getOrNull(c.startPeriod - 1)?.first.orEmpty()) ?: continue
                val endClock = parseLocalTime(pairs.getOrNull(c.endPeriod - 1)?.second.orEmpty())
                    ?: startClock.plusMinutes(45L * (c.endPeriod - c.startPeriod + 1).coerceAtLeast(1))
                val sMillis = LocalDateTime.of(day, startClock).atZone(zone).toInstant().toEpochMilli()
                val eMillis = LocalDateTime.of(day, endClock).atZone(zone).toInstant().toEpochMilli()
                if (eMillis <= sMillis) continue
                val hasRule = adjustments.days.any { it.date == day.toString() } ||
                    adjustments.lessons.any { it.courseId == c.id && (it.date == day.toString() || it.targetDate == day.toString()) }
                out.add(
                    ScheduleOccurrence(
                        course = c,
                        date = day,
                        originalDate = day,
                        week = week,
                        startAtMillis = sMillis,
                        endAtMillis = eMillis,
                        isAdjusted = hasRule
                    )
                )
            }
        }
        return out.sortedWith(compareBy<ScheduleOccurrence> { it.startAtMillis }.thenBy { it.course.name })
    }

    private fun parseLocalTime(hhmm: String): LocalTime? {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, m) }.getOrNull()
    }
}
