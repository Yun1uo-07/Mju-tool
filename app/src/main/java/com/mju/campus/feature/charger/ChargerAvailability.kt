package com.mju.campus.feature.charger

import com.mju.campus.data.charger.ChargerCredential
import com.mju.campus.data.charger.ChargerDeviceMeta
import com.mju.campus.data.charger.ChargerLiveStatus
import com.mju.campus.data.charger.ChargerRelaySnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transformLatest

internal const val DIRECT_TTL_MS = 60_000L

internal fun isFresh(stamp: Long, now: Long, ttl: Long): Boolean =
    stamp > 0L && stamp <= now && now - stamp < ttl

/** A full snapshot replaces previous observations, including devices omitted by the new source. */
internal fun ChargerUiState.replaceSnapshot(
    url: String,
    snapshot: ChargerRelaySnapshot,
    directory: List<ChargerDeviceMeta>
): ChargerUiState = copy(
    relayUrl = url,
    relayUpdatedAt = snapshot.updatedAt,
    ttlMillis = snapshot.ttlMillis.coerceIn(0L, ChargerRelaySnapshot.DEFAULT_SNAPSHOT_TTL_MS),
    devices = directory,
    selectedZone = selectedZone.takeIf { zone -> directory.any { it.groupName == zone } }
        ?: directory.firstOrNull()?.groupName.orEmpty(),
    liveMap = snapshot.liveMap,
    lookupDevice = if (url == relayUrl) lookupDevice else null,
    refreshDone = 1,
    refreshTotal = 1,
    rateLimitedHint = snapshot.notice,
    error = null
)

private fun ChargerLiveStatus.withVerifiedPorts(): ChargerLiveStatus {
    if (!online || error != null) return copy(ports = emptyList())
    val validPorts = ports.filter { it.isIdle || it.status.equals("busy", ignoreCase = true) }
    if (validPorts.size != ports.size || ports.distinctBy { it.portNo }.size != ports.size) {
        return copy(ports = emptyList(), error = "端口状态不完整，请以官方页面为准")
    }
    return this
}

internal data class ChargerSession(
    val view: ChargerUiState = ChargerUiState(),
    val credential: ChargerCredential = ChargerCredential()
) {
    fun at(now: Long): ChargerUiState {
        val account = credential.describe(now)
        val canUseAccount = account.isConfigured && !account.expired
        val ttl = if (view.hasRelay) view.ttlMillis else DIRECT_TTL_MS
        val fresh = if (view.hasRelay || canUseAccount) {
            view.liveMap.filterValues { isFresh(it.updatedAt, now, ttl) }
                .mapValues { it.value.withVerifiedPorts() }
        } else emptyMap()
        return view.copy(
            account = account,
            liveMap = fresh,
            outdatedCodes = view.liveMap.keys - fresh.keys,
            balance = if (canUseAccount) view.balance else null,
            bills = if (canUseAccount) view.bills else emptyList(),
            orders = if (canUseAccount) view.orders else emptyList()
        )
    }

    /** Schedule expiry even while the user leaves the page open. No network polling. */
    fun nextCheckMs(now: Long): Long {
        val ttl = if (view.hasRelay) view.ttlMillis else DIRECT_TTL_MS
        var next = 60_000L
        view.liveMap.values.forEach { live ->
            if (isFresh(live.updatedAt, now, ttl)) {
                next = minOf(next, ttl - (now - live.updatedAt))
            }
        }
        val expiresIn = credential.expiresAtSec * 1000L - now
        if (expiresIn > 0L) next = minOf(next, expiresIn)
        return next
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<ChargerSession>.visibleState(now: () -> Long): Flow<ChargerUiState> =
    transformLatest { session ->
        while (true) {
            val time = now()
            emit(session.at(time))
            delay(session.nextCheckMs(time))
        }
    }

data class ChargerGroup(
    val devices: List<ChargerDeviceMeta>,
    val visible: List<ChargerDeviceMeta>,
    val reporting: Int,
    val idle: Int?,
    val total: Int?,
    val outdated: Boolean
)

/** The hub and the list must agree about the difference between zero and unknown. */
fun ChargerUiState.group(favoritesOnly: Boolean = false): ChargerGroup {
    val group = devices.filter {
        if (favoritesOnly) it.logicalCode in favoriteCodes else it.groupName == selectedZone
    }
    val known = group.mapNotNull { liveMap[it.logicalCode] }
        .filter { it.error == null && it.online && it.totalCount > 0 }
    val visible = group.filter {
        !onlyIdle || known.isEmpty() || (liveMap[it.logicalCode]?.idleCount ?: 0) > 0
    }.sortedByDescending { liveMap[it.logicalCode]?.idleCount ?: -1 }
    return ChargerGroup(
        devices = group,
        visible = visible,
        reporting = known.size,
        idle = if (known.isEmpty()) null else known.sumOf { it.idleCount },
        total = if (known.isEmpty()) null else known.sumOf { it.totalCount },
        outdated = group.any { it.logicalCode in outdatedCodes }
    )
}

internal fun ChargerUiState.summary(): ChargerSummary {
    val zone = group()
    return ChargerSummary(
        sourceMode = sourceMode,
        isBound = canQueryLiveStatus,
        selectedZone = selectedZone,
        knownIdleCount = zone.idle,
        knownTotalCount = zone.total,
        balanceText = balance?.overallBalance?.let { "¥$it" },
        isExpired = !hasRelay && account.isConfigured && account.expired,
        outdated = zone.outdated
    )
}
