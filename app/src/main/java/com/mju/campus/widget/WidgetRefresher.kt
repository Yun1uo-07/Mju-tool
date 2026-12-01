package com.mju.campus.widget

import android.content.Context
import com.mju.campus.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 课表变化后刷新桌面小组件。
 *
 * ## 为什么要节流
 *
 * 一次「导入课表」会连着触发好几个写入（课程、设置、时间戳），
 * 如果每个写入都重画一遍组件，启动器那边会连着收到 3~4 次 RemoteViews 更新，
 * 表现就是**桌面明显卡一下**。这里合并 400ms 内的重复请求，只画最后一次。
 */
object WidgetRefresher {

    private const val DEBOUNCE_MS = 400L

    @Volatile
    private var lastRefreshAt = 0L

    /**
     * 渲染全部组件实例。
     *
     * 切到 IO：`NextClassWidget.buildViews` 内部用 `runBlocking` 读 DataStore，
     * 而常见的调用点是 `viewModelScope.launch`（主线程）——不切就会在主线程做磁盘 IO。
     */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastRefreshAt < DEBOUNCE_MS) return@withContext
        lastRefreshAt = now
        runCatching { NextClassWidget.refresh(context) }
        Unit
    }

    /** 强制刷新（忽略节流）：用户手动操作后要立刻看到变化时用。 */
    suspend fun refreshNow(context: Context) = withContext(Dispatchers.IO) {
        lastRefreshAt = System.currentTimeMillis()
        runCatching { NextClassWidget.refresh(context) }
        Unit
    }

    /** 非挂起版：给广播接收器这类不能 suspend 的地方用。 */
    fun refreshAsync(context: Context) {
        NextClassWidget.refreshAsync(context)
    }

    /** 只读一次数据、不写：给"同步前先确认有没有课表"这类判断用。 */
    suspend fun hasCourses(context: Context): Boolean =
        runCatching { AppRepository.get(context).courses.first().isNotEmpty() }.getOrDefault(false)
}
