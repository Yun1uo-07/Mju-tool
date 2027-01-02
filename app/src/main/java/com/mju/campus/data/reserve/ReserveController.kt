package com.mju.campus.data.reserve

import com.mju.sdk.library.ReserveApi

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.sdk.cas.MjuCasClient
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * 图书馆预约业务控制器：
 * - AES-256-GCM 加密会话读写（独立 mju_secure）
 * - 401 自动 `refresh_token` 续期单飞锁与 CAS 无感重登
 * - 强制执行连续时段选择（座位）、单时段选房（研讨/特色空间）、06:30/周一10:00开放校验、周五闭馆提示与黑名单拦截
 * - 支持自定义日期范围的预约记录查询与自动日期交换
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
    private val seatQueryRevision = AtomicLong(0L)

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
        val rawSession = api.exchangeOAuthCode(code)
        val session = rawSession.copy(
            uuid = rawSession.uuid.ifBlank { jwgl.username },
            account = rawSession.account.ifBlank { jwgl.username }
        )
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
            val jwglUser = runCatching { repo.jwglConfig.first().username }.getOrDefault("")
            val stamped = parsed.copy(
                uuid = parsed.uuid.ifBlank { jwglUser },
                account = parsed.account.ifBlank { jwglUser },
                updatedAt = System.currentTimeMillis()
            )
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

    // ── 预约记录查询（自定义日期范围，默认近 7 天，开始晚于结束自动交换） ──

    fun loadHistoryRecords(beginDate: String? = null, endDate: String? = null) {
        if (!_state.value.session.isLoggedIn) return
        val today = LocalDate.now()
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE
        val rawBegin = beginDate?.takeIf { it.isNotBlank() }
            ?: _state.value.historyBeginDate.takeIf { it.isNotBlank() }
            ?: today.minusDays(7).format(fmt)
        val rawEnd = endDate?.takeIf { it.isNotBlank() }
            ?: _state.value.historyEndDate.takeIf { it.isNotBlank() }
            ?: today.format(fmt)
        val (safeBegin, safeEnd) = normalizeDateRange(rawBegin, rawEnd)

        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(
                historyLoading = true,
                historyBeginDate = safeBegin,
                historyEndDate = safeEnd,
                historyError = null
            )
            try {
                val list = withValidToken { api.getAllReserveRecord(it, safeBegin, safeEnd) }
                _state.value = _state.value.copy(
                    historyLoading = false,
                    historyRecords = list,
                    historyError = null
                )
            } catch (e: ReserveApi.UnauthorizedException) {
                _state.value = _state.value.copy(historyLoading = false)
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    historyLoading = false,
                    historyError = friendlyNetworkError(e)
                )
            }
        }
    }

    // ── 场馆入口校验（黑名单 / 开放时间 / 周五闭馆检测 / 分流选座或空间申请） ──

    fun onVenueClick(venue: ReserveVenue, skipFridayWarning: Boolean = false) {
        if (venue.isClosed) {
            _state.value = _state.value.copy(notice = "该场馆当前暂停运营")
            return
        }
        val black = _state.value.blacklist
        if (black != null) {
            _state.value = _state.value.copy(
                notice = "当前在黑名单中（${black.blackBeginTime} ~ ${black.blackEndTime}），暂不可预约"
            )
            return
        }
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        if (hour < 6 || (hour == 6 && minute < 30)) {
            _state.value = _state.value.copy(notice = "图书馆预约时间为每日 06:30 之后")
            return
        }
        if (venue.roomType == ReserveRoomType.MAKER_SPACE.code && dayOfWeek == Calendar.MONDAY && hour < 10) {
            _state.value = _state.value.copy(notice = "特色空间周一 10:00 之后开放预约")
            return
        }
        if (!skipFridayWarning && dayOfWeek == Calendar.FRIDAY && hour >= 14 && !venue.venueName.contains("自主学习空间")) {
            scope.launch(Dispatchers.IO) {
                val specialManage = runCatching {
                    withValidToken { api.isFridaySpecialManageEnabled(it) }
                }.getOrDefault(false)
                if (specialManage) {
                    _state.value = _state.value.copy(fridayCloseWarningVenue = venue)
                } else {
                    proceedOpenVenue(venue)
                }
            }
            return
        }
        proceedOpenVenue(venue)
    }

    fun dismissFridayCloseWarning(proceed: Boolean) {
        val v = _state.value.fridayCloseWarningVenue
        _state.value = _state.value.copy(fridayCloseWarningVenue = null)
        if (proceed && v != null) {
            proceedOpenVenue(v)
        }
    }

    private fun proceedOpenVenue(venue: ReserveVenue) {
        val type = ReserveRoomType.fromCode(venue.roomType)
        if (type.isRoomApplyType) {
            openRoomApply(venue)
        } else {
            openSeatBooking(venue)
        }
    }

    // ── 选座预约流（阅览室 / 微学习空间 / 5D 影院） ──

    fun openSeatBooking(venue: ReserveVenue) {
        seatQueryRevision.incrementAndGet()
        _state.value = _state.value.copy(
            activeVenue = venue,
            pageData = null,
            pageLoading = true,
            selectedDate = "",
            selectedPeriods = emptyList(),
            seatAvailability = emptyMap(),
            seatAvailabilityLoaded = false,
            seatAvailabilityError = null,
            seatsLoading = false,
            selectedSeatId = null
        )
        scope.launch(Dispatchers.IO) {
            try {
                val page = withValidToken { api.enterReservePage(it, venue.id, venue.roomType) }
                val firstDate = pickInitialDate(page)
                val defaultPeriods = periodsForDate(page, firstDate).take(1)
                _state.value = _state.value.copy(
                    pageLoading = false,
                    pageData = page,
                    selectedDate = firstDate,
                    selectedPeriods = defaultPeriods,
                    seatAvailability = emptyMap(),
                    seatAvailabilityLoaded = false,
                    seatAvailabilityError = null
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
        seatQueryRevision.incrementAndGet()
        _state.value = _state.value.copy(
            activeVenue = null,
            pageData = null,
            selectedPeriods = emptyList(),
            seatAvailability = emptyMap(),
            seatAvailabilityLoaded = false,
            seatAvailabilityError = null,
            seatsLoading = false,
            selectedSeatId = null,
            bookingBusy = false
        )
    }

    fun selectBookingDate(date: String) {
        val page = _state.value.pageData ?: return
        val venue = _state.value.activeVenue ?: return
        val defaultPeriods = periodsForDate(page, date).take(1)
        seatQueryRevision.incrementAndGet()
        _state.value = _state.value.copy(
            selectedDate = date,
            selectedPeriods = defaultPeriods,
            selectedSeatId = null,
            seatAvailability = emptyMap(),
            seatAvailabilityLoaded = false,
            seatAvailabilityError = null,
            seatsLoading = false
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
            cur.size == 1 && cur.first() == period -> cur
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
        seatQueryRevision.incrementAndGet()
        _state.value = _state.value.copy(
            selectedPeriods = next,
            selectedSeatId = null,
            seatAvailability = emptyMap(),
            seatAvailabilityLoaded = false,
            seatAvailabilityError = null
        )
        scope.launch(Dispatchers.IO) {
            querySeatAvailability(page, venue.roomType, _state.value.selectedDate, next)
        }
    }

    fun retrySeatAvailability() {
        val st = _state.value
        val page = st.pageData ?: return
        val venue = st.activeVenue ?: return
        if (st.selectedDate.isBlank() || st.selectedPeriods.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            querySeatAvailability(page, venue.roomType, st.selectedDate, st.selectedPeriods)
        }
    }

    fun selectSeat(seatId: String) {
        val st = _state.value
        if (!st.seatAvailabilityLoaded || st.seatsLoading) return
        val seat = st.pageData?.seatList?.firstOrNull { it.id == seatId }
        if (seat != null && seat.status != 0) return
        if (st.seatAvailability[seatId] != true) return
        _state.value = st.copy(selectedSeatId = seatId)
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

    // ── 研讨空间 / 特色空间原生申请流 ──

    fun openRoomApply(venue: ReserveVenue) {
        scope.launch(Dispatchers.IO) {
            val jwglUser = runCatching { repo.jwglConfig.first().username }.getOrDefault("")
            val sess = _state.value.session
            val selfCode = sess.studentCode.ifBlank { jwglUser }
            val selfEntry = AttendeeEntry(
                code = selfCode,
                maskedName = sess.displayName,
                verified = selfCode.isNotBlank(),
                isSelf = true
            )
            _state.value = _state.value.copy(
                activeApplyVenue = venue,
                applyPageData = null,
                applyPageLoading = true,
                applySelectedDate = "",
                applySelectedPeriod = "",
                roomAvailability = emptyMap(),
                roomsLoading = false,
                selectedRoomId = null,
                attendees = listOf(selfEntry, AttendeeEntry(), AttendeeEntry()),
                applyTopic = "",
                applyFileUrl = "",
                applyFileName = "",
                applyFileUploading = false,
                applySubmitting = false,
                applyResultDialog = null
            )
            try {
                coroutineScope {
                    val pageDef = async { withValidToken { api.enterReservePage(it, venue.id, venue.roomType) } }
                    val tplDef = async {
                        if (venue.roomType == ReserveRoomType.MAKER_SPACE.code) {
                            runCatching { withValidToken { api.getTemplateFileUrl(it) } }
                                .getOrDefault(ReserveApi.DEFAULT_MAKER_TEMPLATE_URL)
                        } else ""
                    }
                    val page = pageDef.await()
                    val tplUrl = tplDef.await()
                    val firstDate = pickInitialDate(page)
                    val firstPeriod = periodsForDate(page, firstDate).firstOrNull().orEmpty()
                    _state.value = _state.value.copy(
                        applyPageLoading = false,
                        applyPageData = page,
                        applySelectedDate = firstDate,
                        applySelectedPeriod = firstPeriod,
                        makerTemplateUrl = tplUrl.ifBlank { _state.value.makerTemplateUrl }
                    )
                    if (firstDate.isNotBlank() && firstPeriod.isNotBlank()) {
                        queryRoomAvailability(page, venue.roomType, firstDate, firstPeriod)
                    }
                }
            } catch (e: ReserveApi.UnauthorizedException) {
                closeRoomApply()
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    applyPageLoading = false,
                    activeApplyVenue = null,
                    notice = friendlyNetworkError(e)
                )
            }
        }
    }

    fun closeRoomApply() {
        _state.value = _state.value.copy(
            activeApplyVenue = null,
            applyPageData = null,
            applyPageLoading = false,
            applySelectedDate = "",
            applySelectedPeriod = "",
            roomAvailability = emptyMap(),
            roomsLoading = false,
            selectedRoomId = null,
            applyFileUploading = false,
            applySubmitting = false,
            applyResultDialog = null
        )
    }

    fun dismissApplyResultDialog() {
        val ok = _state.value.applyResultDialog?.ok == true
        _state.value = _state.value.copy(applyResultDialog = null)
        if (ok) {
            closeRoomApply()
            refreshDashboard()
        }
    }

    fun selectApplyDate(date: String) {
        val page = _state.value.applyPageData ?: return
        val venue = _state.value.activeApplyVenue ?: return
        val firstPeriod = periodsForDate(page, date).firstOrNull().orEmpty()
        _state.value = _state.value.copy(
            applySelectedDate = date,
            applySelectedPeriod = firstPeriod,
            selectedRoomId = null,
            roomAvailability = emptyMap(),
            attendees = resetNonSelfVerification(_state.value.attendees)
        )
        if (firstPeriod.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                queryRoomAvailability(page, venue.roomType, date, firstPeriod)
            }
        }
    }

    /** 研讨/特色空间按 H5 规则单选一个连续开放时段 */
    fun selectApplyPeriod(period: String) {
        val page = _state.value.applyPageData ?: return
        val venue = _state.value.activeApplyVenue ?: return
        val date = _state.value.applySelectedDate
        if (date.isBlank()) return
        if (_state.value.applySelectedPeriod == period && _state.value.roomAvailability.isNotEmpty()) return
        _state.value = _state.value.copy(
            applySelectedPeriod = period,
            selectedRoomId = null,
            roomAvailability = emptyMap(),
            attendees = resetNonSelfVerification(_state.value.attendees)
        )
        scope.launch(Dispatchers.IO) {
            val already = runCatching {
                withValidToken { api.hasReserveByType(it, date, venue.roomType) }
            }.getOrDefault(false)
            if (already) {
                _state.value = _state.value.copy(
                    notice = "你在 $date 已预约/参加过同类型空间，同一天不能再次申请"
                )
            }
            queryRoomAvailability(page, venue.roomType, date, period)
        }
    }

    fun selectApplyRoom(roomId: String) {
        val page = _state.value.applyPageData ?: return
        val room = page.rooms.firstOrNull { it.id == roomId } ?: return
        if (room.isClosed) {
            _state.value = _state.value.copy(notice = "${room.roomName}当前已停止运营，请选择其他房间")
            return
        }
        val avail = _state.value.roomAvailability[roomId]
        if (avail == false) {
            _state.value = _state.value.copy(notice = "${room.roomName}在该时段已被预约")
            return
        }
        val maxN = room.maxAttendNum
        val trimmed = if (_state.value.attendees.size > maxN) {
            _state.value.attendees.take(maxN)
        } else _state.value.attendees
        _state.value = _state.value.copy(selectedRoomId = roomId, attendees = trimmed)
    }

    fun updateApplyTopic(text: String) {
        _state.value = _state.value.copy(applyTopic = text)
    }

    fun updateApplyPhone(phone: String) {
        _state.value = _state.value.copy(applyPhone = phone.filter { it.isDigit() || it == '-' }.take(15))
    }

    fun updateAttendeeCode(index: Int, code: String) {
        val list = _state.value.attendees.toMutableList()
        if (index !in list.indices) return
        val cur = list[index]
        // 仅在老会话缺少本人学号时允许补填第 0 行，否则本人行锁定
        if (cur.isSelf && cur.verified && cur.code.isNotBlank()) return
        val clean = code.trim().take(20)
        list[index] = cur.copy(
            code = clean,
            maskedName = if (cur.isSelf) cur.maskedName else "",
            verified = cur.isSelf && clean.isNotBlank(),
            error = null
        )
        _state.value = _state.value.copy(attendees = list)
    }

    fun addAttendeeRow() {
        val st = _state.value
        val selectedRoom = st.applyPageData?.rooms?.firstOrNull { it.id == st.selectedRoomId }
        val maxN = selectedRoom?.maxAttendNum ?: 8
        if (st.attendees.size >= maxN) {
            _state.value = st.copy(notice = "该房间最多填写 $maxN 名参与人员")
            return
        }
        _state.value = st.copy(attendees = st.attendees + AttendeeEntry())
    }

    fun removeAttendeeRow(index: Int) {
        val st = _state.value
        if (index <= 0 || index !in st.attendees.indices) {
            _state.value = st.copy(notice = "本人信息不能删除")
            return
        }
        if (st.attendees.size <= 3) {
            _state.value = st.copy(notice = "研讨/特色空间参与人数至少为 3 人")
            return
        }
        val list = st.attendees.toMutableList().apply { removeAt(index) }
        _state.value = st.copy(attendees = list)
    }

    fun verifyAttendee(index: Int) {
        val st = _state.value
        val venue = st.activeApplyVenue ?: return
        if (index !in st.attendees.indices) return
        val entry = st.attendees[index]
        if (entry.isSelf) return
        val code = entry.code.trim()
        if (code.isBlank()) {
            updateAttendeeAt(index) { it.copy(error = "请输入学号", verified = false, maskedName = "") }
            return
        }
        if (st.attendees.withIndex().any { it.index != index && it.value.code.trim() == code }) {
            updateAttendeeAt(index) { it.copy(error = "学号重复，请更换", verified = false, maskedName = "") }
            return
        }
        if (st.applySelectedDate.isBlank() || st.applySelectedPeriod.isBlank()) {
            _state.value = st.copy(notice = "请先选择预约日期与时段")
            return
        }
        updateAttendeeAt(index) { it.copy(verifying = true, error = null) }
        scope.launch(Dispatchers.IO) {
            try {
                val res = withValidToken { tok ->
                    api.validAttendPerson(
                        token = tok,
                        userCode = code,
                        applyDate = st.applySelectedDate,
                        applyPeriods = st.applySelectedPeriod,
                        roomType = venue.roomType
                    )
                }
                res.onSuccess { masked ->
                    updateAttendeeAt(index) {
                        it.copy(verifying = false, verified = true, maskedName = masked, error = null)
                    }
                }.onFailure { err ->
                    updateAttendeeAt(index) {
                        it.copy(verifying = false, verified = false, maskedName = "", error = err.message ?: "校验失败")
                    }
                }
            } catch (e: ReserveApi.UnauthorizedException) {
                closeRoomApply()
                handleExpiredSession()
            } catch (e: Exception) {
                updateAttendeeAt(index) {
                    it.copy(verifying = false, verified = false, error = friendlyNetworkError(e))
                }
            }
        }
    }

    fun makerTemplateUrl(): String = _state.value.makerTemplateUrl.ifBlank { ReserveApi.DEFAULT_MAKER_TEMPLATE_URL }

    fun uploadMakerApplyFile(fileName: String, mimeType: String, bytes: ByteArray) {
        if (bytes.isEmpty()) {
            _state.value = _state.value.copy(notice = "读取申请表文件失败，请重新选择")
            return
        }
        if (bytes.size > 12 * 1024 * 1024) {
            _state.value = _state.value.copy(notice = "申请表文件不能超过 12MB")
            return
        }
        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(applyFileUploading = true)
            try {
                val res = withValidToken { tok ->
                    api.uploadApplyFile(tok, fileName, mimeType, bytes)
                }
                res.onSuccess { url ->
                    _state.value = _state.value.copy(
                        applyFileUploading = false,
                        applyFileUrl = url,
                        applyFileName = fileName,
                        notice = "申请表已上传成功"
                    )
                }.onFailure { err ->
                    _state.value = _state.value.copy(
                        applyFileUploading = false,
                        notice = err.message ?: "上传申请表失败"
                    )
                }
            } catch (e: ReserveApi.UnauthorizedException) {
                closeRoomApply()
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    applyFileUploading = false,
                    notice = friendlyNetworkError(e)
                )
            }
        }
    }

    fun clearMakerApplyFile() {
        _state.value = _state.value.copy(applyFileUrl = "", applyFileName = "")
    }

    fun submitRoomApply() {
        val st = _state.value
        val venue = st.activeApplyVenue ?: return
        val roomId = st.selectedRoomId
        if (st.applySubmitting) return
        if (st.applySelectedDate.isBlank() || st.applySelectedPeriod.isBlank()) {
            _state.value = st.copy(notice = "请先选择预约日期与时段")
            return
        }
        if (roomId.isNullOrBlank()) {
            _state.value = st.copy(notice = "请先选择一个可预约房间")
            return
        }
        if (st.attendees.size < 3) {
            _state.value = st.copy(notice = "参与人数至少 3 人")
            return
        }
        if (st.attendees.any { it.code.trim().isBlank() }) {
            _state.value = st.copy(notice = "请填写全部参与人员的学号")
            return
        }
        val distinctCodes = st.attendees.map { it.code.trim() }.distinct()
        if (distinctCodes.size != st.attendees.size) {
            _state.value = st.copy(notice = "参与人员学号不能重复")
            return
        }
        if (venue.roomType == ReserveRoomType.SEMINAR_ROOM.code && st.applyTopic.isBlank()) {
            _state.value = st.copy(notice = "请填写申请事由 / 研讨议题")
            return
        }
        if (venue.roomType == ReserveRoomType.MAKER_SPACE.code) {
            if (st.applyFileUploading) {
                _state.value = st.copy(notice = "请等待申请表上传完成")
                return
            }
            if (st.applyFileUrl.isBlank()) {
                _state.value = st.copy(notice = "特色空间必须先上传「特色空间申请表」")
                return
            }
        }
        if (st.applyPhone.trim().length < 7) {
            _state.value = st.copy(notice = "请填写有效的联系电话")
            return
        }

        scope.launch(Dispatchers.IO) {
            _state.value = _state.value.copy(applySubmitting = true)
            try {
                // 提交前自动核验尚未校验过的组员学号，减少漏点「校验」导致的失败
                val currentList = _state.value.attendees.toMutableList()
                for (idx in currentList.indices) {
                    val item = currentList[idx]
                    if (!item.isSelf && !item.verified) {
                        val check = withValidToken { tok ->
                            api.validAttendPerson(
                                token = tok,
                                userCode = item.code.trim(),
                                applyDate = st.applySelectedDate,
                                applyPeriods = st.applySelectedPeriod,
                                roomType = venue.roomType
                            )
                        }
                        if (check.isFailure) {
                            currentList[idx] = item.copy(
                                verified = false,
                                error = check.exceptionOrNull()?.message ?: "学号校验未通过"
                            )
                            _state.value = _state.value.copy(
                                applySubmitting = false,
                                attendees = currentList,
                                notice = "第 ${idx + 1} 位成员学号校验未通过：${check.exceptionOrNull()?.message.orEmpty()}"
                            )
                            return@launch
                        } else {
                            currentList[idx] = item.copy(
                                verified = true,
                                maskedName = check.getOrDefault(""),
                                error = null
                            )
                        }
                    }
                }
                _state.value = _state.value.copy(attendees = currentList)

                val already = runCatching {
                    withValidToken { api.hasReserveByType(it, st.applySelectedDate, venue.roomType) }
                }.getOrDefault(false)
                if (already) {
                    _state.value = _state.value.copy(
                        applySubmitting = false,
                        notice = "你在 ${st.applySelectedDate} 已申请或参加过同类型空间，不能重复预约"
                    )
                    return@launch
                }

                val res = withValidToken { tok ->
                    api.submitRoomApply(
                        token = tok,
                        roomType = venue.roomType,
                        applyDate = st.applySelectedDate,
                        applyPeriod = st.applySelectedPeriod,
                        roomId = roomId,
                        attendNum = currentList.size,
                        attendPersonCodes = currentList.map { it.code.trim() },
                        phone = st.applyPhone.trim(),
                        discussionTopic = st.applyTopic.trim(),
                        applyFile = st.applyFileUrl.trim()
                    )
                }
                _state.value = _state.value.copy(
                    applySubmitting = false,
                    applyResultDialog = res
                )
                if (res.ok) refreshDashboard()
            } catch (e: ReserveApi.UnauthorizedException) {
                closeRoomApply()
                handleExpiredSession()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    applySubmitting = false,
                    notice = friendlyNetworkError(e)
                )
            }
        }
    }

    // ── 我的预约操作：取消 / 暂离 / 退座 / 扫码签到 ──

    fun cancelRecord(record: ReserveRecord) {
        scope.launch(Dispatchers.IO) {
            try {
                val res = withValidToken { api.cancelReserve(it, record, _state.value.session.userId) }
                _state.value = _state.value.copy(notice = res.message)
                if (res.ok) {
                    refreshDashboard()
                    if (_state.value.historyBeginDate.isNotBlank()) loadHistoryRecords()
                }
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

    // ── 内部工具（含可单测纯函数） ──

    /**
     * 严格对齐 H5：选中今天时必须返回 `todayOpenPeriodList`（为空代表今日时段已全部截止，绝不误回落到 `openPeriodList`）；
     * 非今天时返回 `openPeriodList`。
     */
    fun periodsForDate(page: ReservePageData, date: String, todayOverride: String? = null): List<String> {
        val todayStr = todayOverride ?: SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
        return if (date == todayStr) {
            page.todayOpenPeriodList
        } else {
            page.openPeriodList
        }
    }

    /** 优先自动定位到第一个实际存在可约时段的开放日期（今天已截止时自动切到明天/下个开放日）。 */
    fun pickInitialDate(page: ReservePageData, todayOverride: String? = null): String {
        if (page.openDateList.isEmpty()) return ""
        return page.openDateList.firstOrNull { d -> periodsForDate(page, d, todayOverride).isNotEmpty() }
            ?: page.openDateList.first()
    }

    private fun updateAttendeeAt(index: Int, transform: (AttendeeEntry) -> AttendeeEntry) {
        val list = _state.value.attendees.toMutableList()
        if (index !in list.indices) return
        list[index] = transform(list[index])
        _state.value = _state.value.copy(attendees = list)
    }

    private fun resetNonSelfVerification(list: List<AttendeeEntry>): List<AttendeeEntry> =
        list.map { entry ->
            if (entry.isSelf) entry
            else entry.copy(verified = false, maskedName = "", error = null, verifying = false)
        }

    private suspend fun querySeatAvailability(
        page: ReservePageData,
        roomType: String,
        date: String,
        periods: List<String>
    ) {
        val rev = seatQueryRevision.incrementAndGet()
        val querySeatIds = page.seatList
            .filter { it.status == 0 }
            .map { it.id }
            .ifEmpty {
                page.seatMap?.cells
                    ?.filter { it.kind == ReserveMapCellKind.SEAT && !it.seatId.isNullOrBlank() }
                    ?.mapNotNull { it.seatId }
                    .orEmpty()
            }
            .distinct()
        if (querySeatIds.isEmpty()) {
            if (seatQueryRevision.get() == rev) {
                _state.value = _state.value.copy(
                    seatsLoading = false,
                    seatAvailability = emptyMap(),
                    seatAvailabilityLoaded = true,
                    seatAvailabilityError = null
                )
            }
            return
        }
        _state.value = _state.value.copy(
            seatsLoading = true,
            seatAvailabilityError = null
        )
        try {
            val map = withValidToken { tok ->
                api.getAvailableInfoBySeat(
                    token = tok,
                    venueId = page.venueId,
                    roomId = page.roomId,
                    selectDate = date,
                    selectPeriod = periods.joinToString(","),
                    roomType = roomType,
                    seatIds = querySeatIds
                )
            }
            if (seatQueryRevision.get() != rev) return
            val keepSelected = _state.value.selectedSeatId?.takeIf { map[it] == true }
            _state.value = _state.value.copy(
                seatsLoading = false,
                seatAvailability = map,
                seatAvailabilityLoaded = true,
                seatAvailabilityError = null,
                selectedSeatId = keepSelected
            )
        } catch (e: ReserveApi.UnauthorizedException) {
            if (seatQueryRevision.get() != rev) return
            closeSeatBooking()
            handleExpiredSession()
        } catch (e: Exception) {
            if (seatQueryRevision.get() != rev) return
            _state.value = _state.value.copy(
                seatsLoading = false,
                seatAvailability = emptyMap(),
                seatAvailabilityLoaded = false,
                seatAvailabilityError = friendlyNetworkError(e),
                selectedSeatId = null
            )
        }
    }

    private suspend fun queryRoomAvailability(
        page: ReservePageData,
        roomType: String,
        date: String,
        period: String
    ) {
        val openRoomIds = page.rooms.filter { !it.isClosed }.map { it.id }
        if (openRoomIds.isEmpty()) {
            _state.value = _state.value.copy(roomsLoading = false, roomAvailability = emptyMap())
            return
        }
        _state.value = _state.value.copy(roomsLoading = true)
        try {
            val map = withValidToken { tok ->
                api.getAvailableInfoByRoom(
                    token = tok,
                    venueId = page.venueId,
                    selectDate = date,
                    selectPeriod = period,
                    roomType = roomType,
                    roomIds = openRoomIds
                )
            }
            val firstFreeId = page.rooms.firstOrNull { !it.isClosed && map[it.id] == true }?.id
            _state.value = _state.value.copy(
                roomsLoading = false,
                roomAvailability = map,
                selectedRoomId = _state.value.selectedRoomId?.takeIf { map[it] == true } ?: firstFreeId
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                roomsLoading = false,
                notice = friendlyNetworkError(e)
            )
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
                            roleName = next.roleName.ifBlank { latest.roleName },
                            account = next.account.ifBlank { latest.account },
                            uuid = next.uuid.ifBlank { latest.uuid }
                        )
                        persistSession(merged)
                        _state.value = _state.value.copy(session = merged)
                        merged
                    } else if (!userLoggedOutManually && System.currentTimeMillis() >= autoLoginCooldownUntil) {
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

    companion object {
        /** 归一化起止日期：若开始晚于结束则自动交换（与 H5 复刻方案验收清单一致）。 */
        fun normalizeDateRange(begin: String, end: String): Pair<String, String> {
            val b = runCatching { LocalDate.parse(begin) }.getOrNull()
            val e = runCatching { LocalDate.parse(end) }.getOrNull()
            if (b != null && e != null && b.isAfter(e)) {
                return end to begin
            }
            return begin to end
        }
    }
}
