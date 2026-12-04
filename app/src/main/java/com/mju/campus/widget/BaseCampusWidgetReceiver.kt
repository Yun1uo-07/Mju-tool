package com.mju.campus.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.mju.campus.data.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 所有校园桌面小组件共用的广播基类。
 *
 * - 统一用 `goAsync()` 在后台读取 DataStore 并刷新全套小组件，避免主线程 ANR；
 * - 监听尺寸变更（[onAppWidgetOptionsChanged]），缩放组件后立刻按新宽高比重绘液态玻璃底图；
 * - 监听组件删除（[onDeleted]），自动清理该实例的独立样式覆盖与孤立背景图。
 */
abstract class BaseCampusWidgetReceiver : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runAsync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        runAsync(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                AppRepository.get(app).pruneDeletedWidgets(appWidgetIds)
            } catch (e: Exception) {
                Log.w(this@BaseCampusWidgetReceiver::class.java.simpleName, "清理已删除组件样式失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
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
        when (intent.action) {
            WidgetScheduler.ACTION_BOUNDARY,
            WidgetScheduler.ACTION_MANUAL_REFRESH -> runAsync(context)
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
