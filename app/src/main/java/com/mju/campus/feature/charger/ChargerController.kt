package com.mju.campus.feature.charger

import com.mju.campus.data.charger.*
import com.mju.sdk.charger.ChargerApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Commands are serialized on the owning ViewModel's main scope. The two adapters handle
 * blocking I/O. A change of source cancels pending status requests before replacing data.
 */
class ChargerController internal constructor(
    private val store: ChargerStore,
    private val remote: ChargerRemote,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val session = MutableStateFlow(ChargerSession())
    private var ui: ChargerUiState
        get() = session.value.view
        set(value) { session.value = session.value.copy(view = value) }
    private val credential get() = session.value.credential
    private val sharing = SharingStarted.WhileSubscribed(replayExpirationMillis = 0)
    val state: StateFlow<ChargerUiState> = session.visibleState(now)
        .stateIn(scope, sharing, ChargerUiState())
    val summary: StateFlow<ChargerSummary> = state.map { it.summary() }
        .stateIn(scope, sharing, ChargerSummary())

    private var autoSnapshot = true
    private var custom = emptyList<ChargerDeviceMeta>()
    private var refreshJob: Job? = null
    private var recordsJob: Job? = null

    private val ready = scope.launch {
        try {
            val saved = store.load()
            autoSnapshot = saved.autoSnapshot
            custom = saved.custom
            val devices = directory()
            session.value = ChargerSession(
                view = ChargerUiState(
                    relayUrl = saved.relay,
                    devices = devices,
                    favoriteCodes = saved.favorites,
                    selectedZone = saved.zone.takeIf { z -> devices.any { it.groupName == z } }
                        ?: ChargerCatalog.DEFAULT_ZONE
                ),
                credential = saved.credential
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            autoSnapshot = false
            ui = ui.copy(error = "无法读取充电桩设置，已保留本地目录")
        }
    }

    private fun directory(discovered: List<ChargerDeviceMeta> = emptyList()) =
        (ChargerCatalog.BUILT_IN_DEVICES + discovered + custom).distinctBy { it.logicalCode }

    private fun activeCredential() = credential.takeIf { it.isConfigured && !it.isExpired(now() / 1000) }

    fun ensureLoadedAndRefresh(autoRefreshZone: Boolean = true) {
        if (!autoRefreshZone || refreshJob?.isActive == true) return
        refresh(silent = true) {
            when {
                ui.hasRelay -> if (needsRefresh()) readRelay(ui.relayUrl)
                activeCredential() != null -> {
                    if (needsRefresh()) refreshDevices(inZone(), ui.selectedZone)
                    val account = activeCredential() ?: return@refresh
                    if (ui.balance == null && !ui.balanceLoading) {
                        val balance = remote.balance(account)
                        currentCoroutineContext().ensureActive()
                        if (ui.balance == null) ui = ui.copy(balance = balance)
                    }
                }
                autoSnapshot -> readRelay(ChargerCatalog.BUILTIN_SNAPSHOT_KEY, connect = true, silent = true)
            }
        }
    }

    private fun inZone() = ui.devices.filter { it.groupName == ui.selectedZone }

    private fun needsRefresh(): Boolean {
        val time = now()
        if (ui.hasRelay) return ui.liveMap.isEmpty() ||
            !isFresh(ui.relayUpdatedAt, time, minOf(DIRECT_TTL_MS, ui.ttlMillis))
        return inZone().any {
            val live = ui.liveMap[it.logicalCode]
            live == null || live.error != null || !isFresh(live.updatedAt, time, DIRECT_TTL_MS)
        }
    }

    private fun refresh(silent: Boolean = false, action: suspend () -> Unit) {
        cancelRefresh()
        refreshJob = scope.launch {
            ready.join()
            ui = ui.copy(refreshing = true, error = null, rateLimitedHint = null)
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                when {
                    e is ChargerApi.RateLimitedException -> ui = ui.copy(rateLimitedHint = e.message)
                    !silent || ui.hasRelay || credential.isConfigured -> ui = ui.copy(error = friendlyError(e))
                }
            } finally {
                if (isActive) ui = ui.copy(refreshing = false, lookupBusy = false)
            }
        }
    }

    fun cancelRefresh() {
        refreshJob?.cancel()
        refreshJob = null
        ui = ui.copy(refreshing = false, lookupBusy = false, refreshDone = 0, refreshTotal = 0, refreshZoneLabel = "")
    }

    fun enableBuiltinSnapshot(onSuccess: () -> Unit = {}) =
        saveRelayUrl(ChargerCatalog.BUILTIN_SNAPSHOT_KEY, onSuccess)

    fun saveRelayUrl(rawUrl: String, onSuccess: () -> Unit = {}) {
        val url = rawUrl.trim()
        if (url.isEmpty()) {
            clearRelayUrl()
            onSuccess()
            return
        }
        refresh {
            readRelay(url, connect = true)
            onSuccess()
        }
    }

    private suspend fun readRelay(url: String, connect: Boolean = false, silent: Boolean = false) {
        ui = ui.copy(refreshZoneLabel = "校园快照", refreshTotal = 1)
        val snapshot = remote.snapshot(url)
        currentCoroutineContext().ensureActive()
        if (connect) {
            if (silent && snapshot.liveMap.isEmpty()) return
            store.saveRelay(url)
            autoSnapshot = true
        }
        val next = ui.replaceSnapshot(url, snapshot, directory(snapshot.discoveredDevices))
        ui = next.copy(notice = if (connect && !silent) "已接入校园快照" else null)
    }

    fun clearRelayUrl() {
        cancelRefresh()
        scope.launch {
            ready.join()
            store.saveRelay("")
            autoSnapshot = false
            ui = ui.copy(
                relayUrl = "", relayUpdatedAt = 0, devices = directory(), liveMap = emptyMap(),
                lookupDevice = null, onlyIdle = false, error = null, rateLimitedHint = null,
                notice = if (activeCredential() != null) "已切换为个人直连" else "已切换为免登目录"
            )
        }
    }

    fun pushRelayAdminToken(
        relayUrl: String,
        adminSecret: String,
        rawToken: String,
        onSuccess: (String) -> Unit = {}
    ) = refresh {
        val message = remote.updateRelay(relayUrl, adminSecret, rawToken)
        currentCoroutineContext().ensureActive()
        onSuccess(message)
        if (ui.relayUrl == relayUrl.trim()) readRelay(ui.relayUrl)
        ui = ui.copy(notice = message)
    }

    fun importCredential(rawInput: String, onSuccess: () -> Unit = {}) {
        val candidate = ChargerCredentialParser.parse(rawInput).getOrElse {
            ui = ui.copy(error = it.message ?: "凭证格式无法识别")
            return
        }
        if (candidate.isExpired(now() / 1000)) {
            ui = ui.copy(error = "该凭证已过期，请重新获取最新 Cookie / JWT")
            return
        }
        refresh {
            val balance = try {
                remote.balance(candidate)
            } catch (_: ChargerApi.RateLimitedException) {
                null // Preserve import on temporary rate limiting, never reuse another account's balance.
            }
            currentCoroutineContext().ensureActive()
            store.saveCredential(candidate)
            currentCoroutineContext().ensureActive()
            changeAccount(candidate, balance)
            ui = ui.copy(notice = if (balance != null) "个人凭证验证成功" else "凭证已保存，服务限流，请稍后验证")
            onSuccess()
            if (!ui.hasRelay && balance != null) refreshDevices(inZone(), ui.selectedZone)
        }
    }

    fun clearCredential() {
        cancelRefresh()
        scope.launch {
            ready.join()
            changeAccount(ChargerCredential(), null)
            try {
                store.saveCredential(ChargerCredential())
                ui = ui.copy(notice = "已清除本机保存的个人充电桩凭证")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ui = ui.copy(error = "本机保存的凭证未能删除，请重试")
            }
        }
    }

    private fun changeAccount(value: ChargerCredential, balance: ChargerBalance?) {
        recordsJob?.cancel()
        session.value = ChargerSession(
            credential = value,
            view = ui.copy(
                liveMap = if (ui.hasRelay) ui.liveMap else emptyMap(),
                lookupDevice = null, balance = balance, balanceLoading = false,
                bills = emptyList(), orders = emptyList(), recordsLoading = false,
                recordsError = null, error = null, rateLimitedHint = null
            )
        )
    }

    fun consumeNotice() { ui = ui.copy(notice = null) }
    fun clearError() { ui = ui.copy(error = null) }
    fun toggleOnlyIdle() { ui = ui.copy(onlyIdle = !ui.onlyIdle) }

    fun selectZone(zone: String) {
        scope.launch {
            ready.join()
            if (zone !in ui.zones) return@launch
            store.saveZone(zone)
            ui = ui.copy(selectedZone = zone, error = null)
            if ((ui.hasRelay || activeCredential() != null) && needsRefresh()) refreshSelectedZone()
        }
    }

    fun toggleFavorite(logicalCode: String) {
        scope.launch {
            ready.join()
            val code = logicalCode.uppercase()
            val current = ui.favoriteCodes
            val next = if (code in current) current - code else current + code
            store.saveFavorites(next)
            ui = ui.copy(favoriteCodes = next, notice = if (code in next) "已收藏 $code" else "已取消收藏 $code")
        }
    }

    fun refreshSelectedZone() = refresh {
        if (ui.hasRelay) readRelay(ui.relayUrl) else refreshDevices(inZone(), ui.selectedZone)
    }

    fun refreshFavorites() = refresh {
        if (ui.hasRelay) readRelay(ui.relayUrl)
        else refreshDevices(ui.devices.filter { it.logicalCode in ui.favoriteCodes }, "收藏桩")
    }

    fun refreshAllZones() = refresh {
        if (ui.hasRelay) readRelay(ui.relayUrl)
        else refreshDevices(ui.devices, "全校 ${ui.devices.size} 台", intervalMs = 1_200L)
    }

    fun refreshSingleDevice(logicalCode: String) = refresh {
        if (ui.hasRelay) readRelay(ui.relayUrl)
        else refreshDevices(ui.devices.filter { it.logicalCode == logicalCode.uppercase() }, logicalCode)
    }

    private suspend fun refreshDevices(targets: List<ChargerDeviceMeta>, label: String, intervalMs: Long = 450L) {
        if (targets.isEmpty()) {
            ui = ui.copy(notice = "暂无可刷新的设备")
            return
        }
        val account = activeCredential()
        if (account == null) {
            ui = ui.copy(notice = "请使用官方查询入口或更新数据源")
            return
        }
        ui = ui.copy(refreshTotal = targets.size, refreshZoneLabel = label)
        for ((index, device) in targets.withIndex()) {
            if (index != 0) delay(intervalMs)
            if (activeCredential() != account) break
            val code = device.logicalCode
            val live = try {
                remote.status(account, code)
            } catch (e: Exception) {
                if (e is CancellationException || e is ChargerApi.UnauthorizedException ||
                    e is ChargerApi.RateLimitedException) throw e
                ChargerLiveStatus(code, online = false, updatedAt = now(), error = friendlyError(e))
            }
            currentCoroutineContext().ensureActive()
            ui = ui.copy(liveMap = ui.liveMap + (code to live), refreshDone = index + 1)
        }
    }

    fun lookupByQrOrCode(raw: String) {
        val code = ChargerCatalog.parseLogicalCode(raw)
        if (code == null) {
            ui = ui.copy(notice = "未识别到充电桩编号（示例：G581405 或桩身二维码）")
            return
        }
        refresh {
            ui = ui.copy(lookupBusy = true, lookupDevice = null)
            val account = activeCredential()
            val existing = ui.devices.firstOrNull { it.logicalCode == code }
            if (ui.hasRelay) {
                readRelay(ui.relayUrl)
                ui = ui.copy(lookupDevice = ui.devices.firstOrNull { it.logicalCode == code } ?: placeholder(code))
            } else if (account == null) {
                val device = existing ?: placeholder(code).also(::addCustom)
                ui = ui.copy(lookupDevice = device)
            } else {
                val (device, live) = if (existing == null) remote.discover(account, code)
                    else existing to remote.status(account, code)
                currentCoroutineContext().ensureActive()
                if (existing == null) addCustom(device)
                ui = ui.copy(lookupDevice = device, liveMap = ui.liveMap + (device.logicalCode to live))
            }
        }
    }

    private fun placeholder(code: String) = ChargerDeviceMeta(code, "扫码定位桩", isCustom = true)

    private fun addCustom(device: ChargerDeviceMeta) {
        custom = custom.filterNot { it.logicalCode == device.logicalCode } + device.copy(isCustom = true)
        store.saveCustom(custom)
        ui = ui.copy(devices = directory())
    }

    fun dismissLookupResult() { ui = ui.copy(lookupDevice = null) }

    fun selectBillVia(via: ChargerBillVia) {
        ui = ui.copy(billVia = via, bills = emptyList())
        loadBalanceAndRecords()
    }

    fun loadBalanceAndRecords() {
        recordsJob?.cancel()
        recordsJob = scope.launch {
            ready.join()
            val account = activeCredential() ?: return@launch
            ui = ui.copy(balanceLoading = true, recordsLoading = true, recordsError = null)
            try {
                val history = remote.records(account, ui.billVia)
                currentCoroutineContext().ensureActive()
                ui = ui.copy(balance = history.balance, bills = history.bills, orders = history.orders)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                ui = ui.copy(recordsError = friendlyError(e))
            } finally {
                if (isActive) ui = ui.copy(balanceLoading = false, recordsLoading = false)
            }
        }
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("Unable to resolve", true) ||
                msg.contains("Failed to connect", true) ||
                msg.contains("timed out", true) -> "无法连接服务端，请检查网络连接"
            else -> msg.ifBlank { "请求充电桩服务失败" }
        }
    }
}
