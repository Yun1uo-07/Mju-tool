package com.mju.campus.data.charger

import android.content.Context
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal data class ChargerSettings(
    val credential: ChargerCredential = ChargerCredential(),
    val relay: String = ChargerCatalog.DEFAULT_RELAY_URL,
    val autoSnapshot: Boolean = true,
    val favorites: Set<String> = emptySet(),
    val zone: String = ChargerCatalog.DEFAULT_ZONE,
    val custom: List<ChargerDeviceMeta> = emptyList()
)

internal interface ChargerStore {
    suspend fun load(): ChargerSettings
    suspend fun saveCredential(value: ChargerCredential)
    fun saveRelay(url: String)
    fun saveZone(zone: String)
    fun saveFavorites(codes: Set<String>)
    fun saveCustom(devices: List<ChargerDeviceMeta>)
}

/** Keep the v0.21.7 preference names and the existing encrypted DataStore entry. */
internal class LocalChargerStore(context: Context, private val repo: AppRepository) : ChargerStore {
    private val prefs = context.applicationContext.getSharedPreferences("mju_charger_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val deviceList = ListSerializer(ChargerDeviceMeta.serializer())

    override suspend fun load(): ChargerSettings = withContext(Dispatchers.IO) {
        val credential = try {
            val encrypted = repo.chargerAuthEnc.first()
            if (encrypted.isBlank()) ChargerCredential()
            else json.decodeFromString(ChargerCredential.serializer(), SecureStore.decrypt(encrypted))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ChargerCredential()
        }
        val custom = runCatching {
            json.decodeFromString(deviceList, prefs.getString(KEY_CUSTOM_DEVICES, null) ?: "[]")
        }.getOrDefault(emptyList())
        ChargerSettings(
            credential = credential,
            relay = prefs.getString(KEY_RELAY_URL, null)?.takeIf(String::isNotBlank)
                ?: ChargerCatalog.DEFAULT_RELAY_URL,
            autoSnapshot = !prefs.getBoolean(KEY_AUTO_SNAPSHOT_DISABLED, false),
            favorites = prefs.getStringSet(KEY_FAVORITES, null).orEmpty().toSet(),
            zone = prefs.getString(KEY_SELECTED_ZONE, null) ?: ChargerCatalog.DEFAULT_ZONE,
            custom = custom
        )
    }

    override suspend fun saveCredential(value: ChargerCredential) = withContext(Dispatchers.IO) {
        val encoded = if (value.isConfigured) {
            SecureStore.encrypt(json.encodeToString(ChargerCredential.serializer(), value))
                .also { check(it.isNotBlank()) { "无法在本机安全保存凭证" } }
        } else ""
        repo.saveChargerAuthEnc(encoded)
        Unit
    }

    override fun saveRelay(url: String) {
        prefs.edit()
            .putString(KEY_RELAY_URL, url.takeIf(String::isNotBlank))
            .putBoolean(KEY_AUTO_SNAPSHOT_DISABLED, url.isBlank())
            .apply()
    }

    override fun saveZone(zone: String) = prefs.edit().putString(KEY_SELECTED_ZONE, zone).apply()
    override fun saveFavorites(codes: Set<String>) = prefs.edit().putStringSet(KEY_FAVORITES, codes).apply()
    override fun saveCustom(devices: List<ChargerDeviceMeta>) =
        prefs.edit().putString(KEY_CUSTOM_DEVICES, json.encodeToString(deviceList, devices)).apply()

    private companion object {
        const val KEY_FAVORITES = "favorite_codes"
        const val KEY_SELECTED_ZONE = "selected_zone"
        const val KEY_CUSTOM_DEVICES = "custom_devices_json"
        const val KEY_RELAY_URL = "relay_api_url"
        const val KEY_AUTO_SNAPSHOT_DISABLED = "auto_snapshot_disabled"
    }
}
