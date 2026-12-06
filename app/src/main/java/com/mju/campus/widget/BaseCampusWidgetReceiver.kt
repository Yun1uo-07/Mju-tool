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
import kotlinx.coroutines.delay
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
        // 应用内刚固定到桌面时，部分启动器先回调 onUpdate 再写入真实宽高 AppWidgetOptions，
        // 检测到尺寸尚未就绪时自动追加一次延迟重绘，避免底图按默认比例拉伸发虚。
        val unsettled = appWidgetIds.any { id ->
            val opts = runCatching { appWidgetManager.getAppWidgetOptions(id) }.getOrNull()
            val w = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val h = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
            w < 48 || h < 40
        }
        runAsync(context, settleDelaysMs = if (unsettled) longArrayOf(650L) else longArrayOf())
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
            WidgetScheduler.ACTION_WIDGET_PINNED -> runAsync(context, settleDelaysMs = longArrayOf(450L, 750L))
        }
    }

    private fun runAsync(context: Context, settleDelaysMs: LongArray = longArrayOf()) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            try {
                NextClassWidget.refresh(app)
                // 应用内一键固定到桌面后，启动器常在 400~1200ms 后才完成落位并写入真实宽高 AppWidgetOptions，
                // 延迟补刷确保玻璃底图宽高比与桌面手动添加完全一致、丝滑无拉伸。
                for (waitMs in settleDelaysMs) {
                    if (waitMs > 0L) {
                        delay(waitMs)
                        NextClassWidget.refresh(app)
                    }
                }
            } catch (e: Exception) {
                Log.w(this@BaseCampusWidgetReceiver::class.java.simpleName, "刷新小组件失败", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
