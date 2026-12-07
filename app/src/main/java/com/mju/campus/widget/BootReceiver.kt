package com.mju.campus.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.mju.campus.data.AppRepository
import com.mju.campus.notify.ClassReminders
import com.mju.campus.notify.NoteReminders
import com.mju.campus.sync.ScheduleBackgroundSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 开机 / 应用更新后恢复所有闹钟。
 *
 * AlarmManager 里的闹钟**不跨重启**：手机一关机，之前排好的
 * "下一节课开始/结束"和"每 3 小时查课表"就全没了。
 * 不补这一步，用户重启后会以为小组件和变动提醒都坏了。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val exactChangedAction = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        } else {
            ""
        }
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            intent.action != Intent.ACTION_TIME_CHANGED &&
            intent.action != Intent.ACTION_TIMEZONE_CHANGED &&
            (exactChangedAction.isEmpty() || intent.action != exactChangedAction)
        ) return

        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            try {
                val settings = runCatching { AppRepository.get(app).settings.first() }.getOrNull()
                ScheduleBackgroundSync.rescheduleIfEnabled(app, settings?.autoCheckSchedule == true)
                ClassReminders.reschedule(app)
                NoteReminders.reschedule(app)
                val whq = runCatching { AppRepository.get(app).whqConfig.first() }.getOrNull()
                com.mju.campus.sync.ElectricityDailyCheck.rescheduleIfEnabled(app, whq?.dailyCheck == true)
                NextClassWidget.refresh(app)
            } catch (e: Exception) {
                Log.w("BootReceiver", "开机后恢复闹钟失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
