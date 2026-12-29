package com.mju.campus.feature.settings

import android.app.Application
import com.mju.campus.data.AppAppearanceConfig
import com.mju.campus.data.AppRepository
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.data.WidgetStyleStore
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.notify.ClassReminders
import com.mju.campus.notify.NoteReminders
import com.mju.campus.widget.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsFeature(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val widgetStyleStore: StateFlow<WidgetStyleStore> =
        repo.widgetStyleStore.stateIn(scope, SharingStarted.WhileSubscribed(5_000), WidgetStyleStore())

    val appearance: StateFlow<AppAppearanceConfig> =
        repo.appearance.stateIn(scope, SharingStarted.WhileSubscribed(5_000), AppAppearanceConfig())

    /** null 表示 DataStore 尚未加载完成，避免闪现初次设置页 */
    val onboardingCompleted: StateFlow<Boolean?> =
        repo.onboardingCompleted.stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    fun completeOnboarding() {
        scope.launch { repo.setOnboardingCompleted(true) }
    }

    fun resetOnboarding() {
        scope.launch { repo.setOnboardingCompleted(false) }
    }

    fun clearAll() = scope.launch {
        JwglSessionManager.changeAccount { repo.clearAll() }
        WidgetRefresher.refresh(app)
        ClassReminders.reschedule(app)
        NoteReminders.reschedule(app)
        com.mju.campus.notify.WasherReminders.cancel(app)
        com.mju.campus.sync.ElectricityDailyCheck.cancel(app)
    }

    fun saveAppearance(config: AppAppearanceConfig) {
        scope.launch { repo.saveAppearance(config) }
    }

    fun syncAppearanceToWidgets(config: AppAppearanceConfig, isDark: Boolean, onDone: (() -> Unit)? = null) {
        scope.launch {
            repo.syncAppearanceToWidgets(config, isDark)
            WidgetRefresher.refreshNow(app)
            onDone?.invoke()
        }
    }

    fun saveGlobalWidgetStyle(config: WidgetStyleConfig, onDone: (() -> Unit)? = null) {
        scope.launch {
            repo.saveGlobalWidgetStyle(config)
            WidgetRefresher.refreshNow(app)
            onDone?.invoke()
        }
    }

    fun saveWidgetOverride(widgetId: Int, config: WidgetStyleConfig, onDone: (() -> Unit)? = null) {
        scope.launch {
            repo.saveWidgetOverride(widgetId, config)
            WidgetRefresher.refreshNow(app)
            onDone?.invoke()
        }
    }

    fun clearWidgetOverride(widgetId: Int, onDone: (() -> Unit)? = null) {
        scope.launch {
            repo.clearWidgetOverride(widgetId)
            WidgetRefresher.refreshNow(app)
            onDone?.invoke()
        }
    }

    fun applyStyleToAllWidgets(config: WidgetStyleConfig, onDone: (() -> Unit)? = null) {
        scope.launch {
            repo.applyStyleToAllWidgets(config)
            WidgetRefresher.refreshNow(app)
            onDone?.invoke()
        }
    }
}
