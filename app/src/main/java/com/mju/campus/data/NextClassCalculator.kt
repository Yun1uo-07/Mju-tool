package com.mju.campus.data

import java.time.Instant
import java.time.ZoneId
import java.util.Calendar

/** 「下一节课」的计算结果 */
data class NextClassInfo(
    val courseName: String,
    val location: String,
    val teacher: String,
    /** 显示用时间段，如「第 3-4 节」 */
    val periodText: String,
    /** 显示用起始时间，如「10:30」 */
    val startTime: String,
    /** 距离上课还有多少分钟；正在上课时为 0；已过今天全部课程时为 -1 */
    val minutesUntil: Int,
    /** 是否正在上课 */
    val ongoing: Boolean,
    /** 星期几 1..7；无课时为 0 */
    val dayOfWeek: Int,
    /** 是否是今天 */
    val isToday: Boolean,
    /** 相对描述，如「今天」「明天」「周四」 */
    val dayLabel: String,
    /**
     * 这节课**开始**的绝对时刻（epoch 毫秒）。
     *
     * 小组件的 Chronometer 要用它当 base 才能自己每秒倒数——
     * 传"还有 37 分钟"这种算好的字符串是没用的，系统 30 分钟才刷一次。
     */
    val startAtMillis: Long = 0L,
    /** 这节课**结束**的绝对时刻（epoch 毫秒）。正在上课时倒计时指向它 */
    val endAtMillis: Long = 0L
) {
    /** 倒计时应该指向哪个时刻：正在上课 → 下课；还没上 → 上课 */
    val countdownTargetMillis: Long get() = if (ongoing) endAtMillis else startAtMillis

    /** 倒计时的文案前缀（Chronometer 自己显示数字，这里只给"还有/剩余"） */
    val countdownPrefix: String get() = if (ongoing) "剩余" else "还有"
}

/**
 * 「下一节课」计算器。
 *
 * 旧实现的问题：只看今天第一节，不看现在几点、不看周次，
 * 所以上午 10 点还会显示 8:30 那节已经上完的课，周末也会显示周一的课。
 *
 * 现在的规则：
 *  1. 按 `weekStartMillis` + `totalWeeks` 算出当前周，过滤掉本周不上课的课程；
 *  2. 今天：先找「正在上」的（start ≤ now ≤ end），没有就找「还没开始」的最近一节；
 *  3. 今天没有剩余课程，往后找 1..7 天内的下一节；
 *  4. 都没有则返回空状态。
 */
object NextClassCalculator {

    fun compute(
        courses: List<Course>,
        weekStartMillis: Long,
        totalWeeks: Int,
        now: Calendar = Calendar.getInstance(),
        periodTimes: List<Pair<String, String>> = Semester.periodTimes,
        adjustments: ScheduleAdjustments = ScheduleAdjustments()
    ): NextClassInfo? {
        if (courses.isEmpty()) return null

        val week = Weeks.currentWeek(weekStartMillis, totalWeeks, now.timeInMillis)
        val active = if (week > 0) courses.filter { Weeks.isActive(it, week) } else courses
        if (active.isEmpty() && adjustments.isEmpty) return null

        val zone = now.timeZone?.toZoneId() ?: ZoneId.systemDefault()
        val todayDate = Instant.ofEpochMilli(now.timeInMillis).atZone(zone).toLocalDate()
        val todayIdx = todayIndex(now)
        val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

        fun coursesAtOffset(off: Int): List<Course> {
            return if (weekStartMillis > 0L && !adjustments.isEmpty) {
                ScheduleOccurrences.coursesOnDate(
                    courses = courses,
                    weekStartMillis = weekStartMillis,
                    totalWeeks = totalWeeks,
                    targetDate = todayDate.plusDays(off.toLong()),
                    adjustments = adjustments,
                    filterByWeek = true,
                    zone = zone
                )
            } else {
                val d = ((todayIdx - 1 + off) % 7) + 1
                active.filter { it.dayOfWeek == d }.sortedBy { it.startPeriod }
            }
        }

        // 1) 今天：正在上的优先，其次还没开始的
        val todayCourses = coursesAtOffset(0)
        val ongoing = todayCourses.firstOrNull { c ->
            val s = startMinutes(c.startPeriod, periodTimes) ?: return@firstOrNull false
            val e = endMinutes(c.endPeriod, periodTimes) ?: return@firstOrNull false
            nowMinutes in s..e
        }
        if (ongoing != null) {
            return build(ongoing, todayIdx, todayIdx, 0, ongoing = true, label = "正在上课", now = now, periodTimes = periodTimes)
        }
        val later = todayCourses.firstOrNull { c ->
            val s = startMinutes(c.startPeriod, periodTimes) ?: return@firstOrNull false
            nowMinutes < s
        }
        if (later != null) {
            val s = startMinutes(later.startPeriod, periodTimes) ?: nowMinutes
            return build(later, todayIdx, todayIdx, (s - nowMinutes).coerceAtLeast(0), false, "今天", now = now, periodTimes = periodTimes)
        }

        // 2) 往后找 1..7 天
        for (off in 1..7) {
            val d = ((todayIdx - 1 + off) % 7) + 1
            val list = coursesAtOffset(off)
            if (list.isNotEmpty()) {
                val c = list.first()
                val s = startMinutes(c.startPeriod, periodTimes) ?: 0
                val minutes = (off * 24 * 60 - nowMinutes + s).coerceAtLeast(0)
                return build(c, d, todayIdx, minutes, false, dayLabel(off, d), now = now, dayOffset = off, periodTimes = periodTimes)
            }
        }
        return null
    }

    private fun build(
        c: Course,
        day: Int,
        todayIdx: Int,
        minutes: Int,
        ongoing: Boolean,
        label: String,
        now: Calendar,
        dayOffset: Int = 0,
        periodTimes: List<Pair<String, String>> = Semester.periodTimes
    ): NextClassInfo {
        val s = periodTimes.getOrNull(c.startPeriod - 1)?.first.orEmpty()
        val e = periodTimes.getOrNull(c.endPeriod - 1)?.second.orEmpty()
        val periodText = if (c.startPeriod == c.endPeriod) {
            "第 ${c.startPeriod} 节"
        } else {
            "第 ${c.startPeriod}-${c.endPeriod} 节"
        }
        val timeText = when {
            s.isBlank() -> periodText
            e.isBlank() -> "$s 起 · $periodText"
            else -> "$s-$e · $periodText"
        }
        return NextClassInfo(
            courseName = c.name,
            location = c.location,
            teacher = c.teacher,
            periodText = timeText,
            startTime = s,
            minutesUntil = minutes,
            ongoing = ongoing,
            dayOfWeek = day,
            isToday = day == todayIdx,
            dayLabel = label,
            startAtMillis = millisOfDay(now, dayOffset, startMinutes(c.startPeriod, periodTimes)),
            endAtMillis = millisOfDay(now, dayOffset, endMinutes(c.endPeriod, periodTimes))
        )
    }

    /**
     * 把「今天 + dayOffset 天的 HH:mm」换算成 epoch 毫秒。
     *
     * 解析不出时间（第 11-12 节作息表是空的）就返回 0，调用方据此不显示倒计时——
     * 宁可没有，也不要显示一个从 1970 年开始数的数字。
     */
    private fun millisOfDay(now: Calendar, dayOffset: Int, minuteOfDay: Int?): Long {
        if (minuteOfDay == null) return 0L
        val c = now.clone() as Calendar
        c.add(Calendar.DAY_OF_MONTH, dayOffset)
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        c.set(Calendar.MINUTE, minuteOfDay % 60)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun dayLabel(off: Int, day: Int): String = when (off) {
        1 -> "明天"
        2 -> "后天"
        else -> "周" + "一二三四五六日"[day - 1]
    }

    private fun todayIndex(now: Calendar): Int {
        val dow = now.get(Calendar.DAY_OF_WEEK)
        return if (dow == Calendar.SUNDAY) 7 else dow - 1
    }

    private fun startMinutes(
        period: Int,
        periodTimes: List<Pair<String, String>> = Semester.periodTimes
    ): Int? = toMinutes(periodTimes.getOrNull(period - 1)?.first.orEmpty())

    private fun endMinutes(
        period: Int,
        periodTimes: List<Pair<String, String>> = Semester.periodTimes
    ): Int? = toMinutes(periodTimes.getOrNull(period - 1)?.second.orEmpty())

    private fun toMinutes(hhmm: String): Int? {
        if (hhmm.isBlank()) return null
        val parts = hhmm.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return h * 60 + m
    }

    /** 距离下节课的友好文案。 */
    fun countdownText(info: NextClassInfo): String = when {
        info.ongoing -> "正在上课"
        info.minutesUntil <= 0 -> "即将开始"
        info.minutesUntil < 60 -> "${info.minutesUntil} 分钟后"
        info.minutesUntil < 24 * 60 -> {
            val h = info.minutesUntil / 60
            val m = info.minutesUntil % 60
            if (m == 0) "$h 小时后" else "$h 小时 $m 分后"
        }
        else -> "${info.minutesUntil / (24 * 60)} 天后"
    }
}
