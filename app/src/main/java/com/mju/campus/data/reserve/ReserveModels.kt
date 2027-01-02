package com.mju.campus.data.reserve

/** 图书馆预约协议模型与 REST 客户端已下沉至独立纯 Kotlin 模块 :sdk:library。 */
typealias ReserveRoomType = com.mju.sdk.library.ReserveRoomType
typealias ReserveSession = com.mju.sdk.library.ReserveSession
typealias ReserveVenue = com.mju.sdk.library.ReserveVenue
typealias ReserveRoom = com.mju.sdk.library.ReserveRoom
typealias ReserveSeat = com.mju.sdk.library.ReserveSeat
typealias ReserveMapCellKind = com.mju.sdk.library.ReserveMapCellKind
typealias ReserveMapCell = com.mju.sdk.library.ReserveMapCell
typealias ReserveSeatMap = com.mju.sdk.library.ReserveSeatMap
typealias ReservePageData = com.mju.sdk.library.ReservePageData
typealias AttendeeEntry = com.mju.sdk.library.AttendeeEntry
typealias ReserveRecord = com.mju.sdk.library.ReserveRecord
typealias ReserveBlacklistInfo = com.mju.sdk.library.ReserveBlacklistInfo
typealias ReserveActionResult = com.mju.sdk.library.ReserveActionResult
typealias ReserveApi = com.mju.sdk.library.ReserveApi

/** 预约页全量 UI 状态 */
data class ReserveUiState(
    val session: ReserveSession = ReserveSession(),
    val loading: Boolean = false,
    val autoLoggingIn: Boolean = false,
    val hasSavedCasCredentials: Boolean = false,
    val selectedType: ReserveRoomType = ReserveRoomType.READING_ROOM,
    val venues: List<ReserveVenue> = emptyList(),
    val currentRecords: List<ReserveRecord> = emptyList(),
    val historyRecords: List<ReserveRecord> = emptyList(),
    val historyLoading: Boolean = false,
    val historyBeginDate: String = "",
    val historyEndDate: String = "",
    val historyError: String? = null,
    val blacklist: ReserveBlacklistInfo? = null,
    val error: String? = null,
    val notice: String? = null,
    val fridayCloseWarningVenue: ReserveVenue? = null,
    // 选座弹窗状态（阅览室 / 微学习空间 / 5D 影院）
    val activeVenue: ReserveVenue? = null,
    val pageData: ReservePageData? = null,
    val pageLoading: Boolean = false,
    val selectedDate: String = "",
    val selectedPeriods: List<String> = emptyList(),
    val seatAvailability: Map<String, Boolean> = emptyMap(),
    val seatAvailabilityLoaded: Boolean = false,
    val seatAvailabilityError: String? = null,
    val seatsLoading: Boolean = false,
    val selectedSeatId: String? = null,
    val bookingBusy: Boolean = false,
    // 研讨空间 / 特色空间原生申请状态
    val activeApplyVenue: ReserveVenue? = null,
    val applyPageData: ReservePageData? = null,
    val applyPageLoading: Boolean = false,
    val applySelectedDate: String = "",
    val applySelectedPeriod: String = "",
    val roomAvailability: Map<String, Boolean> = emptyMap(),
    val roomsLoading: Boolean = false,
    val selectedRoomId: String? = null,
    val attendees: List<AttendeeEntry> = emptyList(),
    val applyTopic: String = "",
    val applyPhone: String = "",
    val applyFileUrl: String = "",
    val applyFileName: String = "",
    val applyFileUploading: Boolean = false,
    val makerTemplateUrl: String = "",
    val applySubmitting: Boolean = false,
    val applyResultDialog: ReserveActionResult? = null
)
