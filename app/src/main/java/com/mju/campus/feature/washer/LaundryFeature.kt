package com.mju.campus.feature.washer

import com.mju.campus.notify.WasherReminders
import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.leshuang.LeshuangConfig
import com.mju.campus.data.leshuang.LeshuangController
import com.mju.campus.data.washer.WasherConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LaundryFeature(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val washerConfig: StateFlow<WasherConfig> =
        repo.washerConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), WasherConfig())

    val leshuangConfig: StateFlow<LeshuangConfig> =
        repo.leshuangConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), LeshuangConfig())

    val washerPlatform: StateFlow<String> =
        repo.washerPlatform.stateIn(scope, SharingStarted.WhileSubscribed(5_000), "xiaoyi")

    internal val leshuang by lazy {
        LeshuangFeature(
            LeshuangController(repo), scope,
            remind = { active ->
                WasherReminders.schedule(app, "乐爽 ${active.address} ${active.sn}", active.durationMinutes)
            },
            cancelReminder = { WasherReminders.cancel(app) }
        )
    }

    fun setWasherPlatform(platform: String) {
        scope.launch { repo.saveWasherPlatform(platform) }
    }

    fun newSession(owner: CoroutineScope) = WasherSession(app, repo, owner)
}
