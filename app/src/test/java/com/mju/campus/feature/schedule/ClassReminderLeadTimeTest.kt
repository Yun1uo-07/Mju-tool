package com.mju.campus.feature.schedule

import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.notify.ClassReminderKind
import com.mju.campus.notify.ClassReminderPlanner
import com.mju.campus.notify.ClassReminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class ClassReminderLeadTimeTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val periods = listOf(
        "08:00" to "08:45",
        "08:55" to "09:40",
        "10:10" to "10:55"
    )

    @Test
    fun resolvedRemindBeforeMinutesClampsOutOfRangeValues() {
        assertEquals(15, AppSettings().resolvedRemindBeforeMinutes)
        assertEquals(1, AppSettings(remindBeforeMinutes = 0).resolvedRemindBeforeMinutes)
        assertEquals(1, AppSettings(remindBeforeMinutes = -10).resolvedRemindBeforeMinutes)
        assertEquals(45, AppSettings(remindBeforeMinutes = 45).resolvedRemindBeforeMinutes)
        assertEquals(120, AppSettings(remindBeforeMinutes = 240).resolvedRemindBeforeMinutes)
    }

    @Test
    fun plannerUsesCustomLeadMinutesForBeforeClassReminder() {
        val monday = LocalDate.of(2026, 9, 7)
        val weekStartMillis = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        val nowMillis = LocalDateTime.of(monday, LocalTime.of(7, 0)).atZone(zone).toInstant().toEpochMilli()
        val course = Course(
            id = "c1",
            name = "高等数学",
            location = "1B201",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = "1-16"
        )
        val settings = AppSettings(
            weekStartMillis = weekStartMillis,
            totalWeeks = 16,
            remindBeforeClass = true,
            remindBeforeMinutes = 35
        )

        val planned = ClassReminderPlanner.nextReminders(
            courses = listOf(course),
            settings = settings,
            nowMillis = nowMillis,
            periodTimes = periods,
            zone = zone
        )

        assertEquals(1, planned.size)
        val item = planned.first()
        assertEquals(ClassReminderKind.BEFORE, item.kind)
        val expectedTrigger = LocalDateTime.of(monday, LocalTime.of(7, 25))
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedTrigger, item.triggerAtMillis)

        val (title, body) = ClassReminders.formatNotificationContent(item, item.triggerAtMillis)
        assertEquals("1B201 · 35 分钟后上课", title)
        assertEquals("高等数学 · 08:00", body)
    }

    @Test
    fun plannerSkipsPastCustomLeadWindowAndMovesToNextCourse() {
        val monday = LocalDate.of(2026, 9, 7)
        val weekStartMillis = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        // 当前 07:40，距离 08:00 仅 20 分钟；若设置提前 30 分钟，则 07:30 已过期，应跳到下一节 10:10 的 09:40 提醒
        val nowMillis = LocalDateTime.of(monday, LocalTime.of(7, 40)).atZone(zone).toInstant().toEpochMilli()
        val c1 = Course(id = "c1", name = "早八", location = "1A101", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = "1-16")
        val c2 = Course(id = "c2", name = "数据结构", location = "2C302", dayOfWeek = 1, startPeriod = 3, endPeriod = 3, weeks = "1-16")
        val settings = AppSettings(
            weekStartMillis = weekStartMillis,
            totalWeeks = 16,
            remindBeforeClass = true,
            remindBeforeMinutes = 30
        )

        val planned = ClassReminderPlanner.nextReminders(
            courses = listOf(c1, c2),
            settings = settings,
            nowMillis = nowMillis,
            periodTimes = periods,
            zone = zone
        )

        assertTrue(planned.size == 1)
        assertEquals("数据结构", planned.first().course.name)
        val expectedTrigger = LocalDateTime.of(monday, LocalTime.of(9, 40))
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedTrigger, planned.first().triggerAtMillis)
    }
}
