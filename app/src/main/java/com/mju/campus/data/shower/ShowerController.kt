package com.mju.campus.data.shower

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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap

/**
 * 宿舍洗浴统一业务控制器（4G 云端 + BLE 蓝牙水表直连双通道）。
 *
 * 严格守住生产级防踩坑红线：
 * - 登录态经 [SecureStore] AES-GCM 加密存在 `mju_secure`，不入云备份；
 * - 解绑仅清本机，不调远端 logout（不踢官方 App/小程序）；
 * - 挤号（SessionExpired）清本机并通知 UI 重新绑定，绝不自动重登密码防锁号；
 * - 4G 开阀前查 `queryUsing` 校验 `isOwner`，关阀后轮询 `queryUsing` 最多 9 次复核；
 * - BLE 写入 0x21 前先落盘 `PendingBleOpen`，state=3/6 自动补结算，关阀后断开重连再采集上传并 0x86 写回清理，未记账失败必报 `bleFailOrder`。
 */
class ShowerController(
    private val context: Context,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var session: ShowerSession = ShowerSession.EMPTY

    @Volatile
    private var sessionLoaded = false

    private val sessionLock = Mutex()
    private val bleLock = Mutex()

    private val http = ShowerHttpClient(sessionProvider = { session })
    private val ble = ShowerBleController(context.applicationContext)

    private val deviceCache = ConcurrentHashMap<String, Pair<Long, ShowerDevice>>()
    @Volatile
    private var cachedProjects: List<ShowerProjectAccount> = emptyList()

    private val _usageState = MutableStateFlow<ShowerUsageState>(ShowerUsageState.Idle)
    val usageState: StateFlow<ShowerUsageState> = _usageState.asStateFlow()

    private val _nearbyDevices = MutableStateFlow<List<NearbyShowerDevice>>(emptyList())
    val nearbyDevices: StateFlow<List<NearbyShowerDevice>> = _nearbyDevices.asStateFlow()

    private val _isScanningNearby = MutableStateFlow(false)
    val isScanningNearby: StateFlow<Boolean> = _isScanningNearby.asStateFlow()

    private val _kickedNotice = MutableStateFlow<String?>(null)
    val kickedNotice: StateFlow<String?> = _kickedNotice.asStateFlow()

    private var scanner: ShowerBleScanner? = null
    private var activeOpJob: Job? = null
    private var watchJob: Job? = null

    internal companion object {
        const val BLE_STATE_PENDING_SETTLE = 3
        const val BLE_STATE_PENDING_SETTLE_ALT = 6
        const val BLE_CONSUMPTION_MIN_BYTES = 42
        const val BLE_ACK_OK = 0x80

        /** `queryUsing` 提前回空闲后补发 `closeOrder`，若服务端明确告知订单已收口，仍视为已关闭（同步 linyu v3.2.2 #24）。 */
        internal fun isAlreadyClosedCloseOrderMessage(message: String?): Boolean {
            val text = message?.trim().orEmpty()
            if (text.isEmpty()) return false
            return listOf("已结束", "已关闭", "不存在", "已完成", "未在使用", "无订单", "已结算")
                .any { text.contains(it) }
        }
    }

    // ══════════════════════════════════════════════════════════
    //  会话初始化、绑定与解绑
    // ══════════════════════════════════════════════════════════

    suspend fun ensureSessionLoaded(): Boolean = sessionLock.withLock {
        if (sessionLoaded) return session.isComplete()
        val enc = repo.qzxySessionEnc.first()
        session = if (enc.isNotBlank()) {
            runCatching {
                val plain = SecureStore.decrypt(enc)
                json.decodeFromString<ShowerSession>(plain)
            }.getOrDefault(ShowerSession.EMPTY)
        } else {
            ShowerSession.EMPTY
        }
        sessionLoaded = true
        if (!session.isComplete()) {
            val cfg = repo.showerConfig.first()
            if (cfg.isBound) {
                repo.updateShowerConfig { it.copy(isBound = false) }
            }
        }
        session.isComplete()
    }

    suspend fun sendSmsCode(telephone: String): ShowerResult<Unit> = withContext(Dispatchers.IO) {
        val clean = telephone.trim()
        if (!clean.matches(Regex("^1\\d{10}$"))) {
            return@withContext ShowerResult.Remote(-1, "请输入正确的 11 位手机号")
        }
        http.sendSmsCode(clean, typeId = 3)
    }

    suspend fun loadSavedPasswordLogin(): SavedShowerPassword? = withContext(Dispatchers.IO) {
        val enc = repo.qzxySavedPwdEnc.first()
        if (enc.isBlank()) return@withContext null
        runCatching {
            val plain = SecureStore.decrypt(enc)
            json.decodeFromString<SavedShowerPassword>(plain).takeIf { it.isValid() }
        }.getOrNull()
    }

    suspend fun clearSavedPasswordLogin() = withContext(Dispatchers.IO) {
        repo.saveQzxySavedPwdEnc("")
    }

    suspend fun bindBySms(telephone: String, smsCode: String): ShowerResult<ShowerAccountSnapshot> =
        withContext(Dispatchers.IO) {
            val cleanPhone = telephone.trim()
            when (val r = http.loginBySms(cleanPhone, smsCode)) {
                is ShowerResult.Ok -> {
                    val saved = loadSavedPasswordLogin()
                    if (saved != null && saved.telephone != cleanPhone) {
                        repo.saveQzxySavedPwdEnc("")
                    }
                    saveSession(r.value)
                    refreshAccount()
                }
                else -> r as ShowerResult<ShowerAccountSnapshot>
            }
        }

    suspend fun bindByPassword(
        telephone: String,
        password: String,
        rememberPassword: Boolean = false
    ): ShowerResult<ShowerAccountSnapshot> =
        withContext(Dispatchers.IO) {
            val cleanPhone = telephone.trim()
            when (val r = http.loginByPassword(cleanPhone, password)) {
                is ShowerResult.Ok -> {
                    if (rememberPassword && cleanPhone.length == 11 && password.isNotEmpty()) {
                        val enc = runCatching {
                            SecureStore.encrypt(
                                json.encodeToString(SavedShowerPassword(cleanPhone, password))
                            )
                        }.getOrNull()
                        if (enc != null) repo.saveQzxySavedPwdEnc(enc)
                    } else {
                        repo.saveQzxySavedPwdEnc("")
                    }
                    saveSession(r.value)
                    refreshAccount()
                }
                else -> r as ShowerResult<ShowerAccountSnapshot>
            }
        }

    private suspend fun saveSession(newSession: ShowerSession) {
        stopNearbyScan()
        watchJob?.cancel()
        sessionLock.withLock {
            session = newSession
            sessionLoaded = true
            cachedProjects = emptyList()
            deviceCache.clear()
            val enc = SecureStore.encrypt(json.encodeToString(newSession))
            repo.saveQzxySessionEnc(enc)
            repo.updateShowerConfig {
                it.copy(
                    isBound = true,
                    telephone = newSession.telephone,
                    projectId = newSession.projectId
                )
            }
            _kickedNotice.value = null
        }
    }

    /**
     * 解绑仅清理本机数据，**绝不调用远端 `/user/logout`**，避免把用户在官方小程序踢掉。
     */
    suspend fun unbind() {
        stopNearbyScan()
        activeOpJob?.cancel()
        watchJob?.cancel()
        ble.disconnect()
        sessionLock.withLock {
            session = ShowerSession.EMPTY
            sessionLoaded = true
            cachedProjects = emptyList()
            deviceCache.clear()
        }
        repo.clearShowerLocalData()
        _usageState.value = ShowerUsageState.Idle
        _nearbyDevices.value = emptyList()
        _kickedNotice.value = null
    }

    /**
     * 处理 `loginCode` 过期或被其他设备挤下线：
     * - 校验 [forLoginCode] 必须与当前会话一致，防止旧会话在途请求延迟返回把刚重登的新会话踢掉；
     * - 清理本机 `loginCode` 并将 `isBound` 置为 `false`，但**保留**常用设备、手机号、已记住密码、
     *   进行中的 `activeOrder` 与 `pendingBleOpen`；
     * - 将界面状态复位为 `Idle`，以便用户重新登录后 `reconcileOnEnter()` 能立即恢复未结束订单。
     */
    private suspend fun handleSessionExpired(
        forLoginCode: String,
        reason: String = "趣智校园登录态已过期或在其他设备登录，请重新登录后继续（常用设备与进行中订单已保留）"
    ) {
        val shouldExpire = sessionLock.withLock {
            if (forLoginCode.isBlank() || session.loginCode != forLoginCode) {
                false
            } else {
                session = ShowerSession.EMPTY
                sessionLoaded = true
                cachedProjects = emptyList()
                true
            }
        }
        if (!shouldExpire) return
        stopNearbyScan()
        watchJob?.cancel()
        repo.saveQzxySessionEnc("")
        repo.updateShowerConfig { it.copy(isBound = false) }
        _usageState.value = ShowerUsageState.Idle
        _kickedNotice.value = reason
    }

    fun dismissKickedNotice() {
        _kickedNotice.value = null
    }

    // ══════════════════════════════════════════════════════════
    //  账户、余额与挤号心跳
    // ══════════════════════════════════════════════════════════

    suspend fun refreshAccount(): ShowerResult<ShowerAccountSnapshot> = withContext(Dispatchers.IO) {
        if (!ensureSessionLoaded()) return@withContext ShowerResult.SessionExpired
        val sentLoginCode = session.loginCode

        val walletRes = http.getWallet()
        if (walletRes is ShowerResult.SessionExpired) {
            handleSessionExpired(sentLoginCode)
            return@withContext walletRes
        }
        val wallet = walletRes.valueOrNull()

        val campusRes = http.getCampusBalance()
        if (campusRes is ShowerResult.SessionExpired) {
            handleSessionExpired(sentLoginCode)
            return@withContext campusRes
        }
        val campus = campusRes.valueOrNull()

        val infoRes = http.getAccountInfo()
        if (infoRes is ShowerResult.SessionExpired) {
            handleSessionExpired(sentLoginCode)
            return@withContext infoRes
        }
        val info = infoRes.valueOrNull()

        val projectNameRes = http.getProjectName()
        if (projectNameRes is ShowerResult.SessionExpired) {
            handleSessionExpired(sentLoginCode)
            return@withContext projectNameRes
        }
        val projectName = projectNameRes.valueOrNull()

        // 顺手缓存多项目列表（失败不影响主流程，但会话过期必须立刻感知）
        val projectsRes = http.getProjects()
        if (projectsRes is ShowerResult.SessionExpired) {
            handleSessionExpired(sentLoginCode)
            return@withContext projectsRes
        }
        projectsRes.valueOrNull()?.let { if (it.isNotEmpty()) cachedProjects = it }

        // 防止换号/失效期间旧请求把过期数据写回本地
        if (session.loginCode != sentLoginCode) {
            return@withContext ShowerResult.SessionExpired
        }

        if (wallet == null && campus?.amount == null) {
            return@withContext (walletRes as? ShowerResult.Network)
                ?: (walletRes as? ShowerResult.Remote)
                ?: ShowerResult.Remote(-1, "刷新余额失败，请稍后重试")
        }

        val now = System.currentTimeMillis()
        val currentCfg = repo.showerConfig.first()
        val snap = ShowerAccountSnapshot(
            name = info?.name?.takeIf { it.isNotBlank() }
                ?: campus?.studentName?.takeIf { it.isNotBlank() }
                ?: currentCfg.userName,
            studentNo = info?.studentNo?.takeIf { it.isNotBlank() }
                ?: campus?.studentNo?.takeIf { it.isNotBlank() }
                ?: currentCfg.studentNo,
            telephone = info?.telephone?.takeIf { it.isNotBlank() } ?: session.telephone,
            projectId = session.projectId,
            projectName = projectName?.takeIf { it.isNotBlank() } ?: currentCfg.projectName,
            walletBalance = wallet?.real,
            walletGiven = wallet?.given,
            campusBalance = campus?.amount,
            campusSigned = campus?.signed == true,
            updatedAtMillis = now
        )

        val primary = snap.primaryBalance
        val source = when {
            snap.campusBalance != null -> "campus"
            snap.walletBalance != null -> "wallet"
            else -> currentCfg.lastBalanceSource
        }
        repo.updateShowerConfig {
            it.copy(
                isBound = true,
                telephone = snap.telephone,
                userName = snap.name,
                studentNo = snap.studentNo,
                projectId = snap.projectId,
                projectName = snap.projectName,
                lastBalanceLi = primary?.milli ?: it.lastBalanceLi,
                lastBalanceSource = source,
                lastWalletLi = snap.walletBalance?.milli ?: it.lastWalletLi,
                lastCampusLi = snap.campusBalance?.milli,
                campusSigned = snap.campusSigned,
                lastBalanceUpdateMs = now
            )
        }
        ShowerResult.Ok(snap)
    }

    /** 25s 前台挤号/过期心跳：只拉轻量 `/account/wallet`，不静默重登。 */
    suspend fun checkKickHeartbeat() = withContext(Dispatchers.IO) {
        if (!ensureSessionLoaded()) return@withContext
        val sentLoginCode = session.loginCode
        when (val r = http.getWallet()) {
            ShowerResult.SessionExpired -> handleSessionExpired(sentLoginCode)
            is ShowerResult.Ok -> {
                if (session.loginCode != sentLoginCode) return@withContext
                repo.updateShowerConfig { cfg ->
                    val newWalletLi = r.value.real.milli
                    val newPrimary = cfg.lastCampusLi ?: newWalletLi
                    cfg.copy(
                        lastWalletLi = newWalletLi,
                        lastBalanceLi = newPrimary,
                        lastBalanceSource = if (cfg.lastCampusLi != null) "campus" else "wallet",
                        lastBalanceUpdateMs = System.currentTimeMillis()
                    )
                }
            }
            else -> Unit
        }
    }

    // ══════════════════════════════════════════════════════════
    //  设备查询、常用设备与附近蓝牙扫描
    // ══════════════════════════════════════════════════════════

    suspend fun resolveDevice(rawQrOrMac: String): ShowerResult<ShowerDevice?> = withContext(Dispatchers.IO) {
        if (!ensureSessionLoaded()) return@withContext ShowerResult.SessionExpired
        val colonMac = ShowerMacFormat.parseQrToColonMac(rawQrOrMac)
            ?: return@withContext ShowerResult.Remote(-1, "二维码或 MAC 格式无效")
        lookupDeviceByMac(colonMac)
    }

    suspend fun lookupDeviceByMac(mac: String): ShowerResult<ShowerDevice?> = withContext(Dispatchers.IO) {
        if (!ensureSessionLoaded()) return@withContext ShowerResult.SessionExpired
        val sentLoginCode = session.loginCode
        val now = System.currentTimeMillis()
        val key = ShowerMacFormat.normalizePlain(mac) ?: mac.uppercase()
        deviceCache[key]?.let { (ts, dev) ->
            if (now - ts < ShowerConstants.DEVICE_CACHE_TTL_MS) return@withContext ShowerResult.Ok(dev)
        }
        val variants = ShowerMacFormat.lookupVariants(mac)
        var lastErr: ShowerResult<ShowerDevice?>? = null
        for (candidate in variants) {
            when (val r = http.getDeviceByMac(candidate)) {
                is ShowerResult.Ok -> {
                    val dev = r.value
                    if (dev != null) {
                        deviceCache[key] = System.currentTimeMillis() to dev
                        return@withContext ShowerResult.Ok(dev)
                    }
                }
                ShowerResult.SessionExpired -> {
                    handleSessionExpired(sentLoginCode)
                    return@withContext r
                }
                else -> lastErr = r
            }
        }
        lastErr ?: ShowerResult.Ok(null)
    }

    fun startNearbyScan(): Boolean {
        stopNearbyScan()
        val foundMap = LinkedHashMap<String, NearbyShowerDevice>()
        _nearbyDevices.value = emptyList()
        val newScanner = ShowerBleScanner(
            context = context.applicationContext,
            onDeviceFound = { item ->
                val prev = foundMap[item.mac]
                val merged = if (prev != null) {
                    prev.copy(rssi = maxOf(prev.rssi, item.rssi))
                } else {
                    item.copy(resolving = true)
                }
                foundMap[item.mac] = merged
                _nearbyDevices.value = foundMap.values.sortedByDescending { it.rssi }
                if (prev == null) {
                    scope.launch(Dispatchers.IO) {
                        val resolved = lookupDeviceByMac(item.mac).valueOrNull()
                        val cur = foundMap[item.mac] ?: return@launch
                        foundMap[item.mac] = cur.copy(device = resolved, resolving = false)
                        _nearbyDevices.value = foundMap.values.sortedByDescending { it.rssi }
                    }
                }
            },
            onFinished = {
                _isScanningNearby.value = false
            }
        )
        scanner = newScanner
        val started = newScanner.startScan()
        _isScanningNearby.value = started
        return started
    }

    fun stopNearbyScan() {
        scanner?.stopScan()
        scanner = null
        _isScanningNearby.value = false
    }

    suspend fun toggleFavorite(device: SavedShowerDevice) {
        repo.updateShowerConfig { cfg ->
            val exists = cfg.favorites.any { it.snCode == device.snCode }
            val updated = if (exists) {
                cfg.favorites.filterNot { it.snCode == device.snCode }
            } else {
                listOf(device) + cfg.favorites.filterNot { it.snCode == device.snCode }
            }
            cfg.copy(favorites = updated.take(12))
        }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        repo.updateShowerConfig { it.copy(keepScreenOn = enabled) }
    }

    private suspend fun markManualBle(snCode: String, isBle: Boolean) {
        repo.updateShowerConfig { cfg ->
            val next = if (isBle) {
                (cfg.manualBleSnCodes + snCode).distinct()
            } else {
                cfg.manualBleSnCodes.filterNot { it == snCode }
            }
            cfg.copy(manualBleSnCodes = next)
        }
    }

    /** 按设备所属 projectId 解析请求会话，支持跨项目设备。 */
    private suspend fun sessionForDevice(deviceProjectId: Long): ShowerSession {
        val base = session
        if (deviceProjectId <= 0L || deviceProjectId == base.projectId) return base
        val list = cachedProjects.ifEmpty {
            http.getProjects().valueOrNull().orEmpty().also { if (it.isNotEmpty()) cachedProjects = it }
        }
        val matched = list.firstOrNull { it.projectId == deviceProjectId } ?: return base
        return base.forProject(matched.projectId, matched.accountId)
    }

    // ══════════════════════════════════════════════════════════
    //  冷启动核对僵尸订单 / 蓝牙待确认恢复
    // ══════════════════════════════════════════════════════════

    suspend fun reconcileOnEnter() = withContext(Dispatchers.IO) {
        if (!ensureSessionLoaded()) return@withContext
        val cfg = repo.showerConfig.first()
        val active = cfg.activeOrder
        val pendingBle = cfg.pendingBleOpen

        // ① 已有活跃订单：优先恢复并核对真实状态
        if (active != null && active.authOwner == session.owner) {
            if (active.isBle) {
                if (_usageState.value is ShowerUsageState.Idle) {
                    _usageState.value = ShowerUsageState.Running(
                        snCode = active.snCode,
                        orderNo = active.orderNo,
                        deviceName = active.deviceName,
                        isBle = true,
                        preDeduct = Money.fromLi(active.preDeductLi),
                        feeDescription = active.feeDescription.ifBlank { null },
                        autoCloseSeconds = active.autoCloseSeconds,
                        startedAtMillis = active.startedAtMillis
                    )
                }
                return@withContext
            }

            // 4G 云端订单：查服务端是否仍在运行
            val targetSession = sessionForDevice(active.projectId)
            when (val r = http.queryUsing(active.snCode, overrideSession = targetSession)) {
                is ShowerResult.Ok -> {
                    val u = r.value
                    if (u != null && !u.orderNo.isNullOrBlank() && u.isOwner != false) {
                        val running = ShowerUsageState.Running(
                            snCode = active.snCode,
                            orderNo = u.orderNo,
                            deviceName = active.deviceName,
                            isBle = false,
                            preDeduct = if (u.preDeduct.isPositive()) u.preDeduct else Money.fromLi(active.preDeductLi),
                            feeDescription = active.feeDescription.ifBlank { null },
                            autoCloseSeconds = active.autoCloseSeconds,
                            startedAtMillis = active.startedAtMillis
                        )
                        _usageState.value = running
                        startCloudWatch(running, targetSession)
                    } else {
                        val isIdleWithoutReplacement = u == null || u.orderNo.isNullOrBlank()
                        if (isIdleWithoutReplacement &&
                            active.orderNo.isNotBlank() &&
                            isCloudOrderStillUnsettledPreDeduct(active.snCode, active.orderNo, targetSession)
                        ) {
                            // 4G 表连续用水 10~15 分钟 queryUsing 缓存可能提前过期回空，
                            // 但 consumeOrder/result 仍处于未结算预扣态 → 保持 Running 不误判自动关闭
                            val running = ShowerUsageState.Running(
                                snCode = active.snCode,
                                orderNo = active.orderNo,
                                deviceName = active.deviceName,
                                isBle = false,
                                preDeduct = Money.fromLi(active.preDeductLi),
                                feeDescription = active.feeDescription.ifBlank { null },
                                autoCloseSeconds = active.autoCloseSeconds,
                                startedAtMillis = active.startedAtMillis
                            )
                            _usageState.value = running
                            startCloudWatch(running, targetSession)
                            return@withContext
                        }
                        // 服务端已结束（可能闲置自动关停）→ 自动结算并清本地活跃单
                        val duration = ((System.currentTimeMillis() - active.startedAtMillis) / 1000L).coerceAtLeast(0L)
                        repo.updateShowerConfig { it.copy(activeOrder = null) }
                        if (active.orderNo.isNotBlank()) {
                            val settle = settleCloudOrder(active.snCode, active.orderNo, targetSession)
                            _usageState.value = ShowerUsageState.Settled(
                                snCode = active.snCode,
                                orderNo = active.orderNo,
                                deviceName = active.deviceName,
                                durationSeconds = duration,
                                cost = settle?.cost,
                                note = "检测到上次洗浴已自动结束"
                            )
                            refreshAccount()
                        } else {
                            _usageState.value = ShowerUsageState.Idle
                        }
                    }
                }
                ShowerResult.SessionExpired -> handleSessionExpired(targetSession.loginCode)
                else -> {
                    // 网络失败不能悄悄删单，恢复 Running 让用户能手动关水或刷新
                    if (_usageState.value is ShowerUsageState.Idle) {
                        _usageState.value = ShowerUsageState.Running(
                            snCode = active.snCode,
                            orderNo = active.orderNo,
                            deviceName = active.deviceName,
                            isBle = false,
                            preDeduct = Money.fromLi(active.preDeductLi),
                            feeDescription = active.feeDescription.ifBlank { null },
                            autoCloseSeconds = active.autoCloseSeconds,
                            startedAtMillis = active.startedAtMillis
                        )
                    }
                }
            }
            return@withContext
        }

        // ② 存在上次未确认的蓝牙写入线索 → 提示 Uncertain 引导核对，防重复开阀
        if (pendingBle != null && pendingBle.authOwner == session.owner && _usageState.value is ShowerUsageState.Idle) {
            _usageState.value = ShowerUsageState.Uncertain(
                snCode = pendingBle.snCode,
                deviceName = pendingBle.deviceName,
                reason = "检测到上次蓝牙开阀未确认，请靠近设备后点击「核对状态」或重新连接处理",
                lastOrderNo = pendingBle.orderNo.ifBlank { null },
                isBle = true,
                canRetryClose = true
            )
        }
    }

    // ══════════════════════════════════════════════════════════
    //  双通道开阀入口
    // ══════════════════════════════════════════════════════════

    fun startShower(device: ShowerDevice, forceBle: Boolean = false) {
        val cur = _usageState.value
        if (cur is ShowerUsageState.Opening || cur is ShowerUsageState.Running || cur is ShowerUsageState.Closing) {
            return
        }
        activeOpJob?.cancel()
        watchJob?.cancel()

        activeOpJob = scope.launch(Dispatchers.IO) {
            if (!ensureSessionLoaded()) {
                _usageState.value = ShowerUsageState.Failed(device.snCode, device.displayName, "请先登录趣智校园账号")
                return@launch
            }
            val cfg = repo.showerConfig.first()
            val useBle = forceBle || device.shouldUseBle(cfg.manualBleSnCodes)
            if (forceBle) markManualBle(device.snCode, true)

            if (useBle) {
                openBleChannel(device, allowCloudFallbackOnNoService = true)
            } else {
                openCloudChannel(device)
            }
        }
    }

    /** 快捷启动：从保存的「上次设备」或「常用设备」启动（先尝试刷新最新设备信息，离线用本地字段）。 */
    fun startSavedDevice(saved: SavedShowerDevice, forceBle: Boolean = false) {
        val cur = _usageState.value
        if (cur is ShowerUsageState.Opening || cur is ShowerUsageState.Running || cur is ShowerUsageState.Closing) {
            return
        }
        activeOpJob?.cancel()
        watchJob?.cancel()

        activeOpJob = scope.launch(Dispatchers.IO) {
            if (!ensureSessionLoaded()) {
                _usageState.value = ShowerUsageState.Failed(saved.snCode, saved.name, "请先登录趣智校园账号")
                return@launch
            }
            _usageState.value = ShowerUsageState.Opening(
                snCode = saved.snCode,
                deviceName = saved.name,
                isBle = forceBle || saved.isBle,
                stepText = "正在获取设备最新状态…"
            )
            val lookup = lookupDeviceByMac(saved.mac)
            if (lookup is ShowerResult.SessionExpired) {
                _usageState.value = ShowerUsageState.Idle
                return@launch
            }
            val fresh = lookup.valueOrNull()
            val target = fresh ?: ShowerDevice(
                deviceId = saved.deviceId,
                snCode = saved.snCode,
                macAddress = saved.mac,
                realMac = saved.realMac.ifBlank { null },
                rawName = saved.name,
                bigTypeId = saved.bigTypeId,
                smallTypeId = saved.smallTypeId,
                projectId = saved.projectId.takeIf { it > 0L } ?: session.projectId,
                projectName = null,
                withhold = Money.fromYuan(saved.withholdYuan),
                online = true,
                feeDescription = saved.feeDescription.ifBlank { null },
                isBleHint = saved.isBle,
                disableTip = null
            )
            val cfg = repo.showerConfig.first()
            val useBle = forceBle || target.shouldUseBle(cfg.manualBleSnCodes)
            if (forceBle) markManualBle(target.snCode, true)
            if (useBle) {
                openBleChannel(target, allowCloudFallbackOnNoService = true)
            } else {
                openCloudChannel(target)
            }
        }
    }

    // ── 4G 云端开阀实现 ──

    private suspend fun openCloudChannel(device: ShowerDevice) {
        val targetSession = sessionForDevice(device.projectId)
        _usageState.value = ShowerUsageState.Opening(
            snCode = device.snCode,
            deviceName = device.displayName,
            isBle = false,
            stepText = "正在核对设备占用状态…"
        )

        // ① 开阀前核对 isOwner，避免抢占他人订单或重复开阀
        when (val using = http.queryUsing(device.snCode, overrideSession = targetSession)) {
            is ShowerResult.Ok -> {
                val u = using.value
                if (u != null && !u.orderNo.isNullOrBlank()) {
                    if (u.isOwner == false) {
                        _usageState.value = ShowerUsageState.Failed(
                            device.snCode, device.displayName, "该设备正被他人使用中，请稍候或更换设备"
                        )
                        return
                    }
                    // 本人已有进行中订单 → 直接恢复
                    enterCloudRunning(
                        device = device,
                        orderNo = u.orderNo,
                        preDeduct = if (u.preDeduct.isPositive()) u.preDeduct else device.withhold,
                        autoCloseSeconds = null,
                        targetSession = targetSession
                    )
                    return
                }
            }
            ShowerResult.SessionExpired -> {
                handleSessionExpired(targetSession.loginCode)
                return
            }
            is ShowerResult.DeviceBusy -> {
                _usageState.value = ShowerUsageState.Failed(
                    device.snCode, device.displayName, "设备正在使用中，请确认是否他人占用"
                )
                return
            }
            else -> Unit // 查询网络异常不直接阻断，让 downRate 给出最终裁决
        }

        // ② 下发云端开阀指令
        _usageState.value = ShowerUsageState.Opening(
            snCode = device.snCode,
            deviceName = device.displayName,
            isBle = false,
            stepText = "正在下发云端开阀指令…"
        )
        when (val openRes = http.openValve(device.snCode, overrideSession = targetSession)) {
            is ShowerResult.Ok -> Unit
            ShowerResult.SessionExpired -> {
                handleSessionExpired(targetSession.loginCode)
                return
            }
            is ShowerResult.DeviceOffline -> {
                _usageState.value = ShowerUsageState.Failed(
                    snCode = device.snCode,
                    deviceName = device.displayName,
                    reason = "云端提示设备不在线（306）。若宿舍安装的是蓝牙水表，可点击下方改用蓝牙直连。",
                    canOfferBleFallback = true
                )
                return
            }
            is ShowerResult.DeviceBusy -> {
                // 307：可能是刚下过的本人订单，复查 queryUsing
                val check = http.queryUsing(device.snCode, overrideSession = targetSession).valueOrNull()
                if (check != null && !check.orderNo.isNullOrBlank() && check.isOwner != false) {
                    enterCloudRunning(device, check.orderNo, check.preDeduct, null, targetSession)
                } else {
                    _usageState.value = ShowerUsageState.Failed(
                        device.snCode, device.displayName, "设备正在使用中"
                    )
                }
                return
            }
            else -> {
                _usageState.value = ShowerUsageState.Failed(
                    device.snCode, device.displayName, openRes.describe()
                )
                return
            }
        }

        // ③ 轮询 downRateResult 拿到 orderNo
        _usageState.value = ShowerUsageState.Opening(
            snCode = device.snCode,
            deviceName = device.displayName,
            isBle = false,
            stepText = "指令已下发，正在等待水表响应…"
        )
        repeat(ShowerConstants.OPEN_POLL_MAX_TRIES) {
            delay(ShowerConstants.OPEN_POLL_INTERVAL_MS)
            when (val r = http.queryDownRateResult(device.snCode, overrideSession = targetSession)) {
                is ShowerResult.Ok -> {
                    val d = r.value
                    val orderNo = d?.orderNo
                    if (!orderNo.isNullOrBlank()) {
                        enterCloudRunning(
                            device = device,
                            orderNo = orderNo,
                            preDeduct = if (d.preDeduct.isPositive()) d.preDeduct else device.withhold,
                            autoCloseSeconds = d.autoCloseSeconds,
                            targetSession = targetSession
                        )
                        return
                    }
                }
                is ShowerResult.Remote -> {
                    if (r.code != ShowerErrorCode.NETWORK_SLOW) {
                        _usageState.value = ShowerUsageState.Failed(device.snCode, device.displayName, r.describe())
                        return
                    }
                }
                ShowerResult.SessionExpired -> {
                    handleSessionExpired(targetSession.loginCode)
                    return
                }
                else -> {
                    // 网络抖动继续下一轮轮询，不提前判失败
                }
            }
        }

        // ④ 超时落 Uncertain：绝不重发开阀
        _usageState.value = ShowerUsageState.Uncertain(
            snCode = device.snCode,
            deviceName = device.displayName,
            reason = "开阀指令已下发，但未在规定时间内收到订单号。请观察是否已出水，点击「核对状态」切勿重复开阀。",
            lastOrderNo = null,
            isBle = false,
            canRetryClose = false
        )
    }

    private suspend fun enterCloudRunning(
        device: ShowerDevice,
        orderNo: String,
        preDeduct: Money,
        autoCloseSeconds: Int?,
        targetSession: ShowerSession
    ) {
        val now = System.currentTimeMillis()
        val saved = device.toSaved(forceBle = false)
        val active = ActiveShowerOrder(
            snCode = device.snCode,
            orderNo = orderNo,
            deviceName = device.displayName,
            mac = device.macAddress,
            startedAtMillis = now,
            preDeductLi = preDeduct.milli,
            feeDescription = device.feeDescription.orEmpty(),
            autoCloseSeconds = autoCloseSeconds,
            isBle = false,
            projectId = targetSession.projectId,
            accountId = targetSession.accountId,
            authOwner = session.owner
        )
        repo.updateShowerConfig { it.copy(lastDevice = saved, activeOrder = active) }
        val running = ShowerUsageState.Running(
            snCode = device.snCode,
            orderNo = orderNo,
            deviceName = device.displayName,
            isBle = false,
            preDeduct = preDeduct,
            feeDescription = device.feeDescription,
            autoCloseSeconds = autoCloseSeconds,
            startedAtMillis = now
        )
        _usageState.value = running
        startCloudWatch(running, targetSession)
    }

    /** 4G 洗浴中后台监控：每 4.5s 核对一次设备是否已自动关停。 */
    private fun startCloudWatch(running: ShowerUsageState.Running, targetSession: ShowerSession) {
        watchJob?.cancel()
        watchJob = scope.launch(Dispatchers.IO) {
            var emptyCount = 0
            while (true) {
                delay(ShowerConstants.USING_POLL_INTERVAL_MS)
                if (_usageState.value !is ShowerUsageState.Running) break
                when (val r = http.queryUsing(running.snCode, overrideSession = targetSession)) {
                    is ShowerResult.Ok -> {
                        val u = r.value
                        val stillMine = u != null && !u.orderNo.isNullOrBlank() && u.isOwner != false
                        if (stillMine) {
                            emptyCount = 0
                        } else {
                            emptyCount++
                            // 连续 2 次确认已结束，避免偶发网络空包误判
                            if (emptyCount >= 2) {
                                val isIdleWithoutReplacement = u == null || u.orderNo.isNullOrBlank()
                                if (isIdleWithoutReplacement &&
                                    running.orderNo.isNotBlank() &&
                                    isCloudOrderStillUnsettledPreDeduct(running.snCode, running.orderNo, targetSession)
                                ) {
                                    // 4G 表在线态缓存提前过期但仍处于未结算预扣态 → 不误判自动关闭
                                    emptyCount = 0
                                    continue
                                }
                                val duration = running.elapsedSeconds()
                                repo.updateShowerConfig { it.copy(activeOrder = null) }
                                _usageState.value = ShowerUsageState.Settling(
                                    running.snCode, running.orderNo, running.deviceName
                                )
                                val settle = settleCloudOrder(running.snCode, running.orderNo, targetSession)
                                _usageState.value = ShowerUsageState.Settled(
                                    snCode = running.snCode,
                                    orderNo = running.orderNo,
                                    deviceName = running.deviceName,
                                    durationSeconds = duration,
                                    cost = settle?.cost,
                                    note = "设备已自动关闭"
                                )
                                refreshAccount()
                                break
                            }
                        }
                    }
                    ShowerResult.SessionExpired -> {
                        handleSessionExpired(targetSession.loginCode)
                        break
                    }
                    else -> Unit
                }
            }
        }
    }

    // ── BLE 蓝牙水表直连开阀实现 ──

    private suspend fun openBleChannel(device: ShowerDevice, allowCloudFallbackOnNoService: Boolean) {
        bleLock.withLock {
            val targetSession = sessionForDevice(device.projectId)
            val ledgerMacPlain = ShowerMacFormat.normalizePlain(
                device.realMac?.takeIf { it.isNotBlank() } ?: device.macAddress
            )
            if (ledgerMacPlain == null) {
                _usageState.value = ShowerUsageState.Failed(
                    device.snCode, device.displayName, "设备缺少有效 MAC 地址，无法建立蓝牙连接"
                )
                return
            }
            val connectAddress = device.realMac?.takeIf { it.isNotBlank() }?.let {
                ShowerMacFormat.normalizeColon(it) ?: it
            } ?: ShowerMacFormat.connectAddressFor(device.macAddress)

            _usageState.value = ShowerUsageState.Opening(
                snCode = device.snCode,
                deviceName = device.displayName,
                isBle = true,
                stepText = "正在蓝牙连接水表…"
            )

            when (val cr = ble.connect(connectAddress)) {
                BleConnectResult.Ready -> Unit
                BleConnectResult.NoService -> {
                    markManualBle(device.snCode, false)
                    if (allowCloudFallbackOnNoService && device.online) {
                        openCloudChannel(device)
                    } else {
                        _usageState.value = ShowerUsageState.Failed(
                            device.snCode, device.displayName, "该设备没有蓝牙水控服务，不是蓝牙直连水表"
                        )
                    }
                    return
                }
                is BleConnectResult.Failed -> {
                    _usageState.value = ShowerUsageState.Failed(device.snCode, device.displayName, cr.reason)
                    return
                }
            }

            // ② 查询设备状态（0x23）
            _usageState.value = ShowerUsageState.Opening(
                snCode = device.snCode,
                deviceName = device.displayName,
                isBle = true,
                stepText = "已连接，正在读取水表状态…"
            )
            val st = ble.query()
            if (st == null) {
                ble.disconnect()
                _usageState.value = ShowerUsageState.Failed(
                    device.snCode, device.displayName, "水表无响应，请靠近后重试"
                )
                return
            }

            // ③ 处理上次未确认的 PendingBleOpen
            val cfg = repo.showerConfig.first()
            val pending = cfg.pendingBleOpen?.takeIf {
                it.authOwner == session.owner && it.snCode == device.snCode
            }
            if (pending != null) {
                if (st.state == 0) {
                    repo.updateShowerConfig { it.copy(pendingBleOpen = null) }
                } else if (st.state == 1) {
                    val active = ActiveShowerOrder(
                        snCode = device.snCode,
                        orderNo = pending.orderNo,
                        deviceName = device.displayName,
                        mac = device.macAddress,
                        startedAtMillis = pending.startedAtMillis,
                        preDeductLi = device.withhold.milli,
                        feeDescription = device.feeDescription.orEmpty(),
                        isBle = true,
                        bleConnectMac = connectAddress,
                        bleProtocolType = st.protocolType,
                        bleRandomNumber = st.randomNumber,
                        bleConsumeDate = pending.consumeDate,
                        projectId = targetSession.projectId,
                        accountId = targetSession.accountId,
                        authOwner = session.owner
                    )
                    repo.updateShowerConfig { it.copy(activeOrder = active, pendingBleOpen = null) }
                    _usageState.value = ShowerUsageState.Running(
                        snCode = active.snCode,
                        orderNo = active.orderNo,
                        deviceName = active.deviceName,
                        isBle = true,
                        preDeduct = device.withhold,
                        feeDescription = device.feeDescription,
                        autoCloseSeconds = null,
                        startedAtMillis = active.startedAtMillis
                    )
                    return
                }
            }

            // ④ 设备非空闲：处理 state=3/6 遗留补结算，或恢复本人订单
            if (st.state != 0) {
                if (st.state == BLE_STATE_PENDING_SETTLE || st.state == BLE_STATE_PENDING_SETTLE_ALT) {
                    _usageState.value = ShowerUsageState.Opening(
                        snCode = device.snCode,
                        deviceName = device.displayName,
                        isBle = true,
                        stepText = "检测到遗留未结算记录，正在自动补结算…"
                    )
                    val recovered = settleBlePending(st, targetSession)
                    ble.disconnect()
                    if (recovered.sessionExpired) {
                        return
                    } else if (recovered.uploaded && recovered.recordCleared) {
                        refreshAccount()
                        _usageState.value = ShowerUsageState.Failed(
                            device.snCode, device.displayName, "上一笔遗留账单已自动结清，请再次点击「开始洗澡」"
                        )
                    } else {
                        _usageState.value = ShowerUsageState.Failed(
                            device.snCode,
                            device.displayName,
                            recovered.errorMessage ?: "自动补结算未完成，请靠近水表后重试"
                        )
                    }
                    return
                }
                val active = cfg.activeOrder
                if (active != null && active.snCode == device.snCode && active.authOwner == session.owner) {
                    _usageState.value = ShowerUsageState.Running(
                        snCode = active.snCode,
                        orderNo = active.orderNo,
                        deviceName = active.deviceName,
                        isBle = true,
                        preDeduct = Money.fromLi(active.preDeductLi),
                        feeDescription = active.feeDescription.ifBlank { null },
                        autoCloseSeconds = null,
                        startedAtMillis = active.startedAtMillis
                    )
                    return
                }
                ble.disconnect()
                _usageState.value = ShowerUsageState.Failed(device.snCode, device.displayName, "设备正在使用中")
                return
            }

            // ⑤ 向服务端申请蓝牙费率包
            _usageState.value = ShowerUsageState.Opening(
                snCode = device.snCode,
                deviceName = device.displayName,
                isBle = true,
                stepText = "正在获取服务端计费费率包…"
            )
            val rateRes = http.bleRateOrder(
                deviceId = device.deviceId.toString(),
                macAddressNoColon = ledgerMacPlain,
                macType = ShowerCrypto.macType(st.devType, st.a1),
                bigTypeId = device.bigTypeId.toString(),
                smallTypeId = device.smallTypeId.toString(),
                protocolType = st.protocolType,
                randomNumber = st.randomNumber,
                overrideSession = targetSession
            )
            if (rateRes !is ShowerResult.Ok) {
                ble.disconnect()
                if (rateRes is ShowerResult.SessionExpired) {
                    handleSessionExpired(targetSession.loginCode)
                } else {
                    _usageState.value = ShowerUsageState.Failed(device.snCode, device.displayName, rateRes.describe())
                }
                return
            }
            val pkg = rateRes.value
            val downBytes = ShowerBleFrame.fromHex(pkg.downDataHex)
            if (downBytes == null || downBytes.isEmpty()) {
                ble.disconnect()
                _usageState.value = ShowerUsageState.Failed(device.snCode, device.displayName, "费率包格式无效，已中止开阀")
                return
            }

            // ⑥ 写入 0x21 前先持久化 PendingBleOpen
            val now = System.currentTimeMillis()
            val pendingWrite = PendingBleOpen(
                snCode = device.snCode,
                deviceName = device.displayName,
                connectMac = connectAddress,
                protocolType = st.protocolType,
                randomNumber = st.randomNumber,
                consumeDate = pkg.consumeDate,
                orderNo = pkg.orderNo,
                projectId = targetSession.projectId,
                accountId = targetSession.accountId,
                authOwner = session.owner,
                startedAtMillis = now
            )
            repo.updateShowerConfig { it.copy(pendingBleOpen = pendingWrite) }

            _usageState.value = ShowerUsageState.Opening(
                snCode = device.snCode,
                deviceName = device.displayName,
                isBle = true,
                stepText = "正在向水表写入开阀指令…"
            )
            val written = ble.writeRate(downBytes)
            if (written) {
                val active = ActiveShowerOrder(
                    snCode = device.snCode,
                    orderNo = pkg.orderNo,
                    deviceName = device.displayName,
                    mac = device.macAddress,
                    startedAtMillis = now,
                    preDeductLi = device.withhold.milli,
                    feeDescription = device.feeDescription.orEmpty(),
                    isBle = true,
                    bleConnectMac = connectAddress,
                    bleProtocolType = st.protocolType,
                    bleRandomNumber = st.randomNumber,
                    bleConsumeDate = pkg.consumeDate,
                    projectId = targetSession.projectId,
                    accountId = targetSession.accountId,
                    authOwner = session.owner
                )
                repo.updateShowerConfig {
                    it.copy(
                        lastDevice = device.toSaved(forceBle = true),
                        activeOrder = active,
                        pendingBleOpen = null
                    )
                }
                _usageState.value = ShowerUsageState.Running(
                    snCode = active.snCode,
                    orderNo = active.orderNo,
                    deviceName = active.deviceName,
                    isBle = true,
                    preDeduct = device.withhold,
                    feeDescription = device.feeDescription,
                    autoCloseSeconds = null,
                    startedAtMillis = now
                )
            } else {
                ble.disconnect()
                _usageState.value = ShowerUsageState.Uncertain(
                    snCode = device.snCode,
                    deviceName = device.displayName,
                    reason = "蓝牙费率包已发送但未收到设备确认，请检查是否已出水，切勿重复开阀。",
                    lastOrderNo = pkg.orderNo.ifBlank { null },
                    isBle = true,
                    canRetryClose = true
                )
            }
        }
    }

    // ══════════════════════════════════════════════════════════
    //  关阀与结算（4G / BLE 双通道）
    // ══════════════════════════════════════════════════════════

    fun stopShower() {
        val cur = _usageState.value
        val (snCode, orderNo, deviceName, isBle, startedAt) = when (cur) {
            is ShowerUsageState.Running ->
                StopTarget(cur.snCode, cur.orderNo, cur.deviceName, cur.isBle, cur.startedAtMillis)
            is ShowerUsageState.Uncertain ->
                StopTarget(cur.snCode, cur.lastOrderNo.orEmpty(), cur.deviceName, cur.isBle, System.currentTimeMillis())
            else -> return
        }

        watchJob?.cancel()
        activeOpJob?.cancel()
        activeOpJob = scope.launch(Dispatchers.IO) {
            if (!ensureSessionLoaded()) {
                _usageState.value = ShowerUsageState.Failed(snCode, deviceName, "登录已失效，请重新登录后关水")
                return@launch
            }
            if (isBle) {
                stopBleChannel(snCode, orderNo, deviceName, startedAt)
            } else {
                stopCloudChannel(snCode, orderNo, deviceName, startedAt)
            }
        }
    }

    private data class StopTarget(
        val snCode: String,
        val orderNo: String,
        val deviceName: String,
        val isBle: Boolean,
        val startedAtMillis: Long
    )

    private suspend fun stopCloudChannel(
        snCode: String,
        orderNo: String,
        deviceName: String,
        startedAtMillis: Long
    ) {
        val cfg = repo.showerConfig.first()
        val active = cfg.activeOrder
        val effectiveOrderNo = orderNo.ifBlank { active?.orderNo.orEmpty() }
        val effectiveStart = active?.startedAtMillis ?: startedAtMillis
        val targetSession = sessionForDevice(active?.projectId ?: session.projectId)

        if (effectiveOrderNo.isBlank()) {
            _usageState.value = ShowerUsageState.Uncertain(
                snCode = snCode,
                deviceName = deviceName,
                reason = "缺少订单号，请点击「核对状态」重新获取或前往官方小程序关水",
                lastOrderNo = null,
                isBle = false,
                canRetryClose = false
            )
            return
        }

        _usageState.value = ShowerUsageState.Closing(
            snCode = snCode,
            orderNo = effectiveOrderNo,
            deviceName = deviceName,
            isBle = false,
            stepText = "正在发送关阀指令…"
        )

        val closeRes = http.closeValve(snCode, effectiveOrderNo, overrideSession = targetSession)
        if (closeRes is ShowerResult.SessionExpired) {
            handleSessionExpired(targetSession.loginCode)
            return
        }
        val closeAccepted = closeRes is ShowerResult.Ok ||
            closeRes is ShowerResult.DeviceBusy ||
            (closeRes is ShowerResult.Remote && (
                closeRes.message.contains("已在") ||
                    isAlreadyClosedCloseOrderMessage(closeRes.message)
                ))

        // 复核 queryUsing，最多 9 次（约 9 秒）——绝不轻信 closeOrder 的 success:true
        _usageState.value = ShowerUsageState.Closing(
            snCode = snCode,
            orderNo = effectiveOrderNo,
            deviceName = deviceName,
            isBle = false,
            stepText = "指令已受理，正在复核水表关闭状态…"
        )
        var confirmedClosed = false
        for (i in 0 until ShowerConstants.CLOSE_VERIFY_TRIES) {
            delay(ShowerConstants.CLOSE_VERIFY_INTERVAL_MS)
            when (val r = http.queryUsing(snCode, overrideSession = targetSession)) {
                is ShowerResult.Ok -> {
                    val u = r.value
                    val ended = u == null || u.orderNo.isNullOrBlank() || u.isOwner == false || u.orderNo != effectiveOrderNo
                    if (ended) {
                        val isIdleWithoutReplacement = u == null || u.orderNo.isNullOrBlank()
                        if (!closeAccepted && isIdleWithoutReplacement &&
                            isCloudOrderStillUnsettledPreDeduct(snCode, effectiveOrderNo, targetSession)
                        ) {
                            // closeOrder 未成功且仍处于未结算预扣态，不能被提前过期的 queryUsing 缓存误导
                            continue
                        }
                        confirmedClosed = true
                        break
                    }
                }
                ShowerResult.SessionExpired -> {
                    handleSessionExpired(targetSession.loginCode)
                    return
                }
                else -> Unit
            }
        }

        if (!confirmedClosed) {
            val hint = if (closeAccepted) {
                "已提交关阀指令但 9 秒内未确认设备停止，请检查水表是否停水，可重试关阀或刷新核对。"
            } else {
                "关阀请求失败（${closeRes.describe()}），请检查网络后重试关阀！"
            }
            _usageState.value = ShowerUsageState.Uncertain(
                snCode = snCode,
                deviceName = deviceName,
                reason = hint,
                lastOrderNo = effectiveOrderNo,
                isBle = false,
                canRetryClose = true
            )
            return
        }

        // 确认已关阀 → 清理活跃订单 → 查询消费结算
        val duration = ((System.currentTimeMillis() - effectiveStart) / 1000L).coerceAtLeast(0L)
        repo.updateShowerConfig { it.copy(activeOrder = null) }
        _usageState.value = ShowerUsageState.Settling(snCode, effectiveOrderNo, deviceName)
        val settle = settleCloudOrder(snCode, effectiveOrderNo, targetSession)
        _usageState.value = ShowerUsageState.Settled(
            snCode = snCode,
            orderNo = effectiveOrderNo,
            deviceName = deviceName,
            durationSeconds = duration,
            cost = settle?.cost,
            note = if (settle == null) "已确认关阀，金额将在账单中更新" else null
        )
        refreshAccount()
    }

    /**
     * 检查 4G 云端订单在 `queryUsing` 返回空闲时是否仍处于「消费为 0、预扣全额未退」态（同步 linyu v3.2.2 #24）。
     * 网络短暂异常时保守返回 `true`，避免一次网络抖动误判自动关停。
     */
    private suspend fun isCloudOrderStillUnsettledPreDeduct(
        snCode: String,
        orderNo: String,
        targetSession: ShowerSession
    ): Boolean {
        if (orderNo.isBlank()) return false
        return when (val r = http.queryConsumeResult(snCode, orderNo, overrideSession = targetSession)) {
            is ShowerResult.Ok -> r.value?.isUnsettledPreDeduct == true
            ShowerResult.SessionExpired -> {
                handleSessionExpired(targetSession.loginCode)
                false
            }
            else -> true
        }
    }

    private suspend fun settleCloudOrder(
        snCode: String,
        orderNo: String,
        targetSession: ShowerSession
    ): ConsumeSettlement? {
        // 先轮询消费结算接口（单位：厘），最多尝试 3 次给服务端一点出账时间
        repeat(3) { attempt ->
            if (attempt > 0) delay(1_200L)
            val res = http.queryConsumeResult(snCode, orderNo, overrideSession = targetSession).valueOrNull()
            if (res != null && (res.cost.isPositive() || attempt == 2)) {
                if (res.cost.isPositive()) return res
            }
        }
        // 回退查当月账单按 orderNo 匹配（单位：元字符串，已由 Money.fromYuan 转换）
        val month = YearMonth.now().toString()
        val billType = if (targetSession.projectId == session.projectId) 2 else 0
        val bills = http.getRecentBillsForSettlement(month, billType, overrideSession = targetSession)
            .valueOrNull().orEmpty()
        val matched = bills.firstOrNull { it.orderNo == orderNo }
        val amount = matched?.amount ?: return null
        return ConsumeSettlement(
            orderNo = orderNo,
            cost = amount,
            preDeduct = Money.ZERO,
            preDeductAfter = Money.ZERO,
            fromBillFallback = true
        )
    }

    // ── BLE 蓝牙水表关阀 + 断开重连采集 + 上传 + 0x86 清理 ──

    private data class BlePendingSettleResult(
        val uploaded: Boolean,
        val recordCleared: Boolean,
        val upMoneyLi: Long? = null,
        val errorMessage: String? = null,
        val sessionExpired: Boolean = false
    )

    private suspend fun stopBleChannel(
        snCode: String,
        orderNo: String,
        deviceName: String,
        startedAtMillis: Long
    ) {
        bleLock.withLock {
            val cfg = repo.showerConfig.first()
            val active = cfg.activeOrder
            val pending = cfg.pendingBleOpen
            val connectMac = active?.bleConnectMac?.ifBlank { null }
                ?: pending?.connectMac?.ifBlank { null }
                ?: cfg.lastDevice?.takeIf { it.snCode == snCode }?.let {
                    it.realMac.ifBlank { ShowerMacFormat.connectAddressFor(it.mac) }
                }
            val consumeDate = active?.bleConsumeDate?.ifBlank { null } ?: pending?.consumeDate.orEmpty()
            val targetSession = sessionForDevice(active?.projectId ?: pending?.projectId ?: session.projectId)
            val effectiveStart = active?.startedAtMillis ?: pending?.startedAtMillis ?: startedAtMillis

            if (connectMac.isNullOrBlank()) {
                _usageState.value = ShowerUsageState.Uncertain(
                    snCode = snCode,
                    deviceName = deviceName,
                    reason = "缺少水表蓝牙地址，请重新扫描设备并点击关闭",
                    lastOrderNo = orderNo.ifBlank { null },
                    isBle = true,
                    canRetryClose = false
                )
                return
            }

            _usageState.value = ShowerUsageState.Closing(
                snCode = snCode,
                orderNo = orderNo,
                deviceName = deviceName,
                isBle = true,
                stepText = "正在蓝牙连接并关闭水表…"
            )

            if (!ble.isReady) {
                when (val cr = ble.connect(connectMac)) {
                    BleConnectResult.Ready -> Unit
                    BleConnectResult.NoService -> {
                        _usageState.value = ShowerUsageState.Uncertain(
                            snCode, deviceName, "未找到蓝牙水控服务，请靠近设备重试", orderNo.ifBlank { null }, true, true
                        )
                        return
                    }
                    is BleConnectResult.Failed -> {
                        _usageState.value = ShowerUsageState.Uncertain(
                            snCode, deviceName, "蓝牙重连失败（${cr.reason}），请靠近水表重试关阀", orderNo.ifBlank { null }, true, true
                        )
                        return
                    }
                }
            }

            // ① 发送 0x22 关阀
            val closed = ble.closeValve()
            if (!closed) {
                if (consumeDate.isNotBlank()) {
                    http.bleFailOrder(consumeDate, overrideSession = targetSession)
                }
                ble.disconnect()
                _usageState.value = ShowerUsageState.Uncertain(
                    snCode = snCode,
                    deviceName = deviceName,
                    reason = "蓝牙关阀未收到设备确认，请靠近水表重试关阀！",
                    lastOrderNo = orderNo.ifBlank { null },
                    isBle = true,
                    canRetryClose = true
                )
                return
            }

            // ② 实测关键：关阀后必须断开重连，再查态 + 采集，否则易被服务端判 226 加密校验失败
            _usageState.value = ShowerUsageState.Closing(
                snCode = snCode,
                orderNo = orderNo,
                deviceName = deviceName,
                isBle = true,
                stepText = "已关阀，正在重连采集消费数据…"
            )
            ble.disconnect()
            var reconnected = ble.connect(connectMac) is BleConnectResult.Ready
            if (!reconnected) {
                delay(500L)
                reconnected = ble.connect(connectMac) is BleConnectResult.Ready
            }
            if (!reconnected) {
                _usageState.value = ShowerUsageState.Uncertain(
                    snCode = snCode,
                    deviceName = deviceName,
                    reason = "水表已关闭，但重连采集消费失败。请靠近设备点击「重试关阀/补结算」。",
                    lastOrderNo = orderNo.ifBlank { null },
                    isBle = true,
                    canRetryClose = true
                )
                return
            }

            val st = ble.query()
            if (st == null) {
                ble.disconnect()
                _usageState.value = ShowerUsageState.Uncertain(
                    snCode = snCode,
                    deviceName = deviceName,
                    reason = "水表已关闭，但读取结算状态失败。请靠近设备重试。",
                    lastOrderNo = orderNo.ifBlank { null },
                    isBle = true,
                    canRetryClose = true
                )
                return
            }

            // ③ 采集 → 上传 → 0x86 写回清理
            _usageState.value = ShowerUsageState.Settling(snCode, orderNo, deviceName)
            val settled = settleBlePending(st, targetSession)
            ble.disconnect()

            if (!settled.uploaded) {
                if (settled.sessionExpired) {
                    return
                }
                if (consumeDate.isNotBlank()) {
                    http.bleFailOrder(consumeDate, overrideSession = targetSession)
                }
                _usageState.value = ShowerUsageState.Uncertain(
                    snCode = snCode,
                    deviceName = deviceName,
                    reason = "水表已关闭，消费上传未完成（${settled.errorMessage ?: "请重试"}），下次连表会自动补结算。",
                    lastOrderNo = orderNo.ifBlank { null },
                    isBle = true,
                    canRetryClose = true
                )
                return
            }

            val duration = ((System.currentTimeMillis() - effectiveStart) / 1000L).coerceAtLeast(0L)
            repo.updateShowerConfig { it.copy(activeOrder = null, pendingBleOpen = null) }
            val note = if (!settled.recordCleared) "账单已入账，设备离线记录清理未确认（下次靠近将自动清理）" else null
            _usageState.value = ShowerUsageState.Settled(
                snCode = snCode,
                orderNo = orderNo,
                deviceName = deviceName,
                durationSeconds = duration,
                cost = settled.upMoneyLi?.let { Money.fromLi(it) },
                note = note
            )
            refreshAccount()
        }
    }

    private suspend fun settleBlePending(
        st: BleDeviceQueryState,
        targetSession: ShowerSession
    ): BlePendingSettleResult {
        val payload = ble.collect()
            ?: return BlePendingSettleResult(false, false, errorMessage = "未能采集到消费数据")
        if (payload.size < BLE_CONSUMPTION_MIN_BYTES || (payload[0].toInt() and 0xFF) != BLE_ACK_OK) {
            return BlePendingSettleResult(false, false, errorMessage = "设备返回的消费数据无效")
        }
        val xfDataLower = ShowerBleFrame.toHex(payload).lowercase()
        val uploadRes = http.bleUploadData(
            protocolType = st.protocolType,
            randomNumber = st.randomNumber,
            xfDataLowercase = xfDataLower,
            overrideSession = targetSession
        )
        if (uploadRes !is ShowerResult.Ok) {
            val expired = uploadRes is ShowerResult.SessionExpired
            if (expired) handleSessionExpired(targetSession.loginCode)
            return BlePendingSettleResult(
                uploaded = false,
                recordCleared = false,
                errorMessage = uploadRes.describe(),
                sessionExpired = expired
            )
        }
        val uploadData = uploadRes.value
        val writeBackBytes = ShowerCrypto.extractWriteBackHex(uploadData.clData)
            ?.let { ShowerBleFrame.fromHex(it) }
        if (writeBackBytes != null && writeBackBytes.isNotEmpty()) {
            try {
                ble.writeBack(writeBackBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 应答丢失时设备仍可能已清理，下面用只读 query 确认
            }
        }
        val postState = try {
            ble.query(timeoutMs = 4_000L)?.state
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return BlePendingSettleResult(
            uploaded = true,
            recordCleared = postState == 0,
            upMoneyLi = uploadData.upMoneyLi
        )
    }

    // ══════════════════════════════════════════════════════════
    //  状态核对与复位
    // ══════════════════════════════════════════════════════════

    /** Uncertain 态下手动核对设备真实状态。 */
    fun verifyUncertainOrder() {
        val cur = _usageState.value as? ShowerUsageState.Uncertain ?: return
        activeOpJob?.cancel()
        activeOpJob = scope.launch(Dispatchers.IO) {
            if (!ensureSessionLoaded()) return@launch
            if (!cur.isBle) {
                val cfg = repo.showerConfig.first()
                val targetSession = sessionForDevice(cfg.activeOrder?.projectId ?: session.projectId)
                when (val r = http.queryUsing(cur.snCode, overrideSession = targetSession)) {
                    is ShowerResult.Ok -> {
                        val u = r.value
                        if (u != null && !u.orderNo.isNullOrBlank() && u.isOwner != false) {
                            val startMs = cfg.activeOrder?.startedAtMillis ?: System.currentTimeMillis()
                            val running = ShowerUsageState.Running(
                                snCode = cur.snCode,
                                orderNo = u.orderNo,
                                deviceName = cur.deviceName,
                                isBle = false,
                                preDeduct = u.preDeduct,
                                feeDescription = cfg.activeOrder?.feeDescription?.ifBlank { null },
                                autoCloseSeconds = cfg.activeOrder?.autoCloseSeconds,
                                startedAtMillis = startMs
                            )
                            _usageState.value = running
                            startCloudWatch(running, targetSession)
                        } else {
                            val knownOrderNo = cur.lastOrderNo?.ifBlank { null }
                                ?: cfg.activeOrder?.orderNo?.ifBlank { null }
                            val isIdleWithoutReplacement = u == null || u.orderNo.isNullOrBlank()
                            if (isIdleWithoutReplacement &&
                                !knownOrderNo.isNullOrBlank() &&
                                isCloudOrderStillUnsettledPreDeduct(cur.snCode, knownOrderNo, targetSession)
                            ) {
                                val startMs = cfg.activeOrder?.startedAtMillis ?: System.currentTimeMillis()
                                val running = ShowerUsageState.Running(
                                    snCode = cur.snCode,
                                    orderNo = knownOrderNo,
                                    deviceName = cur.deviceName,
                                    isBle = false,
                                    preDeduct = Money.fromLi(cfg.activeOrder?.preDeductLi ?: 0L),
                                    feeDescription = cfg.activeOrder?.feeDescription?.ifBlank { null },
                                    autoCloseSeconds = cfg.activeOrder?.autoCloseSeconds,
                                    startedAtMillis = startMs
                                )
                                _usageState.value = running
                                startCloudWatch(running, targetSession)
                                return@launch
                            }
                            repo.updateShowerConfig { it.copy(activeOrder = null) }
                            _usageState.value = ShowerUsageState.Idle
                            refreshAccount()
                        }
                    }
                    ShowerResult.SessionExpired -> handleSessionExpired(targetSession.loginCode)
                    else -> {
                        _usageState.value = cur.copy(reason = "核对失败（${r.describe()}），请稍后重试")
                    }
                }
            } else {
                // 蓝牙不确定态：连表查 0x23
                bleLock.withLock {
                    val cfg = repo.showerConfig.first()
                    val connectMac = cfg.pendingBleOpen?.connectMac
                        ?: cfg.activeOrder?.bleConnectMac
                        ?: cfg.lastDevice?.takeIf { it.snCode == cur.snCode }?.let {
                            it.realMac.ifBlank { ShowerMacFormat.connectAddressFor(it.mac) }
                        }
                    if (connectMac.isNullOrBlank()) {
                        _usageState.value = ShowerUsageState.Idle
                        return@withLock
                    }
                    if (ble.connect(connectMac) !is BleConnectResult.Ready) {
                        _usageState.value = cur.copy(reason = "蓝牙连接失败，请靠近水表后再点核对")
                        return@withLock
                    }
                    val st = ble.query()
                    if (st == null) {
                        ble.disconnect()
                        _usageState.value = cur.copy(reason = "未读到水表状态，请靠近后重试")
                        return@withLock
                    }
                    when (st.state) {
                        0 -> {
                            ble.disconnect()
                            repo.updateShowerConfig { it.copy(activeOrder = null, pendingBleOpen = null) }
                            _usageState.value = ShowerUsageState.Idle
                        }
                        1 -> {
                            val startMs = cfg.activeOrder?.startedAtMillis
                                ?: cfg.pendingBleOpen?.startedAtMillis
                                ?: System.currentTimeMillis()
                            _usageState.value = ShowerUsageState.Running(
                                snCode = cur.snCode,
                                orderNo = cur.lastOrderNo.orEmpty(),
                                deviceName = cur.deviceName,
                                isBle = true,
                                preDeduct = Money.fromLi(cfg.activeOrder?.preDeductLi ?: 0L),
                                feeDescription = null,
                                autoCloseSeconds = null,
                                startedAtMillis = startMs
                            )
                        }
                        BLE_STATE_PENDING_SETTLE, BLE_STATE_PENDING_SETTLE_ALT -> {
                            val targetSession = sessionForDevice(cfg.pendingBleOpen?.projectId ?: session.projectId)
                            val res = settleBlePending(st, targetSession)
                            ble.disconnect()
                            if (res.sessionExpired) {
                                return@withLock
                            } else if (res.uploaded) {
                                repo.updateShowerConfig { it.copy(activeOrder = null, pendingBleOpen = null) }
                                _usageState.value = ShowerUsageState.Settled(
                                    snCode = cur.snCode,
                                    orderNo = cur.lastOrderNo.orEmpty(),
                                    deviceName = cur.deviceName,
                                    durationSeconds = 0L,
                                    cost = res.upMoneyLi?.let { Money.fromLi(it) },
                                    note = "已自动补结算上一笔蓝牙订单"
                                )
                                refreshAccount()
                            } else {
                                _usageState.value = cur.copy(reason = res.errorMessage ?: "补结算失败，请重试")
                            }
                        }
                        else -> {
                            ble.disconnect()
                            _usageState.value = cur.copy(reason = "设备当前状态码 ${st.state}，请检查水表或在官方小程序确认")
                        }
                    }
                }
            }
        }
    }

    /**
     * 查询指定月份（`YYYY-MM`）完整账单流水（消费 + 充值 + 退款 + 月卡 + 洗衣）。
     * 优先请求 `billRequestType = 0`（全类型）；若部分项目 0 返回空则兜底再查 `billRequestType = 2` 与 `1` 并去重合并。
     */
    suspend fun loadMonthlyBills(month: YearMonth): ShowerResult<List<ShowerBillRecord>> =
        withContext(Dispatchers.IO) {
            if (!ensureSessionLoaded()) return@withContext ShowerResult.SessionExpired
            val sentLoginCode = session.loginCode
            val monthStr = month.toString()

            val allRes = http.getAccountBills(month = monthStr, billRequestType = 0)
            if (allRes is ShowerResult.SessionExpired) {
                handleSessionExpired(sentLoginCode)
                return@withContext allRes
            }
            if (allRes !is ShowerResult.Ok) {
                return@withContext allRes
            }

            val merged = LinkedHashMap<String, ShowerBillRecord>()
            fun addAll(items: List<ShowerBillRecord>) {
                for (item in items) {
                    val key = "${item.kind.name}|${item.orderNo ?: item.orderId ?: ""}|${item.timeText}|${item.amount.milli}"
                    merged.putIfAbsent(key, item)
                }
            }
            addAll(allRes.value)

            // 某些学校项目 billRequestType=0 仅返回部分记录或为空时，兜底补拉消费(2)与充值(1)
            val hasConsume = merged.values.any { it.kind == ShowerBillKind.CONSUME }
            val hasRecharge = merged.values.any { it.kind == ShowerBillKind.RECHARGE }
            if (merged.isEmpty() || !hasConsume) {
                when (val r = http.getAccountBills(month = monthStr, billRequestType = 2)) {
                    ShowerResult.SessionExpired -> {
                        handleSessionExpired(sentLoginCode)
                        return@withContext r
                    }
                    is ShowerResult.Ok -> addAll(r.value)
                    else -> Unit
                }
            }
            if (merged.isEmpty() || !hasRecharge) {
                when (val r = http.getAccountBills(month = monthStr, billRequestType = 1)) {
                    ShowerResult.SessionExpired -> {
                        handleSessionExpired(sentLoginCode)
                        return@withContext r
                    }
                    is ShowerResult.Ok -> addAll(r.value)
                    else -> Unit
                }
            }

            // 若账号关联多个子项目（如淋浴 + 直饮水），顺带合并其他项目全类型账单
            val extraProjects = cachedProjects.filter { it.projectId != session.projectId }
            for (proj in extraProjects) {
                if (session.loginCode != sentLoginCode) return@withContext ShowerResult.SessionExpired
                val altSession = session.forProject(proj.projectId, proj.accountId)
                when (val r = http.getAccountBills(month = monthStr, billRequestType = 0, overrideSession = altSession)) {
                    ShowerResult.SessionExpired -> {
                        handleSessionExpired(sentLoginCode)
                        return@withContext r
                    }
                    is ShowerResult.Ok -> addAll(r.value)
                    else -> Unit
                }
            }

            val sorted = merged.values.sortedWith(
                compareByDescending<ShowerBillRecord> { it.sortTimestamp }
                    .thenByDescending { it.timeText }
            )
            ShowerResult.Ok(sorted)
        }

    fun dismissTerminalState() {
        val cur = _usageState.value
        if (cur is ShowerUsageState.Settled || cur is ShowerUsageState.Failed) {
            _usageState.value = ShowerUsageState.Idle
        }
    }

    fun release() {
        stopNearbyScan()
        activeOpJob?.cancel()
        watchJob?.cancel()
        ble.disconnect()
    }
}
