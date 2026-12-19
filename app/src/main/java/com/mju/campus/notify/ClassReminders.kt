package com.mju.campus.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mju.campus.MainActivity
import com.mju.campus.R
import com.mju.campus.data.AppRepository
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleOccurrences
import com.mju.campus.data.Semester
import com.mju.campus.data.Weeks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

enum class ClassReminderKind {
    BEFORE,
    START,
    EARLY
}

data class PlannedClassReminder(
    val kind: ClassReminderKind,
    val triggerAtMillis: Long,
    val course: Course,
    val startTimeText: String,
    val classStartMillis: Long = triggerAtMillis
)

/**
 * 纯函数上课提醒规划器（无 Android 依赖，便于单元测试）。
 */
object ClassReminderPlanner {

    fun nextReminders(
        courses: List<Course>,
        settings: AppSettings,
        nowMillis: Long = System.currentTimeMillis(),
        periodTimes: List<Pair<String, String>> = Semester.periodTimes,
        zone: ZoneId = ZoneId.systemDefault(),
        adjustments: ScheduleAdjustments = ScheduleAdjustments()
    ): List<PlannedClassReminder> {
        if (courses.isEmpty()) return emptyList()
        if (!settings.remindBeforeClass && !settings.remindAtClassStart && !settings.remindEarlyMorning) {
            return emptyList()
        }

        val nowDt = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDateTime()
        val startDate = nowDt.toLocalDate().minusDays(1)
        for (dayOffset in 0..14) {
            val day = startDate.plusDays(dayOffset.toLong())
            val candidates = ArrayList<PlannedClassReminder>()

            // 当天课程的「15 分钟前」和「准点」提醒
            if (settings.remindBeforeClass || settings.remindAtClassStart) {
                for (course in coursesOnDay(courses, settings, day, zone, adjustments)) {
                    val startText = periodTimes.getOrNull(course.startPeriod - 1)?.first.orEmpty()
                    val startTime = parseTime(startText) ?: continue
                    val classStartDt = LocalDateTime.of(day, startTime)
                    val classStartMillis = classStartDt.atZone(zone).toInstant().toEpochMilli()
                    if (settings.remindBeforeClass) {
                        val beforeMillis = classStartDt.minusMinutes(15).atZone(zone).toInstant().toEpochMilli()
                        if (beforeMillis > nowMillis) {
                            candidates.add(
                                PlannedClassReminder(
                                    ClassReminderKind.BEFORE,
                                    beforeMillis,
                                    course,
                                    startText,
                                    classStartMillis
                                )
                            )
                        }
                    }
                    if (settings.remindAtClassStart) {
                        if (classStartMillis > nowMillis) {
                            candidates.add(
                                PlannedClassReminder(
                                    ClassReminderKind.START,
                                    classStartMillis,
                                    course,
                                    startText,
                                    classStartMillis
                                )
                            )
                        }
                    }
                }
            }

            // 前一天 22:00 提醒明天早八（startPeriod <= 2）
            if (settings.remindEarlyMorning) {
                val earlyCourse = coursesOnDay(courses, settings, day.plusDays(1), zone, adjustments)
                    .filter { it.startPeriod <= 2 }
                    .minByOrNull { it.startPeriod }
                if (earlyCourse != null) {
                    val earlyMillis = LocalDateTime.of(day, LocalTime.of(22, 0))
                        .atZone(zone).toInstant().toEpochMilli()
                    if (earlyMillis > nowMillis) {
                        val startText = periodTimes.getOrNull(earlyCourse.startPeriod - 1)?.first.orEmpty()
                        candidates.add(PlannedClassReminder(ClassReminderKind.EARLY, earlyMillis, earlyCourse, startText))
                    }
                }
            }

            val soonest = candidates.minOfOrNull { it.triggerAtMillis }
            if (soonest != null) {
                return candidates.filter { it.triggerAtMillis == soonest }
            }
        }
        return emptyList()
    }

    private fun coursesOnDay(
        courses: List<Course>,
        settings: AppSettings,
        day: LocalDate,
        zone: ZoneId,
        adjustments: ScheduleAdjustments = ScheduleAdjustments()
    ): List<Course> {
        if (settings.weekStartMillis > 0L && !adjustments.isEmpty) {
            return ScheduleOccurrences.coursesOnDate(
                courses = courses,
                weekStartMillis = settings.weekStartMillis,
                totalWeeks = settings.totalWeeks,
                targetDate = day,
                adjustments = adjustments,
                filterByWeek = true,
                zone = zone
            )
        }
        val dayMillis = day.atStartOfDay(zone).plusHours(12).toInstant().toEpochMilli()
        val week = if (settings.weekStartMillis > 0L) {
            val w = Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks, dayMillis)
            if (w <= 0) return emptyList()
            w
        } else {
            0
        }
        val dow = day.dayOfWeek.value // 1=Mon .. 7=Sun
        return courses.filter { c ->
            c.dayOfWeek == dow && (week == 0 || Weeks.isActive(c, week))
        }
    }

    private fun parseTime(hhmm: String): LocalTime? {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, m) }.getOrNull()
    }
}

/**
 * 上课提醒调度器：
 * - 只排最近一条未来提醒，到点后发通知并排下一条；
 * - 全版本优先通过 [ReminderAlarms.scheduleReliable] 走 `setAlarmClock` 闹钟级唤醒，免受 Doze 与 MIUI 对齐延迟。
 */
object ClassReminders {
    private const val ACTION_TICK = "com.mju.campus.CLASS_REMINDER"
    private const val EXTRA_WHEN = "epoch_millis"
    private const val EXTRA_TITLE = "fallback_title"
    private const val EXTRA_BODY = "fallback_body"
    const val CHANNEL_BASE_ID = "class_reminders_v3"
    private const val RC_ALARM = 8111

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    fun exactAllowed(context: Context): Boolean = ReminderAlarms.canScheduleExact(context)

    fun reschedule(context: Context) {
        val app = context.applicationContext
        scope.launch { lock.withLock { update(app, null, null, null) } }
    }

    internal fun handle(context: Context, intent: Intent, finished: () -> Unit) {
        val app = context.applicationContext
        val wakeLock = ReminderAlarms.acquireBriefWakeLock(app, "ClassReminder")
        if (intent.action == ReminderAlarms.ACTION_TEST_REMINDER) {
            val expectedMillis = intent.getLongExtra(ReminderAlarms.EXTRA_TEST_TARGET, 0L)
                .takeIf { it > 0L }
            scope.launch {
                try {
                    val style = runCatching { AppRepository.get(app).settings.first().resolvedReminderStyle }
                        .getOrDefault(com.mju.campus.data.ReminderStyle.VIBRATE)
                    ReminderAlarms.sendStylePreviewNotification(app, style, expectedMillis)
                } finally {
                    runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                    finished()
                }
            }
            return
        }
        scope.launch {
            try {
                val scheduled = intent.getLongExtra(EXTRA_WHEN, 0L)
                    .takeIf { intent.action == ACTION_TICK && it > 0L }
                val fbTitle = intent.getStringExtra(EXTRA_TITLE)
                val fbBody = intent.getStringExtra(EXTRA_BODY)
                lock.withLock { update(app, scheduled, fbTitle, fbBody) }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                finished()
            }
        }
    }

    /** 供「提醒设置」页展示下一条已就绪的上课提醒预览。 */
    fun nextReminderPreview(
        courses: List<Course>,
        settings: AppSettings,
        periodTimes: List<Pair<String, String>>,
        adjustments: ScheduleAdjustments = ScheduleAdjustments(),
        nowMillis: Long = System.currentTimeMillis()
    ): PlannedClassReminder? = ClassReminderPlanner.nextReminders(
        courses = courses,
        settings = settings,
        nowMillis = nowMillis,
        periodTimes = periodTimes,
        adjustments = adjustments
    ).firstOrNull()

    private suspend fun update(
        context: Context,
        scheduledMillis: Long?,
        fallbackTitle: String?,
        fallbackBody: String?
    ) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.first()
        val courses = repo.courses.first()
        val periodTimes = repo.scheduleTiming.first().toPairs()
        val adjustments = repo.scheduleAdjustments.first()
        val am = context.getSystemService(AlarmManager::class.java) ?: return

        val existing = PendingIntent.getBroadcast(
            context,
            RC_ALARM,
            Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        val now = System.currentTimeMillis()
        val style = settings.resolvedReminderStyle
        if (scheduledMillis != null && abs(now - scheduledMillis) <= 2 * 3600_000L) {
            val due = ClassReminderPlanner.nextReminders(
                courses = courses,
                settings = settings,
                nowMillis = scheduledMillis - 1L,
                periodTimes = periodTimes,
                adjustments = adjustments
            ).filter { it.triggerAtMillis == scheduledMillis }
            if (due.isNotEmpty()) {
                due.forEachIndexed { idx, item -> notify(context, item, idx, style, now) }
            } else if (!fallbackTitle.isNullOrBlank()) {
                // 兜底：若课表刚刷新或时钟微偏移导致毫秒反查未命中，仍投递已入队内容不静默丢单
                notifyRaw(context, fallbackTitle, fallbackBody.orEmpty(), 0, style)
            }
        }

        // 防止 AlarmClock 提前几百毫秒唤醒时 `now < scheduledMillis` 导致重复排同一条提醒
        val nextSearchFrom = maxOf(now, (scheduledMillis ?: 0L) + 1_000L)
        val next = ClassReminderPlanner.nextReminders(
            courses = courses,
            settings = settings,
            nowMillis = nextSearchFrom,
            periodTimes = periodTimes,
            adjustments = adjustments
        )
        val first = next.firstOrNull()
        val target = first?.triggerAtMillis
        if (target == null) {
            existing?.let {
                runCatching { am.cancel(it) }
                it.cancel()
            }
            return
        }

        val (titlePreview, bodyPreview) = formatNotificationContent(first, first.triggerAtMillis)
        val pi = PendingIntent.getBroadcast(
            context,
            RC_ALARM,
            Intent(context, ClassReminderReceiver::class.java)
                .setAction(ACTION_TICK)
                .putExtra(EXTRA_WHEN, target)
                .putExtra(EXTRA_TITLE, titlePreview)
                .putExtra(EXTRA_BODY, bodyPreview),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        ReminderAlarms.scheduleReliable(
            context = context,
            triggerAtMillis = target,
            operation = pi,
            openTab = "schedule",
            showRequestCode = 8112
        )
    }

    internal fun formatNotificationContent(
        item: PlannedClassReminder,
        nowMillis: Long = item.triggerAtMillis
    ): Pair<String, String> {
        val where = item.course.location.ifBlank { "教室待定" }
        val heading = when (item.kind) {
            ClassReminderKind.BEFORE -> {
                val remMin = ((item.classStartMillis - nowMillis + 30_000L) / 60_000L).toInt()
                when {
                    remMin >= 2 -> "$remMin 分钟后上课"
                    remMin == 1 -> "1 分钟后上课"
                    else -> "即将上课"
                }
            }
            ClassReminderKind.START -> "现在上课"
            ClassReminderKind.EARLY -> "明天有早八"
        }
        return "$where · $heading" to "${item.course.name} · ${item.startTimeText}"
    }

    private fun notify(
        context: Context,
        item: PlannedClassReminder,
        index: Int,
        style: com.mju.campus.data.ReminderStyle,
        nowMillis: Long
    ) {
        val (title, body) = formatNotificationContent(item, nowMillis)
        notifyRaw(context, title, body, index, style)
    }

    private fun notifyRaw(
        context: Context,
        title: String,
        body: String,
        index: Int,
        style: com.mju.campus.data.ReminderStyle
    ) {
        if (!canNotify(context)) return
        val channelId = ReminderAlarms.ensureStyledChannel(
            context = context,
            baseId = CHANNEL_BASE_ID,
            baseName = "上课提醒",
            desc = "课前 15 分钟、准点上课及前晚早八提醒",
            style = style
        )

        val pi = PendingIntent.getActivity(
            context,
            8140 + index,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "schedule")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notif_mju)
            .setContentTitle(title)
            .setContentText(body)
            .setTicker(title)
            .setContentIntent(pi)
            .setAutoCancel(true)
        ReminderAlarms.applyStyle(builder, style)
        runCatching { NotificationManagerCompat.from(context).notify(8200 + index, builder.build()) }
    }

    fun canNotify(context: Context): Boolean = ReminderAlarms.canPostNotifications(context)
}

class ClassReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        ClassReminders.handle(context, intent) { runCatching { pending.finish() } }
    }
}
