package com.mju.campus.data.shower

import kotlinx.serialization.Serializable

/** 趣智登录态（敏感，序列化后经 SecureStore AES-GCM 存入 mju_secure）。 */
@Serializable
data class ShowerSession(
    val loginCode: String,
    val userId: Long,
    val accountId: Long,
    val projectId: Long,
    val telephone: String
) {
    val owner: String get() = "$userId:$projectId:$accountId"

    fun isComplete(): Boolean =
        loginCode.isNotBlank() && userId > 0L && accountId > 0L && projectId > 0L

    /** 全局认证参数：telephone 与 telPhone 必须同时传递且值相同（GET/POST 均同）。 */
    fun fields(): Map<String, String> = mapOf(
        "loginCode" to loginCode,
        "userId" to userId.toString(),
        "accountId" to accountId.toString(),
        "projectId" to projectId.toString(),
        "telephone" to telephone,
        "telPhone" to telephone,
        "phoneSystem" to ShowerConstants.PHONE_SYSTEM,
        "version" to ShowerConstants.CLIENT_VERSION
    )

    fun forProject(targetProjectId: Long, targetAccountId: Long): ShowerSession =
        copy(projectId = targetProjectId, accountId = targetAccountId)

    companion object {
        val EMPTY = ShowerSession("", 0L, 0L, 0L, "")
    }
}

/**
 * 用户主动勾选「记住密码」后经 SecureStore AES-GCM 加密保存在本机的趣智账号凭据。
 * 仅用于 `loginCode` 过期或被挤下线后在登录卡片预填实现一键重登，绝不用于后台静默自动重登。
 */
@Serializable
data class SavedShowerPassword(
    val telephone: String = "",
    val password: String = ""
) {
    fun isValid(): Boolean = telephone.length == 11 && password.isNotEmpty()
}

data class ShowerProjectAccount(
    val userId: Long,
    val projectId: Long,
    val accountId: Long
)

data class ShowerAccountSnapshot(
    val name: String,
    val studentNo: String,
    val telephone: String,
    val projectId: Long,
    val projectName: String,
    val walletBalance: Money?,
    val walletGiven: Money?,
    val campusBalance: Money?,
    val campusSigned: Boolean,
    val updatedAtMillis: Long
) {
    /** 真实余额优先级：一卡通（已签约）优先，其次趣智钱包。 */
    val primaryBalance: Money? get() = campusBalance ?: walletBalance
    val primaryBalanceLabel: String
        get() = when {
            campusBalance != null -> "一卡通余额"
            walletBalance != null -> "趣智钱包余额"
            else -> "账户余额"
        }
}

data class ShowerDevice(
    val deviceId: Long,
    val snCode: String,
    val macAddress: String,
    val realMac: String?,
    val rawName: String,
    val bigTypeId: Int,
    val smallTypeId: Int,
    val projectId: Long,
    val projectName: String?,
    val withhold: Money,
    val online: Boolean,
    val feeDescription: String?,
    val isBleHint: Boolean,
    val disableTip: String?
) {
    val displayName: String get() = formatShowerDeviceName(rawName)

    /** 判断是否应走蓝牙直连：服务端标记 isBle 或用户显式指定。 */
    fun shouldUseBle(manualBleSnCodes: Collection<String>): Boolean =
        isBleHint || snCode in manualBleSnCodes

    fun toSaved(forceBle: Boolean = false): SavedShowerDevice = SavedShowerDevice(
        snCode = snCode,
        mac = macAddress,
        realMac = realMac.orEmpty(),
        name = displayName,
        deviceId = deviceId,
        projectId = projectId,
        bigTypeId = bigTypeId,
        smallTypeId = smallTypeId,
        withholdYuan = withhold.yuan.toDouble(),
        feeDescription = feeDescription.orEmpty(),
        isBle = forceBle || isBleHint
    )
}

data class NearbyShowerDevice(
    val broadcastName: String,
    val mac: String,
    val rssi: Int,
    val device: ShowerDevice? = null,
    val resolving: Boolean = false
) {
    val signalLabel: String
        get() = when {
            rssi >= -65 -> "强"
            rssi >= -80 -> "中"
            else -> "弱"
        }
}

data class DownRateStatus(
    val orderNo: String?,
    val preDeduct: Money,
    val state: Int,
    val result: Int,
    val autoCloseSeconds: Int?,
    val consumeDate: String?
)

data class UsingOrderStatus(
    val orderNo: String?,
    val state: Int,
    val snCode: String?,
    val isOwner: Boolean?,
    val preDeduct: Money
)

data class ConsumeSettlement(
    val orderNo: String,
    val cost: Money,
    val preDeduct: Money,
    val preDeductAfter: Money,
    val fromBillFallback: Boolean = false
) {
    /**
     * 服务端 `/order/consumeOrder/result/query` 是否仍处于「消费为 0、预扣全额未退」的未结算态（同步 linyu v3.2.2 #24）。
     * 当 4G 水表连续用水 10~15 分钟 `queryUsing` 在线态缓存提前过期回空时，凭此特征可避免误判为自动关闭。
     */
    val isUnsettledPreDeduct: Boolean
        get() = cost.milli == 0L && preDeduct.milli > 0L && preDeductAfter.milli == preDeduct.milli
}

data class BleRatePackage(
    val downDataHex: String,
    val consumeDate: String,
    val orderNo: String
)

data class BleUploadResult(
    val clData: String?,
    val upMoneyLi: Long?
)

/**
 * 洗浴全生命周期状态机（4G 云端与 BLE 蓝牙直连统一视图）。
 */
sealed interface ShowerUsageState {
    data object Idle : ShowerUsageState

    data class Opening(
        val snCode: String,
        val deviceName: String,
        val isBle: Boolean,
        val stepText: String = "正在开启热水…"
    ) : ShowerUsageState

    data class Running(
        val snCode: String,
        val orderNo: String,
        val deviceName: String,
        val isBle: Boolean,
        val preDeduct: Money,
        val feeDescription: String?,
        val autoCloseSeconds: Int?,
        val startedAtMillis: Long
    ) : ShowerUsageState {
        fun elapsedSeconds(nowMillis: Long = System.currentTimeMillis()): Long =
            ((nowMillis - startedAtMillis) / 1000L).coerceAtLeast(0L)
    }

    data class Closing(
        val snCode: String,
        val orderNo: String,
        val deviceName: String,
        val isBle: Boolean,
        val stepText: String = "正在关闭并复核设备状态…"
    ) : ShowerUsageState

    data class Settling(
        val snCode: String,
        val orderNo: String,
        val deviceName: String
    ) : ShowerUsageState

    data class Settled(
        val snCode: String,
        val orderNo: String,
        val deviceName: String,
        val durationSeconds: Long,
        val cost: Money?,
        val note: String? = null
    ) : ShowerUsageState

    /**
     * 不确定态：指令可能已下发但未能确认最终状态。
     * 严禁盲目重发开阀，只提供「刷新核对」或「重试关阀」。
     */
    data class Uncertain(
        val snCode: String,
        val deviceName: String,
        val reason: String,
        val lastOrderNo: String?,
        val isBle: Boolean,
        val canRetryClose: Boolean
    ) : ShowerUsageState

    data class Failed(
        val snCode: String,
        val deviceName: String,
        val reason: String,
        val canOfferBleFallback: Boolean = false
    ) : ShowerUsageState
}

/** 清理设备名里的冗长前缀（如「淋浴热水-」「热水器-」），保留楼栋房间辨识度。 */
fun formatShowerDeviceName(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "未命名设备"
    return trimmed
        .removePrefix("淋浴热水-")
        .removePrefix("热水器-")
        .removePrefix("热水表-")
        .removePrefix("热水-")
        .trim()
        .ifEmpty { trimmed }
}
