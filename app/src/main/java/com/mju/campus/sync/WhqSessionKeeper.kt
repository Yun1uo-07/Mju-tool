package com.mju.campus.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.whq.WhqElecClient
import com.mju.campus.data.whq.WhqSharedSession
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * 电费会话自动保活。
 *
 * 微后勤的 PHPSESSID 是标准 PHP session：没有固定 Expires，服务端按「最后一次请求」
 * 续期。只要 App 每 6 小时轻轻请求一次电费页，会话就不会因为闲置一天而失效。
 *
 * 注意：这只解决「闲置过期」。如果服务端 someday 改成绝对过期，仍然需要用户在微信里
 * 重新授权一次；App 会把失效状态送回电费页提示重新导入。
 */
object WhqSessionKeeper {

    const val ACTION = "com.mju.campus.electricity.KEEPALIVE"
    private const val REQUEST_CODE = 7624
    private val INTERVAL_MS = TimeUnit.HOURS.toMillis(6)

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context)
        runCatching { am.cancel(pi) }
        runCatching {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + INTERVAL_MS,
                INTERVAL_MS,
                pi
            )
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    fun reschedule(context: Context, enabled: Boolean) {
        if (enabled) schedule(context) else cancel(context)
    }

    /** 由 [WhqSessionKeepAliveReceiver] 在后台调用。返回会话是否仍然有效。 */
    suspend fun runOnce(context: Context): Boolean {
        val repo = AppRepository.get(context)
        val config = repo.whqConfig.first()
        val stored = runCatching { SecureStore.decrypt(config.cookieEnc) }.getOrDefault("")
        val cookie = stored.ifBlank { WhqSharedSession.cookie }
        if (cookie.isBlank()) return false
        val alive = runCatching { WhqElecClient.touch(cookie) }.getOrDefault(false)
        // 保活失败就是会话真的过期了，写进配置让界面持续提示，而不是等用户自己发现
        runCatching { repo.markWhqSessionExpired(!alive) }
        return alive
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, WhqSessionKeepAliveReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
