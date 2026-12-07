package com.mju.campus.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mju.campus.MainActivity
import com.mju.campus.R
import com.mju.campus.data.AppRepository
import com.mju.campus.data.leshuang.LeshuangController
import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangMachineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 乐爽洗衣机实时盯防状态（暴露给 UI 展示当前正在盯防的设备）。
 */
data class LeshuangWatchState(
    val sn: Int,
    val label: String,
    val startedAtMillis: Long,
    val lastCheckMillis: Long,
    val lastState: LeshuangMachineState,
    val lastStateLabel: String,
    val remainingMinutes: Int,
    val sawRunning: Boolean,
    val checkCount: Int = 0
)

/**
 * 纯函数状态机判定器（便于单元测试覆盖「运行中→空闲」「初始空闲等待启动→运行中→空闲」「异常不误报」）。
 */
object LeshuangWatchEvaluator {
    data class Decision(
        val shouldNotifyDone: Boolean,
        val nextSawRunning: Boolean,
        val progressHint: String
    )

    fun evaluate(
        prevSawRunning: Boolean,
        machine: LeshuangMachine,
        label: String
    ): Decision {
        return when (machine.state) {
            LeshuangMachineState.RUNNING -> {
                val remainHint = if (machine.remainingMinutes > 0) "，预计剩 ${machine.remainingMinutes} 分钟" else ""
                Decision(
                    shouldNotifyDone = false,
                    nextSawRunning = true,
                    progressHint = "$label 运行中$remainHint"
                )
            }
            LeshuangMachineState.RESERVED -> {
                Decision(
                    shouldNotifyDone = false,
                    nextSawRunning = true,
                    progressHint = "$label 已预约/准备启动中"
                )
            }
            LeshuangMachineState.IDLE -> {
                if (prevSawRunning) {
                    Decision(
                        shouldNotifyDone = true,
                        nextSawRunning = true,
                        progressHint = "$label 已结束并恢复空闲"
                    )
                } else {
                    // 用户先点盯防、尚未付款启动：持续等待变为运行中
                    Decision(
                        shouldNotifyDone = false,
                        nextSawRunning = false,
                        progressHint = "$label 当前空闲，等待启动洗衣…"
                    )
                }
            }
            LeshuangMachineState.OFFLINE, LeshuangMachineState.FAULT, LeshuangMachineState.UNKNOWN -> {
                Decision(
                    shouldNotifyDone = false,
                    nextSawRunning = prevSawRunning,
                    progressHint = "$label 当前状态：${machine.stateLabel}，继续监测中"
                )
            }
        }
    }
}

/**
 * 乐爽洗衣机状态自动盯防轻量前台服务：
 * - 每 60 秒直连国内 `applet.cooleasy.net` 查一次该单台机器状态（~50ms，极低耗电）；
 * - 检测到状态从「运行中/预约中」变为「空闲」时，立刻发出高优先级响铃震动通知并自动停止服务；
 * - 若用户启动盯防时机器刚处于空闲（正要去微信付款），会先等待它进入「运行中」，再在它回到「空闲」时提醒；
 * - 通知栏常驻静音进度条并附带「停止盯防」按钮；最长 3 小时安全超时自动退出。
 */
class LeshuangWatchService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopWatchingInternal()
                return START_NOT_STICKY
            }
            ACTION_CHECK_NOW -> {
                val cur = _activeWatch.value
                if (cur != null) {
                    startPollLoop(cur.sn, cur.label, cur.sawRunning, cur.startedAtMillis)
                }
                return START_NOT_STICKY
            }
            else -> {
                val sn = intent?.getIntExtra(EXTRA_SN, 0) ?: 0
                if (sn <= 0) {
                    stopWatchingInternal()
                    return START_NOT_STICKY
                }
                val label = intent?.getStringExtra(EXTRA_LABEL)?.ifBlank { "乐爽 #$sn" } ?: "乐爽 #$sn"
                val initialRunning = intent?.getBooleanExtra(EXTRA_INITIAL_RUNNING, false) ?: false
                ensureProgressChannel()
                val initState = LeshuangWatchState(
                    sn = sn,
                    label = label,
                    startedAtMillis = System.currentTimeMillis(),
                    lastCheckMillis = System.currentTimeMillis(),
                    lastState = if (initialRunning) LeshuangMachineState.RUNNING else LeshuangMachineState.IDLE,
                    lastStateLabel = if (initialRunning) "运行中" else "等待启动",
                    remainingMinutes = 0,
                    sawRunning = initialRunning
                )
                _activeWatch.value = initState
                promoteForeground(
                    buildProgressNotification(
                        title = "正在盯防 · $label",
                        text = if (initialRunning) "每 60 秒检测一次，变空闲/结束立刻响铃提醒" else "等待洗衣机启动，洗完变空闲将自动提醒"
                    )
                )
                startPollLoop(sn, label, initialRunning, initState.startedAtMillis)
                return START_NOT_STICKY
            }
        }
    }

    private fun startPollLoop(sn: Int, label: String, initialSawRunning: Boolean, startedAt: Long) {
        pollJob?.cancel()
        pollJob = serviceScope.launch {
            val controller = LeshuangController(AppRepository.get(applicationContext))
            var sawRunning = initialSawRunning
            var count = 0
            while (isActive) {
                val elapsed = System.currentTimeMillis() - startedAt
                if (elapsed >= MAX_WATCH_DURATION_MS) {
                    WasherReminders.showDoneNotification(
                        context = applicationContext,
                        deviceName = label,
                        customBody = "已连续盯防 $label 满 3 小时，自动停止监测，请确认洗衣状态。"
                    )
                    stopWatchingInternal()
                    return@launch
                }

                count++
                val machine = runCatching { controller.querySingleMachine(sn.toString()) }.getOrNull()
                val now = System.currentTimeMillis()
                if (machine != null) {
                    val decision = LeshuangWatchEvaluator.evaluate(sawRunning, machine, label)
                    sawRunning = decision.nextSawRunning
                    _activeWatch.value = LeshuangWatchState(
                        sn = sn,
                        label = label,
                        startedAtMillis = startedAt,
                        lastCheckMillis = now,
                        lastState = machine.state,
                        lastStateLabel = machine.stateLabel,
                        remainingMinutes = machine.remainingMinutes,
                        sawRunning = sawRunning,
                        checkCount = count
                    )
                    if (decision.shouldNotifyDone) {
                        WasherReminders.showDoneNotification(
                            context = applicationContext,
                            deviceName = label,
                            customBody = "$label 已停止运行并恢复空闲，请及时前往取衣！"
                        )
                        stopWatchingInternal()
                        return@launch
                    } else {
                        val elapsedMin = ((now - startedAt) / 60_000L).toInt().coerceAtLeast(0)
                        updateProgressNotification(
                            title = "正在盯防 · $label",
                            text = "${decision.progressHint}（已盯 ${elapsedMin} 分钟）"
                        )
                    }
                } else {
                    updateProgressNotification(
                        title = "正在盯防 · $label",
                        text = "网络波动，将在 60 秒后重试检测…"
                    )
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun promoteForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIFY_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(PROGRESS_NOTIFY_ID, notification)
        }
    }

    private fun updateProgressNotification(title: String, text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(PROGRESS_NOTIFY_ID, buildProgressNotification(title, text)) }
    }

    private fun buildProgressNotification(title: String, text: String): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            7541,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "washer")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            7542,
            Intent(this, LeshuangWatchService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_mju)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .addAction(0, "停止盯防", stopPi)
            .build()
    }

    private fun ensureProgressChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(PROGRESS_CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                PROGRESS_CHANNEL_ID,
                "乐爽洗衣状态盯防",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "后台低频检测乐爽洗衣机是否运行结束或恢复空闲"
                setShowBadge(false)
            }
        )
    }

    private fun stopWatchingInternal() {
        pollJob?.cancel()
        pollJob = null
        _activeWatch.value = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        pollJob?.cancel()
        _activeWatch.value = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "com.mju.campus.LESHUANG_WATCH_START"
        private const val ACTION_STOP = "com.mju.campus.LESHUANG_WATCH_STOP"
        private const val ACTION_CHECK_NOW = "com.mju.campus.LESHUANG_WATCH_CHECK_NOW"
        private const val EXTRA_SN = "sn"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_INITIAL_RUNNING = "initial_running"
        private const val PROGRESS_CHANNEL_ID = "leshuang_watch_progress"
        private const val PROGRESS_NOTIFY_ID = 7540
        private const val POLL_INTERVAL_MS = 60_000L
        private const val MAX_WATCH_DURATION_MS = 3 * 3600_000L

        private val _activeWatch = MutableStateFlow<LeshuangWatchState?>(null)
        val activeWatch: StateFlow<LeshuangWatchState?> = _activeWatch.asStateFlow()

        fun start(context: Context, machine: LeshuangMachine) {
            val label = "${machine.address} #${machine.sn}"
            val initialRunning = machine.state == LeshuangMachineState.RUNNING ||
                machine.state == LeshuangMachineState.RESERVED
            start(context, machine.sn, label, initialRunning)
        }

        fun start(context: Context, sn: Int, label: String, initialRunning: Boolean) {
            val app = context.applicationContext
            val intent = Intent(app, LeshuangWatchService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_SN, sn)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_INITIAL_RUNNING, initialRunning)
            ContextCompat.startForegroundService(app, intent)
        }

        fun checkNow(context: Context) {
            if (_activeWatch.value == null) return
            val app = context.applicationContext
            runCatching {
                app.startService(
                    Intent(app, LeshuangWatchService::class.java).setAction(ACTION_CHECK_NOW)
                )
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching {
                app.startService(
                    Intent(app, LeshuangWatchService::class.java).setAction(ACTION_STOP)
                )
            }
            _activeWatch.value = null
        }
    }
}
