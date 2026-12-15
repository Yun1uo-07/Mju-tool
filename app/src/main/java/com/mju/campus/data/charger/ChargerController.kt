package com.mju.campus.data.charger

import android.content.Context
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 校园充电桩业务控制器（三模式无缝切换）：
 * 1. 免登目录模式（默认）：无需任何登录或抓包，直接按片区浏览校内 23 台桩并一键跳转支付宝该桩页；
 * 2. 项目组只读缓存 API（推荐）：填一次 Cloudflare Worker / 校园中转接口地址，全校 0 登录 1 次请求秒出 23 台实时空闲；
 * 3. 高级个人 Cookie 模式：支持智能导入个人 Cookie / JWT / cURL（AES-256-GCM 仅存本机），支持查个人余额与账单。
 */
class ChargerController(
    context: Context,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val api = ChargerApi()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow(ChargerUiState())
    val state: StateFlow<ChargerUiState> = _state.asStateFlow()

    private val _summary = MutableStateFlow(ChargerSummary())
    val summary: StateFlow<ChargerSummary> = _summary.asStateFlow()

    @Volatile private var loaded = false
    private var refreshJob: Job? = null

    init {
        scope.launch(Dispatchers.IO) {
            ensureLoadedInternal()
        }
    }

    fun ensureLoadedAndRefresh(autoRefreshZone: Boolean = true) {
        scope.launch(Dispatchers.IO) {
            ensureLoadedInternal()
            val st = _state.value
            if (!autoRefreshZone) return@launch
            when {
                st.hasRelay -> {
                    if (System.currentTimeMillis() - st.relayUpdatedAt >= CACHE_TTL_MS || st.liveMap.isEmpty()) {
                        refreshFromRelayInternal(st.relayUrl)
                    }
                }
                st.credential.isConfigured && !st.credential.isExpired() -> {
                    val zoneDevices = devicesInZone(st.selectedZone)
                    val hasFresh = zoneDevices.isNotEmpty() && zoneDevices.all { d ->
                        val live = st.liveMap[d.logicalCode]
                        live != null && System.currentTimeMillis() - live.updatedAt < CACHE_TTL_MS
                    }
                    if (!hasFresh) {
                        refreshZoneInternal(st.selectedZone)
                    }
                    if (st.balance == null) {
                        refreshBalanceSilent()
                    }
                }
                !prefs.getBoolean(KEY_AUTO_SNAPSHOT_DISABLED, false) -> {
                    // 未绑定自定义中转或个人 Cookie 时，静默尝试内置零成本校园快照；未发布时不打扰用户
                    trySilentBuiltinSnapshot()
                }
            }
        }
    }

    private suspend fun ensureLoadedInternal() {
        if (loaded) return
        val savedCred = loadSavedCredential()
        val savedRelay = prefs.getString(KEY_RELAY_URL, null)
            ?.takeIf { it.isNotBlank() } ?: ChargerCatalog.DEFAULT_RELAY_URL
        val favs = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty()
        val zone = prefs.getString(KEY_SELECTED_ZONE, ChargerCatalog.DEFAULT_ZONE)
            ?.takeIf { it.isNotBlank() } ?: ChargerCatalog.DEFAULT_ZONE
        val customDevices = loadCustomDevices()
        val mergedDevices = mergeDevices(customDevices)
        val validZone = if (mergedDevices.any { it.groupName == zone }) zone else ChargerCatalog.DEFAULT_ZONE
        loaded = true
        _state.value = _state.value.copy(
            credential = savedCred,
            relayUrl = savedRelay,
            devices = mergedDevices,
            favoriteCodes = favs,
            selectedZone = validZone
        )
        updateSummary()
    }

    // ── 一、项目组只读缓存中转 API / 内置零成本快照管理（0 登录、免限流） ──

    /** 一键启用内置零成本 GitHub Actions 定时快照（自动国内多镜像容灾） */
    fun enableBuiltinSnapshot(onSuccess: () -> Unit = {}) {
        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(refreshing = true, error = null, rateLimitedHint = null)
            try {
                val snap = api.fetchRelaySnapshot(ChargerCatalog.BUILTIN_SNAPSHOT_KEY)
                prefs.edit()
                    .putString(KEY_RELAY_URL, ChargerCatalog.BUILTIN_SNAPSHOT_KEY)
                    .putBoolean(KEY_AUTO_SNAPSHOT_DISABLED, false)
                    .apply()
                applyRelaySnapshot(ChargerCatalog.BUILTIN_SNAPSHOT_KEY, snap, showNotice = true)
                scope.launch(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    refreshing = false,
                    error = "官方免费快照暂未就绪：${friendlyError(e)}"
                )
            }
        }
    }

    private suspend fun trySilentBuiltinSnapshot() {
        runCatching {
            val snap = api.fetchRelaySnapshot(ChargerCatalog.BUILTIN_SNAPSHOT_KEY)
            if (snap.liveMap.isNotEmpty()) {
                prefs.edit().putString(KEY_RELAY_URL, ChargerCatalog.BUILTIN_SNAPSHOT_KEY).apply()
                applyRelaySnapshot(ChargerCatalog.BUILTIN_SNAPSHOT_KEY, snap, showNotice = false)
            }
        }
    }

    fun saveRelayUrl(rawUrl: String, onSuccess: () -> Unit = {}) {
        val cleaned = rawUrl.trim()
        if (cleaned.isEmpty()) {
            clearRelayUrl()
            onSuccess()
            return
        }
        if (cleaned == ChargerCatalog.BUILTIN_SNAPSHOT_KEY) {
            enableBuiltinSnapshot(onSuccess)
            return
        }
        if (api.normalizeRelayEndpoint(cleaned) == null) {
            _state.value = _state.value.copy(error = "请输入有效的 https:// 中转接口地址（如 https://xxx.workers.dev）")
            return
        }
        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(refreshing = true, error = null, rateLimitedHint = null)
            try {
                val snap = api.fetchRelaySnapshot(cleaned)
                prefs.edit()
                    .putString(KEY_RELAY_URL, cleaned)
                    .putBoolean(KEY_AUTO_SNAPSHOT_DISABLED, false)
                    .apply()
                applyRelaySnapshot(cleaned, snap, showNotice = true)
                scope.launch(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    refreshing = false,
                    error = "连接中转服务失败：${friendlyError(e)}"
                )
            }
        }
    }

    /** 管理员在手机端向自定义中转服务热更新 Token（调用 `POST /api/admin/token`，免重新部署）。 */
    fun pushRelayAdminToken(
        relayUrl: String,
        adminSecret: String,
        rawToken: String,
        onSuccess: (String) -> Unit = {}
    ) {
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(refreshing = true, error = null)
            try {
                val msg = api.updateRelayAdminToken(relayUrl, adminSecret, rawToken)
                _state.value = _state.value.copy(refreshing = false, error = null, notice = msg)
                if (_state.value.relayUrl == relayUrl.trim()) {
                    refreshFromRelayInternal(relayUrl.trim())
                }
                scope.launch(Dispatchers.Main) { onSuccess(msg) }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    refreshing = false,
                    error = "热更新中转 Token 失败：${friendlyError(e)}"
                )
            }
        }
    }

    fun clearRelayUrl() {
        prefs.edit()
            .remove(KEY_RELAY_URL)
            .putBoolean(KEY_AUTO_SNAPSHOT_DISABLED, true)
            .apply()
        val keepPersonal = _state.value.credential.isConfigured
        _state.value = _state.value.copy(
            relayUrl = "",
            relayUpdatedAt = 0L,
            liveMap = if (keepPersonal) _state.value.liveMap else emptyMap(),
            error = null,
            notice = "已断开免登实时快照，切换为纯免登目录"
        )
        updateSummary()
    }

    private suspend fun refreshFromRelayInternal(relayUrl: String) {
        if (relayUrl.isBlank()) return
        _state.value = _state.value.copy(
            refreshing = true,
            refreshDone = 0,
            refreshTotal = 1,
            refreshZoneLabel = "项目组缓存服务",
            error = null,
            rateLimitedHint = null
        )
        try {
            val snap = api.fetchRelaySnapshot(relayUrl)
            applyRelaySnapshot(relayUrl, snap, showNotice = false)
        } catch (e: CancellationException) {
            _state.value = _state.value.copy(refreshing = false)
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                refreshing = false,
                error = "拉取中转缓存失败：${friendlyError(e)}"
            )
        }
    }

    private fun applyRelaySnapshot(relayUrl: String, snap: ChargerRelaySnapshot, showNotice: Boolean) {
        val mergedDevices = mergeDevices(loadCustomDevices(), snap.discoveredDevices)
        val totalIdle = snap.liveMap.values.sumOf { it.idleCount }
        _state.value = _state.value.copy(
            relayUrl = relayUrl,
            relayUpdatedAt = snap.updatedAt,
            devices = mergedDevices,
            liveMap = _state.value.liveMap + snap.liveMap,
            refreshing = false,
            refreshDone = 1,
            refreshTotal = 1,
            error = null,
            rateLimitedHint = snap.notice,
            notice = if (showNotice) "已接入只读缓存服务（同步 ${snap.liveMap.size} 台 · 空闲 $totalIdle 口）" else null
        )
        updateSummary()
    }

    // ── 二、高级个人 Cookie / JWT 凭证管理（可选） ──

    fun importCredential(rawInput: String, onSuccess: () -> Unit = {}) {
        val parsed = ChargerCredentialParser.parse(rawInput)
        parsed.onFailure { err ->
            _state.value = _state.value.copy(error = err.message ?: "凭证格式无法识别")
            return
        }
        val cand = parsed.getOrThrow()
        if (cand.isExpired()) {
            _state.value = _state.value.copy(error = "该凭证已过期，请重新获取最新 Cookie / JWT")
            return
        }
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(refreshing = true, error = null, rateLimitedHint = null)
            try {
                val bal = api.fetchBalance(cand)
                persistCredential(cand)
                val remDays = cand.remainingDays()
                val daysHint = if (remDays != null) "（剩余约 $remDays 天有效）" else ""
                _state.value = _state.value.copy(
                    credential = cand,
                    balance = bal,
                    refreshing = false,
                    error = null,
                    notice = "个人凭证验证成功${daysHint}"
                )
                updateSummary()
                scope.launch(Dispatchers.Main) { onSuccess() }
                if (!_state.value.hasRelay) {
                    refreshZoneInternal(_state.value.selectedZone)
                }
            } catch (e: ChargerApi.UnauthorizedException) {
                _state.value = _state.value.copy(
                    refreshing = false,
                    error = "鉴权未通过（401）：请确认复制了包含 MyUser_session_id 的完整 Cookie 或最新 jwt-token"
                )
            } catch (e: ChargerApi.RateLimitedException) {
                persistCredential(cand)
                _state.value = _state.value.copy(
                    credential = cand,
                    refreshing = false,
                    rateLimitedHint = e.message,
                    notice = "凭证已保存（当前接口短暂限流，请稍后刷新）"
                )
                updateSummary()
                scope.launch(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    refreshing = false,
                    error = friendlyError(e)
                )
            }
        }
    }

    fun clearCredential() {
        cancelRefresh()
        scope.launch(Dispatchers.IO) {
            repo.saveChargerAuthEnc("")
            val hasRelay = _state.value.hasRelay
            _state.value = _state.value.copy(
                credential = ChargerCredential(),
                liveMap = if (hasRelay) _state.value.liveMap else emptyMap(),
                balance = null,
                bills = emptyList(),
                orders = emptyList(),
                error = null,
                rateLimitedHint = null,
                notice = "已清除本机保存的个人充电桩凭证"
            )
            updateSummary()
        }
    }

    fun consumeNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    // ── 三、片区切换、筛选、收藏与刷新 ──

    fun selectZone(zone: String) {
        prefs.edit().putString(KEY_SELECTED_ZONE, zone).apply()
        _state.value = _state.value.copy(selectedZone = zone, error = null)
        updateSummary()
        val st = _state.value
        if (st.hasRelay) {
            if (System.currentTimeMillis() - st.relayUpdatedAt >= CACHE_TTL_MS || st.liveMap.isEmpty()) {
                refreshSelectedZone()
            }
            return
        }
        val cred = st.credential
        if (!cred.isConfigured || cred.isExpired()) return
        val targets = devicesInZone(zone)
        val needFetch = targets.any { d ->
            val live = st.liveMap[d.logicalCode]
            live == null || System.currentTimeMillis() - live.updatedAt >= CACHE_TTL_MS
        }
        if (needFetch) {
            refreshSelectedZone()
        }
    }

    fun toggleOnlyIdle() {
        _state.value = _state.value.copy(onlyIdle = !_state.value.onlyIdle)
    }

    fun toggleFavorite(logicalCode: String) {
        val code = logicalCode.uppercase()
        val cur = _state.value.favoriteCodes
        val next = if (code in cur) cur - code else cur + code
        prefs.edit().putStringSet(KEY_FAVORITES, next).apply()
        _state.value = _state.value.copy(
            favoriteCodes = next,
            notice = if (code in next) "已收藏 $code" else "已取消收藏 $code"
        )
    }

    fun cancelRefresh() {
        refreshJob?.cancel()
        refreshJob = null
        _state.value = _state.value.copy(refreshing = false, refreshDone = 0, refreshTotal = 0, refreshZoneLabel = "")
    }

    fun refreshSelectedZone() {
        val st = _state.value
        refreshJob?.cancel()
        if (st.hasRelay) {
            refreshJob = scope.launch(Dispatchers.IO) { refreshFromRelayInternal(st.relayUrl) }
            return
        }
        if (!st.credential.isConfigured) {
            _state.value = st.copy(notice = "当前为免登直达模式：点任意桩可直接跳支付宝查空闲，或在右上角配置数据源")
            return
        }
        val zone = st.selectedZone
        refreshJob = scope.launch(Dispatchers.IO) {
            refreshZoneInternal(zone)
        }
    }

    fun refreshFavorites() {
        val st = _state.value
        if (st.hasRelay) {
            refreshSelectedZone()
            return
        }
        val favs = st.devices.filter { it.logicalCode in st.favoriteCodes }
        if (favs.isEmpty()) {
            _state.value = st.copy(notice = "还没有收藏常用充电桩，可点桩卡右上角星标收藏")
            return
        }
        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.IO) {
            refreshDeviceListInternal(favs, label = "收藏桩", intervalMs = ZONE_INTERVAL_MS)
        }
    }

    fun refreshAllZones() {
        val st = _state.value
        if (st.hasRelay) {
            refreshSelectedZone()
            return
        }
        val all = st.devices
        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.IO) {
            refreshDeviceListInternal(all, label = "全校 ${all.size} 台", intervalMs = ALL_INTERVAL_MS)
        }
    }

    fun refreshSingleDevice(logicalCode: String) {
        val st = _state.value
        if (st.hasRelay) {
            refreshSelectedZone()
            return
        }
        val cred = st.credential
        if (!cred.isConfigured) {
            _state.value = st.copy(notice = "免登模式下可点击「支付宝查看」，或右上角接入实时数据源")
            return
        }
        val code = logicalCode.uppercase()
        scope.launch(Dispatchers.IO) {
            try {
                val live = api.refreshPortStatus(cred, code)
                _state.value = _state.value.copy(
                    liveMap = _state.value.liveMap + (code to live),
                    rateLimitedHint = null,
                    notice = if (live.online) "$code：当前空闲 ${live.idleCount}/${live.totalCount} 口" else "$code 当前离线"
                )
                updateSummary()
            } catch (e: ChargerApi.UnauthorizedException) {
                handleUnauthorized(e.message)
            } catch (e: ChargerApi.RateLimitedException) {
                _state.value = _state.value.copy(rateLimitedHint = e.message, notice = e.message)
            } catch (e: Exception) {
                _state.value = _state.value.copy(notice = "$code 刷新失败：${friendlyError(e)}")
            }
        }
    }

    private suspend fun refreshZoneInternal(zone: String) {
        val targets = devicesInZone(zone)
        refreshDeviceListInternal(targets, label = zone, intervalMs = ZONE_INTERVAL_MS)
    }

    private suspend fun refreshDeviceListInternal(
        targets: List<ChargerDeviceMeta>,
        label: String,
        intervalMs: Long
    ) {
        val cred = _state.value.credential
        if (!cred.isConfigured) {
            _state.value = _state.value.copy(error = "请先配置项目组中转接口或导入个人 Cookie")
            return
        }
        if (targets.isEmpty()) return

        _state.value = _state.value.copy(
            refreshing = true,
            refreshDone = 0,
            refreshTotal = targets.size,
            refreshZoneLabel = label,
            error = null,
            rateLimitedHint = null
        )

        try {
            for ((index, device) in targets.withIndex()) {
                if (index > 0) delay(intervalMs)
                try {
                    val live = api.refreshPortStatus(cred, device.logicalCode)
                    _state.value = _state.value.copy(
                        liveMap = _state.value.liveMap + (device.logicalCode to live),
                        refreshDone = index + 1
                    )
                    updateSummary()
                } catch (e: ChargerApi.UnauthorizedException) {
                    handleUnauthorized(e.message)
                    return
                } catch (e: ChargerApi.RateLimitedException) {
                    _state.value = _state.value.copy(
                        refreshing = false,
                        rateLimitedHint = "已刷新 $index/${targets.size} 台后触发频率限制，已自动暂停并保留已获取结果，建议 1 分钟后再试。"
                    )
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val failedLive = ChargerLiveStatus(
                        logicalCode = device.logicalCode,
                        online = false,
                        updatedAt = System.currentTimeMillis(),
                        error = friendlyError(e)
                    )
                    _state.value = _state.value.copy(
                        liveMap = _state.value.liveMap + (device.logicalCode to failedLive),
                        refreshDone = index + 1
                    )
                }
            }
            _state.value = _state.value.copy(refreshing = false)
        } catch (_: CancellationException) {
            _state.value = _state.value.copy(refreshing = false)
        }
    }

    // ── 四、扫码 / 手输编号查单台（免登也能秒出弹窗并直达支付宝！） ──

    fun lookupByQrOrCode(raw: String) {
        val code = ChargerCatalog.parseLogicalCode(raw)
        if (code == null) {
            _state.value = _state.value.copy(notice = "未识别到充电桩编号（示例：G581405 或桩身二维码）")
            return
        }
        val st = _state.value
        val existing = st.devices.firstOrNull { it.logicalCode.equals(code, ignoreCase = true) }

        // 免登模式：即使没有中转 API 和个人 Cookie，也直接弹出该桩卡供一键跳支付宝并收藏
        if (!st.canQueryLiveStatus) {
            val meta = existing ?: ChargerDeviceMeta(
                logicalCode = code,
                groupName = "扫码定位桩",
                address = "闽江学院",
                isCustom = true
            )
            if (existing == null) addCustomDevice(meta)
            val placeholder = st.liveMap[code] ?: ChargerLiveStatus(logicalCode = code, online = true)
            _state.value = _state.value.copy(lookupResult = meta to placeholder)
            return
        }

        // 已接入中转 API 且目录里有该桩，优先从缓存快照直接读
        if (st.hasRelay && !st.credential.isConfigured) {
            scope.launch(Dispatchers.IO) {
                _state.value = _state.value.copy(lookupBusy = true, lookupResult = null)
                try {
                    val snap = api.fetchRelaySnapshot(st.relayUrl)
                    applyRelaySnapshot(st.relayUrl, snap, showNotice = false)
                    val meta = _state.value.devices.firstOrNull { it.logicalCode == code }
                        ?: ChargerDeviceMeta(logicalCode = code, groupName = "扫码定位桩", address = "闽江学院", isCustom = true)
                    val live = _state.value.liveMap[code] ?: ChargerLiveStatus(logicalCode = code, online = true)
                    _state.value = _state.value.copy(lookupBusy = false, lookupResult = meta to live)
                } catch (e: Exception) {
                    _state.value = _state.value.copy(lookupBusy = false, notice = "查询 $code 失败：${friendlyError(e)}")
                }
            }
            return
        }

        val cred = st.credential
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(lookupBusy = true, lookupResult = null, error = null)
            try {
                val pair = if (existing != null) {
                    val live = api.refreshPortStatus(cred, existing.logicalCode)
                    existing to live
                } else {
                    val (meta, live) = api.fetchEquipmentPara(cred, code)
                    addCustomDevice(meta)
                    meta to live
                }
                _state.value = _state.value.copy(
                    lookupBusy = false,
                    lookupResult = pair,
                    liveMap = _state.value.liveMap + (pair.first.logicalCode to pair.second),
                    notice = if (existing == null) "已查到新桩 ${pair.first.logicalCode}（${pair.first.groupName}）并加入本地目录" else null
                )
                updateSummary()
            } catch (e: ChargerApi.UnauthorizedException) {
                _state.value = _state.value.copy(lookupBusy = false)
                handleUnauthorized(e.message)
            } catch (e: ChargerApi.RateLimitedException) {
                _state.value = _state.value.copy(lookupBusy = false, rateLimitedHint = e.message, notice = e.message)
            } catch (e: Exception) {
                _state.value = _state.value.copy(lookupBusy = false, notice = "查询 $code 失败：${friendlyError(e)}")
            }
        }
    }

    fun dismissLookupResult() {
        _state.value = _state.value.copy(lookupResult = null)
    }

    // ── 五、个人只读余额与账单/充电记录 ──

    fun selectBillVia(via: ChargerBillVia) {
        _state.value = _state.value.copy(billVia = via)
        loadBalanceAndRecords(via)
    }

    fun loadBalanceAndRecords(via: ChargerBillVia = _state.value.billVia) {
        val cred = _state.value.credential
        if (!cred.isConfigured) return
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(
                balanceLoading = true,
                recordsLoading = true,
                recordsError = null
            )
            try {
                val bal = api.fetchBalance(cred)
                delay(350L)
                val bills = api.fetchBillList(cred, via = via)
                delay(350L)
                val orders = api.fetchChargeRecords(cred)
                _state.value = _state.value.copy(
                    balance = bal,
                    balanceLoading = false,
                    bills = bills,
                    orders = orders,
                    recordsLoading = false,
                    recordsError = null
                )
                updateSummary()
            } catch (e: ChargerApi.UnauthorizedException) {
                _state.value = _state.value.copy(balanceLoading = false, recordsLoading = false)
                handleUnauthorized(e.message)
            } catch (e: ChargerApi.RateLimitedException) {
                _state.value = _state.value.copy(
                    balanceLoading = false,
                    recordsLoading = false,
                    recordsError = e.message,
                    rateLimitedHint = e.message
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    balanceLoading = false,
                    recordsLoading = false,
                    recordsError = friendlyError(e)
                )
            }
        }
    }

    private suspend fun refreshBalanceSilent() {
        val cred = _state.value.credential
        if (!cred.isConfigured) return
        runCatching {
            val bal = api.fetchBalance(cred)
            _state.value = _state.value.copy(balance = bal)
            updateSummary()
        }
    }

    // ── 内部工具 ──

    private fun devicesInZone(zone: String): List<ChargerDeviceMeta> =
        _state.value.devices.filter { it.groupName == zone }

    private fun handleUnauthorized(msg: String?) {
        _state.value = _state.value.copy(
            refreshing = false,
            error = msg ?: "个人 Cookie 已失效（401），可更新凭证或切换项目组中转接口"
        )
        updateSummary()
    }

    private fun updateSummary() {
        val st = _state.value
        val zoneDevs = st.devices.filter { it.groupName == st.selectedZone }
        val lives = zoneDevs.mapNotNull { st.liveMap[it.logicalCode] }.filter { it.error == null && it.totalCount > 0 }
        val idle = if (lives.isEmpty()) null else lives.sumOf { it.idleCount }
        val total = if (lives.isEmpty()) null else lives.sumOf { it.totalCount }
        _summary.value = ChargerSummary(
            sourceMode = st.sourceMode,
            isBound = st.canQueryLiveStatus,
            selectedZone = st.selectedZone,
            knownIdleCount = idle,
            knownTotalCount = total,
            balanceText = st.balance?.overallBalance?.let { "¥$it" },
            isExpired = !st.hasRelay && st.credential.isConfigured && st.credential.isExpired()
        )
    }

    private fun addCustomDevice(meta: ChargerDeviceMeta) {
        val curCustom = loadCustomDevices().filterNot { it.logicalCode.equals(meta.logicalCode, ignoreCase = true) }
        val updatedCustom = curCustom + meta.copy(isCustom = true)
        saveCustomDevices(updatedCustom)
        val merged = mergeDevices(updatedCustom)
        _state.value = _state.value.copy(devices = merged)
    }

    private fun mergeDevices(
        custom: List<ChargerDeviceMeta>,
        relayDiscovered: List<ChargerDeviceMeta> = emptyList()
    ): List<ChargerDeviceMeta> {
        val byCode = linkedMapOf<String, ChargerDeviceMeta>()
        ChargerCatalog.BUILT_IN_DEVICES.forEach { byCode[it.logicalCode] = it }
        relayDiscovered.forEach { d ->
            if (!byCode.containsKey(d.logicalCode)) byCode[d.logicalCode] = d
        }
        custom.forEach { d ->
            if (!byCode.containsKey(d.logicalCode)) byCode[d.logicalCode] = d
        }
        return byCode.values.toList()
    }

    private fun loadCustomDevices(): List<ChargerDeviceMeta> = runCatching {
        val raw = prefs.getString(KEY_CUSTOM_DEVICES, "").orEmpty()
        if (raw.isBlank()) return@runCatching emptyList()
        json.decodeFromString(ListSerializer(ChargerDeviceMeta.serializer()), raw)
    }.getOrDefault(emptyList())

    private fun saveCustomDevices(list: List<ChargerDeviceMeta>) {
        val raw = json.encodeToString(ListSerializer(ChargerDeviceMeta.serializer()), list)
        prefs.edit().putString(KEY_CUSTOM_DEVICES, raw).apply()
    }

    private suspend fun loadSavedCredential(): ChargerCredential = runCatching {
        val enc = repo.chargerAuthEnc.first()
        if (enc.isBlank()) return@runCatching ChargerCredential()
        val raw = SecureStore.decrypt(enc)
        if (raw.isBlank()) return@runCatching ChargerCredential()
        json.decodeFromString(ChargerCredential.serializer(), raw)
    }.getOrDefault(ChargerCredential())

    private suspend fun persistCredential(cred: ChargerCredential) {
        val raw = json.encodeToString(ChargerCredential.serializer(), cred)
        repo.saveChargerAuthEnc(SecureStore.encrypt(raw))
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

    companion object {
        private const val PREFS_NAME = "mju_charger_prefs"
        private const val KEY_FAVORITES = "favorite_codes"
        private const val KEY_SELECTED_ZONE = "selected_zone"
        private const val KEY_CUSTOM_DEVICES = "custom_devices_json"
        private const val KEY_RELAY_URL = "relay_api_url"
        private const val KEY_AUTO_SNAPSHOT_DISABLED = "auto_snapshot_disabled"
        private const val CACHE_TTL_MS = 60_000L
        private const val ZONE_INTERVAL_MS = 450L
        private const val ALL_INTERVAL_MS = 1_200L
    }
}
