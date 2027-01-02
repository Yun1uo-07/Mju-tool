package com.mju.campus.feature.passcode

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.sdk.cas.MjuCasClient
import com.mju.sdk.passcode.PassCodeApiException
import com.mju.sdk.passcode.PassCodeAuthExpiredException
import com.mju.sdk.passcode.PassCodeCasExchange
import com.mju.sdk.passcode.PassCodeClient
import com.mju.sdk.passcode.PassCodeSession
import com.mju.sdk.passcode.PassCodeUserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** 校园页顶部快捷卡片读取的通行码摘要状态（只读）。 */
data class PassCodeSummary(
    val ready: Boolean = false,
    val realName: String = "",
    val schoolNo: String = "",
    val expired: Boolean = false
)

/** 通行码页面完整 UI 状态。 */
data class PassCodeUiState(
    val loading: Boolean = false,
    val refreshingQr: Boolean = false,
    val hasSession: Boolean = false,
    val needAuth: Boolean = false,
    val preferWebAuth: Boolean = false,
    val userInfo: PassCodeUserInfo? = null,
    val qrContent: String = "",
    val qrUpdatedAt: Long = 0L,
    val portraitFilePath: String = "",
    val portraitVersion: Int = 0,
    val savedUsername: String = "",
    val hasSavedCasPassword: Boolean = false,
    val error: String = "",
    val statusHint: String = "",
    val webSessionToken: String = "",
    val webCookieHeader: String = ""
)

/** 可注入的通行码远端网关接口，便于单元测试隔离网络。 */
interface PassCodeGateway {
    fun requestCasTicket(username: String, password: String): String
    fun exchangeCasTicket(ticket: String): PassCodeCasExchange
    fun fetchUserInfo(wxToken: String, cookieHeader: String): PassCodeUserInfo
    fun fetchMyQrcode(wxToken: String, cookieHeader: String): String
    fun downloadPortrait(photoPath: String, wxToken: String, cookieHeader: String): ByteArray?
}

class NetworkPassCodeGateway(
    private val client: PassCodeClient = PassCodeClient()
) : PassCodeGateway {
    override fun requestCasTicket(username: String, password: String): String =
        MjuCasClient().loginForServiceTicket(username, password, PassCodeClient.CAS_SERVICE_URL)

    override fun exchangeCasTicket(ticket: String): PassCodeCasExchange =
        client.exchangeCasTicket(ticket)

    override fun fetchUserInfo(wxToken: String, cookieHeader: String): PassCodeUserInfo =
        client.fetchUserInfo(wxToken, cookieHeader)

    override fun fetchMyQrcode(wxToken: String, cookieHeader: String): String =
        client.fetchMyQrcode(wxToken, cookieHeader)

    override fun downloadPortrait(photoPath: String, wxToken: String, cookieHeader: String): ByteArray? =
        client.downloadPortrait(photoPath, wxToken, cookieHeader)
}

/** 可注入的本地通行码会话与凭据存储接口，便于单测。 */
interface PassCodeStore {
    suspend fun loadSession(): PassCodeSession?
    suspend fun saveSession(session: PassCodeSession)
    suspend fun clearSession()
    suspend fun loadSavedCasCredentials(): Triple<String, String, Boolean> // (username, plainPassword, hasSavedPwd)
    fun portraitFile(): File
}

class RepositoryPassCodeStore(
    private val app: Application,
    private val repo: AppRepository
) : PassCodeStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun loadSession(): PassCodeSession? {
        val enc = repo.passCodeAuthEnc.first()
        if (enc.isBlank()) return null
        val plain = runCatching { SecureStore.decrypt(enc) }.getOrDefault("")
        if (plain.isBlank()) return null
        return runCatching { json.decodeFromString<PassCodeSession>(plain) }.getOrNull()
    }

    override suspend fun saveSession(session: PassCodeSession) {
        val plain = json.encodeToString(session)
        repo.savePassCodeAuthEnc(SecureStore.encrypt(plain))
    }

    override suspend fun clearSession() {
        repo.savePassCodeAuthEnc("")
        runCatching { portraitFile().delete() }
    }

    override suspend fun loadSavedCasCredentials(): Triple<String, String, Boolean> {
        val cfg = repo.jwglConfig.first()
        val pwd = if (cfg.passwordEnc.isNotBlank()) {
            runCatching { SecureStore.decrypt(cfg.passwordEnc) }.getOrDefault("")
        } else {
            ""
        }
        return Triple(cfg.username, pwd, cfg.username.isNotBlank() && pwd.isNotBlank())
    }

    override fun portraitFile(): File = File(app.filesDir, "passcode_portrait.jpg")
}

/**
 * 校园通行码业务控制器：
 * - 进页优先秒展本地加密缓存的个人资料与头像，同时立刻拉取最新动态绿码；
 * - 会话缺失或过期时，若教务已记住统一身份认证密码则自动静默跑 CAS 换取 `wx-token`；
 * - 未记住密码或遇图形验证码时，支持页内输入账号密码或降级至 WebView 网页认证；
 * - 内置单飞锁避免 15 秒自动刷新与手动点击并发重叠。
 */
class PassCodeFeature(
    private val store: PassCodeStore,
    private val gateway: PassCodeGateway,
    private val scope: CoroutineScope,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    constructor(app: Application, repo: AppRepository, scope: CoroutineScope) : this(
        store = RepositoryPassCodeStore(app, repo),
        gateway = NetworkPassCodeGateway(),
        scope = scope
    )

    private val mutex = Mutex()
    private val _state = MutableStateFlow(PassCodeUiState())
    val state: StateFlow<PassCodeUiState> = _state.asStateFlow()

    private val _summary = MutableStateFlow(PassCodeSummary())
    val summary: StateFlow<PassCodeSummary> = _summary.asStateFlow()

    init {
        scope.launch { hydrateFromCache() }
    }

    /** 仅从本地加密缓存预热摘要和资料，不发网络请求。 */
    suspend fun hydrateFromCache() {
        val session = runCatching { store.loadSession() }.getOrNull()
        val (savedUser, _, hasSavedPwd) = runCatching { store.loadSavedCasCredentials() }
            .getOrDefault(Triple("", "", false))
        val portrait = store.portraitFile()
        val portraitPath = if (portrait.isFile && portrait.length() > 0L) portrait.absolutePath else ""
        val user = session?.userInfo
        val expired = user?.isExpired(nowProvider()) == true
        _state.update {
            it.copy(
                hasSession = session?.hasToken == true,
                userInfo = user ?: it.userInfo,
                portraitFilePath = portraitPath,
                savedUsername = savedUser,
                hasSavedCasPassword = hasSavedPwd,
                webSessionToken = session?.wxToken.orEmpty(),
                webCookieHeader = session?.cookieHeader.orEmpty()
            )
        }
        _summary.value = PassCodeSummary(
            ready = session?.hasToken == true && user != null,
            realName = user?.realName.orEmpty(),
            schoolNo = user?.schoolNo.orEmpty(),
            expired = expired
        )
    }

    /** 进入通行码页或点击整页刷新时调用。 */
    fun openAndRefresh(forceUserInfo: Boolean = false) {
        scope.launch { ensureLoadedInternal(forceUserInfo = forceUserInfo, allowSilentCas = true) }
    }

    /** 15 秒倒计时或点击二维码时仅刷新动态码，失败自动静默续期一次。 */
    fun refreshQrOnly(manual: Boolean = false) {
        scope.launch { refreshQrInternal(manual = manual) }
    }

    /** 用户在通行码页直接输入统一身份认证学号和密码登录。 */
    fun loginWithCredentials(username: String, password: String) {
        val u = username.trim()
        if (u.isBlank() || password.isBlank()) {
            _state.update { it.copy(error = "请输入统一身份认证学号和密码") }
            return
        }
        scope.launch {
            mutex.withLock {
                _state.update {
                    it.copy(
                        loading = true,
                        error = "",
                        statusHint = "正在通过统一身份认证获取通行码…",
                        preferWebAuth = false
                    )
                }
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val ticket = gateway.requestCasTicket(u, password)
                        completeTicketExchangeIo(ticket)
                    }
                }
                handleAuthResult(result, silent = false)
            }
        }
    }

    /** WebView 网页认证截获到一次性 CAS `ticket=ST-...` 后，交回原生换取 `wx-token` 并刷新码。 */
    fun completeWithWebTicket(ticket: String) {
        val clean = ticket.trim()
        if (clean.isBlank()) return
        scope.launch {
            mutex.withLock {
                _state.update {
                    it.copy(
                        loading = true,
                        error = "",
                        statusHint = "正在完成校园通行码认证…",
                        preferWebAuth = false
                    )
                }
                val result = runCatching {
                    withContext(Dispatchers.IO) { completeTicketExchangeIo(clean) }
                }
                handleAuthResult(result, silent = false)
            }
        }
    }

    /** WebView 网页认证直接提取到 `wx-token` 与 Cookie 后保存并拉取最新信息与动态码。 */
    fun completeWithWebToken(wxToken: String, cookieHeader: String) {
        val token = wxToken.trim()
        if (token.isBlank()) return
        scope.launch {
            mutex.withLock {
                _state.update {
                    it.copy(
                        loading = true,
                        error = "",
                        statusHint = "正在同步校园通行证资料…",
                        preferWebAuth = false
                    )
                }
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val info = gateway.fetchUserInfo(token, cookieHeader)
                        val qr = gateway.fetchMyQrcode(token, cookieHeader)
                        val session = PassCodeSession(
                            wxToken = token,
                            cookieHeader = PassCodeClient.effectiveCookieHeader(cookieHeader, token),
                            userInfo = info,
                            savedAt = nowProvider()
                        )
                        store.saveSession(session)
                        val portraitUpdated = maybeDownloadPortraitIo(info.photoPath, session, force = false)
                        LoadedPassResult(session, info, qr, portraitUpdated)
                    }
                }
                handleAuthResult(result, silent = false)
            }
        }
    }

    /** 清除本地通行码缓存与登录态。 */
    fun logout() {
        scope.launch {
            mutex.withLock {
                store.clearSession()
                val (savedUser, _, hasSavedPwd) = runCatching { store.loadSavedCasCredentials() }
                    .getOrDefault(Triple("", "", false))
                _state.value = PassCodeUiState(
                    needAuth = true,
                    savedUsername = savedUser,
                    hasSavedCasPassword = hasSavedPwd,
                    statusHint = "已清除本地通行码会话"
                )
                _summary.value = PassCodeSummary()
            }
        }
    }

    internal suspend fun ensureLoadedInternal(forceUserInfo: Boolean, allowSilentCas: Boolean) {
        mutex.withLock {
            hydrateFromCache()
            val cached = runCatching { store.loadSession() }.getOrNull()
            if (cached != null && cached.hasToken) {
                _state.update {
                    it.copy(
                        loading = it.qrContent.isBlank(),
                        refreshingQr = true,
                        error = "",
                        needAuth = false,
                        statusHint = if (it.qrContent.isBlank()) "正在获取实时通行码…" else ""
                    )
                }
                val fetchAttempt = runCatching {
                    withContext(Dispatchers.IO) {
                        loadWithSessionIo(cached, forceUserInfo = forceUserInfo)
                    }
                }
                if (fetchAttempt.isSuccess) {
                    applyLoadedResult(fetchAttempt.getOrThrow())
                    return@withLock
                }
                val err = fetchAttempt.exceptionOrNull()
                if (err is CancellationException) throw err
                if (err !is PassCodeAuthExpiredException) {
                    _state.update {
                        it.copy(
                            loading = false,
                            refreshingQr = false,
                            error = err?.message ?: "获取通行码失败，请检查网络",
                            statusHint = ""
                        )
                    }
                    return@withLock
                }
            }

            if (allowSilentCas) {
                val (user, pwd, hasSaved) = runCatching { store.loadSavedCasCredentials() }
                    .getOrDefault(Triple("", "", false))
                if (hasSaved) {
                    _state.update {
                        it.copy(
                            loading = true,
                            refreshingQr = true,
                            error = "",
                            needAuth = false,
                            statusHint = "正在使用统一身份认证静默获取通行码…"
                        )
                    }
                    val silentResult = runCatching {
                        withContext(Dispatchers.IO) {
                            val ticket = gateway.requestCasTicket(user, pwd)
                            completeTicketExchangeIo(ticket)
                        }
                    }
                    handleAuthResult(silentResult, silent = true)
                    return@withLock
                }
            }

            _state.update {
                it.copy(
                    loading = false,
                    refreshingQr = false,
                    needAuth = true,
                    error = "",
                    statusHint = "请通过统一身份认证获取你的校园通行码"
                )
            }
        }
    }

    internal suspend fun refreshQrInternal(manual: Boolean) {
        mutex.withLock {
            val cached = runCatching { store.loadSession() }.getOrNull()
            if (cached == null || !cached.hasToken) {
                if (manual) {
                    _state.update { it.copy(needAuth = true, refreshingQr = false) }
                }
                return@withLock
            }
            _state.update { it.copy(refreshingQr = true, error = if (manual) "" else it.error) }
            val qrAttempt = runCatching {
                withContext(Dispatchers.IO) {
                    gateway.fetchMyQrcode(cached.wxToken, cached.cookieHeader)
                }
            }
            if (qrAttempt.isSuccess) {
                _state.update {
                    it.copy(
                        refreshingQr = false,
                        qrContent = qrAttempt.getOrThrow(),
                        qrUpdatedAt = nowProvider(),
                        error = "",
                        statusHint = ""
                    )
                }
                return@withLock
            }

            val err = qrAttempt.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err is PassCodeAuthExpiredException) {
                val (user, pwd, hasSaved) = runCatching { store.loadSavedCasCredentials() }
                    .getOrDefault(Triple("", "", false))
                if (hasSaved) {
                    val renewed = runCatching {
                        withContext(Dispatchers.IO) {
                            val ticket = gateway.requestCasTicket(user, pwd)
                            completeTicketExchangeIo(ticket)
                        }
                    }
                    handleAuthResult(renewed, silent = true)
                    return@withLock
                }
                _state.update {
                    it.copy(
                        refreshingQr = false,
                        needAuth = true,
                        qrContent = "",
                        error = err.message ?: "通行码会话已失效，请重新认证"
                    )
                }
                return@withLock
            }

            _state.update {
                it.copy(
                    refreshingQr = false,
                    error = if (manual) (err?.message ?: "刷新动态码失败，请重试") else it.error
                )
            }
        }
    }

    private suspend fun loadWithSessionIo(
        cached: PassCodeSession,
        forceUserInfo: Boolean
    ): LoadedPassResult {
        val now = nowProvider()
        val cachedInfo = cached.userInfo
        val staleInfo = cachedInfo == null ||
            forceUserInfo ||
            now - cachedInfo.updatedAt > USER_INFO_TTL_MS
        val userInfo = if (staleInfo) {
            gateway.fetchUserInfo(cached.wxToken, cached.cookieHeader)
        } else {
            cachedInfo!!
        }
        val qr = gateway.fetchMyQrcode(cached.wxToken, cached.cookieHeader)
        val updatedSession = if (staleInfo) {
            cached.copy(userInfo = userInfo, savedAt = now).also { store.saveSession(it) }
        } else {
            cached
        }
        val portraitUpdated = maybeDownloadPortraitIo(userInfo.photoPath, updatedSession, force = forceUserInfo)
        return LoadedPassResult(updatedSession, userInfo, qr, portraitUpdated)
    }

    private suspend fun completeTicketExchangeIo(ticket: String): LoadedPassResult {
        val exchanged = gateway.exchangeCasTicket(ticket)
        val info = runCatching {
            gateway.fetchUserInfo(exchanged.wxToken, exchanged.cookieHeader)
        }.getOrElse { e ->
            if (e is PassCodeAuthExpiredException) throw e
            exchanged.userInfo ?: throw e
        }
        val qr = gateway.fetchMyQrcode(exchanged.wxToken, exchanged.cookieHeader)
        val session = PassCodeSession(
            wxToken = exchanged.wxToken,
            cookieHeader = exchanged.cookieHeader,
            userInfo = info,
            savedAt = nowProvider()
        )
        store.saveSession(session)
        val portraitUpdated = maybeDownloadPortraitIo(info.photoPath, session, force = false)
        return LoadedPassResult(session, info, qr, portraitUpdated)
    }

    private fun maybeDownloadPortraitIo(
        photoPath: String,
        session: PassCodeSession,
        force: Boolean
    ): Boolean {
        if (photoPath.isBlank()) return false
        val target = store.portraitFile()
        if (!force && target.isFile && target.length() > 0L) return false
        val bytes = gateway.downloadPortrait(photoPath, session.wxToken, session.cookieHeader) ?: return false
        if (bytes.isEmpty()) return false
        return runCatching {
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
            true
        }.getOrDefault(false)
    }

    private fun applyLoadedResult(res: LoadedPassResult) {
        val portrait = store.portraitFile()
        val portraitPath = if (portrait.isFile && portrait.length() > 0L) portrait.absolutePath else ""
        val expired = res.userInfo.isExpired(nowProvider())
        _state.update { cur ->
            cur.copy(
                loading = false,
                refreshingQr = false,
                hasSession = true,
                needAuth = false,
                preferWebAuth = false,
                userInfo = res.userInfo,
                qrContent = res.qrContent,
                qrUpdatedAt = nowProvider(),
                portraitFilePath = portraitPath,
                portraitVersion = if (res.portraitUpdated) cur.portraitVersion + 1 else cur.portraitVersion,
                webSessionToken = res.session.wxToken,
                webCookieHeader = res.session.cookieHeader,
                error = "",
                statusHint = ""
            )
        }
        _summary.value = PassCodeSummary(
            ready = true,
            realName = res.userInfo.realName,
            schoolNo = res.userInfo.schoolNo,
            expired = expired
        )
    }

    private fun handleAuthResult(result: Result<LoadedPassResult>, silent: Boolean) {
        if (result.isSuccess) {
            applyLoadedResult(result.getOrThrow())
            return
        }
        val err = result.exceptionOrNull()
        if (err is CancellationException) throw err
        val cas = err as? MjuCasClient.CasException
        val preferWeb = cas?.reason == MjuCasClient.Reason.CAPTCHA_REQUIRED ||
            cas?.reason == MjuCasClient.Reason.PROTOCOL_CHANGED
        val msg = when {
            cas != null -> cas.message ?: "统一身份认证失败"
            err is PassCodeAuthExpiredException -> err.message ?: "通行码认证失败，请改用网页登录"
            err is PassCodeApiException -> err.message ?: "通行码服务返回异常"
            else -> err?.message ?: "网络异常，请检查网络连接"
        }
        _state.update {
            it.copy(
                loading = false,
                refreshingQr = false,
                needAuth = true,
                preferWebAuth = preferWeb,
                error = if (silent && preferWeb) "$msg（建议直接点击下方「网页认证」）" else msg,
                statusHint = ""
            )
        }
    }

    private data class LoadedPassResult(
        val session: PassCodeSession,
        val userInfo: PassCodeUserInfo,
        val qrContent: String,
        val portraitUpdated: Boolean
    )

    companion object {
        private const val USER_INFO_TTL_MS = 6L * 3600_000L
    }
}
