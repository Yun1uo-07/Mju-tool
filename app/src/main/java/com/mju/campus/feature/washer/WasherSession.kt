package com.mju.campus.feature.washer

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.washer.WasherBleController
import com.mju.campus.data.washer.WasherBleState
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.notify.WasherReminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WasherState(
    val initialized: Boolean = false,
    val loggedIn: Boolean = false,
    val data: WasherSnapshot = WasherSnapshot(),
    val loading: Boolean = false,
    val starting: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val connected: Boolean = false,
    val linkActive: Boolean = false,
    val linkLabel: String = "未连接",
    val reading: WasherBleState? = null
)

/** Owned by the navigation entry. Poll only while visible, drop stale callbacks after switching machines. */
class WasherSession internal constructor(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val auth = WasherAuth(repo, scope)
    private val current = MutableStateFlow(WasherState())
    val state = current.asStateFlow()
    private var remote: WasherRemote? = null
    private var config = WasherConfig()
    private var reading: Job? = null
    private var poll: Job? = null
    private var visible = false
    private var link: WasherBleController? = null
    private var startingNearby = false
    private val gate = WasherStartGate()

    init {
        scope.launch {
            combine(repo.washerConfig, repo.washerTokenEnc) { next, encoded ->
                config = next
                next.phone to encoded
            }.distinctUntilChanged().collect { (phone, encrypted) ->
                reset()
                val plain = if (encrypted.isBlank()) "" else withContext(Dispatchers.IO) {
                    runCatching { SecureStore.decrypt(encrypted) }.getOrDefault("")
                }
                if (phone.isNotBlank() && plain.isNotBlank()) remote = WasherRemote(phone, plain)
                current.value = WasherState(initialized = true, loggedIn = remote != null)
                if (visible) refresh()
            }
        }
    }

    fun enter() {
        if (visible) return
        visible = true
        refresh()
    }

    fun leave() {
        visible = false
        poll?.cancel()
        reading?.cancel()
        gate.discard()
        disconnect()
        current.update { it.copy(loading = false) }
    }

    private fun reset() {
        poll?.cancel()
        reading?.cancel()
        disconnect()
        gate.discard()
        gate.finish()
        remote = null
        auth.reset()
        current.value = WasherState()
    }

    fun logout() {
        if (gate.busy) return
        reset()
        WasherReminders.cancel(app)
        scope.launch { repo.clearWasherSession() }
    }

    fun refresh(name: String? = null, quiet: Boolean = false) {
        val client = remote ?: return
        if (!visible || (quiet && reading?.isActive == true)) return
        reading?.cancel()
        poll?.cancel()
        if (!quiet) current.update { it.copy(loading = true, error = null) }
        reading = scope.launch {
            try {
                val result = client.read(config, name)
                if (client !== remote) return@launch
                if (result.device?.name != current.value.data.device?.name) {
                    disconnect()
                    gate.discard()
                }
                current.update { it.copy(data = result) }
                if (result.device != null || result.balance != null) {
                    repo.updateWasherSnapshot(result.device, result.balance)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (!quiet) current.update { it.copy(error = e.message ?: "刷新洗衣机状态失败") }
            } finally {
                if (client === remote && visible && coroutineContext[Job]?.isActive == true) {
                    current.update { it.copy(loading = false) }
                    schedulePoll()
                }
            }
        }
    }

    private fun schedulePoll() {
        poll?.cancel()
        val device = current.value.data.device ?: return
        if (!visible || !device.isRunning) return
        poll = scope.launch {
            delay(10_000L)
            refresh(device.name, quiet = true)
        }
    }

    fun prepare(mode: Int, level: Int, channel: StartChannel): StartConfirmation? =
        gate.prepare(current.value.data.device, mode, level, channel)

    fun confirm(choice: StartConfirmation) {
        val client = remote ?: return
        val device = current.value.data.device
        if (!visible || device == null || !gate.consume(choice, device)) {
            if (!gate.busy) current.update { it.copy(error = "设备状态已变化，请刷新后重新确认") }
            return
        }
        current.update { it.copy(starting = true, message = null, error = null) }
        if (choice.channel == StartChannel.BLUETOOTH) {
            try {
                val radio = openLink(device.name)
                startingNearby = true
                client.startNearby(radio, choice)
            } catch (e: Exception) {
                completeStart(error = e.message ?: "近场连接失败")
            }
            return
        }
        scope.launch {
            try {
                val message = client.online(device, choice)
                if (client !== remote) return@launch
                current.update { it.copy(message = message) }
                delay(1_800L)
                if (client === remote && visible) refresh(device.name, quiet = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (client === remote) current.update { it.copy(error = "启动结果待核对，请先刷新设备状态。${e.message.orEmpty()}") }
            } finally {
                if (client === remote) completeStart()
            }
        }
    }

    private fun completeStart(message: String? = null, error: String? = null) {
        startingNearby = false
        gate.finish()
        current.update { it.copy(starting = false, message = message ?: it.message, error = error ?: it.error) }
    }

    fun monitor(name: String) {
        if (name.isBlank() || !visible || gate.busy || remote == null) return
        try {
            openLink(name).connectAndMonitor(name)
        } catch (e: Exception) {
            disconnect()
            current.update { it.copy(error = e.message ?: "蓝牙连接失败") }
        }
    }

    private fun openLink(name: String): WasherBleController {
        disconnect()
        val radio = WasherBleController(app)
        link = radio
        radio.onPhaseChanged = { phase, message ->
            if (link === radio) current.update { it.copy(
                connected = phase == WasherBleController.LinkPhase.CONNECTED,
                linkActive = phase != WasherBleController.LinkPhase.IDLE,
                linkLabel = message
            ) }
        }
        radio.onState = { sample ->
            if (link === radio && current.value.data.device?.name == name) {
                current.update { it.copy(reading = sample, data = it.data.withBle(sample)) }
                schedulePoll()
            }
        }
        radio.onError = { message ->
            if (link === radio) {
                if (startingNearby) completeStart(error = message)
                else current.update { it.copy(error = message) }
            }
        }
        radio.onStartSucceeded = { message ->
            if (link === radio && startingNearby) completeStart(message = message)
        }
        return radio
    }

    fun disconnect() {
        val radio = link ?: return
        link = null
        radio.onPhaseChanged = null
        radio.onState = null
        radio.onError = null
        radio.onStartSucceeded = null
        radio.close()
        if (startingNearby) completeStart(error = "连接已断开，请核对设备状态")
        current.update { it.copy(connected = false, linkActive = false, linkLabel = "未连接", reading = null) }
    }
}
