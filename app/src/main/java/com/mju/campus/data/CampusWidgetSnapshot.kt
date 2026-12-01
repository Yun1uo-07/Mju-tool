package com.mju.campus.data

import java.util.Calendar

enum class WidgetCourseStatus { ONGOING, UPCOMING, FINISHED }

/** 今日课表小组件单条课程 */
data class WidgetTodayItem(
    val courseName: String,
    val location: String,
    val teacher: String,
    val periodText: String,
    val timeRangeText: String,
    val startTime: String,
    val colorIndex: Int,
    val status: WidgetCourseStatus
)

/** 周课表小组件单格课程 */
data class WidgetWeekItem(
    val periodText: String,
    val courseName: String,
    val location: String,
    val colorIndex: Int,
    val isConflict: Boolean
)

/** 周课表小组件单日列（默认周一..周五） */
data class WidgetDayColumn(
    val dayOfWeek: Int,
    val dayLabel: String,
    val isToday: Boolean,
    val items: List<WidgetWeekItem>,
    val totalBlockCount: Int
)

/**
 * 桌面小组件统一数据快照。
 *
 * 所有小组件（4×2 下一节、2×2 紧凑下一节、4×2 今日课表、2×4 今日竖版、4×4 周课表）
 * 共用这一个纯函数快照，避免每个组件各自读取 DataStore 与重复计算周次/切块/状态。
 */
data class CampusWidgetSnapshot(
    val hasScheduleData: Boolean,
    val termLabel: String,
    val currentWeek: Int,
    val totalWeeks: Int,
    val todayIndex: Int,
    val dateLabel: String,
    val shortDateLabel: String,
    val nextClass: NextClassInfo?,
    val todayCourses: List<WidgetTodayItem>,
    val tomorrowFirst: WidgetTodayItem?,
    val weekColumns: List<WidgetDayColumn>,
    val weekendCount: Int,
    val weekTotalCount: Int
) {
    companion object {
        private val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")

        fun build(
            courses: List<Course>,
            settings: AppSettings,
            termLabel: String = "本学期",
            now: Calendar = Calendar.getInstance()
        ): CampusWidgetSnapshot {
            val nowMs = now.timeInMillis
            val week = Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks, nowMs)
            val active = if (week > 0 && settings.filterByWeek) {
                courses.filter { Weeks.isActive(it, week) }
            } else {
                courses
            }

            val dow = now.get(Calendar.DAY_OF_WEEK)
            val todayIdx = if (dow == Calendar.SUNDAY) 7 else dow - 1
            val month = now.get(Calendar.MONTH) + 1
            val dom = now.get(Calendar.DAY_OF_MONTH)
            val todayName = "周${dayNames.getOrElse(todayIdx - 1) { "一" }}"
            val dateLabel = "${month}月${dom}日 $todayName"
            val shortDateLabel = "$month/$dom $todayName"

            val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            val todayItems = active
                .filter { it.dayOfWeek == todayIdx }
                .sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod })
                .map { c -> toTodayItem(c, nowMinutes, forceUpcoming = false) }

            val tomorrowIdx = (todayIdx % 7) + 1
            val tomorrowFirst = active
                .filter { it.dayOfWeek == tomorrowIdx }
                .sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod })
                .firstOrNull()
                ?.let { toTodayItem(it, nowMinutes, forceUpcoming = true) }

            val columns = (1..5).map { d ->
                val blocks = ScheduleBlocks.ofDay(active, d, 12)
                val items = blocks.map { b ->
                    val first = b.courses.first()
                    val name = if (b.isConflict) "${first.name}等${b.courses.size}门" else first.name
                    val loc = if (b.isConflict) "" else first.location
                    WidgetWeekItem(
                        periodText = if (b.startPeriod == b.endPeriod) "${b.startPeriod}节"
                        else "${b.startPeriod}-${b.endPeriod}",
                        courseName = name,
                        location = loc,
                        colorIndex = if (b.isConflict) -1 else (first.colorIndex.coerceAtLeast(0) % 6),
                        isConflict = b.isConflict
                    )
                }
                WidgetDayColumn(
                    dayOfWeek = d,
                    dayLabel = "周${dayNames[d - 1]}",
                    isToday = d == todayIdx,
                    items = items,
                    totalBlockCount = blocks.size
                )
            }

            val weekendCount = ScheduleBlocks.ofDay(active, 6, 12).size +
                ScheduleBlocks.ofDay(active, 7, 12).size
            val weekTotal = columns.sumOf { it.totalBlockCount } + weekendCount

            val next = NextClassCalculator.compute(
                courses = courses,
                weekStartMillis = settings.weekStartMillis,
                totalWeeks = settings.totalWeeks,
                now = now
            )

            return CampusWidgetSnapshot(
                hasScheduleData = courses.isNotEmpty(),
                termLabel = termLabel,
                currentWeek = week,
                totalWeeks = settings.totalWeeks,
                todayIndex = todayIdx,
                dateLabel = dateLabel,
                shortDateLabel = shortDateLabel,
                nextClass = next,
                todayCourses = todayItems,
                tomorrowFirst = tomorrowFirst,
                weekColumns = columns,
                weekendCount = weekendCount,
                weekTotalCount = weekTotal
            )
        }

        private fun toTodayItem(c: Course, nowMinutes: Int, forceUpcoming: Boolean): WidgetTodayItem {
            val s = Semester.startTime(c.startPeriod)
            val e = Semester.endTime(c.endPeriod)
            val sMin = parseMinutes(s)
            val eMin = parseMinutes(e)
            val status = when {
                forceUpcoming -> WidgetCourseStatus.UPCOMING
                sMin != null && eMin != null && nowMinutes in sMin..eMin -> WidgetCourseStatus.ONGOING
                eMin != null && nowMinutes > eMin -> WidgetCourseStatus.FINISHED
                else -> WidgetCourseStatus.UPCOMING
            }
            val periodText = if (c.startPeriod == c.endPeriod) {
                "第${c.startPeriod}节"
            } else {
                "第${c.startPeriod}-${c.endPeriod}节"
            }
            val timeRange = if (s.isNotBlank() && e.isNotBlank()) "$s-$e" else periodText
            return WidgetTodayItem(
                courseName = c.name,
                location = c.location,
                teacher = c.teacher,
                periodText = periodText,
                timeRangeText = timeRange,
                startTime = s.ifBlank { periodText },
                colorIndex = c.colorIndex.coerceAtLeast(0) % 6,
                status = status
            )
        }

        private fun parseMinutes(hhmm: String): Int? {
            if (hhmm.isBlank()) return null
            val p = hhmm.split(":")
            if (p.size != 2) return null
            val h = p[0].toIntOrNull() ?: return null
            val m = p[1].toIntOrNull() ?: return null
            return h * 60 + m
        }
    }
}
