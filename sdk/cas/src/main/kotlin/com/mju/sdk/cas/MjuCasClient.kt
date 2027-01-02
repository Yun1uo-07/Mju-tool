package com.mju.sdk.cas

import com.mju.sdk.core.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.math.BigInteger
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 闽江学院统一身份认证（Apereo CAS）纯 HTTP 客户端（纯 JVM，零 Android 依赖）。
 *
 * 将教务登录、任意校内 CAS 票据（`ticket=ST-...`）与 OAuth2 授权码（`code=...`）三条链路
 * 统一收口到单一 [submitCasForm] 认证引擎，复用：
 * 1. `GET /authserver/login?service=...` 拿 `execution` + `JSESSIONID`；
 * 2. `GET /authserver/v2/getPubKey` 拿实时 512-bit 公钥；
 * 3. 与学校 `security.js` 逐字节对齐的裸 RSA + 4-hex 补齐加密；
 * 4. `POST /authserver/login` 提取 302 跳转地址与错误分类（密码错/验证码/锁定/节点切换重试）。
 */
class MjuCasClient {

    enum class Reason {
        BAD_CREDENTIALS,
        CAPTCHA_REQUIRED,
        ACCOUNT_LOCKED,
        PROTOCOL_CHANGED,
        NETWORK,
        UNKNOWN
    }

    class CasException(val reason: Reason, message: String, cause: Throwable? = null) :
        Exception(message, cause)

    private data class CasPostResult(
        val code: Int,
        val location: String,
        val body: String
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val jar = CasCookieJar()

    private val jwglHttp: OkHttpClient = MjuHttp.jwgl(jar).newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val generalHttp: OkHttpClient = MjuHttp.plain.newBuilder()
        .cookieJar(jar)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 走完整教务 CAS 登录链，返回 `jwgl.mju.edu.cn` 会话 Cookie 串。 */
    fun login(username: String, password: String): String =
        withTransientRetry(username.trim()) { user -> loginJwglOnce(user, password) }

    /** 获取指定校内业务的一次性 `ticket=ST-...`（如校园通行码 `http://doorwx.mju.edu.cn/wxCas/index`）。 */
    fun loginForServiceTicket(username: String, password: String, serviceUrl: String): String =
        withTransientRetry(username.trim()) { user -> loginForServiceTicketOnce(user, password, serviceUrl) }

    /** 走统一身份认证 OAuth2 授权链，拿到回跳 `Location` 中的一次性 `code` 即停止。 */
    fun loginForOAuthCode(username: String, password: String, authorizeUrl: String): String =
        withTransientRetry(username.trim()) { user -> loginForOAuthCodeOnce(user, password, authorizeUrl) }

    private fun <T> withTransientRetry(cleanUser: String, block: MjuCasClient.(String) -> T): T = try {
        block(cleanUser)
    } catch (e: CasException) {
        if (e.reason == Reason.PROTOCOL_CHANGED) MjuCasClient().block(cleanUser) else throw e
    }

    private fun loginJwglOnce(username: String, password: String): String {
        val loginUrl = "$CAS_BASE/login?service=" + URLEncoder.encode(JWGL_SERVICE, "UTF-8")
        val post = submitCasForm(jwglHttp, loginUrl, username, password)
        val ticket = extractTicket(post.location)
            ?: throw CasException(classify(post.code, extractError(post.body)), userMessageOf(post.code, extractError(post.body)))

        val ticketUrl = post.location.toHttpUrlOrNull()?.toString()
            ?: "$JWGL_SERVICE?ticket=" + URLEncoder.encode(ticket, "UTF-8")
        val (landedUrl, landedBody) = try {
            followSsoChain(ticketUrl)
        } catch (e: CasException) {
            throw e
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "票据回跳教务失败，请检查网络", e)
        }
        if (isUnauthenticatedRedirect(landedUrl, landedBody)) {
            throw CasException(Reason.PROTOCOL_CHANGED, "统一身份认证票据回跳后仍停留在登录页，请改用网页登录")
        }
        if (!landedUrl.contains("index_initMenu") && !landedUrl.contains("xsMain")) {
            val (menuUrl, menuBody) = runCatching {
                followSsoChain("http://$JWGL_HOST/jwglxt/xtgl/index_initMenu.html", landedUrl)
            }.getOrElse { landedUrl to landedBody }
            if (isUnauthenticatedRedirect(menuUrl, menuBody)) {
                throw CasException(Reason.PROTOCOL_CHANGED, "教务系统未完成会话初始化（被重回登录页），请改用网页登录")
            }
        }
        val cookie = jar.headerOf(JWGL_HOST)
        if (cookie.isBlank()) {
            throw CasException(Reason.PROTOCOL_CHANGED, "已登录但没拿到教务会话 Cookie，请改用网页登录")
        }
        return cookie
    }

    private fun loginForServiceTicketOnce(username: String, password: String, serviceUrl: String): String {
        val loginUrl = "$CAS_BASE/login?service=" + URLEncoder.encode(serviceUrl, "UTF-8")
        val post = submitCasForm(generalHttp, loginUrl, username, password)
        return extractTicket(post.location)
            ?: throw CasException(classify(post.code, extractError(post.body)), userMessageOf(post.code, extractError(post.body)))
    }

    private fun loginForOAuthCodeOnce(username: String, password: String, authorizeUrl: String): String {
        val loginUrl = try {
            val req = Request.Builder().url(authorizeUrl)
                .header("User-Agent", MjuHttp.UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .get()
                .build()
            generalHttp.newCall(req).execute().use { r ->
                val loc = r.header("Location").orEmpty()
                extractOAuthCode(loc)?.let { return it }
                if (r.code in REDIRECT_CODES && loc.isNotBlank()) {
                    authorizeUrl.toHttpUrlOrNull()?.resolve(loc)?.toString() ?: loc
                } else {
                    authorizeUrl
                }
            }
        } catch (e: CasException) {
            throw e
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "连不上统一身份认证，请检查网络", e)
        }

        if (!loginUrl.startsWith(AUTH_ORIGIN_PREFIX)) {
            throw CasException(Reason.PROTOCOL_CHANGED, "OAuth 授权未跳转到统一身份认证，请改用网页登录")
        }

        val post = submitCasForm(generalHttp, loginUrl, username, password)
        extractOAuthCode(post.location)?.let { return it }
        if (post.code !in REDIRECT_CODES || post.location.isBlank()) {
            val errMsg = extractError(post.body)
            throw CasException(classify(post.code, errMsg), userMessageOf(post.code, errMsg))
        }

        var cur: String? = loginUrl.toHttpUrlOrNull()?.resolve(post.location)?.toString() ?: post.location
        for (hop in 0 until 8) {
            val target = cur ?: break
            extractOAuthCode(target)?.let { return it }
            if (!target.startsWith(AUTH_ORIGIN_PREFIX)) {
                throw CasException(Reason.PROTOCOL_CHANGED, "统一身份认证跳转地址不含授权码，请改用网页登录")
            }
            val req = Request.Builder().url(target)
                .header("User-Agent", MjuHttp.UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .get()
                .build()
            cur = try {
                generalHttp.newCall(req).execute().use { r ->
                    val loc = r.header("Location").orEmpty()
                    extractOAuthCode(loc)?.let { return it }
                    if (r.code in REDIRECT_CODES && loc.isNotBlank()) {
                        target.toHttpUrlOrNull()?.resolve(loc)?.toString() ?: loc
                    } else {
                        null
                    }
                }
            } catch (e: CasException) {
                throw e
            } catch (e: Exception) {
                throw CasException(Reason.NETWORK, "统一身份认证授权跳转失败，请检查网络", e)
            }
        }
        throw CasException(Reason.PROTOCOL_CHANGED, "未能自动获取授权码，请改用网页登录")
    }

    /** 统一 CAS 登录表单提交核心：取 execution → 取实时公钥 → 裸 RSA 加密 → 提交并返回首跳结果。 */
    private fun submitCasForm(
        client: OkHttpClient,
        loginUrl: String,
        username: String,
        password: String
    ): CasPostResult {
        val page = try {
            getWith(client, loginUrl)
        } catch (e: CasException) {
            throw e
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "连不上统一身份认证，请检查网络", e)
        }
        val execution = Regex("name=\"execution\"\\s+value=\"([^\"]+)\"")
            .find(page)?.groupValues?.getOrNull(1)
            ?: throw CasException(Reason.PROTOCOL_CHANGED, "认证页结构变了（找不到 execution），请改用网页登录")

        val pubKeyJson = try {
            getWith(client, "$CAS_BASE/v2/getPubKey")
        } catch (e: CasException) {
            throw e
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "获取登录公钥失败，请检查网络", e)
        }
        val pk = runCatching { json.parseToJsonElement(pubKeyJson).jsonObject }.getOrNull()
            ?: throw CasException(Reason.PROTOCOL_CHANGED, "公钥接口返回的不是 JSON")
        val modulus = pk["modulus"]?.jsonPrimitive?.content
            ?: throw CasException(Reason.PROTOCOL_CHANGED, "公钥接口没有 modulus")
        val exponent = pk["exponent"]?.jsonPrimitive?.content ?: "10001"

        val cipher = rawRsaEncrypt(password, modulus, exponent)
        val form = FormBody.Builder()
            .add("username", username)
            .add("password", cipher)
            .add("execution", execution)
            .add("_eventId", "submit")
            .add("authcode", "")
            .add("rememberMe", "false")
            .build()

        val resp = try {
            client.newCall(
                Request.Builder().url(loginUrl)
                    .header("User-Agent", MjuHttp.UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .header("Referer", loginUrl)
                    .header("Origin", "https://authserver.mju.edu.cn")
                    .post(form)
                    .build()
            ).execute()
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "提交统一身份认证失败，请检查网络", e)
        }

        return resp.use { r ->
            val location = r.header("Location").orEmpty()
            val body = if (location.isBlank()) r.body?.string().orEmpty() else ""
            CasPostResult(r.code, location, body)
        }
    }

    fun rawRsaEncrypt(password: String, modulusHex: String, exponentHex: String): String {
        val m = try {
            BigInteger(modulusHex, 16)
        } catch (_: Exception) {
            throw CasException(Reason.PROTOCOL_CHANGED, "公钥格式不对（modulus 不是 hex）")
        }
        val e = try {
            BigInteger(exponentHex, 16)
        } catch (_: Exception) {
            throw CasException(Reason.PROTOCOL_CHANGED, "公钥格式不对（exponent 不是 hex）")
        }
        val chunk = 2 * ((m.bitLength() - 1) / 16)
        val bytes = password.toByteArray(Charsets.US_ASCII)
        if (bytes.size > chunk) {
            throw CasException(Reason.PROTOCOL_CHANGED, "密码过长（${bytes.size} > $chunk 字节）")
        }
        val rawHex = BigInteger(1, bytes).modPow(e, m).toString(16)
        val paddedLen = ((rawHex.length + 3) / 4) * 4
        return rawHex.padStart(paddedLen, '0')
    }

    fun extractTicket(url: String): String? {
        if (url.isBlank()) return null
        return Regex("[?&]ticket=(ST-[^&#]+)").find(url)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
    }

    fun extractOAuthCode(url: String): String? {
        if (url.isBlank()) return null
        val m = Regex("[?&]code=([^&#]+)").find(url)?.groupValues?.getOrNull(1) ?: return null
        val decoded = runCatching { URLDecoder.decode(m, "UTF-8") }.getOrDefault(m)
        return decoded.takeIf { it.isNotBlank() }
    }

    private fun extractError(body: String): String =
        Regex("id=\"msg\"[^>]*>([^<]*)<").find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    fun classify(code: Int, errMsg: String): Reason = when {
        errMsg.contains("验证码") -> Reason.CAPTCHA_REQUIRED
        errMsg.contains("锁定") || errMsg.contains("次数太多") || code == 403 -> Reason.ACCOUNT_LOCKED
        errMsg.contains("用户名或密码") || errMsg.contains("密码错误") -> Reason.BAD_CREDENTIALS
        errMsg.contains("闲置时间过长") -> Reason.PROTOCOL_CHANGED
        errMsg.contains("必须录入密码") -> Reason.BAD_CREDENTIALS
        else -> Reason.UNKNOWN
    }

    private fun userMessageOf(code: Int, errMsg: String): String = when (classify(code, errMsg)) {
        Reason.CAPTCHA_REQUIRED -> "该账号需要图形验证码，请用网页登录"
        Reason.ACCOUNT_LOCKED -> "输错次数太多，账号已被临时锁定，请稍后再试或用网页登录"
        Reason.BAD_CREDENTIALS -> "学号或密码错误"
        Reason.PROTOCOL_CHANGED -> "认证流程对不上（可能是学校改了页面），请用网页登录"
        Reason.NETWORK -> "网络异常"
        Reason.UNKNOWN -> "登录失败（HTTP $code）"
    }

    private fun getWith(client: OkHttpClient, url: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", MjuHttp.UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Upgrade-Insecure-Requests", "1")
            .get()
            .build()
        client.newCall(req).execute().use { r ->
            if (r.code >= 500) throw CasException(Reason.NETWORK, "认证服务返回 ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    private fun followSsoChain(startUrl: String, initialReferer: String? = null): Pair<String, String> {
        var cur = startUrl
        var referer = initialReferer
        for (hop in 0 until 12) {
            val base = cur.toHttpUrlOrNull()
                ?: throw CasException(Reason.PROTOCOL_CHANGED, "SSO 回跳地址格式异常：$cur")
            val b = Request.Builder().url(base)
                .header("User-Agent", MjuHttp.UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .header("Upgrade-Insecure-Requests", "1")
            if (referer != null) b.header("Referer", referer)

            jwglHttp.newCall(b.get().build()).execute().use { r ->
                if (r.code >= 500) throw CasException(Reason.NETWORK, "教务服务返回 ${r.code}")
                val loc = r.header("Location")
                if (r.code in REDIRECT_CODES && !loc.isNullOrBlank()) {
                    val next = base.resolve(loc)?.toString()
                        ?: throw CasException(Reason.PROTOCOL_CHANGED, "无法解析跳转地址：$loc")
                    referer = cur
                    cur = next
                    return@use
                }
                val body = r.body?.string().orEmpty()
                val scriptRedirect = extractClientRedirect(body)
                if (!scriptRedirect.isNullOrBlank() && hop < 6) {
                    val next = base.resolve(scriptRedirect)?.toString()
                    if (next != null && next != cur && !next.contains("authserver")) {
                        referer = cur
                        cur = next
                        return@use
                    }
                }
                return cur to body
            }
        }
        return cur to ""
    }

    private fun extractClientRedirect(html: String): String? {
        if (html.isBlank()) return null
        val meta = Regex(
            "<meta[^>]+http-equiv=[\"']refresh[\"'][^>]+content=[\"'][^\"']*url=([^\"'>\\s]+)",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)
        if (!meta.isNullOrBlank()) return meta
        if (html.length <= 2048) {
            return Regex(
                "(?:window\\.)?location(?:\\.href)?\\s*=\\s*[\"']([^\"']+)[\"']",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)
        }
        return null
    }

    private fun isUnauthenticatedRedirect(url: String, body: String): Boolean {
        if (url.contains("authserver.mju.edu.cn") || url.contains("login_slogin")) return true
        if (body.contains("authserver/login") || body.contains("统一身份认证")) return true
        return false
    }

    private class CasCookieJar : CookieJar {
        private val store = LinkedHashMap<String, Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) {
                cookies.forEach { c -> store["${c.domain}|${c.path}|${c.name}"] = c }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) {
            store.values.filter { it.matches(url) }
        }

        fun headerOf(host: String): String = synchronized(store) {
            val bestByName = LinkedHashMap<String, Cookie>()
            for (c in store.values) {
                val d = c.domain.removePrefix(".")
                if (host != d && !host.endsWith(".$d")) continue
                val prev = bestByName[c.name]
                if (prev == null || pathRank(c.path) >= pathRank(prev.path)) {
                    bestByName[c.name] = c
                }
            }
            bestByName.values.joinToString("; ") { "${it.name}=${it.value}" }
        }

        private fun pathRank(path: String): Int =
            if (path.startsWith("/jwglxt")) 100 + path.length else path.length
    }

    companion object {
        const val CAS_BASE = "https://authserver.mju.edu.cn/authserver"
        const val AUTH_ORIGIN_PREFIX = "https://authserver.mju.edu.cn/"
        const val JWGL_SERVICE = "http://jwgl.mju.edu.cn/sso/zfiotlogin"
        const val JWGL_HOST = "jwgl.mju.edu.cn"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
