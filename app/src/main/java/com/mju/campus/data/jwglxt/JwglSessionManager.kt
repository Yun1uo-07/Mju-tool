package com.mju.campus.data.jwglxt

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/**
 * 教务会话单飞恢复管理器。
 *
 * - 同一时间只允许一条 CAS 登录续期在飞（[Mutex]）；
 * - 失败后 60 秒内冷却，避免多个页面/后台任务同时把统一身份认证打成风控；
 * - [generation] 在切换账号、手动重登或清空数据时自增，过期回调不会覆盖新会话。
 */
object JwglSessionManager {

    private const val COOLDOWN_MS = 60_000L

    private val mutex = Mutex()
    private val generation = AtomicLong(0L)

    @Volatile
    private var lastFailureAt = 0L

    @Volatile
    private var lastFailureUser = ""

    fun currentGeneration(): Long = generation.get()

    fun invalidate() {
        generation.incrementAndGet()
        lastFailureAt = 0L
        lastFailureUser = ""
    }

    suspend fun ensureCookie(repo: AppRepository, forceRefresh: Boolean = false): String? =
        mutex.withLock {
            val startGen = generation.get()
            val config = repo.jwglConfig.first()
            if (!forceRefresh) {
                val cached = runCatching { SecureStore.decrypt(config.cookieEnc) }.getOrDefault("")
                if (cached.isNotBlank()) return@withLock cached
            }
            if (config.username.isBlank() || config.passwordEnc.isBlank()) {
                return@withLock null
            }
            val now = System.currentTimeMillis()
            if (lastFailureUser == config.username && now - lastFailureAt < COOLDOWN_MS) {
                return@withLock null
            }
            val pwd = runCatching { SecureStore.decrypt(config.passwordEnc) }.getOrDefault("")
            if (pwd.isBlank()) return@withLock null

            val fresh = runCatching { MjuCasClient().login(config.username, pwd) }.getOrNull()
            if (fresh.isNullOrBlank()) {
                lastFailureAt = System.currentTimeMillis()
                lastFailureUser = config.username
                return@withLock null
            }
            lastFailureAt = 0L
            lastFailureUser = ""

            val warmed = runCatching {
                ClassroomClient().warmUpSessionWithCookie(fresh, config.xnm, config.xqm)
            }.getOrDefault("")
            val finalCookie = warmed.ifBlank { fresh }

            // 若在请求过程中账号已被切换/清空，丢弃旧结果避免污染新会话
            if (generation.get() == startGen) {
                repo.saveJwglCookie(SecureStore.encrypt(finalCookie), config.xnm, config.xqm)
            }
            finalCookie
        }

    /**
     * 用有效教务 Cookie 执行只读查询；失败时单飞续期一次并重试（仅限只读操作）。
     */
    suspend fun <T> withReadCookie(
        repo: AppRepository,
        block: suspend (cookie: String) -> T
    ): T {
        val initial = ensureCookie(repo, forceRefresh = false)
            ?: error("没有教务会话：请先到「我的 → 教务同步」完成一次登录")
        return try {
            block(initial)
        } catch (e: Exception) {
            val fresh = ensureCookie(repo, forceRefresh = true)
            if (!fresh.isNullOrBlank() && fresh != initial) {
                block(fresh)
            } else {
                throw e
            }
        }
    }
}
