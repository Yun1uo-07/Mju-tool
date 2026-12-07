package com.mju.campus.data.reserve

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.jwglxt.MjuCasClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 图书馆预约业务控制器：
 * - AES-256-GCM 加密会话读写（独立 mju_secure）
 * - 401 自动 `refresh_token` 续期单飞锁
 * - 强制执行连续时段选择、06:30 开放校验、微学习空间同日防重与黑名单拦截
 */
class ReserveController(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    private val api = ReserveApi()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val refreshMutex = Mutex()
    private var loaded = false
    @Volatile private var userLoggedOutManually = false
    @Volatile private var autoLoginCooldownUntil = 0L

    private val _state = MutableStateFlow(ReserveUiState())
    val state: StateFlow<ReserveUiState> = _state.asStateFlow()

    fun ensureLoadedAndRefresh(force: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            if (!loaded) {
                val saved = loadSavedSession()
                loaded = true
                if (saved.isLoggedIn) {
                    _state.value = _state.value.copy(session = saved)
                }
            }
            val jwgl = repo.jwglConfig.first()
            val hasCas = jwgl.username.isNotBlank() && jwgl.passwordEnc.isNotBlank()
            _state.value = _state.value.copy(hasSavedCasCredentials = hasCas)

            if (_state.value.session.isLoggedIn) {
                if (force || _state.value.venues.isEmpty()) refreshDashboard()
            } else if (hasCas && !userLoggedOutManually && System.currentTimeMillis() >= autoLoginCooldownUntil) {
                // 已绑定教务统一身份认证且未手动退出 → 打开即无感自动登录图书馆
                loginWithSavedCasInternal(silent = true)
            }
        }
    }

    /** 手动点击「使用已绑教务账号一键登录」时调用，清除手动退出标记与冷却。 */
    fun loginWithSavedCas() {
        userLoggedOutManually = false
        autoLoginCooldownUntil = 0L
        scope.launch(Dispatchers.IO) {
            loginWithSavedCasInternal(silent = false)
        }
    }

    private suspend fun loginWithSavedCasInternal(silent: Boolean) {
        if (_state.value.autoLoggingIn) return
        _state.value = _state.value.copy(autoLoggingIn = true, error = null)
        try {
            val session = exchangeCasForReserveSession()
            if (session != null) {
                _state.value = _state.value.copy(
                    session = session,
                    autoLoggingIn = false,
                    error = null,
                    notice = if (silent) "已自动复用统一身份认证登录图书馆" else "登录成功（${session.displayName}）"
                )
                refreshDashboard()
            } else {
                _state.value = _state.value.copy(
                    autoLoggingIn = false,
                    error = if (silent) null else "未找到已保存的教务统一身份认证密码，请使用网页登录"
                )
            }
        } catch (e: MjuCasClient.CasException) {
            autoLoginCooldownUntil = System.currentTimeMillis() + 60_000L
            _state.value = _state.value.copy(
                autoLoggingIn = false,
                error = "自动登录未通过（${e.message}），可点下方「统一身份认证网页登录」"
            )
        } catch (e: Exception) {
            autoLoginCooldownUntil = System.currentTimeMillis() + 60_000L
            _state.value = _state.value.copy(
                autoLoggingIn = false,
                error = friendlyNetworkError(e)
            )
        }
    }

    /** 用本机加密保存的教务统一身份认证学号/密码走 OAuth2 拿 code 并换取图书馆会话。 */
    private suspend fun exchangeCasForReserveSession(): ReserveSession? {
        val jwgl = repo.jwglConfig.first()
        if (jwgl.username.isBlank() || jwgl.passwordEnc.isBlank()) return null
        val password = runCatching { SecureStore.decrypt(jwgl.passwordEnc) }.getOrDefault("")
        if (password.isBlank()) return null
        val code = MjuCasClient().loginForOAuthCode(
            username = jwgl.username,
            password = password,
            authorizeUrl = ReserveApi.OAUTH_AUTHORIZE_URL
        )
        val session = api.exchangeOAuthCode(code)
        persistSession(session)
        loaded = true
        return session
    }

    /** 保存来自 OAuth WebView localStorage 提取的会话并立即刷新首页数据。 */
    fun saveSessionFromWeb(rawJson: String) {
        userLoggedOutManually = false
        scope.launch(Dispatchers.IO) {
            val parsed = runCatching {
                json.decodeFromString(ReserveSession.serializer(), rawJson)
            }.getOrNull()
            if (parsed == null || !parsed.isLoggedIn) {
                _state.value = _state.value.copy(error = "未获取到图书馆登录令牌，请重试")
                return@launch
            }
            val stamped = parsed.copy(updatedAt = System.currentTimeMillis())
            persistSession(stamped)
            loaded = true
            _state.value = _state.value.copy(
                session = stamped,
                error = null,
                notice = "图书馆已登录（${stamped.displayName}）"
            )
            refreshDashboard()
        }
    }

    fun logout() {
        userLoggedOutManually = true
        scope.launch(Dispatchers.IO) {
            repo.saveReserveAuthEnc("")
            val hasCas = _state.value.hasSavedCasCredentials
            _state.value = ReserveUiState(
                hasSavedCasCredentials = hasCas,
                notice = "已退出图书馆预约账号"
            )
        }
    }

    fun consumeNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    fun selectRoomType(type: ReserveRoomType) {
        if (_state.value.selectedType == type && _state.value.venues.isNotEmpty()) return
        _state.value = _state.value.copy(selectedType = type, venues = emptyList(), error = null)
        if (_state.value.session.isLoggedIn) {
            scope.launch(Dispatchers.IO) { loadVenues(type) }
        }
    }

    fun refreshDashboard() {
        if (!_state.value.session.isLoggedIn) return
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(loading = true, error = null)
            try {
                val curType = _state.value.selectedType
                coroutineScope {
                    val recDeferred = async { runCatching { withValidToken { api.getCurReserveRecord(it) } }.getOrDefault(emptyList()) }
                    val blackDeferred = async { runCatching { withValidToken { api.isInBlackList(it) } }.getOrNull() }
                    val venueDeferred = async { withValidToken { api.listVenuesByType(it, curType.code) } }
                    val records = recDeferred.await()
                    val blacklist = blackDeferred.await()
                    val venues = venueDeferred.await()
                    _state.value = _state.value.copy(
                        loading = false,
                        currentRecords = records,
                        blacklist = blacklist,
                        venues = venues
                    )
                }
            } catch (e: ReserveApi.UnauthorizedException) {
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = friendlyNetworkError(e)
                )
            }
        }
    }

    private suspend fun loadVenues(type: ReserveRoomType) {
        _state.value = _state.value.copy(loading = true, error = null)
        try {
            val venues = withValidToken { api.listVenuesByType(it, type.code) }
            _state.value = _state.value.copy(loading = false, venues = venues)
        } catch (e: ReserveApi.UnauthorizedException) {
            handleExpiredSession()
        } catch (e: Exception) {
            _state.value = _state.value.copy(loading = false, error = friendlyNetworkError(e))
        }
    }

    fun loadHistoryRecords() {
        if (!_state.value.session.isLoggedIn) return
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(historyLoading = true)
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
            val cal = Calendar.getInstance()
            val end = fmt.format(cal.time)
            cal.add(Calendar.DAY_OF_MONTH, -30)
            val begin = fmt.format(cal.time)
            try {
                val list = withValidToken { api.getAllReserveRecord(it, begin, end) }
                _state.value = _state.value.copy(historyLoading = false, historyRecords = list)
            } catch (e: ReserveApi.UnauthorizedException) {
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(historyLoading = false, notice = friendlyNetworkError(e))
            }
        }
    }

    // ── 选座预约流（阅览室 / 微学习空间 / 5D 影院） ──

    fun openSeatBooking(venue: ReserveVenue) {
        val black = _state.value.blacklist
        if (black != null) {
            _state.value = _state.value.copy(
                notice = "当前在黑名单中（${black.blackBeginTime} ~ ${black.blackEndTime}），暂不可预约"
            )
            return
        }
        val cal = Calendar.getInstance()
        if (cal.get(Calendar.HOUR_OF_DAY) < 6 || (cal.get(Calendar.HOUR_OF_DAY) == 6 && cal.get(Calendar.MINUTE) < 30)) {
            _state.value = _state.value.copy(notice = "图书馆预约时间为每日 06:30 之后")
            return
        }
        _state.value = _state.value.copy(
            activeVenue = venue,
            pageData = null,
            pageLoading = true,
            selectedDate = "",
            selectedPeriods = emptyList(),
            seatAvailability = emptyMap(),
            selectedSeatId = null
        )
        scope.launch(Dispatchers.IO) {
            try {
                val page = withValidToken { api.enterReservePage(it, venue.id, venue.roomType) }
                val firstDate = page.openDateList.firstOrNull().orEmpty()
                val defaultPeriods = periodsForDate(page, firstDate).take(1)
                _state.value = _state.value.copy(
                    pageLoading = false,
                    pageData = page,
                    selectedDate = firstDate,
                    selectedPeriods = defaultPeriods
                )
                if (firstDate.isNotBlank() && defaultPeriods.isNotEmpty()) {
                    querySeatAvailability(page, venue.roomType, firstDate, defaultPeriods)
                }
            } catch (e: ReserveApi.UnauthorizedException) {
                closeSeatBooking()
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    pageLoading = false,
                    activeVenue = null,
                    notice = friendlyNetworkError(e)
                )
            }
        }
    }

    fun closeSeatBooking() {
        _state.value = _state.value.copy(
            activeVenue = null,
            pageData = null,
            selectedPeriods = emptyList(),
            seatAvailability = emptyMap(),
            selectedSeatId = null,
            bookingBusy = false
        )
    }

    fun selectBookingDate(date: String) {
        val page = _state.value.pageData ?: return
        val venue = _state.value.activeVenue ?: return
        val defaultPeriods = periodsForDate(page, date).take(1)
        _state.value = _state.value.copy(
            selectedDate = date,
            selectedPeriods = defaultPeriods,
            selectedSeatId = null,
            seatAvailability = emptyMap()
        )
        if (defaultPeriods.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                querySeatAvailability(page, venue.roomType, date, defaultPeriods)
            }
        }
    }

    /** 连续多选时段：点击新时段自动补齐最小到最大索引之间的连续时段，保证符合后端规则。 */
    fun toggleBookingPeriod(period: String) {
        val page = _state.value.pageData ?: return
        val venue = _state.value.activeVenue ?: return
        val all = periodsForDate(page, _state.value.selectedDate)
        val clickedIdx = all.indexOf(period)
        if (clickedIdx < 0) return

        val cur = _state.value.selectedPeriods
        val next = when {
            cur.isEmpty() -> listOf(period)
            cur.size == 1 && cur.first() == period -> cur // 至少保留一个时段
            period in cur -> {
                val minIdx = cur.minOf { all.indexOf(it) }
                val maxIdx = cur.maxOf { all.indexOf(it) }
                when (clickedIdx) {
                    minIdx -> all.subList(minIdx + 1, maxIdx + 1)
                    maxIdx -> all.subList(minIdx, maxIdx)
                    else -> listOf(period)
                }
            }
            else -> {
                val minIdx = minOf(clickedIdx, cur.minOf { all.indexOf(it) })
                val maxIdx = maxOf(clickedIdx, cur.maxOf { all.indexOf(it) })
                all.subList(minIdx, maxIdx + 1)
            }
        }
        _state.value = _state.value.copy(selectedPeriods = next, selectedSeatId = null)
        scope.launch(Dispatchers.IO) {
            querySeatAvailability(page, venue.roomType, _state.value.selectedDate, next)
        }
    }

    fun selectSeat(seatId: String) {
        _state.value = _state.value.copy(selectedSeatId = seatId)
    }

    fun submitSeatBooking() {
        val st = _state.value
        val venue = st.activeVenue ?: return
        val page = st.pageData ?: return
        val seatId = st.selectedSeatId ?: return
        if (st.selectedDate.isBlank() || st.selectedPeriods.isEmpty() || st.bookingBusy) return

        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(bookingBusy = true)
            try {
                // 微学习空间校验当天同类型是否已约
                if (venue.roomType == ReserveRoomType.SILENT_POD.code) {
                    val already = runCatching {
                        withValidToken { api.hasReserveByType(it, st.selectedDate, venue.roomType) }
                    }.getOrDefault(false)
                    if (already) {
                        _state.value = _state.value.copy(
                            bookingBusy = false,
                            notice = "你在 ${st.selectedDate} 已预约过微学习空间，同一天仅可预约一次"
                        )
                        return@launch
                    }
                }
                val periodStr = st.selectedPeriods.joinToString(",")
                val res = withValidToken { tok ->
                    api.addSeatReserve(
                        token = tok,
                        venueId = page.venueId,
                        roomId = page.roomId,
                        roomType = venue.roomType,
                        seatId = seatId,
                        reserveDate = st.selectedDate,
                        reservePeriod = periodStr,
                        userId = _state.value.session.userId
                    )
                }
                if (res.ok) {
                    closeSeatBooking()
                    _state.value = _state.value.copy(notice = res.message)
                    refreshDashboard()
                } else {
                    _state.value = _state.value.copy(bookingBusy = false, notice = res.message)
                }
            } catch (e: ReserveApi.UnauthorizedException) {
                closeSeatBooking()
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(bookingBusy = false, notice = friendlyNetworkError(e))
            }
        }
    }

    // ── 我的预约操作：取消 / 暂离 / 退座 / 扫码签到 ──

    fun cancelRecord(record: ReserveRecord) {
        scope.launch(Dispatchers.IO) {
            try {
                val res = withValidToken { api.cancelReserve(it, record, _state.value.session.userId) }
                _state.value = _state.value.copy(notice = res.message)
                if (res.ok) refreshDashboard()
            } catch (e: ReserveApi.UnauthorizedException) {
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(notice = friendlyNetworkError(e))
            }
        }
    }

    fun shortLeave(record: ReserveRecord) {
        scope.launch(Dispatchers.IO) {
            try {
                val res = withValidToken { api.shortLeaveSeat(it, record, _state.value.session.displayName) }
                _state.value = _state.value.copy(notice = res.message)
                if (res.ok) refreshDashboard()
            } catch (e: ReserveApi.UnauthorizedException) {
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(notice = friendlyNetworkError(e))
            }
        }
    }

    fun returnSeat(record: ReserveRecord) {
        scope.launch(Dispatchers.IO) {
            try {
                val res = withValidToken { api.returnSeat(it, record, _state.value.session.userId) }
                _state.value = _state.value.copy(notice = res.message)
                if (res.ok) refreshDashboard()
            } catch (e: ReserveApi.UnauthorizedException) {
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(notice = friendlyNetworkError(e))
            }
        }
    }

    fun signInWithScannedQr(qrContent: String) {
        if (!_state.value.session.isLoggedIn) {
            _state.value = _state.value.copy(notice = "请先登录图书馆预约账号")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val res = withValidToken { api.signInByScan(it, qrContent) }
                _state.value = _state.value.copy(notice = res.message)
                if (res.ok) refreshDashboard()
            } catch (e: ReserveApi.UnauthorizedException) {
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(notice = friendlyNetworkError(e))
            }
        }
    }

    // ── 内部工具 ──

    fun periodsForDate(page: ReservePageData, date: String): List<String> {
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
        return if (date == todayStr && page.todayOpenPeriodList.isNotEmpty()) {
            page.todayOpenPeriodList
        } else {
            page.openPeriodList.ifEmpty { page.todayOpenPeriodList }
        }
    }

    private suspend fun querySeatAvailability(
        page: ReservePageData,
        roomType: String,
        date: String,
        periods: List<String>
    ) {
        _state.value = _state.value.copy(seatsLoading = true)
        try {
            val map = withValidToken { tok ->
                api.getAvailableInfoBySeat(
                    token = tok,
                    venueId = page.venueId,
                    roomId = page.roomId,
                    selectDate = date,
                    selectPeriod = periods.joinToString(","),
                    roomType = roomType,
                    seatIds = page.seatList.map { it.id }
                )
            }
            _state.value = _state.value.copy(seatsLoading = false, seatAvailability = map)
        } catch (_: Exception) {
            _state.value = _state.value.copy(seatsLoading = false)
        }
    }

    private suspend fun <T> withValidToken(block: (String) -> T): T {
        val current = _state.value.session
        if (!current.isLoggedIn) throw ReserveApi.UnauthorizedException()
        return try {
            block(current.token)
        } catch (e: ReserveApi.UnauthorizedException) {
            val refreshed = refreshMutex.withLock {
                val latest = _state.value.session
                if (latest.token != current.token && latest.isLoggedIn) {
                    latest
                } else {
                    val next = api.refreshToken(latest.refreshToken)
                    if (next != null) {
                        val merged = next.copy(
                            userId = next.userId.ifBlank { latest.userId },
                            userName = next.userName.ifBlank { latest.userName },
                            realName = next.realName.ifBlank { latest.realName },
                            roleName = next.roleName.ifBlank { latest.roleName }
                        )
                        persistSession(merged)
                        _state.value = _state.value.copy(session = merged)
                        merged
                    } else if (!userLoggedOutManually && System.currentTimeMillis() >= autoLoginCooldownUntil) {
                        // refresh_token 也过期时，直接复用教务统一身份认证静默重登
                        runCatching { exchangeCasForReserveSession() }
                            .onSuccess { s ->
                                if (s != null) _state.value = _state.value.copy(session = s)
                            }
                            .onFailure { autoLoginCooldownUntil = System.currentTimeMillis() + 60_000L }
                            .getOrNull()
                    } else null
                }
            } ?: throw e
            block(refreshed.token)
        }
    }

    private suspend fun handleExpiredSession() {
        repo.saveReserveAuthEnc("")
        _state.value = _state.value.copy(
            session = ReserveSession(),
            loading = false,
            error = "图书馆登录已过期，请点击重新通过统一身份认证登录"
        )
    }

    private suspend fun loadSavedSession(): ReserveSession = runCatching {
        val enc = repo.reserveAuthEnc.first()
        if (enc.isBlank()) return@runCatching ReserveSession()
        val raw = SecureStore.decrypt(enc)
        if (raw.isBlank()) return@runCatching ReserveSession()
        json.decodeFromString(ReserveSession.serializer(), raw)
    }.getOrDefault(ReserveSession())

    private suspend fun persistSession(session: ReserveSession) {
        val raw = json.encodeToString(ReserveSession.serializer(), session)
        repo.saveReserveAuthEnc(SecureStore.encrypt(raw))
    }

    private fun friendlyNetworkError(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("Unable to resolve", true) ||
                msg.contains("Failed to connect", true) ||
                msg.contains("timed out", true) ->
                "无法连接图书馆预约系统（reserve.mju.edu.cn:7090），请确认已连接校园网或校内 VPN"
            else -> msg.ifBlank { "请求图书馆服务失败" }
        }
    }
}
