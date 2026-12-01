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
import com.mju.campus.data.CourseSource
import com.mju.campus.data.ScheduleDiff
import com.mju.campus.data.SecureStore
import com.mju.campus.data.jwglxt.JwglxtClient
import com.mju.campus.data.jwglxt.MjuCasClient
import com.mju.campus.widget.WidgetRefresher
import kotlinx.coroutines.flow.first

/**
 * 后台检查课表变动。
 *
 * ## 解决什么问题
 *
 * 老师临时调课/换教室，只有教务系统里能看到。以前必须"自己打开系统点进去看"，
 * 这个 App 就只是个离线课表。现在改成：后台每 3 小时静默拉一次，
 * 和本地比一次，**真有变化才发通知**，没变化完全不打扰。
 *
 * ## 为什么用 AlarmManager 而不是 WorkManager
 *
 * 这个 App 只需要"每几小时跑一次短任务"，WorkManager 会额外拖进
 * startup / room / sqlite 一整套依赖（APK 会大 1MB+）。AlarmManager 的非精确
 * 重复闹钟由系统统一批处理，省电策略下也能到点，代价小得多。
 *
 * ## 前提
 *
 * 必须能重新登录。也就是用户得在教务页勾过「记住密码」——
 * 不勾的话会话一过期就没法续，这个功能会静默跳过（不会报错打扰）。
 */
object ScheduleBackgroundSync {

    private const val REQUEST_CODE = 7523
    private const val ACTION = "com.mju.campus.sync.CHECK_SCHEDULE"
    private const val CHANNEL_ID = "schedule_change"

    /** 检查间隔：3 小时。课表一天最多变一两次，再密就是浪费电。 */
    private const val INTERVAL_MS = 3L * 60 * 60 * 1000

    /** 首次检查延迟：装好/打开 App 后 10 分钟先看一次 */
    private const val FIRST_DELAY_MS = 10L * 60 * 1000

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context)
        runCatching { am.cancel(pi) }
        runCatching {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + FIRST_DELAY_MS,
                INTERVAL_MS,
                pi
            )
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    /** AlarmManager 的重复闹钟不跨重启，开机后要重排。 */
    fun rescheduleIfEnabled(context: Context, enabled: Boolean) {
        if (enabled) schedule(context) else cancel(context)
    }

    /**
     * 真正干活的地方。由 [ScheduleSyncReceiver] 在后台线程调用。
     *
     * @return 是否有变化（主要给测试/日志用）
     */
    suspend fun runOnce(context: Context): Boolean {
        val repo = AppRepository.get(context)
        val settings = repo.settings.first()
        if (!settings.autoCheckSchedule) return false
        val config = repo.jwglConfig.first()

        val oldAll = repo.courses.first()
        val old = oldAll.filter { it.source == CourseSource.JWGL }
        if (old.isEmpty()) return false // 还没同步过课表，没有比对基准

        // ---- 拉新数据：先用会话，会话废了再用密码重登 ----
        var list = emptyList<com.mju.campus.data.Course>()
        val cookie = runCatching { SecureStore.decrypt(config.cookieEnc) }.getOrDefault("")
        if (cookie.isNotBlank()) {
            list = runCatching {
                JwglxtClient().fetchCoursesWithCookie(cookie, config.xnm, config.xqm)
            }.getOrDefault(emptyList())
        }

        if (list.isEmpty() && config.passwordEnc.isNotBlank()) {
            val pwd = runCatching { SecureStore.decrypt(config.passwordEnc) }.getOrDefault("")
            if (pwd.isNotBlank()) {
                val fresh = runCatching { MjuCasClient().login(config.username, pwd) }.getOrNull()
                if (!fresh.isNullOrBlank()) {
                    repo.saveJwglCookie(SecureStore.encrypt(fresh), config.xnm, config.xqm)
                    list = runCatching {
                        JwglxtClient().fetchCoursesWithCookie(fresh, config.xnm, config.xqm)
                    }.getOrDefault(emptyList())
                }
            }
        }

        if (list.isEmpty()) return false

        // ---- 比对 ----
        val changes = ScheduleDiff.diff(old, list)
        if (changes.isEmpty()) {
            // 内容没变也更新一下时间戳，避免每次前台都判定"该同步了"
            repo.markJwglSynced()
            return false
        }

        repo.replaceSyncedCourses(list)
        repo.markJwglSynced()
        runCatching { WidgetRefresher.refresh(context) }

        notify(context, changes)
        return true
    }

    // ---------------- 通知 ----------------

    private fun notify(context: Context, changes: List<ScheduleDiff.Change>) {
        ensureChannel(context)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        val summary = ScheduleDiff.summary(changes)
        val detail = changes.take(4).joinToString("\n") { "· ${it.courseName} ${it.detail}" }
        val more = if (changes.size > 4) "\n…还有 ${changes.size - 4} 条" else ""

        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("课表有变动 · $summary")
            .setContentText(changes.first().let { "${it.courseName} ${it.detail}" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail + more))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(1001, n) }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "课表变动",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "教务课表发生变化时提醒"
            }
        )
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ScheduleSyncReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
