package com.mju.campus.feature.washer

import com.mju.campus.data.leshuang.LeshuangMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class Machines(
    val key: String = "",
    val loading: Boolean = false,
    val rows: List<LeshuangMachine> = emptyList(),
    val message: String? = null,
    val checkedAt: Long = 0
)

/** 分区和常驻楼层分别持有状态，已退出分区的慢响应不能填入新分区。 */
internal class MachineList(
    private val scope: CoroutineScope,
    private val expected: (String) -> Set<Int>,
    private val query: suspend (String) -> List<LeshuangMachine>,
    private val now: () -> Long = System::currentTimeMillis,
    private val lifetime: Long = 60_000L
) {
    private val current = MutableStateFlow(Machines())
    val state = current.asStateFlow()
    private var task: Job? = null
    private var revision = 0L

    fun select(key: String) {
        if (key == current.value.key) return
        revision++
        task?.cancel()
        current.value = Machines(key)
    }

    fun refresh(key: String) {
        select(key)
        if (key.isBlank() || current.value.loading) return
        val id = ++revision
        task?.cancel()
        current.value = Machines(key, loading = true)
        task = scope.launch {
            try {
                val requested = expected(key)
                val rows = query(key).filter { it.sn in requested }.distinctBy { it.sn }
                ensureActive()
                if (revision != id) return@launch
                val message = when {
                    rows.isEmpty() -> "未读到$key 的设备状态，请重试"
                    rows.size < requested.size -> "已读取 ${rows.size} / ${requested.size} 台，其他设备状态未知"
                    else -> null
                }
                current.value = Machines(key, rows = rows, message = message, checkedAt = now())
                if (rows.isNotEmpty()) {
                    delay(lifetime)
                    if (revision == id) current.value = Machines(key, message = "$key 状态已过期，请刷新后核对空闲情况")
                }
            } catch (e: CancellationException) {
                if (revision == id) current.value = Machines(key)
                throw e
            } catch (_: Exception) {
                if (revision == id) current.value = Machines(key, message = "$key 查询失败，请检查网络或重新登录")
            }
        }
    }

    fun invalidate() {
        revision++
        task?.cancel()
        current.value = Machines(current.value.key)
    }
}
