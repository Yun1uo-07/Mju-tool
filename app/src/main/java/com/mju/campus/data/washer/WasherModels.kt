package com.mju.campus.data.washer

/**
 * 小依洗衣机数据模型（薄客户端：账号/余额/计费全部走小依官方服务端）。
 */
data class WasherConfig(
    val phone: String = "",
    val nickname: String = "",
    val deviceName: String = "",
    val areaCode: String = "",
    val areaName: String = "",
    val lastStatusCode: Int = -1,
    val lastLeftMinutes: Int = 0,
    val lastRemainDays: Int = 0,
    val lastRemainMoney: Double = 0.0,
    val lastCheck: Long = 0L,
    val three: Int = 0
) {
    val isLoggedIn: Boolean get() = phone.isNotBlank()
    val hasDevice: Boolean get() = deviceName.isNotBlank()
}

data class WasherLoginResult(
    val phone: String,
    val token: String,
    val nickname: String = "",
    val areaCode: String = "",
    val areaName: String = ""
)

data class WasherCaptcha(
    val uuid: String,
    val imageBytes: ByteArray
)

/**
 * 单台洗衣机状态快照（来源：TCP CMD05/CMD07 或 HTTP `/api/device/getDevice`）。
 *
 * 注意：
 * - `status` 在服务端既可能是 `"02"` 这类十六进制字符串，也可能是整数 `2`；
 * - 包月剩余天数 [remainDays] 挂在设备上，不在 `Userinfo` 上；
 * - [firmwareVersion] 对应原始 JSON 里的 `freezenTime` 字段。
 */
data class WasherDevice(
    val id: String = "",
    val name: String = "",
    val hardType: Int = 0,
    val type: Int = 0,
    /** 0 = legacy 一代机，1 = CatOne 二代机 */
    val three: Int = 0,
    val online: Boolean = false,
    val statusCode: Int = 0,
    val areaCode: String = "",
    val areaName: String = "",
    val remainDays: Int = 0,
    val borrowMoney: Double = 0.0,
    val freezen: Int = 0,
    val firmwareVersion: String = "",
    val washMode: Int = 0,
    val waterLevel: Int = 0,
    val washStatus: Int = 0,
    val leftMinutes: Int = 0,
    val strongTime: Int = 60,
    val standTime: Int = 41,
    val fastTime: Int = 23,
    val dryerTime: Int = 15
) {
    val isRunning: Boolean get() = statusCode == 2
    val isStandby: Boolean get() = statusCode == 0 || statusCode == 3
    val isCatOne: Boolean get() = three == 1

    val statusText: String get() = statusLabel(statusCode)
    val washStageText: String get() = washStageLabel(washStatus)
    val washModeText: String get() = modeLabel(washMode)

    fun durationMinutes(mode: Int): Int = when (mode) {
        1, 5 -> strongTime
        2, 6 -> standTime
        3, 7 -> fastTime
        4 -> dryerTime
        else -> standTime
    }

    companion object {
        fun statusLabel(code: Int): String = when (code) {
            0 -> "待机空闲"
            1 -> "已开机"
            2 -> "运行中"
            3 -> "洗衣完成"
            4 -> "进水超时"
            5 -> "排水超时"
            6 -> "脱水异常"
            7 -> "门盖未关"
            8 -> "水位异常"
            9 -> "已暂停"
            else -> "状态 $code"
        }

        fun washStageLabel(stage: Int): String = when (stage) {
            0 -> "待机"
            1 -> "浸泡"
            2 -> "洗涤"
            3 -> "漂洗"
            4 -> "脱水"
            5 -> "消毒"
            6 -> "洁桶"
            7 -> "结束"
            else -> "—"
        }

        fun modeLabel(mode: Int): String = when (mode) {
            1 -> "强力洗"
            2 -> "标准洗"
            3 -> "快速洗"
            4 -> "单脱水"
            5 -> "强消毒"
            6 -> "标准消毒"
            7 -> "快消毒"
            8 -> "洁桶"
            else -> "模式 $mode"
        }

        fun levelLabel(level: Int): String = when (level) {
            1 -> "低水位"
            2 -> "中水位"
            3 -> "高水位"
            else -> "水位 $level"
        }
    }
}

/** 余额与套餐信息（来源：HTTP `getUserInfo` + 设备级 `remainDays`）。 */
data class WasherBalance(
    val remainMoney: Double = 0.0,
    val offlineMoney: Double = 0.0,
    val returnMoney: Double = 0.0,
    val cardCounts: Int = 0,
    val card1num: Int = 0,
    val card2num: Int = 0,
    val monthCount: Int = 0,
    val monthMoney: Double = 0.0,
    val isFreeze: Int = 0,
    val nickname: String = "",
    val areaCode: String = "",
    val areaName: String = "",
    val deviceRemainDays: Int = 0,
    val deviceBorrowMoney: Double = 0.0
) {
    /** 账号具备可用额度（月卡 / 次卡 / 钱包余额）。 */
    val hasAvailableCredit: Boolean
        get() = cardCounts > 0 || deviceRemainDays > 0 || monthCount > 0 || remainMoney > 0.0
}

/** 单台机器的只读价格策略（来源：HTTP `getStrategy`）。 */
data class WasherPriceTable(
    val strong: Double = 0.0,
    val standard: Double = 0.0,
    val fast: Double = 0.0,
    val drain: Double = 0.0,
    val clean: Double = 0.0,
    val defaultWash: Int = 2,
    val monthlyTotal: Double = 0.0,
    val monthlyDays: Int = 0,
    val deposit: Double = 0.0
) {
    fun priceOfMode(mode: Int): Double = when (mode) {
        1 -> strong
        2 -> standard
        3 -> fast
        4 -> drain
        5, 8 -> clean
        else -> 0.0
    }
}

/**
 * 历史洗衣记录（来源：HTTP `getOperList2`）。
 *
 * 注意：`defineUseStatus` 是时间戳，真实状态文案在 `defineUseStatusDetail`；
 * `endTime` 为空不代表仍在运行，必须以 [statusText] 为准。
 */
data class WasherRecord(
    val id: Long = 0L,
    val deviceName: String = "",
    val areaName: String = "",
    val useType: String = "",
    val detail: String = "",
    val statusTime: String = "",
    val statusText: String = "",
    val price: Double = 0.0,
    val realPay: Double = 0.0,
    val begTime: String = "",
    val endTime: String = "",
    val payTime: String = "",
    val returnId: String = ""
) {
    val isRunning: Boolean get() = statusText.contains("进行") || statusText.contains("洗衣中")
    val isDone: Boolean get() = statusText.contains("完成")
    val isRefunded: Boolean get() = returnId.isNotBlank()
    val title: String get() = if (detail.isNotBlank()) "$useType · $detail" else useType.ifBlank { "洗衣记录" }
}

/** 蓝牙直连实时上报状态快照。 */
data class WasherBleState(
    val deviceState: Int = -1,
    val washingState: Int = -1,
    val leftMinutes: Int = 0,
    val buttonState: Int = -1,
    val controlState: Int = -1,
    val rawHex: String = ""
) {
    val deviceStateText: String get() = WasherDevice.statusLabel(deviceState)
    val washingStateText: String get() = WasherDevice.washStageLabel(washingState)
}
