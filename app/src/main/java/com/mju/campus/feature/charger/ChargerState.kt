package com.mju.campus.feature.charger

import com.mju.campus.data.charger.*

/** Only metadata crosses into the presentation layer. */
data class ChargerAccount(
    val isConfigured: Boolean = false,
    val expired: Boolean = false,
    val modeLabel: String = "",
    val remainingDays: Long? = null
)

internal fun ChargerCredential.describe(nowMs: Long) = ChargerAccount(
    isConfigured, isExpired(nowMs / 1000), modeLabel, remainingDays(nowMs / 1000)
)

fun previewChargerAccount(input: String): Result<ChargerAccount> =
    ChargerCredentialParser.parse(input).map { it.describe(System.currentTimeMillis()) }

data class ChargerSummary(
    val sourceMode: ChargerDataSourceMode = ChargerDataSourceMode.DIRECTORY_ONLY,
    val isBound: Boolean = false,
    val selectedZone: String = ChargerCatalog.DEFAULT_ZONE,
    val knownIdleCount: Int? = null,
    val knownTotalCount: Int? = null,
    val balanceText: String? = null,
    val isExpired: Boolean = false,
    val outdated: Boolean = false
)

/** 充电桩模块全量 UI 状态 */
data class ChargerUiState(
    val account: ChargerAccount = ChargerAccount(),
    val outdatedCodes: Set<String> = emptySet(),
    val ttlMillis: Long = ChargerRelaySnapshot.DEFAULT_SNAPSHOT_TTL_MS,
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
    val lookupDevice: ChargerDeviceMeta? = null,
    // 只读余额与账单流水
    val balance: ChargerBalance? = null,
    val balanceLoading: Boolean = false,
    val billVia: ChargerBillVia = ChargerBillVia.ALL,
    val bills: List<ChargerBillItem> = emptyList(),
    val orders: List<ChargerOrderItem> = emptyList(),
    val recordsLoading: Boolean = false,
    val recordsError: String? = null
) {
    // Details always use the same filtered sample as the list, even if the sheet stays open.
    val lookupResult: Pair<ChargerDeviceMeta, ChargerLiveStatus>?
        get() = lookupDevice?.let { it to (liveMap[it.logicalCode] ?: ChargerLiveStatus(it.logicalCode)) }
    val zones: List<String>
        get() = devices.map { it.groupName.ifBlank { "其他片区" } }.distinct()

    val hasRelay: Boolean
        get() = relayUrl.isNotBlank()

    val canQueryLiveStatus: Boolean
        get() = hasRelay || (account.isConfigured && !account.expired)

    val sourceMode: ChargerDataSourceMode
        get() = when {
            hasRelay -> ChargerDataSourceMode.RELAY_API
            account.isConfigured -> ChargerDataSourceMode.PERSONAL_COOKIE
            else -> ChargerDataSourceMode.DIRECTORY_ONLY
        }
}
