package com.mju.campus.data.whq

import android.content.Context
import com.mju.campus.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Correct legacy room IDs only if no newer room was selected during the catalog lookup. */
internal suspend fun AppRepository.resolvedWhqRoom(context: Context, config: WhqConfig): WhqRoom? {
    if (!config.hasRoom) return null
    val selected = WhqRoom(
        config.areaId, config.areaName, config.buildingId, config.buildingName, config.roomId, config.roomName
    )
    val room = withContext(Dispatchers.IO) {
        WhqRoomCatalog.resolve(
            context, selected.areaId, selected.buildingId, selected.roomId, selected.buildingName, selected.roomName
        )
    } ?: selected
    return if (room == selected || saveWhqRoom(room, expected = selected)) room else null
}
