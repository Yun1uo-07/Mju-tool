package com.mju.campus.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mju.campus.MainActivity
import com.mju.campus.R

/**
 * 全 App 统一高可靠闹钟调度与权限体检工具。
 *
 * 根治国产系统（MIUI / HyperOS / ColorOS / OriginOS）提醒不响的三项关键保障：
 * 1. 优先使用 `AlarmManager.setAlarmClock`：系统视作用户级闹钟，穿透 Doze 与应用待机桶，绝不延迟吞单；
 * 2. Manifest 同时声明 `USE_EXACT_ALARM` 与 `SCHEDULE_EXACT_ALARM`，覆盖 Android 12–15 全机型；
 * 3. 所有通知统一使用单色矢量小图标 [R.drawable.ic_notif_mju] + HIGH 重要度渠道 + 响铃震动。
 */
object ReminderAlarms {

    const val ACTION_TEST_REMINDER = "com.mju.campus.REMINDER_SELF_TEST"
    private const val TEST_CHANNEL_ID = "reminder_self_test"
    private const val RC_TEST_ALARM = 8191
    private const val NOTIFY_TEST_ID = 8192

    data class HealthStatus(
        val notificationsEnabled: Boolean,
        val exactAlarmAllowed: Boolean,
        val ignoringBatteryOptimizations: Boolean
    ) {
        val allGood: Boolean
            get() = notificationsEnabled && exactAlarmAllowed && ignoringBatteryOptimizations
    }

    fun checkHealth(context: Context): HealthStatus {
        val app = context.applicationContext
        val notifOk = canPostNotifications(app)
        val exactOk = canScheduleExact(app)
        val batteryOk = isIgnoringBatteryOptimizations(app)
        return HealthStatus(
            notificationsEnabled = notifOk,
            exactAlarmAllowed = exactOk,
            ignoringBatteryOptimizations = batteryOk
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

    /**
     * 可靠调度单次闹钟：优先 `setAlarmClock`（穿透国产系统 Doze），依次降级 `setExactAndAllowWhileIdle` -> `setAndAllowWhileIdle`。
     */
    @SuppressLint("MissingPermission")
    fun scheduleReliable(
        context: Context,
        triggerAtMillis: Long,
        operation: PendingIntent,
        openTab: String = "schedule",
        showRequestCode: Int = 8190
    ) {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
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
            if (setByClock) return

            val setExact = runCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
            }.isSuccess
            if (setExact) return
        }
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
        }
    }

    /** 预约 5 秒后的端到端真实闹钟测试通知（验证 AlarmManager → BroadcastReceiver → Notification 全链路）。 */
    fun scheduleSelfTest(context: Context, delaySeconds: Int = 5): Long {
        val app = context.applicationContext
        val triggerAt = System.currentTimeMillis() + delaySeconds.coerceIn(2, 60) * 1000L
        val pi = PendingIntent.getBroadcast(
            app,
            RC_TEST_ALARM,
            Intent(app, ClassReminderReceiver::class.java).setAction(ACTION_TEST_REMINDER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleReliable(app, triggerAt, pi, openTab = "schedule", showRequestCode = 8193)
        return triggerAt
    }

    internal fun showSelfTestNotification(context: Context) {
        val app = context.applicationContext
        if (!canPostNotifications(app)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(TEST_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(TEST_CHANNEL_ID, "提醒自检测试", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "用于验证上课、备忘录与洗衣提醒通路是否正常"
                        enableVibration(true)
                        enableLights(true)
                    }
                )
            }
        }
        val pi = PendingIntent.getActivity(
            app,
            8194,
            Intent(app, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "schedule")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(app, TEST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_mju)
            .setContentTitle("闽江校园通 · 提醒通路正常")
            .setContentText("系统闹钟已准时触发！上课、备忘录与洗衣提醒均将按时送达。")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()
        runCatching { NotificationManagerCompat.from(app).notify(NOTIFY_TEST_ID, n) }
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
