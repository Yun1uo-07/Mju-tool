package com.mju.campus.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mju.campus.MainActivity
import com.mju.campus.R

/**
 * 洗衣完成取衣提醒（使用系统 AlarmManager 一次性触发，不常驻后台耗电）。
 */
object WasherReminders {

    const val ACTION_DONE = "com.mju.campus.WASHER_DONE_REMINDER"
    private const val EXTRA_DEVICE = "device_name"
    private const val CHANNEL_ID = "washer_done_reminders"
    private const val RC_ALARM = 7521
    private const val NOTIFY_ID = 7522
    private const val RC_OPEN = 7523

    /** 预约 [delayMinutes] 分钟后的「洗完取衣」提醒，返回预计提醒时间戳（ms）。 */
    fun schedule(context: Context, deviceName: String, delayMinutes: Int): Long {
        val app = context.applicationContext
        val safeMinutes = delayMinutes.coerceIn(1, 240)
        val triggerAt = System.currentTimeMillis() + safeMinutes * 60_000L
        val am = app.getSystemService(AlarmManager::class.java) ?: return triggerAt
        val pi = alarmIntent(app, deviceName)
        runCatching { am.cancel(pi) }
        ReminderAlarms.scheduleReliable(
            context = app,
            triggerAtMillis = triggerAt,
            operation = pi,
            openTab = "washer",
            showRequestCode = 7524
        )
        return triggerAt
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(alarmIntent(app, "")) }
    }

    internal fun showDoneNotification(
        context: Context,
        deviceName: String,
        customBody: String? = null
    ) {
        if (!ReminderAlarms.canPostNotifications(context)) return
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, "washer")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentPi = PendingIntent.getActivity(
            context,
            RC_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = if (deviceName.isNotBlank()) "洗衣机 $deviceName" else "宿舍洗衣机"
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_mju)
            .setContentTitle("洗衣已完成，记得取衣")
            .setContentText(customBody ?: "$label 预计已洗完，请及时前往取出衣物")
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPi)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFY_ID, notif)
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "洗衣完成提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "宿舍洗衣倒计时结束或设备变空闲时提醒取衣"
            enableVibration(true)
            enableLights(true)
        }
        nm.createNotificationChannel(ch)
    }

    private fun alarmIntent(context: Context, deviceName: String): PendingIntent {
        val intent = Intent(context, WasherReminderReceiver::class.java)
            .setAction(ACTION_DONE)
            .putExtra(EXTRA_DEVICE, deviceName)
        return PendingIntent.getBroadcast(
            context,
            RC_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class WasherReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WasherReminders.ACTION_DONE) return
        val dev = intent.getStringExtra("device_name").orEmpty()
        WasherReminders.showDoneNotification(context.applicationContext, dev)
    }
}
