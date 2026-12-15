package com.mju.campus.data.charger

import kotlinx.serialization.Serializable

/** 壹米快联（www.washpayer.com）鉴权模式：H5 Cookie+JWT 或 微信小程序四件套 */
@Serializable
enum class ChargerAuthMode {
    H5_COOKIE,
    MINI_APP
}

/** 用户自己的充电桩只读凭证（经 Android Keystore AES-256-GCM 加密后仅保存在本机 mju_secure） */
@Serializable
data class ChargerCredential(
    val mode: ChargerAuthMode = ChargerAuthMode.H5_COOKIE,
    val jwtToken: String = "",
    val rawCookie: String = "",
    val userContext: String = "",
    val authDomain: String = "MyUser",
    val platform: String = "h5",
    val expiresAtSec: Long = 0L,
    val savedAt: Long = 0L
) {
    val isConfigured: Boolean
        get() = jwtToken.isNotBlank() && (mode == ChargerAuthMode.H5_COOKIE || userContext.isNotBlank())

    fun remainingDays(nowSec: Long = System.currentTimeMillis() / 1000L): Long? {
        if (expiresAtSec <= 0L) return null
        val diff = expiresAtSec - nowSec
        return if (diff <= 0L) 0L else (diff + 86399L) / 86400L
    }

    fun isExpired(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        expiresAtSec > 0L && nowSec >= expiresAtSec

    val modeLabel: String
        get() = when (mode) {
            ChargerAuthMode.H5_COOKIE -> "H5 Cookie + JWT"
            ChargerAuthMode.MINI_APP -> "小程序鉴权头"
        }
}

/** 充电桩基础目录元数据 */
@Serializable
data class ChargerDeviceMeta(
    val logicalCode: String,
    val groupName: String,
    val groupId: String = "",
    val address: String = "闽江学院",
    val devNo: String = "",
    val devName: String = "智能C型充电桩",
    val isCustom: Boolean = false
)

/** 单个充电插座口 */
data class ChargerPort(
    val portNo: Int,
    val portName: String,
    val status: String // "idle" | "busy" | other
) {
    val isIdle: Boolean get() = status.equals("idle", ignoreCase = true)
}

/** 充电桩实时端口状态 */
data class ChargerLiveStatus(
    val logicalCode: String,
    val online: Boolean = true,
    val signal: Int = 0,
    val ports: List<ChargerPort> = emptyList(),
    val devName: String = "",
    val priceDescription: String = "",
    val instructions: String = "",
    val updatedAt: Long = 0L,
    val error: String? = null
) {
    val totalCount: Int get() = ports.size
    val idleCount: Int get() = if (online) ports.count { it.isIdle } else 0
    val idlePortNames: List<String> get() = if (online) ports.filter { it.isIdle }.map { it.portName } else emptyList()
}

/** 用户只读余额信息 */
data class ChargerBalance(
    val balance: String = "0.00",
    val overallBalance: String = "0.00",
    val userId: String = "",
    val nickname: String = ""
)

/** 账单过滤类型（对应 /user/balance/getBillList?via=...） */
enum class ChargerBillVia(val code: String, val label: String) {
    ALL("all", "全部"),
    CONSUME("consume", "充电扣费"),
    RECHARGE("recharge", "充值"),
    REFUND("refund", "退费")
}

/** 余额账单流水项（只读） */
data class ChargerBillItem(
    val id: String,
    val title: String,
    val amountText: String,
    val timeText: String,
    val via: String,
    val remark: String = ""
)

/** 充电订单记录项（只读） */
data class ChargerOrderItem(
    val id: String,
    val logicalCode: String,
    val groupName: String,
    val portName: String,
    val amountText: String,
    val durationText: String,
    val statusText: String,
    val startTime: String,
    val endTime: String
)

/** 充电桩数据源模式：免登目录+支付宝直达 / 项目组只读中转 API / 高级个人 Cookie */
enum class ChargerDataSourceMode(val label: String) {
    DIRECTORY_ONLY("免登目录 · 支付宝直达"),
    RELAY_API("项目组只读缓存 API"),
    PERSONAL_COOKIE("个人 Cookie 直连")
}

/** 中转缓存 API 返回的全校快照 */
data class ChargerRelaySnapshot(
    val updatedAt: Long = 0L,
    val liveMap: Map<String, ChargerLiveStatus> = emptyMap(),
    val discoveredDevices: List<ChargerDeviceMeta> = emptyList(),
    val notice: String? = null
)

/** 充电桩主页摘要（供「校园 → 宿舍生活」磁贴显示） */
data class ChargerSummary(
    val sourceMode: ChargerDataSourceMode = ChargerDataSourceMode.DIRECTORY_ONLY,
    val isBound: Boolean = false,
    val selectedZone: String = ChargerCatalog.DEFAULT_ZONE,
    val knownIdleCount: Int? = null,
    val knownTotalCount: Int? = null,
    val balanceText: String? = null,
    val isExpired: Boolean = false
)

/** 充电桩模块全量 UI 状态 */
data class ChargerUiState(
    val credential: ChargerCredential = ChargerCredential(),
    val relayUrl: String = ChargerCatalog.DEFAULT_RELAY_URL,
    val relayUpdatedAt: Long = 0L,
    val devices: List<ChargerDeviceMeta> = ChargerCatalog.BUILT_IN_DEVICES,
    val favoriteCodes: Set<String> = emptySet(),
    val selectedZone: String = ChargerCatalog.DEFAULT_ZONE,
    val onlyIdle: Boolean = false,
    val liveMap: Map<String, ChargerLiveStatus> = emptyMap(),
    val refreshing: Boolean = false,
    val refreshDone: Int = 0,
    val refreshTotal: Int = 0,
    val refreshZoneLabel: String = "",
    val rateLimitedHint: String? = null,
    val error: String? = null,
    val notice: String? = null,
    // 单台扫码 / 手输查询结果
    val lookupBusy: Boolean = false,
    val lookupResult: Pair<ChargerDeviceMeta, ChargerLiveStatus>? = null,
    // 只读余额与账单流水
    val balance: ChargerBalance? = null,
    val balanceLoading: Boolean = false,
    val billVia: ChargerBillVia = ChargerBillVia.ALL,
    val bills: List<ChargerBillItem> = emptyList(),
    val orders: List<ChargerOrderItem> = emptyList(),
    val recordsLoading: Boolean = false,
    val recordsError: String? = null
) {
    val zones: List<String>
        get() = devices.map { it.groupName.ifBlank { "其他片区" } }.distinct()

    val hasRelay: Boolean
        get() = relayUrl.isNotBlank()

    val canQueryLiveStatus: Boolean
        get() = hasRelay || (credential.isConfigured && !credential.isExpired())

    val sourceMode: ChargerDataSourceMode
        get() = when {
            hasRelay -> ChargerDataSourceMode.RELAY_API
            credential.isConfigured -> ChargerDataSourceMode.PERSONAL_COOKIE
            else -> ChargerDataSourceMode.DIRECTORY_ONLY
        }
}
