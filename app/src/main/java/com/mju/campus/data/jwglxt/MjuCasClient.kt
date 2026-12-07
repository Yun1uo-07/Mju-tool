package com.mju.campus.data.jwglxt

import com.mju.campus.data.net.MjuHttp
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 闽江统一身份认证（Apereo CAS）纯 HTTP 登录。
 *
 * ## 为什么要有这个
 *
 * 之前教务只能走 WebView 登录：把学校网页塞进 App，让用户自己点。
 * 问题是这条路**没法自动化**——WorkManager 不能在后台开 WebView，
 * 所以会话一过期就只能等用户下次手动打开。
 *
 * CAS 的登录过程本质就是四个 HTTP 请求，把浏览器做的事在客户端复刻即可：
 *
 * ```
 * GET  /authserver/login?service=...        → 拿到 execution + JSESSIONID
 * GET  /authserver/v2/getPubKey             → 拿到 modulus + exponent
 * POST /authserver/login?service=...        → 302 带 ticket=ST-...
 * GET  http://jwgl.mju.edu.cn/sso/zfiotlogin?ticket=ST-...
 * ```
 *
 * ## 三个必须照抄的细节（来自页面里的 login.js / security.js）
 *
 * ### ① 密码先倒序，再做"裸 RSA"
 *
 * ```js
 * var reversedPwd = password.split("").reverse().join("");
 * var encrypedPwd = RSAUtils.encryptedString(key, reversedPwd);
 * ```
 *
 * `RSAUtils.encryptedString` 是 jsbn 的实现：把字符串按 charCode 拆成字节，
 * 然后 `digits[j] = a[k] | a[k+1] << 8` —— **小端读字节**。
 * "先倒序" 和 "小端读" 正好互相抵消，净效果就是：
 *
 *     原始密码的大端整数做一次裸 RSA
 *
 * 所以 Kotlin 里不需要真的倒序，`BigInteger(1, password.toByteArray())` 即可。
 * 已用真实公钥对照页面 JS 的输出验证：两者逐字节相同。
 *
 * ### ② 不是 PKCS#1 v1.5
 *
 * 没有 padding。用 `Cipher.getInstance("RSA/ECB/PKCS1Padding")` 会多一层
 * 0x00 0x02 填充，服务端解出来是乱码，而且报错信息是**"登录页面闲置时间过长"**
 * （这句其实是"密码解密失败"的通用文案，不是真的超时）。
 *
 * ### ③ 公钥每次都换
 *
 * `/v2/getPubKey` 每次返回**不同**的 512 bit 模长（服务端现生成）。所以必须
 * "取公钥 → 立刻加密 → 立刻提交"，不能缓存，且要复用同一个 CookieJar
 * （JSESSIONID 绑着 execution）。
 *
 * ## 失败时的行为
 *
 * 任何一步失败都抛 [CasException]，带**可分类的原因**。调用方据此决定
 * 是提示用户改密码，还是降级到 WebView（例如出现图形验证码时）。
 */
class MjuCasClient {

    /** 登录失败的分类。调用方按这个决定 UI 文案和是否降级。 */
    enum class Reason {
        /** 学号或密码错误 */
        BAD_CREDENTIALS,

        /** 需要图形验证码 → 必须降级 WebView */
        CAPTCHA_REQUIRED,

        /** 账号被锁定（连续输错） */
        ACCOUNT_LOCKED,

        /** 认证服务端结构变了 / 密码解密失败 —— 属于我们这边要修的问题 */
        PROTOCOL_CHANGED,

        /** 网络不通、超时 */
        NETWORK,

        /** 其他 */
        UNKNOWN
    }

    class CasException(val reason: Reason, message: String, cause: Throwable? = null) :
        Exception(message, cause)

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 整个登录链共用一份 CookieJar。
     *
     * JSESSIONID 绑着 execution：换 jar 就等于换会话，execution 立刻作废。
     */
    private val jar = CasCookieJar()

    /**
     * ⚠️ 必须复用同一个 OkHttpClient。
     *
     * 除了连接池，更重要的是**连接复用**：CAS 的 flow execution 在某些部署下
     * 与建连的后端节点绑定，中途换连接可能落到另一个节点，表现为
     * "登录页面闲置时间过长"。OkHttp 默认 keep-alive，同一 client 的连续请求
     * 会走同一条连接。
     */
    private val http: OkHttpClient = MjuHttp.jwgl(jar).newBuilder()
        // 不能自动跟随：要自己看 302 里的 ticket
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * 供 OAuth2 授权链（如图书馆预约）使用的独立不跟跳转客户端：
     * 不挂 jwglSecurityInterceptor（否则 302 跳回 reserve.mju.edu.cn:7090 时会被拦截），
     * 代码层显式校验只请求 authserver.mju.edu.cn，并在收到目标 redirect 的 ?code= 时立即停止。
     */
    private val oauthHttp: OkHttpClient = MjuHttp.reserve.newBuilder()
        .cookieJar(jar)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val casBase = "https://authserver.mju.edu.cn/authserver"
    private val service = "http://jwgl.mju.edu.cn/sso/zfiotlogin"
    private val jwglHost = "jwgl.mju.edu.cn"

    /**
     * 走完整条 CAS 登录链，返回可直接喂给 [JwglxtClient.fetchCoursesWithCookie] 的 Cookie 串。
     *
     * 全程同步阻塞，调用方负责放到 IO 线程。
     */
    fun login(username: String, password: String): String {
        val cleanUser = username.trim()
        return try {
            loginOnce(cleanUser, password)
        } catch (e: CasException) {
            // 仅对协议/节点会话瞬态失败（如 CAS 集群节点切换导致「闲置时间过长」）用全新会话自动重试 1 次；
            // 绝不对真实密码错重试，避免多消耗一次账号试错次数。
            if (e.reason == Reason.PROTOCOL_CHANGED) {
                MjuCasClient().loginOnce(cleanUser, password)
            } else {
                throw e
            }
        }
    }

    private fun loginOnce(username: String, password: String): String {
        val loginUrl = "$casBase/login?service=" + URLEncoder.encode(service, "UTF-8")

        // ---- ① 取登录页，拿 execution ----
        val page = try {
            get(loginUrl)
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "连不上统一身份认证，请检查网络", e)
        }
        val execution = Regex("name=\"execution\"\\s+value=\"([^\"]+)\"")
            .find(page)?.groupValues?.getOrNull(1)
            ?: throw CasException(
                Reason.PROTOCOL_CHANGED,
                "认证页结构变了（找不到 execution），请改用网页登录"
            )

        // ⚠️ 不要用「页面里有没有 kaptcha 容器」判断验证码：
        // 那个 `<div id="kaptcha">` 是**每张登录页都有的**，平时由 CSS 隐藏，
        // 服务端需要时才用 JS 显示。按 DOM 存在性判断会 100% 误判成"需要验证码"。
        // 正确做法是等 POST 之后看服务端返回的错误文案（见 [classify]）。

        // ---- ② 取公钥（每次都不同，不能缓存） ----
        val pubKeyJson = try {
            get("$casBase/v2/getPubKey")
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "获取登录公钥失败，请检查网络", e)
        }
        val pk = runCatching { json.parseToJsonElement(pubKeyJson).jsonObject }.getOrNull()
            ?: throw CasException(Reason.PROTOCOL_CHANGED, "公钥接口返回的不是 JSON")
        val modulus = pk["modulus"]?.jsonPrimitive?.content
            ?: throw CasException(Reason.PROTOCOL_CHANGED, "公钥接口没有 modulus")
        val exponent = pk["exponent"]?.jsonPrimitive?.content ?: "10001"

        // ---- ③ 加密密码并提交 ----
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
            http.newCall(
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
            throw CasException(Reason.NETWORK, "提交登录失败，请检查网络", e)
        }

        resp.use { r ->
            val location = r.header("Location").orEmpty()
            val ticket = Regex("[?&]ticket=(ST-[^&#]+)").find(location)?.groupValues?.getOrNull(1)

            if (ticket.isNullOrBlank()) {
                val body = r.body?.string().orEmpty()
                val errMsg = extractError(body)
                throw CasException(classify(r.code, errMsg), userMessageOf(r.code, errMsg))
            }

            // ---- ④ 用 ticket 换 jwgl 会话（跟随完整 302 重定向链到 jwglxt 首页） ----
            val ticketUrl = location.toHttpUrlOrNull()?.toString()
                ?: "$service?ticket=" + URLEncoder.encode(ticket, "UTF-8")
            val (landedUrl, landedBody) = try {
                followSsoChain(ticketUrl)
            } catch (e: CasException) {
                throw e
            } catch (e: Exception) {
                throw CasException(Reason.NETWORK, "票据回跳教务失败，请检查网络", e)
            }
            if (isUnauthenticatedRedirect(landedUrl, landedBody)) {
                throw CasException(
                    Reason.PROTOCOL_CHANGED,
                    "统一身份认证票据回跳后仍停留在登录页，请改用网页登录"
                )
            }
            if (!landedUrl.contains("index_initMenu") && !landedUrl.contains("xsMain")) {
                val (menuUrl, menuBody) = runCatching {
                    followSsoChain("http://$jwglHost/jwglxt/xtgl/index_initMenu.html", landedUrl)
                }.getOrElse { landedUrl to landedBody }
                if (isUnauthenticatedRedirect(menuUrl, menuBody)) {
                    throw CasException(
                        Reason.PROTOCOL_CHANGED,
                        "教务系统未完成会话初始化（被重回登录页），请改用网页登录"
                    )
                }
            }
            val cookie = jar.headerOf(jwglHost)
            if (cookie.isBlank()) {
                throw CasException(
                    Reason.PROTOCOL_CHANGED,
                    "已登录但没拿到教务会话 Cookie，请改用网页登录"
                )
            }
            return cookie
        }
    }

    /**
     * 复用同一套闽江统一身份认证（Apereo CAS）走 OAuth2 授权链，直接拿回一次性 `code`
     * （例如图书馆预约 `oauth2.0/authorize` → `login?service=...callbackAuthorize` → `302 reserve:7090/?code=ST-...`）。
     *
     * 全程仅访问 `authserver.mju.edu.cn`，拿到回跳 `Location` 中的 `code` 即立即停止，
     * 不再发起对目标业务页面的 GET，避免浪费一次性 code。
     */
    fun loginForOAuthCode(
        username: String,
        password: String,
        authorizeUrl: String
    ): String {
        val cleanUser = username.trim()
        return try {
            loginForOAuthCodeOnce(cleanUser, password, authorizeUrl)
        } catch (e: CasException) {
            if (e.reason == Reason.PROTOCOL_CHANGED) {
                MjuCasClient().loginForOAuthCodeOnce(cleanUser, password, authorizeUrl)
            } else {
                throw e
            }
        }
    }

    private fun loginForOAuthCodeOnce(
        username: String,
        password: String,
        authorizeUrl: String
    ): String {
        // ---- ① 访问 oauth2.0/authorize，拿到 authserver 会话并跟到 login?service=...callbackAuthorize ----
        val loginUrl = try {
            val req = Request.Builder().url(authorizeUrl)
                .header("User-Agent", MjuHttp.UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .get()
                .build()
            oauthHttp.newCall(req).execute().use { r ->
                val loc = r.header("Location").orEmpty()
                extractOAuthCode(loc)?.let { return it }
                if (r.code in listOf(301, 302, 303, 307, 308) && loc.isNotBlank()) {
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

        if (!loginUrl.startsWith("https://authserver.mju.edu.cn/")) {
            throw CasException(Reason.PROTOCOL_CHANGED, "OAuth 授权未跳转到统一身份认证，请改用网页登录")
        }

        val page = try {
            getWith(oauthHttp, loginUrl)
        } catch (e: CasException) {
            throw e
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "打开统一身份认证页失败，请检查网络", e)
        }
        val execution = Regex("name=\"execution\"\\s+value=\"([^\"]+)\"")
            .find(page)?.groupValues?.getOrNull(1)
            ?: throw CasException(Reason.PROTOCOL_CHANGED, "认证页结构变了（找不到 execution），请改用网页登录")

        // ---- ② 取实时公钥 ----
        val pubKeyJson = try {
            getWith(oauthHttp, "$casBase/v2/getPubKey")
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

        // ---- ③ 裸 RSA 加密并提交 CAS 表单 ----
        val cipher = rawRsaEncrypt(password, modulus, exponent)
        val form = FormBody.Builder()
            .add("username", username)
            .add("password", cipher)
            .add("execution", execution)
            .add("_eventId", "submit")
            .add("authcode", "")
            .add("rememberMe", "false")
            .build()

        var nextUrl: String?
        try {
            oauthHttp.newCall(
                Request.Builder().url(loginUrl)
                    .header("User-Agent", MjuHttp.UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .header("Referer", loginUrl)
                    .header("Origin", "https://authserver.mju.edu.cn")
                    .post(form)
                    .build()
            ).execute().use { r ->
                val loc = r.header("Location").orEmpty()
                extractOAuthCode(loc)?.let { return it }
                if (r.code !in listOf(301, 302, 303, 307, 308) || loc.isBlank()) {
                    val body = r.body?.string().orEmpty()
                    val errMsg = extractError(body)
                    throw CasException(classify(r.code, errMsg), userMessageOf(r.code, errMsg))
                }
                nextUrl = loginUrl.toHttpUrlOrNull()?.resolve(loc)?.toString() ?: loc
            }
        } catch (e: CasException) {
            throw e
        } catch (e: Exception) {
            throw CasException(Reason.NETWORK, "提交统一身份认证失败，请检查网络", e)
        }

        // ---- ④ 仅在 authserver 域内跟随 302，拿到回跳 Location 里的 ?code= 即返回 ----
        var cur = nextUrl
        for (hop in 0 until 8) {
            val target = cur ?: break
            extractOAuthCode(target)?.let { return it }
            if (!target.startsWith("https://authserver.mju.edu.cn/")) {
                throw CasException(Reason.PROTOCOL_CHANGED, "统一身份认证跳转地址不含授权码，请改用网页登录")
            }
            val req = Request.Builder().url(target)
                .header("User-Agent", MjuHttp.UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .get()
                .build()
            val resolvedNext = try {
                oauthHttp.newCall(req).execute().use { r ->
                    val loc = r.header("Location").orEmpty()
                    extractOAuthCode(loc)?.let { return it }
                    if (r.code in listOf(301, 302, 303, 307, 308) && loc.isNotBlank()) {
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
            cur = resolvedNext
        }
        throw CasException(Reason.PROTOCOL_CHANGED, "未能自动获取图书馆授权码，请改用网页登录")
    }

    internal fun extractOAuthCode(url: String): String? {
        if (url.isBlank()) return null
        val m = Regex("[?&]code=([^&#]+)").find(url)?.groupValues?.getOrNull(1) ?: return null
        val decoded = runCatching { java.net.URLDecoder.decode(m, "UTF-8") }.getOrDefault(m)
        return decoded.takeIf { it.isNotBlank() }
    }

    /**
     * jsbn `RSAUtils.encryptedString(key, password.reversed())` 的等价实现。
     *
     * 页面里是「密码倒序 → jsbn 小端读字节」，两步抵消，净效果就是
     * **原始密码的大端整数做一次裸 RSA**。所以这里不需要真的倒序。
     *
     * 已用真实公钥对照页面 JS 的输出验证：逐字节相同。
     *
     * @param modulusHex 128 个 hex 字符（512 bit）
     * @param exponentHex 通常是 "10001"（即 65537）
     */
    internal fun rawRsaEncrypt(password: String, modulusHex: String, exponentHex: String): String {
        val m = try {
            BigInteger(modulusHex, 16)
        } catch (e: Exception) {
            throw CasException(Reason.PROTOCOL_CHANGED, "公钥格式不对（modulus 不是 hex）")
        }
        val e = try {
            BigInteger(exponentHex, 16)
        } catch (e: Exception) {
            throw CasException(Reason.PROTOCOL_CHANGED, "公钥格式不对（exponent 不是 hex）")
        }

        // jsbn: chunkSize = 2 * biHighIndex(m)，512 bit → 62 字节
        val chunk = 2 * ((m.bitLength() - 1) / 16)
        val bytes = password.toByteArray(Charsets.US_ASCII)
        if (bytes.size > chunk) {
            throw CasException(Reason.PROTOCOL_CHANGED, "密码过长（${bytes.size} > $chunk 字节）")
        }

        val c = BigInteger(1, bytes).modPow(e, m)
        // 严格对齐学校 security.js 的 RSAUtils.biToHex：
        // digitToHex 对每个 16-bit 段固定输出 4 位小写 hex（总长恒为 4 的倍数、必为偶数）。
        // 此前直接 c.toString(16) 在密文最高 4-bit 为 0 时会产出 127 位奇数长 hex（概率约 6.25%），
        // 服务端按字节解码失败或错位，导致正确密码偶发被误判为「账号密码错误 / 闲置过长」。
        val rawHex = c.toString(16)
        val paddedLen = ((rawHex.length + 3) / 4) * 4
        return rawHex.padStart(paddedLen, '0')
    }

    /**
     * 只取 `<span id="msg">…</span>` 里的错误文案。
     *
     * ⚠️ 绝对不能拿整页 HTML 去 match 关键词：登录失败后返回的就是登录页本身，
     * 里面自带 `placeholder="验证码"`、`id="kaptcha"`、`id="authcode"` —— 
     * 用整页匹配会把"密码错误"误判成"需要验证码"，然后无谓地弹 WebView。
     */
    private fun extractError(body: String): String {
        val m = Regex("id=\"msg\"[^>]*>([^<]*)<").find(body)
        return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    /**
     * 把服务端的错误文案映射成可分类原因。
     *
     * 实测发现一个重要事实：**"登录页面闲置时间过长"不是真的超时**。
     * 它是"密码解密失败"的通用文案 —— 提交明文密码就会得到这一条。
     * 所以看到它八成是我们的加密/执行上下文出了问题，而不是用户操作慢。
     */
    private fun classify(code: Int, errMsg: String): Reason = when {
        errMsg.contains("验证码") -> Reason.CAPTCHA_REQUIRED
        errMsg.contains("锁定") || errMsg.contains("次数太多") || code == 403 -> Reason.ACCOUNT_LOCKED
        errMsg.contains("用户名或密码") || errMsg.contains("密码错误") -> Reason.BAD_CREDENTIALS
        errMsg.contains("闲置时间过长") -> Reason.PROTOCOL_CHANGED
        errMsg.contains("必须录入密码") -> Reason.BAD_CREDENTIALS
        else -> Reason.UNKNOWN
    }

    private fun userMessageOf(code: Int, body: String): String = when (classify(code, body)) {
        Reason.CAPTCHA_REQUIRED -> "该账号需要图形验证码，请用网页登录"
        Reason.ACCOUNT_LOCKED -> "输错次数太多，账号已被临时锁定，请稍后再试或用网页登录"
        Reason.BAD_CREDENTIALS -> "学号或密码错误"
        Reason.PROTOCOL_CHANGED -> "认证流程对不上（可能是学校改了页面），请用网页登录"
        Reason.NETWORK -> "网络异常"
        Reason.UNKNOWN -> "登录失败（HTTP $code）"
    }

    private fun get(url: String): String = getWith(http, url)

    private fun getWith(client: OkHttpClient, url: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", MjuHttp.UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Upgrade-Insecure-Requests", "1")
            .get()
            .build()
        client.newCall(req).execute().use { r ->
            if (r.code >= 500) {
                throw CasException(Reason.NETWORK, "认证服务返回 ${r.code}")
            }
            return r.body?.string().orEmpty()
        }
    }

    /**
     * 手动跟随 SSO 票据回跳链（支持多次 302 及少量页面 meta/JS 跳转）。
     *
     * 为什么不直接放开 OkHttp 的 `followRedirects`：
     * 步骤 ③ 需要拦截 CAS 返回的 `Location: ...?ticket=ST-...`，所以共用 client 禁用了自动跟随；
     * 到步骤 ④ 必须自己把 `sso/zfiotlogin -> /jwglxt/xtgl/login_ssoLogin.html -> index_initMenu.html`
     * 整条链走完，才能把 `/jwglxt` 域下的 `JSESSIONID` / `route` 全部收入 CookieJar 并完成正方鉴权。
     */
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

            http.newCall(b.get().build()).execute().use { r ->
                if (r.code >= 500) {
                    throw CasException(Reason.NETWORK, "教务服务返回 ${r.code}")
                }
                val loc = r.header("Location")
                if (r.code in listOf(301, 302, 303, 307, 308) && !loc.isNullOrBlank()) {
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
        // 只在极短的跳转页里认 JS location，避免误伤正方主页脚本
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

    /**
     * 跨 authserver / jwgl 两个域名的 Cookie 罐。
     *
     * 不能用现成的 [JwglSession.SeededCookieJar]：那个只认一个 host，
     * 而这条链要同时接 `authserver.mju.edu.cn`（CAS 会话）和
     * `jwgl.mju.edu.cn`（业务会话）。
     */
    private class CasCookieJar : CookieJar {
        private val store = LinkedHashMap<String, Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) {
                cookies.forEach { c ->
                    // 同名 Cookie 按 domain+path 区分，避免 authserver 的
                    // JSESSIONID 覆盖掉 jwgl 的
                    store["${c.domain}|${c.path}|${c.name}"] = c
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) {
            store.values.filter { it.matches(url) }
        }

        /**
         * 取某个域名下全部有效 Cookie，拼成 `k=v; k2=v2`。
         *
         * 同名 Cookie（如 `/` 与 `/jwglxt` 各自下发过 JSESSIONID）按路径长度去重保留最优项
         * （优先 `/jwglxt`），避免把两份 JSESSIONID 一起发给正方触发会话校验失败。
         */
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

        private fun pathRank(path: String): Int = when {
            path.startsWith("/jwglxt") -> 100 + path.length
            else -> path.length
        }
    }
}
