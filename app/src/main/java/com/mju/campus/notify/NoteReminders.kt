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
import com.mju.campus.data.AppRepository
import com.mju.campus.data.Note
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 笔记到点提醒（对接 [Note.remindAt]）。
 *
 * 每次笔记增删改后重排最近一条未来提醒；到点弹出通知并将提醒清除（或只排后续未到点记录）。
 */
object NoteReminders {

    private const val ACTION_TICK = "com.mju.campus.NOTE_REMINDER_TICK"
    private const val CHANNEL_ID = "note_reminders"
    private const val RC_ALARM = 7301
    private const val NOTIFY_ID = 7302
    private const val RC_NOTIFY = 7303

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    fun nextReminderTarget(notes: List<Note>, nowMillis: Long = System.currentTimeMillis()): Long? =
        notes.asSequence()
            .filter { !it.done && it.remindAt != null && it.remindAt > nowMillis }
            .mapNotNull { it.remindAt }
            .minOrNull()

    fun dueNotes(notes: List<Note>, nowMillis: Long = System.currentTimeMillis()): List<Note> =
        notes.filter { !it.done && it.remindAt != null && it.remindAt <= nowMillis + 60_000L }

    fun reschedule(context: Context, notes: List<Note>? = null) {
        val app = context.applicationContext
        scope.launch {
            lock.withLock {
                val list = notes ?: AppRepository.get(app).notes.first()
                scheduleAlarm(app, list)
            }
        }
    }

    internal fun handle(context: Context, intent: Intent, finished: () -> Unit) {
        val app = context.applicationContext
        scope.launch {
            try {
                lock.withLock {
                    val repo = AppRepository.get(app)
                    val notes = repo.notes.first()
                    val now = System.currentTimeMillis()
                    if (intent.action == ACTION_TICK) {
                        val due = dueNotes(notes, now)
                        if (due.isNotEmpty()) {
                            notifyDue(app, due)
                            val dueIds = due.mapTo(HashSet()) { it.id }
                            val updated = notes.map { n ->
                                if (n.id in dueIds) n.copy(remindAt = null) else n
                            }
                            repo.replaceNotes(updated)
                            scheduleAlarm(app, updated)
                            return@withLock
                        }
                    }
                    scheduleAlarm(app, notes)
                }
            } finally {
                finished()
            }
        }
    }

    private fun scheduleAlarm(context: Context, notes: List<Note>) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(context)
        runCatching { am.cancel(pi) }
        val target = nextReminderTarget(notes) ?: return
        try {
            if (ClassReminders.exactAllowed(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
        }
    }

    private fun notifyDue(context: Context, due: List<Note>) {
        if (due.isEmpty() || !ClassReminders.canNotify(context)) return
        ensureChannel(context)

        val first = due.first()
        val title = if (due.size == 1) {
            listOf(first.courseName, first.title).filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "笔记提醒" }
        } else {
            "${due.size} 条笔记提醒"
        }
        val body = first.content.ifBlank { first.title }.ifBlank { "查看待处理笔记" }.replace('\n', ' ')
        val bigText = due.take(4).joinToString("\n") { n ->
            val head = n.courseName.ifBlank { n.title.ifBlank { "笔记" } }
            val tail = n.content.ifBlank { n.title }.replace('\n', ' ')
            "· $head：$tail"
        }

        val pi = PendingIntent.getActivity(
            context,
            RC_NOTIFY,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "notes")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(NOTIFY_ID, notification) }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "笔记提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "课程作业、笔记与考点到点提醒"
            }
        )
    }

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            RC_ALARM,
            Intent(context, NoteReminderReceiver::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

class NoteReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        NoteReminders.handle(context, intent) { runCatching { pending.finish() } }
    }
}
