package com.mju.campus.data.pickup

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.pickup.api.AppLog
import com.mju.campus.data.pickup.api.PlatformAdapter
import com.mju.campus.data.pickup.model.Credential
import com.mju.campus.data.pickup.model.Platform
import com.mju.campus.data.pickup.model.PlatformLoginState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class StoredPickupCredential(
    val platform: String,
    val token: String,
    val extra: Map<String, String> = emptyMap(),
    val capturedAt: Long = 0L
)

/**
 * 驿站取件五平台登录会话仓库：
 * - 凭据经 [SecureStore]（Android Keystore AES-256-GCM）加密存入 `mju_secure`，不随云备份离开本机；
 * - 串行错峰巡检各平台登录态存活（10 分钟节流，手动刷新可强制执行）。
 */
class PickupSessionRepository(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ioLock = Mutex()
    private val verifyLock = Mutex()

    @Volatile
    private var loaded = false

    @Volatile
    private var lastVerifyAt = 0L

    private val _credentials = MutableStateFlow<Map<Platform, Credential>>(emptyMap())
    val credentials: StateFlow<Map<Platform, Credential>> = _credentials.asStateFlow()

    private val _loginStates = MutableStateFlow<Map<Platform, PlatformLoginState>>(emptyMap())
    val loginStates: StateFlow<Map<Platform, PlatformLoginState>> = _loginStates.asStateFlow()

    suspend fun ensureLoaded() = ioLock.withLock {
        if (loaded) return@withLock
        val enc = repo.pickupCredsEnc.first()
        val restored = mutableMapOf<Platform, Credential>()
        if (enc.isNotBlank()) {
            runCatching {
                val plain = SecureStore.decrypt(enc)
                val list = json.decodeFromString<List<StoredPickupCredential>>(plain)
                for (item in list) {
                    val p = runCatching { Platform.valueOf(item.platform) }.getOrNull() ?: continue
                    if (item.token.isNotBlank()) {
                        restored[p] = Credential(p, item.token, item.extra, item.capturedAt)
                    }
                }
            }
        }
        _credentials.value = restored
        // 初始化占位状态，让 UI 立刻区分已登录/未登录
        _loginStates.value = Platform.entries.associateWith { p ->
            PlatformLoginState(
                platform = p,
                loggedIn = restored.containsKey(p),
                needRelogin = false,
                lastCheckAt = if (restored.containsKey(p)) 0L else null
            )
        }
        loaded = true
    }

    fun verifyAll(adapters: Map<Platform, PlatformAdapter>, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastVerifyAt < 10 * 60_000L) return
        lastVerifyAt = now
        scope.launch(Dispatchers.IO) {
            ensureLoaded()
            verifyLock.withLock {
                val creds = _credentials.value
                val initial = Platform.entries.associateWith { p ->
                    val existing = _loginStates.value[p]
                    when {
                        creds[p] == null -> PlatformLoginState(p, loggedIn = false)
                        existing != null -> existing
                        else -> PlatformLoginState(p, loggedIn = true, needRelogin = false, lastCheckAt = 0L)
                    }
                }
                _loginStates.value = initial
                for (p in Platform.entries) {
                    val cred = creds[p] ?: continue
                    val adapter = adapters[p] ?: continue
                    val alive = try {
                        adapter.checkAlive(cred)
                    } catch (e: Exception) {
                        AppLog.w("PickupSession", "${p.label} checkAlive: ${e.message}")
                        false
                    }
                    _loginStates.value = _loginStates.value + (
                        p to PlatformLoginState(
                            platform = p,
                            loggedIn = alive,
                            needRelogin = !alive,
                            lastCheckAt = System.currentTimeMillis()
                        )
                    )
                    delay(200L)
                }
            }
        }
    }

    suspend fun upsert(cred: Credential) {
        ensureLoaded()
        val updated = _credentials.value + (cred.platform to cred)
        _credentials.value = updated
        _loginStates.value = _loginStates.value + (
            cred.platform to PlatformLoginState(
                platform = cred.platform,
                loggedIn = true,
                needRelogin = false,
                lastCheckAt = System.currentTimeMillis()
            )
        )
        lastVerifyAt = 0L
        persist(updated)
    }

    suspend fun clear(platform: Platform) {
        ensureLoaded()
        val updated = _credentials.value - platform
        _credentials.value = updated
        _loginStates.value = _loginStates.value + (
            platform to PlatformLoginState(platform = platform, loggedIn = false)
        )
        lastVerifyAt = 0L
        persist(updated)
    }

    private suspend fun persist(map: Map<Platform, Credential>) = ioLock.withLock {
        val payload = map.values.map {
            StoredPickupCredential(it.platform.name, it.token, it.extra, it.capturedAt)
        }
        val enc = if (payload.isEmpty()) "" else SecureStore.encrypt(json.encodeToString(payload))
        repo.savePickupCredsEnc(enc)
    }
}
