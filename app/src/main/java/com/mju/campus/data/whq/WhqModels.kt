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
 * 固定的宿舍电费配置与低电量提醒设置。
 *
 * `getelec` / `getelecday` 接口已实测免登录、免 Cookie、免微信 UA，
 * 只需保存三级房间 ID 即可直接查询余额与近 30 天用量。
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
    val lastNotifiedAt: Long = 0L
) {
    fun matches(room: WhqRoom): Boolean = hasRoom &&
        areaId == room.areaId && buildingId == room.buildingId && roomId == room.roomId

    val hasRoom: Boolean get() = roomId.isNotBlank()
    val roomLabel: String
        get() = if (hasRoom) "$buildingName $roomName" else "未设置宿舍"
    val roomPath: String
        get() = if (hasRoom) "$areaName/$buildingName/$roomName" else ""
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
