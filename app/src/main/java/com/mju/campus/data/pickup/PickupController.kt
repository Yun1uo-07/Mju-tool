package com.mju.campus.data.pickup

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.mju.campus.data.AppRepository
import com.mju.campus.data.pickup.api.AppLog
import com.mju.campus.data.pickup.api.CapturedRequest
import com.mju.campus.data.pickup.api.PlatformAdapter
import com.mju.campus.data.pickup.jd.JdAdapter
import com.mju.campus.data.pickup.model.Credential
import com.mju.campus.data.pickup.model.ExpressDetail
import com.mju.campus.data.pickup.model.ExpressItem
import com.mju.campus.data.pickup.model.ExpressStatus
import com.mju.campus.data.pickup.model.IdentityCode
import com.mju.campus.data.pickup.model.PickupCode
import com.mju.campus.data.pickup.model.Platform
import com.mju.campus.data.pickup.model.PlatformError
import com.mju.campus.data.pickup.model.PlatformLoginState
import com.mju.campus.data.pickup.pdd.PddAdapter
import com.mju.campus.data.pickup.pdd.PddAntiContent
import com.mju.campus.data.pickup.pdd.PddQrClient
import com.mju.campus.data.pickup.ryll.PinDecoder
import com.mju.campus.data.pickup.ryll.RyllAdapter
import com.mju.campus.data.pickup.ryll.RyllOrderDetail
import com.mju.campus.data.pickup.sf.SfAdapter
import com.mju.campus.data.pickup.taobao.TaobaoAdapter
import com.mju.campus.data.pickup.taobao.TbAccountOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder

/** 快递列表三分区 */
enum class ExpressTab(val label: String) {
    WAIT("待取件"),
    TRANSIT("运输中"),
    PICKED("已签收")
}

data class StationGroup(
    val stationName: String,
    val items: List<ExpressItem>
)

data class IdCodeUiState(
    val codes: Map<Platform, IdentityCode> = emptyMap(),
    val isReal: Map<Platform, Boolean> = emptyMap(),
    val selected: Platform = Platform.TAOBAO,
    val loading: Boolean = false,
    val needCainiaoActivate: Boolean = false
)

data class ExpressUiState(
    val loading: Boolean = false,
    val loggedInPlatforms: Set<Platform> = emptySet(),
    val stations: List<StationGroup> = emptyList(),
    val inTransit: List<StationGroup> = emptyList(),
    val picked: List<StationGroup> = emptyList(),
    val tab: ExpressTab = ExpressTab.WAIT,
    val error: String? = null,
    val detailFor: ExpressItem? = null,
    val detail: ExpressDetail? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val searching: Boolean = false,
    val searchNotice: String? = null,
    val searchResult: PickupCode? = null,
    val searchDetail: RyllOrderDetail? = null,
    val needSuffixFor: String? = null
)

data class PickupLoginUiState(
    val loginStates: Map<Platform, PlatformLoginState> = emptyMap(),
    val message: String? = null,
    val busy: Boolean = false,
    val smsSent: Boolean = false,
    val jdCaptchaUrl: String? = null,
    val jdSmsSent: Boolean = false,
    val sfSmsSent: Boolean = false,
    val sfGeetestOpen: Boolean = false,
    val pddQrOpen: Boolean = false,
    val pddQrContent: String? = null,
    val pddQrHint: String? = null,
    val pddSmsVerifySent: Boolean = false,
    val pddVerifyUrl: String? = null,
    val pddQuiz: PddQrClient.QuizQuestion? = null,
    val pddQuizOrder: Int = 1,
    val pddQuizMsg: String? = null,
    val ryllVcodeBase64: String? = null,
    val ryllSmsSent: Boolean = false,
    val tbAccounts: List<TbAccountOption> = emptyList(),
    val tbRiskUrl: String? = null,
    val tbWebviewCookies: List<Pair<String, String>> = emptyList()
)

data class PickupSummary(
    val loggedInCount: Int = 0,
    val waitPickupCount: Int = 0
)

/**
 * 校园驿站取件聚合统一控制器（完整移植 MaShangQu-APP 五平台直连能力，零第三方后端）：
 * - 拼多多多多驿站 / 淘宝菜鸟 / 京东 / 顺丰 / 如意邻里（圆通）五平台身份码大屏亮码与快速切换；
 * - 多平台快递包裹聚合、跨平台运单号去重与互补查取件码、单号查件、轨迹详情与手动签收；
 * - 全平台 App 内登录（短信/滑块/扫码/图形码）与定时存活巡检。
 */
class PickupController(
    context: Context,
    repo: AppRepository,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val session = PickupSessionRepository(repo, scope)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val idCodePrefs = appContext.getSharedPreferences("pickup_idcode_prefs", Context.MODE_PRIVATE)

    private val pddAntiContent = PddAntiContent(appContext)
    private val pddQrClient = PddQrClient(pddAntiContent)
    private val pinDecoder = PinDecoder { dataUrl -> decodeRyllPin(dataUrl) }

    private val pddAdapter = PddAdapter(pddAntiContent)
    private val taobaoAdapter = TaobaoAdapter()
    private val jdAdapter = JdAdapter()
    private val sfAdapter = SfAdapter()
    private val ryllAdapter = RyllAdapter(pinDecoder)

    val adapters: Map<Platform, PlatformAdapter> = mapOf(
        Platform.PDD to pddAdapter,
        Platform.TAOBAO to taobaoAdapter,
        Platform.JD to jdAdapter,
        Platform.SF to sfAdapter,
        Platform.RYLL to ryllAdapter
    )

    private val _idCodeState = MutableStateFlow(IdCodeUiState())
    val idCodeState: StateFlow<IdCodeUiState> = _idCodeState.asStateFlow()

    private val _countdown = MutableStateFlow<Long?>(null)
    val countdown: StateFlow<Long?> = _countdown.asStateFlow()

    private val _expressState = MutableStateFlow(ExpressUiState())
    val expressState: StateFlow<ExpressUiState> = _expressState.asStateFlow()

    private val _loginState = MutableStateFlow(PickupLoginUiState())
    val loginState: StateFlow<PickupLoginUiState> = _loginState.asStateFlow()

    private val _summary = MutableStateFlow(PickupSummary())
    val summary: StateFlow<PickupSummary> = _summary.asStateFlow()

    private val _tracked = MutableStateFlow(loadTracked())
    private val rawItems = mutableMapOf<Platform, List<ExpressItem>>()
    private val trackedCache = mutableMapOf<String, ExpressItem>()
    private val detailCache = mutableMapOf<String, Pair<Long, ExpressDetail>>()

    @Volatile private var idLastRefreshAt = 0L
    @Volatile private var expressLastRefreshAt = 0L
    @Volatile private var expressInFlight = false
    private var countdownJob: Job? = null

    private var smsPhone: String = ""
    private var sfPhone: String = ""
    private var lastTbUniqId: String = ""
    private var pddQrJob: Job? = null
    private var pddSecretKey = ""
    private var pddTicket = ""
    private var pddVat = ""
    private var pddSalt = ""

    init {
        scope.launch(Dispatchers.IO) {
            session.ensureLoaded()
            updateSummary()
        }
        scope.launch {
            session.loginStates.collect { states ->
                if (states.isNotEmpty()) {
                    _loginState.value = _loginState.value.copy(loginStates = states)
                    updateSummary()
                }
            }
        }
        scope.launch {
            session.credentials.collect { creds ->
                // 若当前选中的平台未登录，自动切到第一个已登录平台，提升一秒亮码体验
                val curSel = _idCodeState.value.selected
                if (creds.isNotEmpty() && !creds.containsKey(curSel)) {
                    val firstLogged = DISPLAY_ORDER.firstOrNull { creds.containsKey(it) }
                    if (firstLogged != null) {
                        _idCodeState.value = _idCodeState.value.copy(selected = firstLogged)
                    }
                }
                updateSummary()
            }
        }
    }

    private fun updateSummary() {
        val loggedCount = session.credentials.value.size
        val waitCount = _expressState.value.stations.sumOf { it.items.size }
        _summary.value = PickupSummary(loggedInCount = loggedCount, waitPickupCount = waitCount)
    }

    fun startCountdownTicker() {
        if (countdownJob?.isActive == true) return
        countdownJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                tickCountdown()
            }
        }
    }

    fun stopCountdownTicker() {
        countdownJob?.cancel()
        countdownJob = null
    }

    // ══════════════════════════════════════════════════════════
    //  一、身份码（五平台并行刷新 + 倒计时自动续期）
    // ══════════════════════════════════════════════════════════

    fun selectPlatform(platform: Platform) {
        _idCodeState.value = _idCodeState.value.copy(selected = platform)
        tickCountdown()
    }

    fun refreshIdentityCodes(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - idLastRefreshAt < 30_000L) return
        idLastRefreshAt = now
        val silent = !force && _idCodeState.value.codes.isNotEmpty()
        scope.launch(Dispatchers.IO) {
            session.ensureLoaded()
            if (!silent) _idCodeState.value = _idCodeState.value.copy(loading = true)
            val creds = session.credentials.value
            val fetched = mutableMapOf<Platform, IdentityCode>()
            val real = mutableMapOf<Platform, Boolean>()
            coroutineScope {
                for ((p, adapter) in adapters) {
                    launch {
                        val cred = creds[p]
                        if (cred == null) {
                            real[p] = false
                            return@launch
                        }
                        try {
                            fetched[p] = adapter.fetchIdentityCode(cred)
                            real[p] = true
                        } catch (_: PlatformError.NeedRelogin) {
                            real[p] = false
                        } catch (e: PlatformError.NeedActivate) {
                            real[p] = false
                            AppLog.w("PickupIdCode", "${p.label} NeedActivate: ${e.detail}")
                            if (p == Platform.TAOBAO && !idCodePrefs.getBoolean(KEY_CAINIAO_HIDDEN, false)) {
                                _idCodeState.value = _idCodeState.value.copy(needCainiaoActivate = true)
                            }
                        } catch (e: Exception) {
                            AppLog.w("PickupIdCode", "${p.label} fetch failed: ${e.message}")
                        }
                    }
                }
            }
            _idCodeState.value = if (silent) {
                _idCodeState.value.copy(codes = _idCodeState.value.codes + fetched, isReal = real)
            } else {
                _idCodeState.value.copy(codes = fetched, isReal = real, loading = false)
            }
            tickCountdown()
        }
    }

    private fun tickCountdown() {
        val s = _idCodeState.value
        val selected = s.codes[s.selected]
        if (selected == null) {
            _countdown.value = null
            return
        }
        val remain = selected.expireAt?.let { (it - System.currentTimeMillis()) / 1000L }
        _countdown.value = remain?.coerceAtLeast(0L)
        if (remain != null && remain <= 0L) {
            refreshOneIdentityCode(s.selected)
        }
    }

    private fun refreshOneIdentityCode(platform: Platform) {
        scope.launch(Dispatchers.IO) {
            session.ensureLoaded()
            val cred = session.credentials.value[platform] ?: return@launch
            try {
                val code = adapters.getValue(platform).fetchIdentityCode(cred)
                _idCodeState.value = _idCodeState.value.copy(
                    codes = _idCodeState.value.codes + (platform to code),
                    isReal = _idCodeState.value.isReal + (platform to true)
                )
            } catch (e: PlatformError.NeedActivate) {
                if (platform == Platform.TAOBAO && !idCodePrefs.getBoolean(KEY_CAINIAO_HIDDEN, false)) {
                    _idCodeState.value = _idCodeState.value.copy(needCainiaoActivate = true)
                }
            } catch (e: Exception) {
                AppLog.w("PickupIdCode", "${platform.label} refreshOne: ${e.message}")
            }
        }
    }

    fun dismissCainiaoActivate() {
        _idCodeState.value = _idCodeState.value.copy(needCainiaoActivate = false)
    }

    fun neverShowCainiaoActivate() {
        idCodePrefs.edit().putBoolean(KEY_CAINIAO_HIDDEN, true).apply()
        _idCodeState.value = _idCodeState.value.copy(needCainiaoActivate = false)
    }

    // ══════════════════════════════════════════════════════════
    //  二、快递列表聚合 + 运单号查询 + 详情时间线
    // ══════════════════════════════════════════════════════════

    fun setExpressTab(tab: ExpressTab) {
        _expressState.value = _expressState.value.copy(tab = tab)
    }

    fun refreshExpress(force: Boolean = false) {
        if (expressInFlight) return
        val now = System.currentTimeMillis()
        if (!force && now - expressLastRefreshAt < 30_000L) return
        expressLastRefreshAt = now
        val silent = !force && _expressState.value.stations.isNotEmpty()
        scope.launch(Dispatchers.IO) {
            session.ensureLoaded()
            val creds = session.credentials.value
            val loggedIn = creds.keys.filter { it in EXPRESS_PLATFORMS }.toSet()
            if (loggedIn.isEmpty()) {
                _expressState.value = ExpressUiState(error = "请先在「账号」页登录淘宝、拼多多、顺丰或如意邻里")
                updateSummary()
                return@launch
            }
            _expressState.value = _expressState.value.copy(
                loading = !silent,
                error = null,
                loggedInPlatforms = loggedIn,
                searchResult = null,
                searchDetail = null,
                searchNotice = null
            )
            expressInFlight = true
            try {
                rawItems.clear()
                val errors = mutableListOf<String>()
                coroutineScope {
                    for (platform in EXPRESS_PLATFORMS) {
                        val cred = creds[platform] ?: continue
                        launch {
                            try {
                                val items = mutableListOf<ExpressItem>()
                                for (page in 1..MAX_PAGES) {
                                    val batch = adapters.getValue(platform).fetchExpressList(cred, page)
                                    items += batch
                                    if (batch.size < PAGE_SIZE) break
                                }
                                synchronized(rawItems) { rawItems[platform] = items }
                                publishPartialExpress()
                            } catch (e: Exception) {
                                synchronized(errors) { errors += "${platform.label}：${e.message}" }
                            }
                        }
                    }
                }
                finalizeExpressRefresh(silent, creds, errors)
            } finally {
                expressInFlight = false
            }
        }
    }

    private fun publishPartialExpress() {
        val snapshot = synchronized(rawItems) { rawItems.values.flatten() }
        val all = dedupeByTrackingNo(snapshot + trackedCache.values)
        val (wait, transit, picked) = segmentsOf(all)
        if (wait.isEmpty() && transit.isEmpty() && picked.isEmpty()) return
        _expressState.value = _expressState.value.copy(
            loading = false,
            stations = if (wait.isNotEmpty()) groupByStation(wait) else _expressState.value.stations,
            inTransit = if (transit.isNotEmpty()) groupByStation(transit) else _expressState.value.inTransit,
            picked = if (picked.isNotEmpty()) groupByStation(picked) else _expressState.value.picked
        )
        updateSummary()
    }

    private suspend fun finalizeExpressRefresh(
        silent: Boolean,
        creds: Map<Platform, Credential>,
        errors: List<String>
    ) {
        val allRaw = synchronized(rawItems) { rawItems.values.flatten() }
        val byNo = mutableMapOf<String, ExpressItem>()
        for (item in allRaw) item.trackingNo?.let { byNo[it] = item }

        val deduped = dedupeByTrackingNo(allRaw)
        val completed = backfillPickupCodes(deduped, creds)

        var pddListCache: List<ExpressItem>? = null
        val tracked = _tracked.value.toMutableMap()
        val trackedItems = mutableListOf<ExpressItem>()
        for ((no, plat) in tracked.toList()) {
            val inList = byNo[no]
            if (inList != null) {
                if (inList.status == ExpressStatus.PICKED || inList.status == ExpressStatus.TIMEOUT) {
                    trackedItems += inList
                    trackedCache[no] = inList
                }
                continue
            }
            val cred = creds[plat] ?: continue
            try {
                when (plat) {
                    Platform.PDD -> {
                        val list = pddListCache ?: pddAdapter.fetchExpressList(cred, 1).also { pddListCache = it }
                        val found = list.firstOrNull { it.trackingNo == no }
                        if (found == null) {
                            tracked.remove(no); trackedCache.remove(no)
                        } else {
                            trackedItems += found; trackedCache[no] = found
                        }
                    }
                    Platform.RYLL -> {
                        val d = lookupRyllDetail(no, cred.token)
                        if (d == null) {
                            tracked.remove(no); trackedCache.remove(no)
                        } else {
                            val status = when {
                                d.statusName.contains("签收") -> ExpressStatus.PICKED
                                d.atStation -> ExpressStatus.WAIT_PICKUP
                                else -> ExpressStatus.UNKNOWN
                            }
                            val item = ExpressItem(
                                id = no,
                                platform = Platform.RYLL,
                                station = d.stationName?.takeIf { it.isNotBlank() } ?: d.statusName.ifBlank { "如意邻里" },
                                trackingNo = no,
                                courier = "圆通速递",
                                pickupCode = d.pickupCode?.takeIf { it.isNotBlank() },
                                summary = d.receiverName?.let { "收 $it" },
                                status = status
                            )
                            trackedItems += item; trackedCache[no] = item
                        }
                    }
                    else -> {
                        val code = adapters.getValue(plat).fetchPickupCode(cred, no) ?: continue
                        val item = ExpressItem(
                            id = no,
                            platform = plat,
                            station = "跟踪单号",
                            trackingNo = no,
                            pickupCode = code.code,
                            status = ExpressStatus.WAIT_PICKUP
                        )
                        trackedItems += item; trackedCache[no] = item
                    }
                }
            } catch (_: Exception) {
                // 单次查询失败保留跟踪
            }
        }
        if (tracked != _tracked.value) {
            _tracked.value = tracked
            saveTracked(tracked)
        }
        val (wait, transit, picked) = segmentsOf(dedupeByTrackingNo(completed + trackedItems))
        val groups = groupByStation(wait)
        val transitGroups = groupByStation(transit)
        val pickedGroups = groupByStation(picked)
        val allEmpty = groups.isEmpty() && transitGroups.isEmpty() && pickedGroups.isEmpty()
        val keepOld = silent && allEmpty && errors.isNotEmpty()
        _expressState.value = _expressState.value.copy(
            loading = false,
            stations = if (keepOld) _expressState.value.stations else groups,
            inTransit = if (keepOld) _expressState.value.inTransit else transitGroups,
            picked = if (keepOld) _expressState.value.picked else pickedGroups,
            error = if (silent) null else if (allEmpty && errors.isNotEmpty()) errors.joinToString("\n") else null
        )
        updateSummary()
    }

    fun markPicked(item: ExpressItem) {
        val no = item.trackingNo ?: item.id
        val overrides = loadOverrides()
        if (!overrides.containsKey(no)) saveOverrides(overrides + (no to System.currentTimeMillis()))
        val marked = item.copy(status = ExpressStatus.PICKED)
        _expressState.value = _expressState.value.copy(
            stations = removeFromGroups(_expressState.value.stations, no),
            inTransit = removeFromGroups(_expressState.value.inTransit, no),
            picked = addToGroups(_expressState.value.picked, marked)
        )
        updateSummary()
    }

    fun loadExpressDetail(item: ExpressItem) {
        _expressState.value = _expressState.value.copy(
            detailFor = item, detail = null, detailLoading = true, detailError = null
        )
        scope.launch(Dispatchers.IO) {
            session.ensureLoaded()
            val cred = session.credentials.value[item.platform]
            if (cred == null) {
                _expressState.value = _expressState.value.copy(
                    detailLoading = false,
                    detailError = "${item.platform.label}未登录，无法查询详情"
                )
                return@launch
            }
            val now = System.currentTimeMillis()
            val cached = detailCache[item.id]
            if (cached != null) {
                val ttl = if (item.status == ExpressStatus.PICKED || item.status == ExpressStatus.TIMEOUT) {
                    DETAIL_CACHE_TTL_TERMINAL
                } else DETAIL_CACHE_TTL_TRANSIT
                if (now - cached.first < ttl) {
                    _expressState.value = _expressState.value.copy(detailLoading = false, detail = cached.second)
                    return@launch
                }
            }
            try {
                val d = adapters.getValue(item.platform).fetchDetail(cred, item)
                if (d != null) detailCache[item.id] = now to d
                _expressState.value = _expressState.value.copy(
                    detailLoading = false,
                    detail = d,
                    detailError = if (d == null) "该包裹暂不支持物流详情" else null
                )
            } catch (e: Exception) {
                _expressState.value = _expressState.value.copy(
                    detailLoading = false,
                    detailError = "查询失败：${e.message}"
                )
            }
        }
    }

    fun dismissExpressDetail() {
        _expressState.value = _expressState.value.copy(
            detailFor = null, detail = null, detailLoading = false, detailError = null
        )
    }

    fun lookupByTrackingNo(waybill: String) {
        val no = waybill.trim().uppercase()
        if (no.isEmpty()) return
        _expressState.value = _expressState.value.copy(searchResult = null, searchNotice = null, searchDetail = null)
        scope.launch(Dispatchers.IO) {
            session.ensureLoaded()
            val creds = session.credentials.value
            _expressState.value = _expressState.value.copy(searching = true)
            try {
                if (SF_WAYBILL_REGEX.matches(no)) {
                    val cred = creds[Platform.SF]
                    if (cred == null) {
                        _expressState.value = _expressState.value.copy(searching = false, searchNotice = "请先在「账号」页登录顺丰")
                        return@launch
                    }
                    val code = runCatching { sfAdapter.fetchPickupCode(cred, no) }.getOrNull()
                    if (code != null) {
                        addTracked(no, Platform.SF)
                        _expressState.value = _expressState.value.copy(searching = false, searchResult = code)
                    } else {
                        _expressState.value = _expressState.value.copy(
                            searching = false,
                            needSuffixFor = no,
                            searchNotice = "该运单不在列表中，需验证收件手机后 4 位查询"
                        )
                    }
                    return@launch
                }
                if (RYLL_WAYBILL_REGEX.matches(no)) {
                    coroutineScope {
                        val detailDef = async { lookupRyllDetail(no, creds[Platform.RYLL]?.token) }
                        val pddDef = async { creds[Platform.PDD]?.let { c -> runCatching { pddAdapter.fetchPickupCode(c, no) }.getOrNull() } }
                        val detail = detailDef.await()
                        val code = pddDef.await()
                        val ryllCode = code ?: detail?.pickupCode?.takeIf { it.isNotBlank() }?.let { PickupCode(no, Platform.RYLL, it) }
                        if (detail != null || ryllCode != null) {
                            val signed = detail != null && (detail.status.contains("SIGN", true) || detail.statusName.contains("签收"))
                            if (!signed) addTracked(no, ryllCode?.platform ?: Platform.RYLL)
                            _expressState.value = _expressState.value.copy(
                                searching = false, searchDetail = detail, searchResult = ryllCode
                            )
                            return@coroutineScope
                        }
                        val tbCode = creds[Platform.TAOBAO]?.let { c -> runCatching { taobaoAdapter.fetchPickupCode(c, no) }.getOrNull() }
                        if (tbCode != null) {
                            addTracked(no, Platform.TAOBAO)
                            _expressState.value = _expressState.value.copy(searching = false, searchResult = tbCode)
                        } else {
                            _expressState.value = _expressState.value.copy(
                                searching = false,
                                searchNotice = "未查到 $no（已查如意邻里/拼多多/淘宝）"
                            )
                        }
                    }
                    return@launch
                }
                creds[Platform.TAOBAO]?.let { c ->
                    val code = runCatching { taobaoAdapter.fetchPickupCode(c, no) }.getOrNull()
                    if (code != null) {
                        addTracked(no, Platform.TAOBAO)
                        _expressState.value = _expressState.value.copy(searching = false, searchResult = code)
                        return@launch
                    }
                }
                creds[Platform.PDD]?.let { c ->
                    val code = runCatching { pddAdapter.fetchPickupCode(c, no) }.getOrNull()
                    if (code != null) {
                        addTracked(no, Platform.PDD)
                        _expressState.value = _expressState.value.copy(searching = false, searchResult = code)
                        return@launch
                    }
                }
                if (creds[Platform.RYLL] != null) {
                    val detail = lookupRyllDetail(no)
                    if (detail != null) {
                        val signed = detail.status.contains("SIGN", true) || detail.statusName.contains("签收")
                        if (!signed) addTracked(no, Platform.RYLL)
                        _expressState.value = _expressState.value.copy(searching = false, searchDetail = detail)
                        return@launch
                    }
                }
                _expressState.value = _expressState.value.copy(
                    searching = false,
                    searchNotice = "未查到 $no 的取件码（未登录或不在在架列表）"
                )
            } catch (e: Exception) {
                _expressState.value = _expressState.value.copy(searching = false, searchNotice = "查询失败：${e.message}")
            }
        }
    }

    fun lookupWithSuffix(suffix: String) {
        val no = _expressState.value.needSuffixFor ?: return
        val s = suffix.trim()
        if (s.length != 4 || !s.all { it.isDigit() }) {
            _expressState.value = _expressState.value.copy(searchNotice = "请输入 4 位数字手机尾号")
            return
        }
        val isRyll = RYLL_WAYBILL_REGEX.matches(no)
        val plat = if (isRyll) Platform.RYLL else Platform.SF
        val cred = session.credentials.value[plat] ?: run {
            _expressState.value = _expressState.value.copy(searchNotice = "请先在「账号」页登录${plat.label}")
            return
        }
        _expressState.value = _expressState.value.copy(searching = true, searchNotice = null)
        scope.launch(Dispatchers.IO) {
            try {
                val code = if (isRyll) {
                    ryllAdapter.fetchPickupCodeWithTail(cred, no, s)
                } else {
                    sfAdapter.fetchPickupCodeWithSuffix(cred, no, s)
                }
                if (code != null) addTracked(no, plat)
                _expressState.value = if (code != null) {
                    _expressState.value.copy(searching = false, searchResult = code, needSuffixFor = null)
                } else {
                    _expressState.value.copy(searching = false, searchNotice = "尾号 $s 未查到取件码")
                }
            } catch (e: Exception) {
                _expressState.value = _expressState.value.copy(searching = false, searchNotice = "查询失败：${e.message}")
            }
        }
    }

    fun dismissSuffix() {
        _expressState.value = _expressState.value.copy(needSuffixFor = null, searchNotice = null)
    }

    fun clearSearch() {
        _expressState.value = _expressState.value.copy(
            searchResult = null, searchNotice = null, needSuffixFor = null, searchDetail = null
        )
    }

    // ══════════════════════════════════════════════════════════
    //  三、五平台账号登录与状态巡检
    // ══════════════════════════════════════════════════════════

    fun refreshLoginStates(force: Boolean = false) {
        session.verifyAll(adapters, force = force)
    }

    fun consumeLoginMessage() {
        _loginState.value = _loginState.value.copy(message = null)
    }

    fun logout(platform: Platform) {
        scope.launch(Dispatchers.IO) {
            session.clear(platform)
            _idCodeState.value = _idCodeState.value.copy(
                codes = _idCodeState.value.codes - platform,
                isReal = _idCodeState.value.isReal + (platform to false)
            )
            _loginState.value = _loginState.value.copy(message = "已退出 ${platform.label}")
        }
    }

    // ── 淘宝短信登录 ──

    fun sendTaobaoSms(phone: String) {
        if (phone.length != 11) {
            _loginState.value = _loginState.value.copy(message = "请输入 11 位手机号")
            return
        }
        smsPhone = phone
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                taobaoAdapter.sendSmsCode(phone)
                _loginState.value = _loginState.value.copy(busy = false, smsSent = true, message = "淘宝验证码已发送")
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "发送失败：${e.message}")
            }
        }
    }

    fun loginTaobao(smsCode: String) {
        if (smsPhone.isEmpty()) {
            _loginState.value = _loginState.value.copy(message = "请先获取验证码")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                when (val r = taobaoAdapter.smsLogin(smsPhone, smsCode)) {
                    is TaobaoAdapter.SmsLoginResult.Done -> {
                        session.upsert(r.cred)
                        _loginState.value = _loginState.value.copy(busy = false, smsSent = false, message = "淘宝登录成功")
                        refreshIdentityCodes(force = true)
                    }
                    is TaobaoAdapter.SmsLoginResult.NeedSelect -> {
                        _loginState.value = _loginState.value.copy(busy = false, tbAccounts = r.accounts)
                    }
                    is TaobaoAdapter.SmsLoginResult.RiskCheck -> enterTbRiskCheck(r.url)
                }
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "登录失败：${e.message}")
            }
        }
    }

    fun tbSelectAccount(uniqId: String) {
        lastTbUniqId = uniqId
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                when (val r = taobaoAdapter.selectAccount(lastTbUniqId)) {
                    is TaobaoAdapter.SelectResult.Done -> {
                        session.upsert(r.cred)
                        _loginState.value = _loginState.value.copy(
                            busy = false, tbAccounts = emptyList(), tbRiskUrl = null,
                            tbWebviewCookies = emptyList(), message = "淘宝登录成功"
                        )
                        refreshIdentityCodes(force = true)
                    }
                    is TaobaoAdapter.SelectResult.RiskCheck -> enterTbRiskCheck(r.url)
                }
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(
                    busy = false, tbAccounts = emptyList(), tbRiskUrl = null,
                    message = "账号登录失败：${e.message}"
                )
            }
        }
    }

    private fun enterTbRiskCheck(url: String) {
        val header = taobaoAdapter.loginCookieHeader
        val cookies = header.split("; ").filter { it.contains("=") }
            .map { "https://www.taobao.com/" to "$it; Domain=.taobao.com; Path=/" }
        _loginState.value = _loginState.value.copy(
            busy = false, tbAccounts = emptyList(), tbRiskUrl = url, tbWebviewCookies = cookies
        )
    }

    fun tbRiskCheckPassed(webviewCookieHeader: String) {
        if (_loginState.value.tbRiskUrl.isNullOrEmpty()) return
        _loginState.value = _loginState.value.copy(tbRiskUrl = null)
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                val cred = taobaoAdapter.completeRiskCheck(webviewCookieHeader)
                session.upsert(cred)
                _loginState.value = _loginState.value.copy(
                    busy = false, tbRiskUrl = null, tbWebviewCookies = emptyList(), message = "淘宝登录成功"
                )
                refreshIdentityCodes(force = true)
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(
                    busy = false, tbRiskUrl = null, tbWebviewCookies = emptyList(),
                    message = "淘宝登录失败：${e.message}"
                )
            }
        }
    }

    fun tbDismissRiskCheck() {
        _loginState.value = _loginState.value.copy(tbRiskUrl = null, tbWebviewCookies = emptyList())
    }

    fun tbDismissAccountSelect() {
        _loginState.value = _loginState.value.copy(tbAccounts = emptyList())
    }

    // ── 拼多多扫码登录 ──

    fun pddDetectLogin(cookies: Map<String, String>): Credential? =
        pddAdapter.detectLoginSuccess(CapturedRequest("", "GET", emptyMap()), cookies)

    fun startPddQrLogin() {
        pddQrJob?.cancel()
        _loginState.value = _loginState.value.copy(
            pddQrOpen = true, pddQrContent = null, pddQrHint = "正在生成二维码…",
            pddSmsVerifySent = false, pddVerifyUrl = null, pddQuiz = null
        )
        pddQrJob = scope.launch(Dispatchers.IO) {
            try {
                genLoop@ while (isActive) {
                    val qr = pddQrClient.genQr()
                    pddSecretKey = qr.secretKey
                    _loginState.value = _loginState.value.copy(
                        pddQrContent = qr.qrContent,
                        pddQrHint = "保存二维码后打开拼多多 App 扫一扫 → 相册选择确认登录"
                    )
                    val ticket = pollPddQr(qr.secretKey) ?: return@launch
                    if (ticket.isEmpty()) {
                        _loginState.value = _loginState.value.copy(pddQrHint = "二维码已过期，正在刷新…")
                        continue@genLoop
                    }
                    pddTicket = ticket
                    _loginState.value = _loginState.value.copy(pddQrHint = "已确认，正在换取登录态…")
                    when (val auth = pddQrClient.authTicket(pddTicket, qr.secretKey)) {
                        is PddQrClient.AuthResult.Ok -> {
                            onPddQrSuccess(auth.credential)
                            return@launch
                        }
                        is PddQrClient.AuthResult.NeedVerify -> {
                            handlePddVerify(auth.verifyAuthToken)
                            return@launch
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(pddQrOpen = false, message = "扫码登录失败：${e.message}")
            }
        }
    }

    private suspend fun pollPddQr(secretKey: String): String? {
        while (kotlin.coroutines.coroutineContext.isActive) {
            if (!_loginState.value.pddQrOpen) return null
            when (val r = pddQrClient.checkQr(secretKey)) {
                is PddQrClient.CheckResult.Ticket -> return r.ticket
                is PddQrClient.CheckResult.Expired -> return ""
                is PddQrClient.CheckResult.Waiting -> delay(3_000L)
            }
        }
        return null
    }

    private suspend fun handlePddVerify(vat: String) {
        pddVat = vat
        var type = -1
        runCatching {
            val pre = pddQrClient.vcPreCk(vat)
            pddSalt = pre.salt
            type = pddQrClient.obtainCaptcha(vat, pre.salt)
        }
        if (type in 1..3) {
            _loginState.value = _loginState.value.copy(
                pddSmsVerifySent = true,
                pddQrHint = "安全验证：验证码已发送到绑定手机号，请输入短信验证码"
            )
        } else {
            val quiz = runCatching { pddQrClient.challengeCaptcha(vat, pddSalt) }.getOrNull()
            if (quiz != null) {
                _loginState.value = _loginState.value.copy(
                    pddQrHint = "安全验证：请选择正确答案",
                    pddQuiz = quiz,
                    pddQuizOrder = 1,
                    pddQuizMsg = null
                )
                return
            }
            pddVat = runCatching {
                when (val again = pddQrClient.authTicket(pddTicket, pddSecretKey)) {
                    is PddQrClient.AuthResult.NeedVerify -> again.verifyAuthToken
                    is PddQrClient.AuthResult.Ok -> {
                        onPddQrSuccess(again.credential)
                        return
                    }
                }
            }.getOrDefault(vat)
            _loginState.value = _loginState.value.copy(
                pddQrOpen = false, pddVerifyUrl = pddVerifyPageUrl(), pddQrHint = null
            )
        }
    }

    fun pddAnswerQuiz(optionKeys: List<String>) {
        val q = _loginState.value.pddQuiz ?: return
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, pddQuizMsg = null)
            try {
                when (val code = pddQrClient.challengeVerify(pddVat, pddSalt, q.questionId, optionKeys, _loginState.value.pddQuizOrder)) {
                    0 -> when (val auth = pddQrClient.authTicket(pddTicket, pddSecretKey, pddVat, 1)) {
                        is PddQrClient.AuthResult.Ok -> onPddQrSuccess(auth.credential)
                        is PddQrClient.AuthResult.NeedVerify -> _loginState.value = _loginState.value.copy(
                            busy = false, pddQuiz = null, message = "仍要求验证，请重新扫码"
                        )
                    }
                    3002 -> {
                        val next = pddQrClient.challengeCaptcha(pddVat, pddSalt)
                        _loginState.value = if (next != null) {
                            _loginState.value.copy(
                                busy = false, pddQuiz = next,
                                pddQuizOrder = _loginState.value.pddQuizOrder + 1,
                                pddQuizMsg = "答案不正确，请再试一次"
                            )
                        } else {
                            _loginState.value.copy(busy = false, pddQuiz = null, message = "验证异常，请重新扫码")
                        }
                    }
                    else -> _loginState.value = _loginState.value.copy(busy = false, pddQuizMsg = "提交失败（code=$code）")
                }
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, pddQuizMsg = "提交失败：${e.message}")
            }
        }
    }

    fun pddVerifySms(code: String) {
        if (code.isBlank()) {
            _loginState.value = _loginState.value.copy(message = "请输入短信验证码")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                if (!pddQrClient.userVerify(pddVat, pddSalt, code)) {
                    _loginState.value = _loginState.value.copy(busy = false, message = "验证码校验未通过")
                    return@launch
                }
                when (val auth = pddQrClient.authTicket(pddTicket, pddSecretKey, pddVat, 1)) {
                    is PddQrClient.AuthResult.Ok -> onPddQrSuccess(auth.credential)
                    is PddQrClient.AuthResult.NeedVerify -> _loginState.value = _loginState.value.copy(
                        busy = false, pddQrOpen = false, pddVerifyUrl = pddVerifyPageUrl()
                    )
                }
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "验证失败：${e.message}")
            }
        }
    }

    fun onPddWebViewCredential(cred: Credential) {
        scope.launch(Dispatchers.IO) {
            session.upsert(cred)
            _loginState.value = _loginState.value.copy(pddVerifyUrl = null, message = "拼多多登录成功")
            refreshIdentityCodes(force = true)
        }
    }

    fun pddManualFinishVerify() {
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                when (val auth = pddQrClient.authTicket(pddTicket, pddSecretKey, pddVat, 1)) {
                    is PddQrClient.AuthResult.Ok -> onPddQrSuccess(auth.credential)
                    is PddQrClient.AuthResult.NeedVerify -> _loginState.value = _loginState.value.copy(
                        busy = false, message = "服务端仍要求验证，请关闭后重新扫码"
                    )
                }
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "收尾失败：${e.message}")
            }
        }
    }

    fun pddDismissVerifyUrl() {
        _loginState.value = _loginState.value.copy(pddVerifyUrl = null)
    }

    fun dismissPddQr() {
        pddQrJob?.cancel()
        pddQrJob = null
        _loginState.value = _loginState.value.copy(
            busy = false, pddQrOpen = false, pddQrContent = null,
            pddQrHint = null, pddSmsVerifySent = false, pddQuiz = null
        )
    }

    private suspend fun onPddQrSuccess(cred: Credential) {
        session.upsert(cred)
        _loginState.value = _loginState.value.copy(
            busy = false, pddQrOpen = false, pddQrContent = null, pddQrHint = null,
            pddSmsVerifySent = false, pddQuiz = null, pddVerifyUrl = null, message = "拼多多登录成功"
        )
        refreshIdentityCodes(force = true)
    }

    private fun pddVerifyPageUrl(): String {
        fun q(v: String) = URLEncoder.encode(v, "UTF-8")
        return "https://mobile.yangkeduo.com/psnl_verification.html" +
            "?VerifyAuthToken=${q(pddVat)}&secret_key=${q(pddSecretKey)}" +
            "&ticket=${q(pddTicket)}&from=qr_code_login"
    }

    // ── 京东短信登录 + 手动 Cookie 兜底 ──

    fun jdPrepareSms(phone: String) {
        if (phone.length != 11) {
            _loginState.value = _loginState.value.copy(message = "请输入 11 位手机号")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null, jdSmsSent = false)
            try {
                val url = jdAdapter.prepareSmsLogin(phone)
                _loginState.value = _loginState.value.copy(busy = false, jdCaptchaUrl = url)
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "准备失败：${e.message}")
            }
        }
    }

    fun jdOnCaptchaResult(dataJson: String) {
        if (_loginState.value.jdCaptchaUrl == null) return
        _loginState.value = _loginState.value.copy(jdCaptchaUrl = null)
        scope.launch(Dispatchers.IO) {
            try {
                val root = JSONObject(dataJson)
                val vt = root.optString("vt").ifEmpty {
                    root.optJSONObject("data")?.optString("vt").orEmpty()
                }.ifEmpty {
                    root.optJSONObject("data")?.optJSONObject("data")?.optString("vt").orEmpty()
                }
                if (vt.isEmpty()) {
                    _loginState.value = _loginState.value.copy(jdCaptchaUrl = null, message = "验证未通过，请重试")
                    return@launch
                }
                _loginState.value = _loginState.value.copy(busy = true)
                jdAdapter.sendSmsWithVt(vt)
                _loginState.value = _loginState.value.copy(
                    busy = false, jdCaptchaUrl = null, jdSmsSent = true, message = "京东验证码已发送"
                )
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(
                    busy = false, jdCaptchaUrl = null, message = "发送失败：${e.message}"
                )
            }
        }
    }

    fun jdDismissCaptcha() {
        _loginState.value = _loginState.value.copy(jdCaptchaUrl = null)
    }

    fun jdVerifySms(smsCode: String) {
        if (smsCode.isBlank()) {
            _loginState.value = _loginState.value.copy(message = "请输入短信验证码")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                val cred = jdAdapter.verifySmsCode(smsCode)
                session.upsert(cred)
                _loginState.value = _loginState.value.copy(busy = false, jdSmsSent = false, message = "京东登录成功")
                refreshIdentityCodes(force = true)
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "登录失败：${e.message}")
            }
        }
    }

    fun loginJdCookie(ptKey: String, pin: String) {
        if (ptKey.isBlank() || pin.isBlank()) {
            _loginState.value = _loginState.value.copy(message = "pt_key 与 pin 均必填")
            return
        }
        scope.launch(Dispatchers.IO) {
            runCatching { jdAdapter.loginWithCookie(ptKey.trim(), pin.trim()) }
                .onSuccess {
                    session.upsert(it)
                    _loginState.value = _loginState.value.copy(message = "京东凭据已保存")
                    refreshIdentityCodes(force = true)
                }
                .onFailure { _loginState.value = _loginState.value.copy(message = "保存失败：${it.message}") }
        }
    }

    // ── 顺丰极验 + 短信登录 ──

    fun sfStartCaptcha(phone: String) {
        if (phone.length != 11) {
            _loginState.value = _loginState.value.copy(message = "请输入 11 位手机号")
            return
        }
        sfPhone = phone
        _loginState.value = _loginState.value.copy(message = null, sfSmsSent = false, sfGeetestOpen = true)
    }

    fun sfOnCaptchaResult(dataJson: String) {
        if (_loginState.value.sfGeetestOpen == false) return
        _loginState.value = _loginState.value.copy(sfGeetestOpen = false)
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true)
            try {
                val r = JSONObject(dataJson)
                val gt = mapOf(
                    "lot_number" to r.optString("lot_number"),
                    "captcha_output" to r.optString("captcha_output"),
                    "pass_token" to r.optString("pass_token"),
                    "gen_time" to r.optString("gen_time")
                )
                if (gt.values.any { it.isEmpty() }) {
                    _loginState.value = _loginState.value.copy(busy = false, sfGeetestOpen = false, message = "验证未通过，请重试")
                    return@launch
                }
                sfAdapter.sendSmsCode(sfPhone, gt)
                _loginState.value = _loginState.value.copy(
                    busy = false, sfGeetestOpen = false, sfSmsSent = true, message = "顺丰验证码已发送"
                )
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(
                    busy = false, sfGeetestOpen = false, message = "发送失败：${e.message}"
                )
            }
        }
    }

    fun sfDismissCaptcha() {
        _loginState.value = _loginState.value.copy(sfGeetestOpen = false)
    }

    fun loginSfSms(smsCode: String) {
        if (sfPhone.isEmpty()) {
            _loginState.value = _loginState.value.copy(message = "请先获取验证码")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                val cred = sfAdapter.loginWithSmsCode(sfPhone, smsCode)
                session.upsert(cred)
                _loginState.value = _loginState.value.copy(
                    busy = false, sfSmsSent = false,
                    message = if (cred.extra.containsKey("staticSeg")) "顺丰登录成功（身份码已永久本地生成）" else "顺丰登录成功"
                )
                refreshIdentityCodes(force = true)
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "登录失败：${e.message}")
            }
        }
    }

    // ── 如意邻里（圆通）图形码 + 短信登录 ──

    fun ryllFetchVcode() {
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                val v = ryllAdapter.fetchVcode()
                _loginState.value = _loginState.value.copy(busy = false, ryllVcodeBase64 = v.base64Png)
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "获取图形码失败：${e.message}")
            }
        }
    }

    fun ryllSendSms(phone: String, captchaCode: String) {
        if (phone.length != 11 || captchaCode.isBlank()) {
            _loginState.value = _loginState.value.copy(message = "请填写 11 位手机号和图形验证码")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                ryllAdapter.sendSms(phone, captchaCode)
                _loginState.value = _loginState.value.copy(busy = false, ryllSmsSent = true, message = "如意邻里验证码已发送")
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "发送失败：${e.message}（已刷新图形码）")
                ryllFetchVcode()
            }
        }
    }

    fun ryllLogin(smsCode: String) {
        if (smsCode.isBlank()) {
            _loginState.value = _loginState.value.copy(message = "请输入短信验证码")
            return
        }
        scope.launch(Dispatchers.IO) {
            _loginState.value = _loginState.value.copy(busy = true, message = null)
            try {
                val cred = ryllAdapter.loginWithSms(smsCode)
                session.upsert(cred)
                _loginState.value = _loginState.value.copy(
                    busy = false, ryllSmsSent = false,
                    message = if (cred.extra.containsKey("pin")) "如意邻里登录成功（静态码已缓存）" else "如意邻里登录成功"
                )
                refreshIdentityCodes(force = true)
            } catch (e: Exception) {
                _loginState.value = _loginState.value.copy(busy = false, message = "登录失败：${e.message}")
            }
        }
    }

    // ── 内部工具：去重、互补查码、分组、本地缓存、PIN 解码 ──

    private fun segmentsOf(items: List<ExpressItem>): Triple<List<ExpressItem>, List<ExpressItem>, List<ExpressItem>> {
        val overrides = loadOverrides()
        val wait = mutableListOf<ExpressItem>()
        val transit = mutableListOf<ExpressItem>()
        val picked = mutableListOf<ExpressItem>()
        for (item in items) {
            val no = item.trackingNo ?: item.id
            when {
                overrides.containsKey(no) -> picked += item.copy(status = ExpressStatus.PICKED)
                item.status == ExpressStatus.WAIT_PICKUP -> wait += item
                item.status == ExpressStatus.PICKED || item.status == ExpressStatus.TIMEOUT -> picked += item
                else -> transit += item
            }
        }
        return Triple(wait, transit, picked)
    }

    private fun groupByStation(items: List<ExpressItem>): List<StationGroup> {
        val groups = linkedMapOf<String, MutableList<ExpressItem>>()
        for (item in items) {
            val name = item.station.ifBlank { "未知驿站" }
            groups.getOrPut(name) { mutableListOf() } += item
        }
        return groups.map { (name, list) -> StationGroup(name, list.toList()) }
    }

    private fun dedupeByTrackingNo(items: List<ExpressItem>): List<ExpressItem> {
        val byNo = linkedMapOf<String, ExpressItem>()
        for (item in items) {
            val no = item.trackingNo ?: item.id
            val exist = byNo[no]
            byNo[no] = if (exist == null) item else mergeDuplicate(exist, item)
        }
        return byNo.values.toList()
    }

    private fun mergeDuplicate(a: ExpressItem, b: ExpressItem): ExpressItem {
        val main = if (a.pickupCode != null && !isFakePickupCode(a.pickupCode)) a else b
        val other = if (main === a) b else a
        return main.copy(
            station = main.station.ifBlank { other.station },
            stationAddress = main.stationAddress ?: other.stationAddress,
            courier = main.courier ?: other.courier,
            pickupCode = main.pickupCode ?: other.pickupCode,
            pickupCodeSource = main.pickupCodeSource ?: other.pickupCodeSource,
            summary = main.summary ?: other.summary,
            arrivedAt = listOfNotNull(main.arrivedAt, other.arrivedAt).minOrNull()
        )
    }

    private suspend fun backfillPickupCodes(
        items: List<ExpressItem>,
        creds: Map<Platform, Credential>
    ): List<ExpressItem> {
        val channels = loadPickupChannels()
        var dirty = false
        val out = mutableListOf<ExpressItem>()
        for (item in items) {
            val no = item.trackingNo
            val needsFill = item.pickupCode.isNullOrBlank() || isFakePickupCode(item.pickupCode)
            if (no == null || item.status != ExpressStatus.WAIT_PICKUP || !needsFill) {
                out += item
                continue
            }
            val recorded = channels[no]
            val candidates = buildList {
                if (recorded != null && recorded != item.platform && creds.containsKey(recorded)) add(recorded)
                for (p in FALLBACK_ORDER) {
                    if (p != item.platform && p != recorded && creds.containsKey(p)) add(p)
                }
            }
            var filled: ExpressItem? = null
            for (plat in candidates) {
                val code = runCatching { adapters.getValue(plat).fetchPickupCode(creds.getValue(plat), no) }.getOrNull()
                if (code != null && !isFakePickupCode(code.code)) {
                    filled = item.copy(pickupCode = code.code, pickupCodeSource = plat)
                    if (channels[no] != plat) {
                        channels[no] = plat
                        dirty = true
                    }
                    break
                }
            }
            out += filled ?: item
        }
        if (dirty) savePickupChannels(channels)
        return out
    }

    private fun isFakePickupCode(code: String): Boolean =
        code.any { it.code in 0x4E01..0x9FFE }

    private suspend fun lookupRyllDetail(no: String, token: String? = null): RyllOrderDetail? =
        runCatching { ryllAdapter.queryOrderDetail(no, token) }.getOrNull()

    private fun removeFromGroups(groups: List<StationGroup>, no: String): List<StationGroup> =
        groups.mapNotNull { g ->
            g.items.filterNot { (it.trackingNo ?: it.id) == no }
                .takeIf { it.isNotEmpty() }?.let { StationGroup(g.stationName, it) }
        }

    private fun addToGroups(groups: List<StationGroup>, item: ExpressItem): List<StationGroup> {
        val name = item.station.ifBlank { "未知驿站" }
        val out = groups.toMutableList()
        val idx = out.indexOfFirst { it.stationName == name }
        if (idx >= 0) out[idx] = StationGroup(name, out[idx].items + item) else out.add(0, StationGroup(name, listOf(item)))
        return out
    }

    private fun loadOverrides(): Map<String, Long> =
        prefs.getStringSet(KEY_PICKED_OVERRIDES, emptySet()).orEmpty().mapNotNull { s ->
            val i = s.lastIndexOf('|')
            if (i <= 0) return@mapNotNull null
            val ts = s.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
            s.substring(0, i) to ts
        }.toMap()

    private fun saveOverrides(m: Map<String, Long>) {
        val entries = m.entries.sortedByDescending { it.value }.take(OVERRIDES_MAX)
        prefs.edit().putStringSet(KEY_PICKED_OVERRIDES, entries.map { "${it.key}|${it.value}" }.toSet()).apply()
    }

    private fun addTracked(no: String, plat: Platform) {
        if (_tracked.value[no] == plat) return
        val m = _tracked.value + (no to plat)
        _tracked.value = m
        saveTracked(m)
    }

    private fun loadTracked(): Map<String, Platform> =
        prefs.getStringSet(KEY_TRACKED, emptySet()).orEmpty().mapNotNull { s ->
            val i = s.lastIndexOf('|')
            if (i <= 0) return@mapNotNull null
            val plat = runCatching { Platform.valueOf(s.substring(i + 1)) }.getOrNull() ?: return@mapNotNull null
            s.substring(0, i) to plat
        }.toMap()

    private fun saveTracked(m: Map<String, Platform>) {
        prefs.edit().putStringSet(KEY_TRACKED, m.map { "${it.key}|${it.value.name}" }.toSet()).apply()
    }

    private fun loadPickupChannels(): MutableMap<String, Platform> =
        prefs.getStringSet(KEY_PICKUP_CHANNELS, emptySet()).orEmpty().mapNotNull { s ->
            val i = s.lastIndexOf('|')
            if (i <= 0) return@mapNotNull null
            val plat = runCatching { Platform.valueOf(s.substring(i + 1)) }.getOrNull() ?: return@mapNotNull null
            s.substring(0, i) to plat
        }.toMap().toMutableMap()

    private fun savePickupChannels(m: Map<String, Platform>) {
        prefs.edit().putStringSet(KEY_PICKUP_CHANNELS, m.map { "${it.key}|${it.value.name}" }.toSet()).apply()
    }

    private fun decodeRyllPin(dataUrl: String): String? = runCatching {
        val b64 = dataUrl.substringAfter("base64,", "")
        if (b64.isEmpty()) return@runCatching null
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        val source = RGBLuminanceSource(w, h, pixels)
        val reader = MultiFormatReader()
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.CODE_128)
        )
        try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (_: Exception) {
            reader.reset()
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), hints).text
        }
    }.getOrNull()

    companion object {
        val DISPLAY_ORDER = listOf(Platform.TAOBAO, Platform.PDD, Platform.JD, Platform.SF, Platform.RYLL)
        private val EXPRESS_PLATFORMS = listOf(Platform.SF, Platform.TAOBAO, Platform.PDD, Platform.RYLL)
        private val FALLBACK_ORDER = listOf(Platform.TAOBAO, Platform.PDD, Platform.RYLL, Platform.SF)
        private val SF_WAYBILL_REGEX = Regex("^SF\\d{12,15}$")
        private val RYLL_WAYBILL_REGEX = Regex("^YT\\d{13}$")
        private const val MAX_PAGES = 3
        private const val PAGE_SIZE = 10
        private const val PREFS_NAME = "pickup_express_cache"
        private const val KEY_TRACKED = "tracked_nos"
        private const val KEY_PICKUP_CHANNELS = "pickup_channels"
        private const val KEY_PICKED_OVERRIDES = "picked_overrides"
        private const val KEY_CAINIAO_HIDDEN = "cainiao_never_show"
        private const val OVERRIDES_MAX = 200
        private const val DETAIL_CACHE_TTL_TRANSIT = 60_000L
        private const val DETAIL_CACHE_TTL_TERMINAL = 24 * 60 * 60 * 1000L
    }
}
