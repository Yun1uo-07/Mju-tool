package com.mju.campus.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 每天到点后，在后台查一次固定宿舍电费。 */
class ElectricityCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ElectricityDailyCheck.ACTION) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            try {
                ElectricityDailyCheck.runOnce(app)
            } catch (e: Exception) {
                Log.w("ElectricityCheck", "每日电费检查失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
