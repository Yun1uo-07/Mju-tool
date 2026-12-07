package com.mju.campus.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mju.campus.MainActivity
import com.mju.campus.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 全 App 统一高可靠闹钟调度、通知渠道保障与分层诊断工具。
 *
 * 针对 Android 13–15 与国产 ROM（MIUI / HyperOS / ColorOS / OriginOS）的关键加固：
 * 1. 所有渠道统一显式声明 `IMPORTANCE_HIGH` + 默认通知铃声 + 震动波形 + `VISIBILITY_PUBLIC`；
 * 2. 闹钟优先使用 `AlarmManager.setAlarmClock`，并回传实际使用的调度模式便于自检；
 * 3. 提供「立即发通知（测横幅/铃声）」与「5 秒真实闹钟（带广播回执）」双通道自检，并支持一键直达系统渠道设置页开启悬浮横幅。
 */
object ReminderAlarms {

    const val ACTION_TEST_REMINDER = "com.mju.campus.REMINDER_SELF_TEST"
    const val TEST_CHANNEL_ID = "reminder_self_test_v2"
    private const val RC_TEST_ALARM = 8191
    private const val NOTIFY_TEST_ID = 8192

    data class HealthStatus(
        val notificationsEnabled: Boolean,
        val exactAlarmAllowed: Boolean,
        val ignoringBatteryOptimizations: Boolean,
        val testChannelImportance: Int
    ) {
        val allGood: Boolean
            get() = notificationsEnabled && exactAlarmAllowed && ignoringBatteryOptimizations
    }

    data class TestFeedback(
        val scheduledAtMillis: Long = 0L,
        val firedAtMillis: Long = 0L,
        val modeLabel: String = "",
        val deliveredToShade: Boolean = false,
        val detail: String = ""
    )

    private val _testFeedback = MutableStateFlow<TestFeedback?>(null)
    val testFeedback: StateFlow<TestFeedback?> = _testFeedback.asStateFlow()

    fun checkHealth(context: Context): HealthStatus {
        val app = context.applicationContext
        ensureHighPriorityChannel(
            context = app,
            channelId = TEST_CHANNEL_ID,
            name = "提醒自检测试",
            desc = "用于验证上课、备忘录与洗衣提醒能否横幅弹出并响铃"
        )
        val importance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(TEST_CHANNEL_ID)?.importance
                ?: NotificationManager.IMPORTANCE_HIGH
        } else {
            NotificationManager.IMPORTANCE_HIGH
        }
        return HealthStatus(
            notificationsEnabled = canPostNotifications(app),
            exactAlarmAllowed = canScheduleExact(app),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(app),
            testChannelImportance = importance
        )
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(true)
    }

    /** 统一创建带铃声、震动与锁屏可见的高优先级渠道。 */
    fun ensureHighPriorityChannel(
        context: Context,
        channelId: String,
        name: String,
        desc: String
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(channelId) != null) return
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val ch = NotificationChannel(channelId, name, NotificationManager.IMPORTANCE_HIGH).apply {
            description = desc
            setSound(soundUri, attrs)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 260L, 140L, 260L)
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        nm.createNotificationChannel(ch)
    }

    /** 在广播接收器异步读盘期间短暂持锁，防止息屏 Doze 下 CPU 中途休眠导致通知未发完。 */
    @SuppressLint("WakelockTimeout")
    fun acquireBriefWakeLock(context: Context, tag: String, timeoutMs: Long = 10_000L): PowerManager.WakeLock? {
        return runCatching {
            val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return null
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MjuCampus:$tag").apply {
                setReferenceCounted(false)
                acquire(timeoutMs)
            }
        }.getOrNull()
    }

    /**
     * 可靠调度单次闹钟：优先 `setAlarmClock`（穿透 Doze），依次降级 `setExactAndAllowWhileIdle` -> `setAndAllowWhileIdle`。
     * 返回实际生效的调度方式名称。
     */
    @SuppressLint("MissingPermission")
    fun scheduleReliable(
        context: Context,
        triggerAtMillis: Long,
        operation: PendingIntent,
        openTab: String = "schedule",
        showRequestCode: Int = 8190
    ): String {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return "无 AlarmManager"
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 500L)
        if (canScheduleExact(app)) {
            val showPi = PendingIntent.getActivity(
                app,
                showRequestCode,
                Intent(app, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_OPEN, openTab)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val setByClock = runCatching {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(safeTrigger, showPi), operation)
            }.isSuccess
            if (setByClock) return "AlarmClock 闹钟级"

            val setExact = runCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
            }.isSuccess
            if (setExact) return "Exact 精确唤醒"
        }
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
        }
        return "普通兼容闹钟（未获精确闹钟权限）"
    }

    /** 立即发出一条测试通知（绕过 AlarmManager，专用于验证系统通知栏 / 横幅 / 铃声是否被 ROM 屏蔽）。 */
    fun sendImmediateTestNotification(context: Context): String {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val ok = showSelfTestNotificationInternal(
            context = app,
            title = "闽江校园通 · 即时通知测试",
            body = "若未在顶部横幅弹出，请在下方点「去开悬浮横幅」允许本渠道横幅通知。"
        )
        val detail = if (ok) {
            "已向系统通知栏投递成功！如未在屏幕顶部弹出横幅，说明系统默认关闭了侧载应用的「悬浮通知」，点下方「去开悬浮横幅」即可。"
        } else {
            "系统未允许发送通知，请先开启通知权限。"
        }
        _testFeedback.value = TestFeedback(
            scheduledAtMillis = now,
            firedAtMillis = now,
            modeLabel = "即时直发",
            deliveredToShade = ok,
            detail = detail
        )
        return detail
    }

    /** 预约 5 秒后的端到端真实闹钟测试（AlarmManager → BroadcastReceiver → Notification）。 */
    fun scheduleSelfTest(context: Context, delaySeconds: Int = 5): String {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val triggerAt = now + delaySeconds.coerceIn(2, 60) * 1000L
        val pi = PendingIntent.getBroadcast(
            app,
            RC_TEST_ALARM,
            Intent(app, ClassReminderReceiver::class.java).setAction(ACTION_TEST_REMINDER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val mode = scheduleReliable(app, triggerAt, pi, openTab = "schedule", showRequestCode = 8193)
        _testFeedback.value = TestFeedback(
            scheduledAtMillis = now,
            firedAtMillis = 0L,
            modeLabel = mode,
            deliveredToShade = false,
            detail = "已通过「$mode」排程 ${delaySeconds} 秒后触发，请等待回执…"
        )
        return mode
    }

    internal fun showSelfTestNotification(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val prev = _testFeedback.value
        val elapsedSec = if (prev != null && prev.scheduledAtMillis > 0L) {
            ((now - prev.scheduledAtMillis) / 100.0).toInt() / 10.0
        } else 0.0
        val ok = showSelfTestNotificationInternal(
            context = app,
            title = "闽江校园通 · 闹钟提醒通路正常",
            body = "系统闹钟已准时唤醒（${if (elapsedSec > 0) "耗时 ${elapsedSec}s" else "已送达"}），上课与洗衣提醒将按时触发。"
        )
        _testFeedback.value = TestFeedback(
            scheduledAtMillis = prev?.scheduledAtMillis ?: now,
            firedAtMillis = now,
            modeLabel = prev?.modeLabel?.ifBlank { "系统闹钟" } ?: "系统闹钟",
            deliveredToShade = ok,
            detail = if (ok) {
                "系统闹钟广播已准时到达（${if (elapsedSec > 0) "耗时 ${elapsedSec}s" else "已送达"}）并写入通知栏！若顶部无弹窗请开「悬浮通知」。"
            } else {
                "闹钟广播已触发，但系统通知权限未开启导致未展示。"
            }
        )
    }

    private fun showSelfTestNotificationInternal(context: Context, title: String, body: String): Boolean {
        if (!canPostNotifications(context)) return false
        ensureHighPriorityChannel(
            context = context,
            channelId = TEST_CHANNEL_ID,
            name = "提醒自检测试",
            desc = "用于验证上课、备忘录与洗衣提醒能否横幅弹出并响铃"
        )
        val pi = PendingIntent.getActivity(
            context,
            8194,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "schedule")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val n = NotificationCompat.Builder(context, TEST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_mju)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setTicker(title)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 260L, 140L, 260L))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFY_TEST_ID, n)
            true
        }.getOrDefault(false)
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                data = Uri.parse("package:${context.packageName}")
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /** 直达系统渠道设置页，方便用户在 HyperOS / ColorOS / OriginOS 一键开启「悬浮通知 / 横幅 / 响铃」。 */
    fun openChannelSettings(context: Context, channelId: String = ClassReminders.CHANNEL_ID) {
        ensureHighPriorityChannel(
            context = context.applicationContext,
            channelId = channelId,
            name = if (channelId == TEST_CHANNEL_ID) "提醒自检测试" else "上课提醒",
            desc = "高优先级横幅与响铃提醒"
        )
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        if (runCatching { context.startActivity(intent) }.isFailure) {
            openNotificationSettings(context)
        }
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(direct) }.isSuccess
        if (!ok) {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }
}
