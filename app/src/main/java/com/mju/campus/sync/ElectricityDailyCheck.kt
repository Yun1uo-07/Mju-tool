package com.mju.campus.sync

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mju.campus.MainActivity
import com.mju.campus.R
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.whq.WhqElecClient
import com.mju.campus.data.whq.WhqRoom
import com.mju.campus.data.whq.WhqRoomCatalog
import com.mju.campus.data.whq.WhqSharedSession
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 固定宿舍电费的每日检查。
 *
 * 设计取舍：
 *  - 每天只查一次（低电量不是秒级事件，学校电量本身也是小时级更新）；
 *  - 用 AlarmManager 的重复闹钟，不引入 WorkManager 的整套依赖（和课表后台检查同一套思路）；
 *  - 只在「余额低于阈值」时发通知，平时完全静默；
 *  - 会话失效不反复轰炸，界面里会显示明确的“重新导入 PHPSESSID”提示。
 */
object ElectricityDailyCheck {

    const val ACTION = "com.mju.campus.electricity.CHECK"
    private const val REQUEST_CODE = 7623
    private const val CHANNEL_ID = "electricity_low"

    /** 每天 08:00 检查一次。 */
    private const val CHECK_HOUR = 8

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context)
        runCatching { am.cancel(pi) }
        runCatching {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                nextCheckAt(),
                TimeUnit.DAYS.toMillis(1),
                pi
            )
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    fun rescheduleIfEnabled(context: Context, enabled: Boolean) {
        if (enabled) schedule(context) else cancel(context)
    }

    /** 由 [ElectricityCheckReceiver] 在后台调用。返回是否发了低电量通知。 */
    suspend fun runOnce(context: Context): Boolean {
        val repo = AppRepository.get(context)
        val config = repo.whqConfig.first()
        if (!config.dailyCheck || !config.hasRoom ||
            (!config.hasCookie && !WhqSharedSession.configured)
        ) return false

        val storedCookie = runCatching { SecureStore.decrypt(config.cookieEnc) }.getOrDefault("")
        val cookie = storedCookie.ifBlank { WhqSharedSession.cookie }
        if (cookie.isBlank()) return false

        val configuredRoom = WhqRoom(
            areaId = config.areaId,
            areaName = config.areaName,
            buildingId = config.buildingId,
            buildingName = config.buildingName,
            roomId = config.roomId,
            roomName = config.roomName
        )
        val room = WhqRoomCatalog.resolve(
            context = context,
            areaId = configuredRoom.areaId,
            buildingId = configuredRoom.buildingId,
            roomId = configuredRoom.roomId,
            buildingName = configuredRoom.buildingName,
            roomName = configuredRoom.roomName
        ) ?: configuredRoom
        if (room != configuredRoom) {
            repo.saveWhqRoom(room)
        }
        val outcome = runCatching { WhqElecClient.query(cookie, room) }
        val reading = outcome.getOrNull()
        if (reading == null) {
            // 后台这一轮失败了：如果原因是会话过期，标记下来，界面会一直提示到重新导入。
            if (outcome.exceptionOrNull() is com.mju.campus.data.whq.WhqSessionExpiredException) {
                runCatching { repo.markWhqSessionExpired(true) }
            }
            return false
        }
        runCatching { repo.markWhqSessionExpired(false) }
        val now = System.currentTimeMillis()
        val low = reading.balance < config.threshold
        val alreadyNotifiedToday = sameDay(config.lastNotifiedAt, now)
        repo.saveWhqReading(
            balance = reading.balance,
            checkedAt = now,
            notifiedAt = if (low && !alreadyNotifiedToday) now else null
        )
        if (low && !alreadyNotifiedToday) {
            notifyLow(context, config.roomLabel, reading.balance, config.threshold)
            return true
        }
        return false
    }

    private fun nextCheckAt(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, CHECK_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    private fun sameDay(a: Long, b: Long): Boolean {
        if (a <= 0L) return false
        val ca = Calendar.getInstance().apply { timeInMillis = a }
        val cb = Calendar.getInstance().apply { timeInMillis = b }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
            ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    private fun notifyLow(context: Context, roomLabel: String, balance: Double, threshold: Double) {
        ensureChannel(context)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_OPEN, "electricity")
        }
        val pi = PendingIntent.getActivity(
            context,
            2001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val balanceText = if (balance == balance.toLong().toDouble()) {
            "%.0f".format(balance)
        } else {
            "%.2f".format(balance)
        }
        val thresholdText = if (threshold == threshold.toLong().toDouble()) {
            "%.0f".format(threshold)
        } else {
            "%.2f".format(threshold)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("宿舍电量低了")
            .setContentText("$roomLabel 剩余 $balanceText 度（阈值 $thresholdText 度），该充电费了")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$roomLabel 剩余 $balanceText 度，已低于你设置的 $thresholdText 度。打开 App 查看，或去微信充值。")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(2001, notification) }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "宿舍电费提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "宿舍电量低于设定阈值时提醒"
            }
        )
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ElectricityCheckReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
