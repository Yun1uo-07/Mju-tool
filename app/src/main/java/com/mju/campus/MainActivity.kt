package com.mju.campus

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.mju.campus.data.AppRepository
import com.mju.campus.notify.ClassReminders
import com.mju.campus.notify.NoteReminders
import com.mju.campus.sync.ScheduleBackgroundSync
import com.mju.campus.ui.AppRoot
import com.mju.campus.ui.jiaowu.JiaowuLoginActivity
import com.mju.campus.ui.theme.MjuCampusTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val initialTabState = mutableStateOf<String?>(null)
    private val initialRouteState = mutableStateOf<String?>(null)
    private val openTodayTrigger = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        handleShortcut(intent)

        setContent {
            MjuCampusTheme {
                AppRoot(
                    requestedTab = initialTabState.value,
                    onConsumeRequestedTab = { initialTabState.value = null },
                    requestedRoute = initialRouteState.value,
                    onConsumeRequestedRoute = { initialRouteState.value = null },
                    openTodayTrigger = openTodayTrigger.intValue
                )
            }
        }

        // 开机后/升级后把「后台检查课表」及上课/笔记提醒的闹钟重排回去，并在后台一次性净化旧错题缓存。
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                com.mju.campus.data.update.UpdateManager.cleanup(applicationContext)
                val repo = AppRepository.get(applicationContext)
                repo.cleanDirtyCxQuestionsOnDisk()
                val s = repo.settings.first()
                ScheduleBackgroundSync.rescheduleIfEnabled(applicationContext, s.autoCheckSchedule)
                ClassReminders.reschedule(applicationContext)
                NoteReminders.reschedule(applicationContext)
                val whq = repo.whqConfig.first()
                com.mju.campus.sync.ElectricityDailyCheck.rescheduleIfEnabled(applicationContext, whq.dailyCheck)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcut(intent)
    }

    /**
     * 处理桌面快捷方式与提醒通知跳转。
     *
     * `jwgl_login`：直接拉起统一身份认证登录页——对应
     * 「官网 → 教务系统 → 课表查询」这条三层路径，省掉前面两次点击。
     */
    private fun handleShortcut(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_OPEN)) {
            "jwgl_login" -> runCatching {
                startActivity(Intent(this, JiaowuLoginActivity::class.java))
            }
            "notes" -> initialRouteState.value = "notes"
            "pickup" -> initialRouteState.value = "pickup"
            "schedule_today" -> {
                initialTabState.value = "schedule"
                openTodayTrigger.intValue += 1
            }
            "schedule" -> {
                initialTabState.value = "schedule"
                if (intent.action == Intent.ACTION_VIEW) {
                    openTodayTrigger.intValue += 1
                }
            }
            "electricity" -> initialRouteState.value = "electricity"
            "washer" -> initialRouteState.value = "washer"
        }
    }

    companion object {
        const val EXTRA_OPEN = "mju_open"
    }
}
