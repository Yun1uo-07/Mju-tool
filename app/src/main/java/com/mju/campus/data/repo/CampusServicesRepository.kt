package com.mju.campus.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.mju.campus.data.SecurePrefsStore
import com.mju.campus.data.SecureStore
import com.mju.campus.data.leshuang.LeshuangConfig
import com.mju.campus.data.shower.ShowerConfig
import com.mju.campus.data.washer.WasherBalance
import com.mju.campus.data.washer.WasherConfig
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherLoginResult
import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterSource
import com.mju.campus.data.water.WaterUser
import com.mju.campus.data.whq.WhqConfig
import com.mju.campus.data.whq.WhqRoom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

/** 校园生活服务配置与加密凭据存储（电费、直饮水、洗衣机、洗浴、取件、预约、充电桩、通行码）。 */
internal class CampusServicesRepository(
    private val store: DataStore<Preferences>,
    private val secure: SecurePrefsStore
) {
    private val json = RepoJson.instance

    val whqConfig: Flow<WhqConfig> = store.data.map { p ->
        WhqConfig(
            areaId = p[RepoKeys.WHQ_AREA_ID] ?: "",
            areaName = p[RepoKeys.WHQ_AREA_NAME] ?: "",
            buildingId = p[RepoKeys.WHQ_BUILDING_ID] ?: "",
            buildingName = p[RepoKeys.WHQ_BUILDING_NAME] ?: "",
            roomId = p[RepoKeys.WHQ_ROOM_ID] ?: "",
            roomName = p[RepoKeys.WHQ_ROOM_NAME] ?: "",
            threshold = p[RepoKeys.WHQ_THRESHOLD]?.toDoubleOrNull() ?: 20.0,
            dailyCheck = p[RepoKeys.WHQ_DAILY_CHECK] ?: false,
            lastBalance = p[RepoKeys.WHQ_LAST_BALANCE]?.toDoubleOrNull(),
            lastCheck = p[RepoKeys.WHQ_LAST_CHECK] ?: 0L,
            lastNotifiedAt = p[RepoKeys.WHQ_LAST_NOTIFIED] ?: 0L
        )
    }

    val waterConfig: Flow<WaterConfig> = store.data.map { p ->
        WaterConfig(
            userId = p[RepoKeys.WATER_USER_ID] ?: 0,
            uid = p[RepoKeys.WATER_UID] ?: 0,
            name = p[RepoKeys.WATER_NAME] ?: "",
            mobile = p[RepoKeys.WATER_MOBILE] ?: "",
            school = p[RepoKeys.WATER_SCHOOL] ?: "",
            lastBalance = p[RepoKeys.WATER_LAST_BALANCE]?.toDoubleOrNull(),
            lastCheck = p[RepoKeys.WATER_LAST_CHECK] ?: 0L,
            membersOnly = p[RepoKeys.WATER_MEMBERS_ONLY] ?: false
        )
    }

    val washerConfig: Flow<WasherConfig> = store.data.map { p ->
        WasherConfig(
            phone = p[RepoKeys.XY_PHONE] ?: "",
            nickname = p[RepoKeys.XY_NICKNAME] ?: "",
            deviceName = p[RepoKeys.XY_DEVICE_NAME] ?: "",
            areaCode = p[RepoKeys.XY_AREA_CODE] ?: "",
            areaName = p[RepoKeys.XY_AREA_NAME] ?: "",
            lastStatusCode = p[RepoKeys.XY_LAST_STATUS] ?: -1,
            lastLeftMinutes = p[RepoKeys.XY_LAST_LEFT_MIN] ?: 0,
            lastRemainDays = p[RepoKeys.XY_LAST_REMAIN_DAYS] ?: 0,
            lastRemainMoney = p[RepoKeys.XY_LAST_REMAIN_MONEY]?.toDoubleOrNull() ?: 0.0,
            lastCheck = p[RepoKeys.XY_LAST_CHECK] ?: 0L,
            three = p[RepoKeys.XY_THREE] ?: 0
        )
    }

    val washerTokenEnc: Flow<String> = secure.xyTokenEnc

    val showerConfig: Flow<ShowerConfig> = store.data.map { p ->
        p[RepoKeys.SHOWER_CONFIG_JSON]?.let {
            runCatching { json.decodeFromString<ShowerConfig>(it) }.getOrNull()
        } ?: ShowerConfig()
    }

    val qzxySessionEnc: Flow<String> = secure.qzxySessionEnc
    val qzxySavedPwdEnc: Flow<String> = secure.qzxySavedPwdEnc

    val leshuangConfig: Flow<LeshuangConfig> = store.data.map { p ->
        p[RepoKeys.LESHUANG_CONFIG_JSON]?.let {
            runCatching { json.decodeFromString<LeshuangConfig>(it) }.getOrNull()
        } ?: LeshuangConfig()
    }

    val leshuangCredEnc: Flow<String> = secure.leshuangCredEnc

    val washerPlatform: Flow<String> = store.data.map { p ->
        p[RepoKeys.WASHER_PLATFORM] ?: "xiaoyi"
    }

    val pickupCredsEnc: Flow<String> = secure.pickupCredsEnc
    val reserveAuthEnc: Flow<String> = secure.reserveAuthEnc
    val chargerAuthEnc: Flow<String> = secure.chargerAuthEnc
    val passCodeAuthEnc: Flow<String> = secure.passCodeAuthEnc

    private fun Preferences.isSelectedRoom(room: WhqRoom): Boolean =
        this[RepoKeys.WHQ_AREA_ID] == room.areaId &&
            this[RepoKeys.WHQ_BUILDING_ID] == room.buildingId &&
            this[RepoKeys.WHQ_ROOM_ID] == room.roomId

    suspend fun saveWhqRoom(room: WhqRoom, expected: WhqRoom? = null): Boolean {
        var saved = false
        store.edit { p ->
            if (expected != null && !p.isSelectedRoom(expected)) return@edit
            if (!p.isSelectedRoom(room)) {
                p.remove(RepoKeys.WHQ_LAST_BALANCE)
                p.remove(RepoKeys.WHQ_LAST_CHECK)
                p.remove(RepoKeys.WHQ_LAST_NOTIFIED)
            }
            p[RepoKeys.WHQ_AREA_ID] = room.areaId
            p[RepoKeys.WHQ_AREA_NAME] = room.areaName
            p[RepoKeys.WHQ_BUILDING_ID] = room.buildingId
            p[RepoKeys.WHQ_BUILDING_NAME] = room.buildingName
            p[RepoKeys.WHQ_ROOM_ID] = room.roomId
            p[RepoKeys.WHQ_ROOM_NAME] = room.roomName
            saved = true
        }
        return saved
    }

    suspend fun saveWhqSettings(threshold: Double, dailyCheck: Boolean) {
        store.edit { p ->
            p[RepoKeys.WHQ_THRESHOLD] = threshold.toString()
            p[RepoKeys.WHQ_DAILY_CHECK] = dailyCheck
        }
    }

    suspend fun saveWhqReading(
        room: WhqRoom,
        balance: Double,
        checkedAt: Long,
        daily: Boolean = false
    ): Boolean {
        var saved = false
        store.edit { p ->
            if (!p.isSelectedRoom(room) || (p[RepoKeys.WHQ_LAST_CHECK] ?: 0) > checkedAt) return@edit
            if (daily && p[RepoKeys.WHQ_DAILY_CHECK] != true) return@edit
            p[RepoKeys.WHQ_LAST_BALANCE] = balance.toString()
            p[RepoKeys.WHQ_LAST_CHECK] = checkedAt
            saved = true
        }
        return saved
    }

    suspend fun markWhqNotified(room: WhqRoom, now: Long) {
        store.edit { p ->
            if (p.isSelectedRoom(room)) p[RepoKeys.WHQ_LAST_NOTIFIED] = now
        }
    }

    suspend fun saveBoundWaterAccount(user: WaterUser, checkedAt: Long = System.currentTimeMillis()) {
        store.edit { p ->
            p[RepoKeys.WATER_USER_ID] = user.id
            p[RepoKeys.WATER_UID] = user.lookupUid
            p[RepoKeys.WATER_NAME] = user.name.orEmpty()
            p[RepoKeys.WATER_MOBILE] = user.mobile.orEmpty()
            p[RepoKeys.WATER_SCHOOL] = user.school.orEmpty()
            user.balance?.let { p[RepoKeys.WATER_LAST_BALANCE] = it.toString() }
            p[RepoKeys.WATER_LAST_CHECK] = checkedAt
            p[RepoKeys.WATER_MEMBERS_ONLY] = user.source == WaterSource.MEMBERS
        }
    }

    suspend fun clearBoundWaterAccount() {
        store.edit { p ->
            p.remove(RepoKeys.WATER_USER_ID)
            p.remove(RepoKeys.WATER_UID)
            p.remove(RepoKeys.WATER_NAME)
            p.remove(RepoKeys.WATER_MOBILE)
            p.remove(RepoKeys.WATER_SCHOOL)
            p.remove(RepoKeys.WATER_LAST_BALANCE)
            p.remove(RepoKeys.WATER_LAST_CHECK)
            p.remove(RepoKeys.WATER_MEMBERS_ONLY)
        }
    }

    suspend fun saveWasherSession(result: WasherLoginResult) {
        val enc = runCatching { SecureStore.encrypt(result.token) }.getOrDefault("")
        secure.saveXyToken(enc)
        store.edit { p ->
            p[RepoKeys.XY_PHONE] = result.phone
            if (result.nickname.isNotBlank()) p[RepoKeys.XY_NICKNAME] = result.nickname
            if (result.areaCode.isNotBlank()) p[RepoKeys.XY_AREA_CODE] = result.areaCode
            if (result.areaName.isNotBlank()) p[RepoKeys.XY_AREA_NAME] = result.areaName
        }
    }

    suspend fun updateWasherSnapshot(
        device: WasherDevice?,
        balance: WasherBalance?,
        checkedAt: Long = System.currentTimeMillis()
    ) {
        store.edit { p ->
            if (device != null) {
                if (device.name.isNotBlank()) p[RepoKeys.XY_DEVICE_NAME] = device.name
                if (device.areaCode.isNotBlank()) p[RepoKeys.XY_AREA_CODE] = device.areaCode
                if (device.areaName.isNotBlank()) p[RepoKeys.XY_AREA_NAME] = device.areaName
                p[RepoKeys.XY_LAST_STATUS] = device.statusCode
                p[RepoKeys.XY_LAST_LEFT_MIN] = device.leftMinutes
                p[RepoKeys.XY_LAST_REMAIN_DAYS] = device.remainDays
                p[RepoKeys.XY_THREE] = device.three
            }
            if (balance != null) {
                if (balance.nickname.isNotBlank()) p[RepoKeys.XY_NICKNAME] = balance.nickname
                if (balance.areaCode.isNotBlank()) p[RepoKeys.XY_AREA_CODE] = balance.areaCode
                if (balance.areaName.isNotBlank()) p[RepoKeys.XY_AREA_NAME] = balance.areaName
                p[RepoKeys.XY_LAST_REMAIN_MONEY] = balance.remainMoney.toString()
                if (balance.deviceRemainDays > 0) p[RepoKeys.XY_LAST_REMAIN_DAYS] = balance.deviceRemainDays
            }
            p[RepoKeys.XY_LAST_CHECK] = checkedAt
        }
    }

    suspend fun clearWasherSession() {
        secure.saveXyToken("")
        store.edit { p ->
            p.remove(RepoKeys.XY_PHONE)
            p.remove(RepoKeys.XY_NICKNAME)
            p.remove(RepoKeys.XY_DEVICE_NAME)
            p.remove(RepoKeys.XY_AREA_CODE)
            p.remove(RepoKeys.XY_AREA_NAME)
            p.remove(RepoKeys.XY_LAST_STATUS)
            p.remove(RepoKeys.XY_LAST_LEFT_MIN)
            p.remove(RepoKeys.XY_LAST_REMAIN_DAYS)
            p.remove(RepoKeys.XY_LAST_REMAIN_MONEY)
            p.remove(RepoKeys.XY_LAST_CHECK)
            p.remove(RepoKeys.XY_THREE)
        }
    }

    suspend fun saveQzxySessionEnc(enc: String) {
        secure.saveQzxySession(enc)
    }

    suspend fun saveQzxySavedPwdEnc(enc: String) {
        secure.saveQzxySavedPwd(enc)
    }

    suspend fun updateShowerConfig(transform: (ShowerConfig) -> ShowerConfig) {
        store.edit { p ->
            val current = p[RepoKeys.SHOWER_CONFIG_JSON]?.let {
                runCatching { json.decodeFromString<ShowerConfig>(it) }.getOrNull()
            } ?: ShowerConfig()
            p[RepoKeys.SHOWER_CONFIG_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun clearShowerLocalData() {
        secure.saveQzxySession("")
        secure.saveQzxySavedPwd("")
        store.edit { p -> p.remove(RepoKeys.SHOWER_CONFIG_JSON) }
    }

    suspend fun saveLeshuangCredEnc(enc: String) {
        secure.saveLeshuangCred(enc)
    }

    suspend fun updateLeshuangConfig(transform: (LeshuangConfig) -> LeshuangConfig) {
        store.edit { p ->
            val current = p[RepoKeys.LESHUANG_CONFIG_JSON]?.let {
                runCatching { json.decodeFromString<LeshuangConfig>(it) }.getOrNull()
            } ?: LeshuangConfig()
            p[RepoKeys.LESHUANG_CONFIG_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun clearLeshuangLocalData() {
        secure.saveLeshuangCred("")
        store.edit { p -> p.remove(RepoKeys.LESHUANG_CONFIG_JSON) }
    }

    suspend fun savePickupCredsEnc(enc: String) = secure.savePickupCreds(enc)
    suspend fun saveReserveAuthEnc(enc: String) = secure.saveReserveAuth(enc)
    suspend fun saveChargerAuthEnc(enc: String) = secure.saveChargerAuth(enc)
    suspend fun savePassCodeAuthEnc(enc: String) = secure.savePassCodeAuth(enc)

    suspend fun saveWasherPlatform(platform: String) {
        store.edit { p -> p[RepoKeys.WASHER_PLATFORM] = platform }
    }
}
