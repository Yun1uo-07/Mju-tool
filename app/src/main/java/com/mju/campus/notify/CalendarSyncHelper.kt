package com.mju.campus.notify

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.Weeks
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * 手机系统日历课表同步引擎（真正 0 后台、0 耗电、MIUI / 小米手环 / 负一屏全联动）：
 *
 * - 将本学期全部课程按周次展开写入系统日历，每节课自动附带「课前 15 分钟」系统日历提醒；
 * - 所有写入的日程描述均带有专属标记 [EVENT_TAG]，重新同步或一键清理时**只删改本 App 创建的课程日程**，绝不误伤用户个人日程；
 * - 即使彻底关闭/划掉本 App，小米日历 / 系统日历依然 100% 准时推送横幅且零额外耗电。
 */
object CalendarSyncHelper {

    internal const val EVENT_TAG = "[MjuCampus·课表同步]"

    data class PlannedCalendarEvent(
        val title: String,
        val location: String,
        val description: String,
        val startMillis: Long,
        val endMillis: Long
    )

    data class SyncResult(
        val ok: Boolean,
        val writtenCount: Int = 0,
        val removedOldCount: Int = 0,
        val message: String
    )

    fun hasCalendarPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** 纯函数：把课程列表展开为本学期各周的具体日程时间戳，便于单测验证。 */
    fun buildSemesterEvents(
        courses: List<Course>,
        settings: AppSettings,
        periodTimes: List<Pair<String, String>>,
        zone: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<PlannedCalendarEvent> {
        if (courses.isEmpty()) return emptyList()
        val totalWeeks = settings.totalWeeks.coerceIn(1, 24)
        val firstMonday: LocalDate = if (settings.weekStartMillis > 0L) {
            Instant.ofEpochMilli(settings.weekStartMillis).atZone(zone).toLocalDate()
        } else {
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            today.minusDays((today.dayOfWeek.value - 1).toLong())
        }
        val cutoffMillis = nowMillis - 24 * 3600_000L // 仅写入昨天之后与未来课程，避免塞满已过去的旧周
        val out = ArrayList<PlannedCalendarEvent>()

        for (week in 1..totalWeeks) {
            val weekMonday = firstMonday.plusWeeks((week - 1).toLong())
            for (c in courses) {
                if (!Weeks.isActive(c, week)) continue
                val dow = c.dayOfWeek.coerceIn(1, 7)
                val date = weekMonday.plusDays((dow - 1).toLong())
                val startIdx = (c.startPeriod - 1).coerceIn(0, (periodTimes.size - 1).coerceAtLeast(0))
                val endPeriod = c.endPeriod.coerceAtLeast(c.startPeriod)
                val endIdx = (endPeriod - 1).coerceIn(startIdx, (periodTimes.size - 1).coerceAtLeast(0))
                val startTime = parseHm(periodTimes.getOrNull(startIdx)?.first) ?: continue
                val endTime = parseHm(periodTimes.getOrNull(endIdx)?.second) ?: startTime.plusMinutes(45)

                val startMillis = date.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
                val endMillis = date.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
                if (endMillis <= startMillis || endMillis < cutoffMillis) continue

                val desc = buildString {
                    append(EVENT_TAG)
                    append("\n第 ").append(week).append(" 周 · 第 ")
                    append(c.startPeriod).append("-").append(endPeriod).append(" 节")
                    if (c.teacher.isNotBlank()) append("\n教师：").append(c.teacher)
                    if (c.location.isNotBlank()) append("\n教室：").append(c.location)
                }
                out.add(
                    PlannedCalendarEvent(
                        title = c.name.ifBlank { "课程" },
                        location = c.location,
                        description = desc,
                        startMillis = startMillis,
                        endMillis = endMillis
                    )
                )
            }
        }
        return out.sortedBy { it.startMillis }
    }

    /** 将本学期课表同步到手机系统日历（先清理旧同步项，再批量写入带课前提醒的新日程）。 */
    fun syncCoursesToSystemCalendar(
        context: Context,
        courses: List<Course>,
        settings: AppSettings,
        periodTimes: List<Pair<String, String>>,
        remindBeforeMinutes: Int = 15
    ): SyncResult {
        if (!hasCalendarPermission(context)) {
            return SyncResult(false, message = "请先授予系统日历读写权限")
        }
        if (courses.isEmpty()) {
            return SyncResult(false, message = "当前没有课表数据，请先同步教务课表")
        }
        val calId = findPrimaryWritableCalendarId(context)
            ?: return SyncResult(false, message = "未找到可写入的系统日历账户，请先打开一次手机自带「日历」App")

        val events = buildSemesterEvents(courses, settings, periodTimes)
        if (events.isEmpty()) {
            return SyncResult(false, message = "本学期剩余周次暂无待同步课程（请检查开学第一周日期设置）")
        }

        val removed = clearSyncedEventsInternal(context)
        val resolver = context.contentResolver
        val tzId = TimeZone.getDefault().id
        var written = 0

        for (ev in events) {
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.TITLE, ev.title)
                put(CalendarContract.Events.EVENT_LOCATION, ev.location)
                put(CalendarContract.Events.DESCRIPTION, ev.description)
                put(CalendarContract.Events.DTSTART, ev.startMillis)
                put(CalendarContract.Events.DTEND, ev.endMillis)
                put(CalendarContract.Events.EVENT_TIMEZONE, tzId)
                put(CalendarContract.Events.HAS_ALARM, if (remindBeforeMinutes > 0) 1 else 0)
            }
            val uri = runCatching { resolver.insert(CalendarContract.Events.CONTENT_URI, values) }.getOrNull()
            val eventId = uri?.lastPathSegment?.toLongOrNull() ?: continue
            written++
            if (remindBeforeMinutes > 0) {
                val remValues = ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, remindBeforeMinutes)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                }
                runCatching { resolver.insert(CalendarContract.Reminders.CONTENT_URI, remValues) }
            }
        }

        return SyncResult(
            ok = written > 0,
            writtenCount = written,
            removedOldCount = removed,
            message = if (written > 0) {
                "已同步 $written 节课程到手机系统日历（含课前 ${remindBeforeMinutes} 分钟提醒，零后台零耗电）"
            } else {
                "写入系统日历失败，请检查手机日历权限设置"
            }
        )
    }

    /** 仅清除由本 App 写入的课程日程（按 [EVENT_TAG] 精准匹配，绝不影响个人日程）。 */
    fun clearSyncedEvents(context: Context): SyncResult {
        if (!hasCalendarPermission(context)) {
            return SyncResult(false, message = "请先授予系统日历权限")
        }
        val removed = clearSyncedEventsInternal(context)
        return SyncResult(
            ok = true,
            removedOldCount = removed,
            message = if (removed > 0) "已从系统日历清理 $removed 条课程日程" else "系统日历中暂无由本 App 同步的课程日程"
        )
    }

    private fun clearSyncedEventsInternal(context: Context): Int {
        return runCatching {
            context.contentResolver.delete(
                CalendarContract.Events.CONTENT_URI,
                "${CalendarContract.Events.DESCRIPTION} LIKE ?",
                arrayOf("%$EVENT_TAG%")
            )
        }.getOrDefault(0)
    }

    private fun findPrimaryWritableCalendarId(context: Context): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.VISIBLE
        )
        val cursor = runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                null
            )
        }.getOrNull() ?: return null

        var primaryId: Long? = null
        var visibleId: Long? = null
        var anyId: Long? = null
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val isPrimary = c.getInt(1) == 1
                val visible = c.getInt(3) == 1
                if (isPrimary && visible) {
                    primaryId = id
                    break
                }
                if (visible && visibleId == null) visibleId = id
                if (anyId == null) anyId = id
            }
        }
        return primaryId ?: visibleId ?: anyId
    }

    private fun parseHm(hm: String?): LocalTime? {
        if (hm.isNullOrBlank()) return null
        val parts = hm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, m) }.getOrNull()
    }
}
