package com.mju.campus.data.shower

import kotlinx.serialization.Serializable

/** 趣智校园全局常量与业务错误码。 */
object ShowerConstants {
    const val BASE_URL = "https://v3-api.china-qzxy.cn"
    const val PHONE_SYSTEM = "android"
    const val CLIENT_VERSION = "6.5.28"

    /**
     * 服务端自 2026-12 起拦截旧版蓝牙三接口的 `phoneSystem=android` 请求，
     * 仅对 iOS 高版本放行（不参与蓝牙 MD5 签名，其他 4G/登录/余额接口保持不变；同步 linyu v3.2.2）。
     */
    const val BLE_COMPAT_PHONE_SYSTEM = "ios"
    const val BLE_COMPAT_VERSION = "6.5.34"

    /** 服务端节流：请求最小间隔，避免高频触发阿里云盾 */
    const val MIN_REQUEST_INTERVAL_MS = 1_200L

    /** 4G 开阀后轮询 downRateResult */
    const val OPEN_POLL_INTERVAL_MS = 900L
    const val OPEN_POLL_MAX_TRIES = 12

    /** 4G 关阀后轮询 queryUsing 复核 */
    const val CLOSE_VERIFY_TRIES = 9
    const val CLOSE_VERIFY_INTERVAL_MS = 1_000L

    /** 洗浴中使用中状态轮询间隔 */
    const val USING_POLL_INTERVAL_MS = 4_500L

    /** 前台主动挤号心跳间隔 */
    const val KICK_HEARTBEAT_INTERVAL_MS = 25_000L

    /** 蓝牙附近扫描默认时长 */
    const val BLE_SCAN_TIMEOUT_MS = 5_000L

    /** 设备信息缓存 TTL */
    const val DEVICE_CACHE_TTL_MS = 60_000L

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 11; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.178 Mobile Safari/537.36 " +
            "MicroMessenger/8.0.65.2960 WeChat/arm64 MiniProgramEnv/android"

    const val CONFIG_KEYS =
        "module_list,advertise_type,question_list,service_phone_list," +
            "banner_list_wechat,activity_list_wechat"
}

object ShowerErrorCode {
    const val OK = 0
    const val PARAM_INVALID = 1
    const val NETWORK_SLOW = 1
    const val METHOD_WRONG = 5
    const val SESSION_EXPIRED = 8
    const val BAD_PASSWORD = 12
    const val ACCOUNT_LOCKED = 13
    const val SMS_EXPIRED = 29
    const val PHONE_TAKEN = 39
    const val SIGN_BAD = 170
    const val DEVICE_OFFLINE = 306
    const val DEVICE_BUSY = 307
    const val DEVICE_NOT_FOUND = 519
}

/** 常用/上次使用设备持久化记录（非敏感，存主 DataStore）。 */
@Serializable
data class SavedShowerDevice(
    val snCode: String,
    val mac: String,
    val realMac: String = "",
    val name: String,
    val deviceId: Long = 0L,
    val projectId: Long = 0L,
    val bigTypeId: Int = 0,
    val smallTypeId: Int = 0,
    val withholdYuan: Double = 0.0,
    val feeDescription: String = "",
    val isBle: Boolean = false
)

/** 正在进行的洗浴订单持久化快照，防进程被杀后忘关水。 */
@Serializable
data class ActiveShowerOrder(
    val snCode: String,
    val orderNo: String,
    val deviceName: String,
    val mac: String = "",
    val startedAtMillis: Long,
    val preDeductLi: Long = 0L,
    val feeDescription: String = "",
    val autoCloseSeconds: Int? = null,
    val isBle: Boolean = false,
    val bleConnectMac: String = "",
    val bleProtocolType: String = "",
    val bleRandomNumber: String = "",
    val bleConsumeDate: String = "",
    val projectId: Long = 0L,
    val accountId: Long = 0L,
    val authOwner: String = ""
)

/**
 * 蓝牙水表写入 0x21 费率包**之前**落盘的待确认线索。
 * 若写入时断连或进程被杀，下次进入先核对设备状态与原订单，避免重复开阀或预扣资金挂死。
 */
@Serializable
data class PendingBleOpen(
    val snCode: String,
    val deviceName: String,
    val connectMac: String,
    val protocolType: String,
    val randomNumber: String,
    val consumeDate: String,
    val orderNo: String,
    val projectId: Long,
    val accountId: Long,
    val authOwner: String,
    val startedAtMillis: Long
)

/** 洗浴模块本地非敏感配置与界面快照（不含 loginCode 凭据）。 */
@Serializable
data class ShowerConfig(
    val isBound: Boolean = false,
    val telephone: String = "",
    val userName: String = "",
    val studentNo: String = "",
    val projectId: Long = 0L,
    val projectName: String = "",
    /** 最近一次拿到的真实余额（厘）：优先一卡通，其次趣智钱包 */
    val lastBalanceLi: Long? = null,
    /** "campus" 或 "wallet" */
    val lastBalanceSource: String = "",
    val lastWalletLi: Long? = null,
    val lastCampusLi: Long? = null,
    val campusSigned: Boolean = false,
    val lastBalanceUpdateMs: Long = 0L,
    val lastDevice: SavedShowerDevice? = null,
    val favorites: List<SavedShowerDevice> = emptyList(),
    /** 用户手动标记为蓝牙直连表的 snCode 集合（服务端漏发 isBle 时的显式兜底） */
    val manualBleSnCodes: List<String> = emptyList(),
    val keepScreenOn: Boolean = false,
    val activeOrder: ActiveShowerOrder? = null,
    val pendingBleOpen: PendingBleOpen? = null
) {
    val displayBalanceText: String?
        get() = lastBalanceLi?.let { Money.fromLi(it).withSymbol() }
}
