package com.mju.campus.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 所有校园桌面小组件共用的广播基类。
 * 统一用 `goAsync()` 在后台读取 DataStore 并刷新全套小组件，避免主线程 ANR 或逻辑重复。
 */
abstract class BaseCampusWidgetReceiver : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runAsync(context)
    }

    override fun onEnabled(context: Context) {
        WidgetScheduler.scheduleNextBoundary(context)
    }

    override fun onDisabled(context: Context) {
        if (!NextClassWidget.hasAnyWidgets(context)) {
            WidgetScheduler.cancel(context)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetScheduler.ACTION_BOUNDARY) {
            runAsync(context)
        }
    }

    private fun runAsync(context: Context) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            try {
                NextClassWidget.refresh(app)
            } catch (e: Exception) {
                Log.w(this@BaseCampusWidgetReceiver::class.java.simpleName, "刷新小组件失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
