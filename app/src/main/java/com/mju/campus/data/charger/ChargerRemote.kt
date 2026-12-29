package com.mju.campus.data.charger

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal interface ChargerRemote {
    suspend fun snapshot(source: String): ChargerRelaySnapshot
    suspend fun status(credential: ChargerCredential, code: String): ChargerLiveStatus
    suspend fun discover(credential: ChargerCredential, code: String): Pair<ChargerDeviceMeta, ChargerLiveStatus>
    suspend fun balance(credential: ChargerCredential): ChargerBalance
    suspend fun records(credential: ChargerCredential, via: ChargerBillVia): ChargerHistory
    suspend fun updateRelay(url: String, secret: String, token: String): String
}

internal data class ChargerHistory(
    val balance: ChargerBalance,
    val bills: List<ChargerBillItem>,
    val orders: List<ChargerOrderItem>
)

internal class NetworkChargerRemote(private val api: ChargerApi = ChargerApi()) : ChargerRemote {
    override suspend fun snapshot(source: String) = withContext(Dispatchers.IO) {
        api.fetchRelaySnapshot(source)
    }

    override suspend fun status(credential: ChargerCredential, code: String) =
        withContext(Dispatchers.IO) { api.refreshPortStatus(credential, code) }

    override suspend fun discover(credential: ChargerCredential, code: String) =
        withContext(Dispatchers.IO) { api.fetchEquipmentPara(credential, code) }

    override suspend fun balance(credential: ChargerCredential) =
        withContext(Dispatchers.IO) { api.fetchBalance(credential) }

    override suspend fun records(credential: ChargerCredential, via: ChargerBillVia) =
        withContext(Dispatchers.IO) {
            val balance = api.fetchBalance(credential)
            delay(350)
            val bills = api.fetchBillList(credential, via = via)
            delay(350)
            ChargerHistory(balance, bills, api.fetchChargeRecords(credential))
        }

    override suspend fun updateRelay(url: String, secret: String, token: String) =
        withContext(Dispatchers.IO) { api.updateRelayAdminToken(url, secret, token) }
}
