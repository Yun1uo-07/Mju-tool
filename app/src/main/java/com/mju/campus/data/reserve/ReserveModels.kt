package com.mju.campus.data.reserve

import kotlinx.serialization.Serializable

/** 图书馆五类预约空间 */
enum class ReserveRoomType(
    val code: String,
    val label: String,
    val subtitle: String,
    val supportsNativeSeatBooking: Boolean
) {
    READING_ROOM("reading_room", "阅览室", "按座位预约 · 签到屏扫码签到", true),
    SILENT_POD("silent_pod", "微学习空间", "按座位预约 · 人脸识别签到", true),
    STUDY_ROOM_ALL_DAY("study_room_all_day", "5D 影院", "按座位预约 · 进馆闸机签到", true),
    SEMINAR_ROOM("seminar_room", "研讨空间", "3人以上申请 · 网页端填参与人", false),
    MAKER_SPACE("maker_space", "特色空间", "需上传申请表 · 网页端申请", false);

    companion object {
        fun fromCode(code: String): ReserveRoomType =
            entries.firstOrNull { it.code == code } ?: READING_ROOM
    }
}

/** 图书馆会话凭据（仅 AES-256-GCM 加密存在独立 mju_secure） */
@Serializable
data class ReserveSession(
    val token: String = "",
    val refreshToken: String = "",
    val userId: String = "",
    val userName: String = "",
    val realName: String = "",
    val roleName: String = "",
    val updatedAt: Long = 0L
) {
    val isLoggedIn: Boolean get() = token.isNotBlank()
    val displayName: String get() = realName.ifBlank { userName }.ifBlank { "已登录" }
}

/** 场馆列表项 */
data class ReserveVenue(
    val id: String,
    val venueName: String,
    val address: String = "",
    val status: String = "0", // "0" 可预约；"1" 停止运营
    val canReserveNum: Int = 0,
    val roomType: String = ""
) {
    val isClosed: Boolean get() = status == "1"
}

/** 座位信息 */
data class ReserveSeat(
    val id: String,
    val seatName: String,
    val status: Int = 0 // 0 可选
)

/** 平面图单元格语义分类 */
enum class ReserveMapCellKind {
    SEAT,
    OTHER_SPACE,
    TABLE,
    LANDMARK
}

/** 归一化后的平面图单元格（row / col 均为裁边后的 0-based 网格坐标） */
data class ReserveMapCell(
    val row: Int,
    val col: Int,
    val kind: ReserveMapCellKind,
    val seatId: String? = null,
    val seatName: String = "",
    val rawKind: String = ""
)

/** 裁除四周空白行列后的可视化座位平面图模型 */
data class ReserveSeatMap(
    val rows: Int,
    val columns: Int,
    val cells: List<ReserveMapCell>,
    val roomType: String = ""
) {
    val isRenderable: Boolean get() = rows > 0 && columns > 0 && cells.isNotEmpty()
}

/** 预约页初始化数据（enterReservePage） */
data class ReservePageData(
    val venueId: String,
    val roomId: String,
    val roomName: String = "",
    val openDateList: List<String> = emptyList(),
    val todayOpenPeriodList: List<String> = emptyList(),
    val openPeriodList: List<String> = emptyList(),
    val seatList: List<ReserveSeat> = emptyList(),
    val seatMap: ReserveSeatMap? = null
)

/** 预约记录（当前预约 / 历史记录） */
data class ReserveRecord(
    val id: String,
    val venueId: String = "",
    val venueName: String = "",
    val roomId: String = "",
    val roomName: String = "",
    val roomType: String = "",
    val reservePeriod: String = "",
    val firstReserveTime: String = "",
    val endReserveTime: String = "",
    val usingStatus: Int = 0, // 0 待签到；1 使用中；3 暂离中；4 监督中
    val requireSignInTime: String = "",
    val seatId: String = "",
    val seatName: String = "",
    val requireSitDownTime: String = "",
    val reviewStatus: String = "",
    val reviewStatusName: String = "",
    val failureReason: String = "",
    val userName: String = "",
    val userId: String = "",
    val uuid: String = ""
) {
    val statusLabel: String
        get() = when {
            reviewStatusName.isNotBlank() && roomType in setOf("seminar_room", "maker_space") -> reviewStatusName
            usingStatus == 0 -> "待签到"
            usingStatus == 1 -> "使用中"
            usingStatus == 3 -> "暂离中"
            usingStatus == 4 -> "监督中"
            else -> "已预约"
        }

    val isMeetingType: Boolean
        get() = roomType == ReserveRoomType.SEMINAR_ROOM.code || roomType == ReserveRoomType.MAKER_SPACE.code
}

/** 黑名单状态 */
data class ReserveBlacklistInfo(
    val reason: String = "",
    val blackBeginTime: String = "",
    val blackEndTime: String = ""
)

data class ReserveActionResult(
    val ok: Boolean,
    val message: String
)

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
    val blacklist: ReserveBlacklistInfo? = null,
    val error: String? = null,
    val notice: String? = null,
    // 选座弹窗状态
    val activeVenue: ReserveVenue? = null,
    val pageData: ReservePageData? = null,
    val pageLoading: Boolean = false,
    val selectedDate: String = "",
    val selectedPeriods: List<String> = emptyList(),
    val seatAvailability: Map<String, Boolean> = emptyMap(),
    val seatsLoading: Boolean = false,
    val selectedSeatId: String? = null,
    val bookingBusy: Boolean = false
)
