package com.mju.campus.data.whq

/** 微后勤房间树里的一间房。 */
data class WhqRoom(
    val areaId: String,
    val areaName: String,
    val buildingId: String,
    val buildingName: String,
    val roomId: String,
    val roomName: String
) {
    /** 「1区1 101」这种短名，适合列表显示 */
    val label: String get() = "$buildingName $roomName"

    /** 「1区/1区1/101」这种完整路径，适合写设置 */
    val path: String get() = "$areaName/$buildingName/$roomName"
}

/**
 * 固定的电费房间与提醒设置。
 *
 * 只保存“一间宿舍”：用户明确说过需求是固定宿舍、每天查一次、低于阈值播报，
 * 不做多房间管理。Cookie 是密文（见 [com.mju.campus.data.SecurePrefsStore]）。
 */
data class WhqConfig(
    val areaId: String = "",
    val areaName: String = "",
    val buildingId: String = "",
    val buildingName: String = "",
    val roomId: String = "",
    val roomName: String = "",
    val threshold: Double = 20.0,
    val dailyCheck: Boolean = false,
    val lastBalance: Double? = null,
    val lastCheck: Long = 0L,
    val lastNotifiedAt: Long = 0L,
    val cookieEnc: String = "",
    /** 上次查询被判为「会话过期」；导入新 Cookie 时清零。 */
    val sessionExpired: Boolean = false
) {
    val hasRoom: Boolean get() = roomId.isNotBlank()
    val roomLabel: String
        get() = if (hasRoom) "$buildingName $roomName" else "未设置宿舍"
    val roomPath: String
        get() = if (hasRoom) "$areaName/$buildingName/$roomName" else ""
    val hasCookie: Boolean get() = cookieEnc.isNotBlank()
}

/** 一次余额读数。 */
data class WhqReading(
    val balance: Double,
    val raw: String,
    val checkedAt: Long = System.currentTimeMillis()
)

/** 最近一天的用量。 */
data class WhqDayUsage(
    val date: String,
    val kwh: Double
)

/** 电费页的一次查询状态。 */
sealed interface WhqQueryState {
    data object Idle : WhqQueryState
    data object Loading : WhqQueryState
    data class Success(val reading: WhqReading) : WhqQueryState
    data class Error(val message: String) : WhqQueryState
}

/** 会话失效（页面被 302 到微信 OAuth）时抛这个，界面好给明确提示。 */
class WhqSessionExpiredException : Exception("微信会话已过期，请在微信重新打开电费页后更新 PHPSESSID")
