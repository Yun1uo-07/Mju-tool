package com.mju.campus.feature.washer

import com.mju.campus.data.washer.WasherBalance
import com.mju.campus.data.washer.WasherBleState
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherPriceTable
import com.mju.campus.data.washer.WasherRecord
import com.mju.campus.data.washer.WasherTcpClient
import kotlinx.coroutines.CancellationException

internal interface WasherQueries {
    fun status(name: String): WasherDevice?
    fun detail(name: String): WasherDevice?
    fun devices(): List<WasherDevice>
    fun balance(area: String, device: WasherDevice?): WasherBalance?
    fun prices(name: String): WasherPriceTable?
    fun records(): List<WasherRecord>
}

data class WasherSnapshot(
    val device: WasherDevice? = null,
    val balance: WasherBalance? = null,
    val prices: WasherPriceTable? = null,
    val records: List<WasherRecord> = emptyList()
) {
    fun withBle(reading: WasherBleState): WasherSnapshot {
        val active = device ?: return this
        if (reading.deviceState < 0) return this
        return copy(device = active.copy(
            statusCode = reading.deviceState,
            washStatus = reading.washingState.takeIf { it >= 0 } ?: active.washStatus,
            leftMinutes = reading.leftMinutes
        ))
    }
}

private inline fun <T> optional(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/** Blocking transport. Run from IO. Never substitute a different machine for a named target. */
internal fun WasherQueries.snapshot(config: WasherConfig, target: String? = null): WasherSnapshot {
    val requested = target?.trim().orEmpty().ifBlank { config.deviceName }
    val device = if (requested.isBlank()) {
        val list = optional { devices() }.orEmpty()
        list.firstOrNull { it.online } ?: list.firstOrNull()
    } else {
        val live = optional { status(requested) }?.takeIf { it.name == requested }
        val detail = if (live == null || live.remainDays == 0) {
            optional { detail(requested) }?.takeIf { it.name == requested }
        } else null
        when {
            live != null && detail != null && detail.remainDays > 0 -> live.copy(remainDays = detail.remainDays)
            live != null -> live
            detail != null -> detail
            else -> optional { devices() }?.firstOrNull { it.name == requested }
                ?: error("未查询到指定设备，请核对设备编号后重试")
        }
    }
    val area = device?.areaCode?.takeIf(String::isNotBlank) ?: config.areaCode
    val wallet = optional { balance(area, device) }
    val price = device?.name?.takeIf(String::isNotBlank)?.let { optional { prices(it) } }
    val history = optional { records() }.orEmpty()
    check(device != null || wallet != null || history.isNotEmpty()) { "未能读取洗衣机状态，请稍后重试" }
    return WasherSnapshot(device, wallet, price, history)
}

enum class StartChannel { ONLINE, BLUETOOTH }

class StartConfirmation internal constructor(
    val deviceName: String,
    val mode: Int,
    val level: Int,
    val channel: StartChannel
)

/** A confirmation is consumed once, even if a permission dialog or rotation delays its callback. */
internal class WasherStartGate {
    private var pending: StartConfirmation? = null
    var busy: Boolean = false
        private set

    fun prepare(device: WasherDevice?, mode: Int, level: Int, channel: StartChannel): StartConfirmation? {
        if (busy || device == null || device.name.isBlank() || device.isRunning) return null
        if (!device.online && channel == StartChannel.ONLINE) return null
        return StartConfirmation(device.name, mode, level, channel).also { pending = it }
    }

    fun consume(confirmation: StartConfirmation, device: WasherDevice?): Boolean {
        if (busy || pending !== confirmation) return false
        pending = null
        if (device == null || device.name != confirmation.deviceName || device.isRunning) return false
        if (confirmation.channel == StartChannel.ONLINE && !device.online) return false
        busy = true
        return true
    }

    fun finish() { busy = false }
    fun discard() { pending = null }
}

// A missing acknowledgement after a write is not permission to send a second billable command.
internal fun dispatchOnline(catOne: Boolean, tcp: () -> String, http: () -> String): String {
    if (catOne) return http()
    return try {
        tcp()
    } catch (_: WasherTcpClient.BeforeDispatchException) {
        http()
    }
}
