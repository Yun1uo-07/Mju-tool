package com.mju.campus.data.jwglxt

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.sdk.cas.MjuCasClient
import com.mju.sdk.jwgl.AcademicQueryException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 教务会话单飞恢复管理器。
 *
 * - 同一时间只允许一条 CAS 登录续期在飞（[Mutex]）；
 * - 失败后 60 秒内冷却，避免多个页面/后台任务同时把统一身份认证打成风控；
 * - [currentGeneration] 在切换账号、手动重登或清空数据时自增，过期回调不会覆盖新会话。
 */
object JwglSessionManager {

    private const val COOLDOWN_MS = 60_000L

    private val mutex = Mutex()
    private val sessions = AcademicSessionLock()

    @Volatile
    private var lastFailureAt = 0L

    @Volatile
    private var lastFailureUser = ""

    fun currentGeneration(): Long = sessions.generation

    internal suspend fun <T> commit(owner: Long, action: suspend () -> T): T =
        sessions.commit(owner, action)

    internal suspend fun changeAccount(expected: Long? = null, action: suspend () -> Unit): Long =
        sessions.replace(expected) {
            lastFailureAt = 0L
            lastFailureUser = ""
            action()
        }

    suspend fun ensureCookie(
        repo: AppRepository,
        forceRefresh: Boolean = false,
        expiredCookie: String? = null
    ): String? =
        mutex.withLock {
            val (startGen, config) = sessions.read { repo.jwglConfig.first() }
            if (!forceRefresh || expiredCookie != null) {
                val cached = runCatching { SecureStore.decrypt(config.cookieEnc) }.getOrDefault("")
                if (cached.isNotBlank() && cached != expiredCookie) return@withLock cached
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
            if (startGen != currentGeneration()) return@withLock null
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
            commit(startGen) {
                repo.refreshJwglCookie(SecureStore.encrypt(finalCookie))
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
        val owner = currentGeneration()
        val initial = ensureCookie(repo, forceRefresh = false)
            ?: error("没有教务会话：请先到「我的 → 教务同步」完成一次登录")
        check(owner == currentGeneration()) { "教务账号已变化，请重新查询" }
        return try {
            block(initial).also { check(owner == currentGeneration()) { "教务账号已变化，请重新查询" } }
        } catch (e: Exception) {
            // Never repeat malformed/denied queries, transport failures, or cancelled work as a login.
            if (e is CancellationException) throw e
            val sessionExpired = e is AcademicQueryException.SignedOut ||
                (e !is AcademicQueryException && listOf("会话已失效", "会话可能已失效", "会话尚未完成", "会话可能未完全", "重新登录")
                    .any { e.message.orEmpty().contains(it) })
            if (!sessionExpired || currentGeneration() != owner) throw e
            val fresh = ensureCookie(repo, forceRefresh = true, expiredCookie = initial)
            if (!fresh.isNullOrBlank() && fresh != initial && owner == currentGeneration()) {
                block(fresh).also { check(owner == currentGeneration()) { "教务账号已变化，请重新查询" } }
            } else {
                throw e
            }
        }
    }
}
