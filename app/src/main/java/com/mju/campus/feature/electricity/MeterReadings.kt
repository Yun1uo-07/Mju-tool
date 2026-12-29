package com.mju.campus.feature.electricity

import com.mju.campus.data.whq.WhqConfig
import com.mju.campus.data.whq.WhqDayUsage
import com.mju.campus.data.whq.WhqQueryState
import com.mju.campus.data.whq.WhqReading
import com.mju.campus.data.whq.WhqRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal interface MeterPort {
    suspend fun selectOrResolve(room: WhqRoom?): WhqRoom?
    suspend fun read(room: WhqRoom): WhqReading
    suspend fun saveIfCurrent(room: WhqRoom, reading: WhqReading): Boolean
    suspend fun days(room: WhqRoom): List<WhqDayUsage>
}

data class MeterSnapshot(
    val room: WhqRoom? = null,
    val query: WhqQueryState = WhqQueryState.Idle,
    val days: List<WhqDayUsage> = emptyList()
) {
    fun forConfig(config: WhqConfig): MeterSnapshot =
        if (room == null || config.matches(room)) this else MeterSnapshot()
}

internal class MeterReadings(private val port: MeterPort, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(MeterSnapshot())
    val state = current.asStateFlow()
    private var request: Job? = null

    fun refresh(selection: WhqRoom? = null) {
        request?.cancel()
        current.value = MeterSnapshot(selection, WhqQueryState.Loading)
        request = scope.launch {
            try {
                val room = port.selectOrResolve(selection)
                ensureActive()
                if (room == null) {
                    current.value = MeterSnapshot()
                    return@launch
                }
                current.value = MeterSnapshot(room, WhqQueryState.Loading)
                val reading = port.read(room)
                ensureActive()
                val stored = port.saveIfCurrent(room, reading)
                ensureActive()
                if (!stored) {
                    current.value = MeterSnapshot()
                    return@launch
                }
                val success = MeterSnapshot(room, WhqQueryState.Success(reading))
                current.value = success
                val history = try {
                    port.days(room)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                ensureActive()
                current.value = success.copy(days = history)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                current.value = current.value.copy(query = WhqQueryState.Error(error.message ?: "查询失败"))
            }
        }
    }
}
