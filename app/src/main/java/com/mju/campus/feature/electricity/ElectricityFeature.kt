package com.mju.campus.feature.electricity

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.whq.WhqConfig
import com.mju.campus.data.whq.WhqElecClient
import com.mju.campus.data.whq.WhqReading
import com.mju.campus.data.whq.WhqRoom
import com.mju.campus.data.whq.WhqRoomCatalog
import com.mju.campus.data.whq.resolvedWhqRoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ElectricityFeature(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val whqConfig: StateFlow<WhqConfig> =
        repo.whqConfig.stateIn(scope, SharingStarted.WhileSubscribed(5_000), WhqConfig())

    private val readings = MeterReadings(object : MeterPort {
        override suspend fun selectOrResolve(room: WhqRoom?): WhqRoom? {
            if (room != null) {
                repo.saveWhqRoom(room)
                return room
            }
            return repo.resolvedWhqRoom(app, repo.whqConfig.first())
        }

        override suspend fun read(room: WhqRoom) = withContext(Dispatchers.IO) { WhqElecClient.query(room) }

        override suspend fun saveIfCurrent(room: WhqRoom, reading: WhqReading) =
            repo.saveWhqReading(room, reading.balance, reading.checkedAt)

        override suspend fun days(room: WhqRoom) = withContext(Dispatchers.IO) { WhqElecClient.queryDays(room) }
    }, scope)

    val meter = readings.state
    fun saveWhqRoom(room: WhqRoom) = readings.refresh(room)
    fun refreshWhqBalance() = readings.refresh()

    suspend fun areas() = withContext(Dispatchers.IO) { WhqRoomCatalog.areas(app) }

    suspend fun buildings(area: String) = withContext(Dispatchers.IO) { WhqRoomCatalog.buildings(app, area) }

    suspend fun search(query: String, area: String, building: String) = withContext(Dispatchers.IO) {
        WhqRoomCatalog.search(app, query = query, areaName = area, buildingName = building)
    }

    fun floor(room: WhqRoom) = WhqRoomCatalog.floorOf(room.roomName)

    fun saveWhqSettings(threshold: Double, dailyCheck: Boolean) = scope.launch {
        val prev = repo.whqConfig.first()
        repo.saveWhqSettings(threshold.coerceIn(1.0, 9999.0), dailyCheck)
        if (prev.dailyCheck != dailyCheck) {
            com.mju.campus.sync.ElectricityDailyCheck.rescheduleIfEnabled(app, dailyCheck)
        }
    }
}
