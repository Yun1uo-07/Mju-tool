package com.mju.campus.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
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
import com.mju.campus.data.ReminderStyle

/**
 * 全 App 统一提醒调度、三档静音/轻震渠道管理与 MIUI 12.5 / 国产 ROM 适配工具。
 *
 * 核心保障：
 * 1. 默认「仅震动横幅」：无声轻震 + 顶部横幅，教室里绝不响铃社死；另可选「纯静音横幅」或「响铃+震动」；
 * 2. 全版本（Android 8–15，含 MIUI 12.5 / HyperOS / ColorOS / OriginOS）优先使用 `setAlarmClock`：
 *    `setExactAndAllowWhileIdle` 在 Doze 与 MIUI PowerKeeper 下会被合并延迟 5–15 分钟，
 *    只有 `setAlarmClock` 能强制系统提前退出 Doze、秒级准时投递；
 * 3. 提供 MIUI / ColorOS / OriginOS「自启动管理」一键跳转与「锁屏 15 秒定时实测」。
 */
object ReminderAlarms {

    const val ACTION_TEST_REMINDER = "com.mju.campus.REMINDER_SELF_TEST"
    const val EXTRA_TEST_TARGET = "test_target_millis"
    private const val NOTIFY_TEST_ID = 8192

    private val VIBRATE_GENTLE = longArrayOf(0L, 180L, 100L, 180L)

    data class HealthStatus(
        val notificationsEnabled: Boolean,
        val exactAlarmAllowed: Boolean,
        val needsExactAlarmSetting: Boolean,
        val ignoringBatteryOptimizations: Boolean,
        val isMiuiOrChineseOem: Boolean
    ) {
        val allGood: Boolean
            get() = notificationsEnabled && exactAlarmAllowed && ignoringBatteryOptimizations
    }

    fun checkHealth(context: Context): HealthStatus {
        val app = context.applicationContext
        cleanupLegacyTestChannels(app)
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val isCnOem = manufacturer.contains("xiaomi") || manufacturer.contains("redmi") ||
            manufacturer.contains("poco") || manufacturer.contains("oppo") ||
            manufacturer.contains("realme") || manufacturer.contains("oneplus") ||
            manufacturer.contains("vivo") || manufacturer.contains("iqoo") ||
            manufacturer.contains("huawei") || manufacturer.contains("honor")
        return HealthStatus(
            notificationsEnabled = canPostNotifications(app),
            exactAlarmAllowed = canScheduleExact(app),
            needsExactAlarmSetting = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(app),
            isMiuiOrChineseOem = isCnOem
        )
    }

    /** 清理旧版残留的多余独立测试通知渠道，避免系统通知管理里出现两个测试项。 */
    fun cleanupLegacyTestChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.deleteNotificationChannel("reminder_self_test") }
        runCatching { nm.deleteNotificationChannel("reminder_self_test_v2") }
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

    /** 在实际投递时复查权限。权限也可能在检查与系统调用之间被撤销。 */
    internal fun postIfAllowed(context: Context, id: Int, notification: Notification): Boolean {
        if (!canPostNotifications(context)) return false
        return try {
            val manager = NotificationManagerCompat.from(context)
            val channel = notification.channelId?.let { manager.getNotificationChannel(it) }
            if (channel?.importance == NotificationManager.IMPORTANCE_NONE) return false
            manager.notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(true)
    }

    /** 为任意基础渠道按提醒风格生成对应渠道 ID，确保切换无声/轻震/响铃在 Android 8+ 立即生效。 */
    fun styledChannelId(baseId: String, style: ReminderStyle): String = "${baseId}_${style.code}"

    /** 创建与 [style] 严格匹配的提醒渠道（仅震动 / 纯静音 / 响铃+震动）。 */
    fun ensureStyledChannel(
        context: Context,
        baseId: String,
        baseName: String,
        desc: String,
        style: ReminderStyle
    ): String {
        val channelId = styledChannelId(baseId, style)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return channelId
        val nm = context.getSystemService(NotificationManager::class.java) ?: return channelId
        if (nm.getNotificationChannel(channelId) != null) return channelId

        val suffix = when (style) {
            ReminderStyle.VIBRATE -> "（仅震动）"
            ReminderStyle.SILENT -> "（纯静音）"
            ReminderStyle.SOUND -> "（响铃）"
        }
        val ch = NotificationChannel(channelId, "$baseName$suffix", NotificationManager.IMPORTANCE_HIGH).apply {
            description = desc
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            when (style) {
                ReminderStyle.VIBRATE -> {
                    setSound(null, null)
                    enableVibration(true)
                    vibrationPattern = VIBRATE_GENTLE
                    enableLights(true)
                }
                ReminderStyle.SILENT -> {
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                }
                ReminderStyle.SOUND -> {
                    val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    setSound(soundUri, attrs)
                    enableVibration(true)
                    vibrationPattern = VIBRATE_GENTLE
                    enableLights(true)
                }
            }
        }
        nm.createNotificationChannel(ch)
        return channelId
    }

    /** 按用户提醒风格配置通知构建器，确保无声模式绝不发声。 */
    fun applyStyle(builder: NotificationCompat.Builder, style: ReminderStyle): NotificationCompat.Builder {
        builder
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        when (style) {
            ReminderStyle.VIBRATE -> {
                builder.setSound(null)
                    .setVibrate(VIBRATE_GENTLE)
            }
            ReminderStyle.SILENT -> {
                builder.setSilent(true)
                    .setSound(null)
            }
            ReminderStyle.SOUND -> {
                builder.setDefaults(NotificationCompat.DEFAULT_ALL)
            }
        }
        return builder
    }

    /** 在广播接收器异步读盘期间短暂持锁，防止息屏 Doze 下 CPU 中途休眠。 */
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
     * 全版本优先采用 `AlarmManager.setAlarmClock` 闹钟级定时唤醒：
     * - `setExactAndAllowWhileIdle` 在 Android Doze 下每 9 分钟限流一次，且 MIUI / 国产 ROM 省电守护
     *   常将其延迟对齐 5–15 分钟（导致「课前 15 分钟提醒」拖到快上课时才弹出）；
     * - `setAlarmClock` 是 Android 唯一完全免受 Doze 限流与 ROM 对齐延迟的 API，系统会在到点前提前唤醒 CPU，
     *   确保秒级准时触发（Android 8–11 无需额外授权；Android 12+ 需精确闹钟权限）。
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
        // 先取消旧闹钟，避免 MIUI 上沿用旧的普通对齐桶导致延迟
        runCatching { am.cancel(operation) }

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
            if (setByClock) return "AlarmClock 闹钟级（免休眠延迟）"

            val setExact = runCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
            }.isSuccess
            if (setExact) return "Exact 精确唤醒"
        }
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
        }
        return "普通兼容唤醒（可能延迟）"
    }

    /** 预约一条 N 秒后触发的真实 AlarmClock 提醒，供用户锁屏实测是否秒级准时。 */
    fun scheduleDelayedSelfTest(context: Context, delaySeconds: Int = 15): String {
        val app = context.applicationContext
        val triggerAt = System.currentTimeMillis() + delaySeconds.coerceIn(5, 120) * 1000L
        val pi = PendingIntent.getBroadcast(
            app,
            8195,
            Intent(app, ClassReminderReceiver::class.java)
                .setAction(ACTION_TEST_REMINDER)
                .putExtra(EXTRA_TEST_TARGET, triggerAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return scheduleReliable(
            context = app,
            triggerAtMillis = triggerAt,
            operation = pi,
            openTab = "schedule",
            showRequestCode = 8196
        )
    }

    /**
     * 精简后的单一测试入口：直接使用当前选定的上课提醒风格发送一条真实预览通知，
     * 绝不创建多余的独立测试渠道。若传入 [expectedTriggerMillis] 则附带实测误差秒数。
     */
    fun sendStylePreviewNotification(
        context: Context,
        style: ReminderStyle,
        expectedTriggerMillis: Long? = null
    ): Boolean {
        val app = context.applicationContext
        cleanupLegacyTestChannels(app)
        if (!canPostNotifications(app)) return false
        val channelId = ensureStyledChannel(
            context = app,
            baseId = ClassReminders.CHANNEL_BASE_ID,
            baseName = "上课提醒",
            desc = "课前 15 分钟、准点上课及前晚早八提醒",
            style = style
        )
        val pi = PendingIntent.getActivity(
            app,
            8194,
            Intent(app, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "schedule")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val (title, body) = if (expectedTriggerMillis != null && expectedTriggerMillis > 0L) {
            val deltaMs = System.currentTimeMillis() - expectedTriggerMillis
            val deltaSec = deltaMs / 1000.0
            val sign = if (deltaSec >= 0) "+" else ""
            val driftText = String.format(java.util.Locale.US, "%s%.1f 秒", sign, deltaSec)
            val verdict = if (kotlin.math.abs(deltaMs) <= 5_000L) {
                "准时到达（偏差 $driftText）"
            } else {
                "延迟到达（偏差 $driftText，请检查自启动/省电无限制）"
            }
            "锁屏定时实测 · $verdict" to "模式：${style.label} · 已走系统 AlarmClock 闹钟级通道"
        } else {
            "3A216 · 15 分钟后上课（效果预览）" to "当前模式：${style.label} · ${style.subtitle}"
        }
        val builder = NotificationCompat.Builder(app, channelId)
            .setSmallIcon(R.drawable.ic_notif_mju)
            .setContentTitle(title)
            .setContentText(body)
            .setTicker(title)
            .setContentIntent(pi)
            .setAutoCancel(true)
        applyStyle(builder, style)
        return postIfAllowed(app, NOTIFY_TEST_ID, builder.build())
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

    fun openChannelSettings(context: Context, style: ReminderStyle) {
        val app = context.applicationContext
        val channelId = ensureStyledChannel(
            context = app,
            baseId = ClassReminders.CHANNEL_BASE_ID,
            baseName = "上课提醒",
            desc = "课前 15 分钟、准点上课及前晚早八提醒",
            style = style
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

    /** 一键直达 MIUI / ColorOS / OriginOS / 华为「自启动管理」，允许系统按时唤醒定时广播（不常驻后台）。 */
    fun openAutostartSettings(context: Context) {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            ),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent().setComponent(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
            ),
            Intent().setComponent(
                ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")
            ),
            Intent().setComponent(
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
            ),
            Intent().setComponent(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            )
        )
        for (it in candidates) {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(it) }.isSuccess) return
        }
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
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
