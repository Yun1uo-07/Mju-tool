package com.mju.campus.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 定时轻轻访问电费页，续期 PHPSESSID；失败时不打扰用户，界面会显示会话状态。 */
class WhqSessionKeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WhqSessionKeeper.ACTION) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            try {
                WhqSessionKeeper.runOnce(app)
            } catch (e: Exception) {
                Log.w("WhqSessionKeeper", "电费会话保活失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
