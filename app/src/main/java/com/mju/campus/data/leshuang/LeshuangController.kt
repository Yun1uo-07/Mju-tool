package com.mju.campus.data.leshuang

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 乐爽洗衣业务控制器（全链路直连国内 `applet.cooleasy.net`，零自建后端）：
 * - 免登录模式：经 8 路国内 GitHub 镜像拉取 `config/leshuang-query.json` 中的只读 `userId`
 *   加密缓存在本机 `mju_secure`，随后所有查空闲请求直接直连国内 `applet.cooleasy.net`（约 50ms）；
 *   且严格禁用个人余额查询、余额下单与停机操作，付款统一跳转微信官方。
 * - 个人绑定模式（可选）：用户自行绑定个人 `userId`，额外解锁个人余额与余额直付。
 */
class LeshuangController(private val repo: AppRepository) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val tokenLock = Mutex()
    private val floorCache = java.util.concurrent.ConcurrentHashMap<String, List<LeshuangMachine>>()
    private val districtCache = java.util.concurrent.ConcurrentHashMap<String, List<LeshuangMachine>>()

    @Volatile
    private var cachedCred: LeshuangCredential? = null

    fun cachedFloor(floorName: String): List<LeshuangMachine> = floorCache[floorName].orEmpty()

    fun cachedDistrict(district: String): List<LeshuangMachine> = districtCache[district].orEmpty()

    private suspend fun loadCred(): LeshuangCredential = tokenLock.withLock {
        cachedCred?.let { return it }
        val enc = repo.leshuangCredEnc.first()
        val parsed = if (enc.isNotBlank()) {
            runCatching {
                json.decodeFromString<LeshuangCredential>(SecureStore.decrypt(enc))
            }.getOrDefault(LeshuangCredential())
        } else {
            LeshuangCredential()
        }
        cachedCred = parsed
        parsed
    }

    private suspend fun saveCred(cred: LeshuangCredential) = tokenLock.withLock {
        cachedCred = cred
        val enc = if (cred.hasAnyCredential) SecureStore.encrypt(json.encodeToString(cred)) else ""
        repo.saveLeshuangCredEnc(enc)
    }

    /** 个人账号令牌（仅个人已绑定时可用，用于余额查询 / 下单 / 停机）。 */
    private suspend fun ensurePersonalToken(forceRefresh: Boolean = false): String {
        val cred = loadCred()
        if (!cred.isValid) throw LeshuangException("请先在底部高级设置中绑定个人乐爽账号")
        if (!forceRefresh && cred.cachedToken.isNotBlank()) return cred.cachedToken
        val fresh = LeshuangClient.issueToken(cred.userId)
        saveCred(cred.copy(cachedToken = fresh))
        return fresh
    }

    private suspend fun <T> withPersonalToken(block: suspend (token: String) -> T): T {
        val tok = ensurePersonalToken(forceRefresh = false)
        return try {
            block(tok)
        } catch (_: LeshuangTokenExpiredException) {
            val fresh = ensurePersonalToken(forceRefresh = true)
            block(fresh)
        }
    }

    /**
     * 通过 8 路国内 GitHub 镜像拉取只读 `userId` 并加密保存在本机 `mju_secure`。
     * 本地已有且距上次同步未满 24 小时且 `!force` 时直接复用本地缓存，不重复联网。
     */
    suspend fun syncSharedConfigFromGitHub(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val cred = loadCred()
        val now = System.currentTimeMillis()
        if (!force && cred.hasShared && now - cred.sharedFetchedAt < SHARED_REFRESH_TTL_MS) {
            if (!repo.leshuangConfig.first().hasSharedQueryCred) {
                repo.updateLeshuangConfig { it.copy(hasSharedQueryCred = true, sharedSyncedAt = cred.sharedFetchedAt) }
            }
            return@withContext true
        }
        val cfgUrl = repo.leshuangConfig.first().customConfigUrl.trim()
            .ifBlank { LeshuangClient.DEFAULT_GITHUB_CONFIG_URL }
        val uid = LeshuangClient.fetchRemoteReadOnlyUserId(cfgUrl)
        val token = LeshuangClient.issueToken(uid)
        val updated = cred.copy(
            sharedUserId = uid,
            sharedToken = token,
            sharedFetchedAt = now
        )
        saveCred(updated)
        repo.updateLeshuangConfig {
            it.copy(hasSharedQueryCred = true, sharedSyncedAt = now)
        }
        true
    }

    /** 只读查询令牌：优先用个人绑定账号，否则自动使用本地保存（或从 GitHub 拉取）的只读配置，直连国内乐爽。 */
    private suspend fun ensureReadOnlyToken(forceRefresh: Boolean = false): String {
        val cred = loadCred()
        if (cred.isValid) return ensurePersonalToken(forceRefresh)
        if (!cred.hasShared) {
            syncSharedConfigFromGitHub(force = true)
            return loadCred().sharedToken.ifBlank {
                val u = loadCred().sharedUserId
                if (u.isBlank()) throw LeshuangException("未获取到乐爽只读查询配置")
                LeshuangClient.issueToken(u).also { tok ->
                    saveCred(loadCred().copy(sharedToken = tok))
                }
            }
        }
        if (!forceRefresh && cred.sharedToken.isNotBlank()) return cred.sharedToken
        return try {
            val fresh = LeshuangClient.issueToken(cred.sharedUserId)
            saveCred(cred.copy(sharedToken = fresh))
            fresh
        } catch (_: Throwable) {
            // 若旧的只读 userId 失效，自动从 GitHub 重新拉一次最新配置
            syncSharedConfigFromGitHub(force = true)
            loadCred().sharedToken.ifBlank {
                throw LeshuangException("刷新只读令牌失败，请点击「同步 GitHub 配置」重试")
            }
        }
    }

    private suspend fun <T> withReadOnlyToken(block: suspend (token: String) -> T): T {
        val tok = ensureReadOnlyToken(forceRefresh = false)
        return try {
            block(tok)
        } catch (_: LeshuangTokenExpiredException) {
            val fresh = ensureReadOnlyToken(forceRefresh = true)
            block(fresh)
        }
    }

    suspend fun bind(rawLinkOrUuid: String): LeshuangProfile = withContext(Dispatchers.IO) {
        val uid = LeshuangCatalog.extractUserId(rawLinkOrUuid)
            ?: throw LeshuangException("未识别到乐爽账号 ID（36 位 UUID）")
        val token = LeshuangClient.issueToken(uid)
        val profile = LeshuangClient.getUserProfile(token)
        val prev = loadCred()
        saveCred(prev.copy(userId = uid, cachedToken = token))
        repo.updateLeshuangConfig { cfg ->
            cfg.copy(
                isBound = true,
                userName = profile.userName.ifBlank { profile.realName },
                mobile = profile.mobile,
                lastCash = profile.balance,
                lastGift = profile.giveBalance,
                lastCheck = System.currentTimeMillis()
            )
        }
        profile
    }

    suspend fun unbind() {
        val prev = loadCred()
        // 仅清除个人账号凭据，保留从 GitHub 同步的只读查询配置与常驻楼层
        saveCred(prev.copy(userId = "", cachedToken = ""))
        repo.updateLeshuangConfig { cfg ->
            cfg.copy(
                isBound = false,
                userName = "",
                mobile = "",
                lastCash = 0.0,
                lastGift = 0.0,
                lastCheck = 0L,
                activeOrder = null
            )
        }
    }

    suspend fun setCustomConfigUrl(raw: String) {
        val cleaned = raw.trim()
        repo.updateLeshuangConfig { it.copy(customConfigUrl = cleaned) }
    }

    suspend fun refreshProfile(): LeshuangProfile = withContext(Dispatchers.IO) {
        val profile = withPersonalToken { LeshuangClient.getUserProfile(it) }
        repo.updateLeshuangConfig { cfg ->
            cfg.copy(
                isBound = true,
                userName = profile.userName.ifBlank { profile.realName },
                mobile = profile.mobile,
                lastCash = profile.balance,
                lastGift = profile.giveBalance,
                lastCheck = System.currentTimeMillis()
            )
        }
        profile
    }

    suspend fun queryFloor(floorName: String): List<LeshuangMachine> = withContext(Dispatchers.IO) {
        val sns = LeshuangCatalog.BY_FLOOR[floorName].orEmpty()
        if (sns.isEmpty()) return@withContext emptyList()
        val result = withReadOnlyToken { LeshuangClient.getMachines(it, sns, concurrency = 4) }
        floorCache[floorName] = result
        result
    }

    suspend fun queryDistrict(district: String): List<LeshuangMachine> = withContext(Dispatchers.IO) {
        val sns = LeshuangCatalog.floorsForDistrict(district)
            .flatMap { LeshuangCatalog.BY_FLOOR[it].orEmpty() }
            .distinct()
        val result = withReadOnlyToken { LeshuangClient.getMachines(it, sns, concurrency = 8) }
        districtCache[district] = result
        result
    }

    suspend fun querySingleMachine(rawQrOrSn: String): LeshuangMachine = withContext(Dispatchers.IO) {
        val sn = LeshuangCatalog.extractMachineSn(rawQrOrSn)
            ?: throw LeshuangException("未识别到有效设备号，请扫机器二维码或输入 6 位编号")
        withReadOnlyToken { LeshuangClient.getMachine(it, sn) }
    }

    suspend fun buyAndStart(machine: LeshuangMachine, tier: LeshuangPriceTier): LeshuangActiveOrder =
        withContext(Dispatchers.IO) {
            val latest = withPersonalToken { LeshuangClient.getMachine(it, machine.sn) }
            if (!latest.online) throw LeshuangException("设备 ${machine.sn} 当前离线")
            if (!latest.isIdle) throw LeshuangException("设备 ${machine.sn} 当前${latest.stateLabel}")

            val profile = refreshProfile()
            if (profile.total + 1e-6 < tier.effectivePrice) {
                throw LeshuangException(
                    "余额不足：需要 ¥%.2f，当前余额 ¥%.2f".format(tier.effectivePrice, profile.total)
                )
            }

            val created = withPersonalToken {
                LeshuangClient.createOrder(it, tier.priceId, machine.sn, tier.effectivePrice)
            }
            withPersonalToken { LeshuangClient.startMachine(it, created.orderId) }

            val active = LeshuangActiveOrder(
                orderId = created.orderId,
                sn = machine.sn,
                address = latest.address,
                priceName = tier.name,
                money = tier.effectivePrice,
                durationMinutes = tier.times.coerceAtLeast(1),
                startedAtMillis = System.currentTimeMillis()
            )
            repo.updateLeshuangConfig { it.copy(activeOrder = active) }
            runCatching { refreshProfile() }
            active
        }

    suspend fun stopActiveOrder(orderId: String) = withContext(Dispatchers.IO) {
        withPersonalToken { LeshuangClient.stopMachine(it, orderId) }
        repo.updateLeshuangConfig { it.copy(activeOrder = null) }
        runCatching { refreshProfile() }
    }

    suspend fun clearActiveOrderLocal() {
        repo.updateLeshuangConfig { it.copy(activeOrder = null) }
    }

    suspend fun setPinnedFloor(floorName: String) {
        repo.updateLeshuangConfig { it.copy(pinnedFloor = floorName) }
    }

    suspend fun setOnlyIdle(enabled: Boolean) {
        repo.updateLeshuangConfig { it.copy(onlyIdle = enabled) }
    }

    companion object {
        private const val SHARED_REFRESH_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
