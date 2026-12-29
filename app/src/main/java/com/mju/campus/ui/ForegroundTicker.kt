package com.mju.campus.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 前台时间节拍器。
 *
 * ## 为什么是「轮询本地时间」而不是「轮询服务器」
 *
 * 课表数据的**内容**一天最多变几次（教务调课），但课表的**呈现**每分钟都在变
 * （现在上到第几节、该高亮哪一行、跨没跨天）。这两件事的刷新频率差三个数量级，
 * 如果都靠"重新拉教务"实现，等于让手机每 30 秒打一次学校服务器 —— 又慢又容易被封。
 *
 * 所以拆成两层：
 *
 *  - **本地时间轮询（这里）**：每秒醒一次，但**只在"分钟"变化时才写 state**。
 *    `NextClassCalculator` / `Weeks.currentWeek` 都是拿"现在"实时算的，
 *    于是当前节次高亮、跨天切周全部自动正确，零网络开销。
 *    为什么不每秒写 state：整张课表 12×7 个格子，每秒重组一次是纯浪费；
 *    而所有展示都只到"分钟"精度，分钟粒度完全够。
 *
 *  - **远端同步（[com.mju.campus.feature.academic.SyncPolicy]）**：只在「距上次同步超过 TTL」且「App 在前台」时触发，
 *    且有最小间隔兜底。
 *
 * ## 只在可见时走
 *
 * 用 [repeatOnLifecycle] 包住，App 一进后台就停 —— 后台每秒重组是纯耗电，
 * 桌面小组件那边由 Chronometer 自己负责，不需要我们帮忙。
 */
@Composable
fun rememberForegroundClock(): Long {
    var minuteTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val t = System.currentTimeMillis()
                // 只在跨分钟时更新，避免整屏每秒重组
                if (t / 60_000L != minuteTick / 60_000L) {
                    minuteTick = t
                }
                // 对齐到下一个整秒再醒，避免"慢半拍"
                delay(1_000L - (t % 1_000L))
            }
        }
    }
    return minuteTick
}
