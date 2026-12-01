package com.mju.campus.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 后台课表检查的闹钟接收器。
 *
 * 用 `goAsync()` 是因为要读 DataStore + 发网络请求，不能占用广播的主线程。
 */
class ScheduleSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.mju.campus.sync.CHECK_SCHEDULE") return

        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                ScheduleBackgroundSync.runOnce(app)
            } catch (e: Exception) {
                Log.w("ScheduleSyncReceiver", "后台检查课表失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
