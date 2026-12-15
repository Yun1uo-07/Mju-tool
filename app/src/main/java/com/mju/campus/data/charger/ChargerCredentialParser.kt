package com.mju.campus.data.charger

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/**
 * 智能多格式充电桩凭证解析器：
 * 自动兼容以下 4 种常见粘贴格式，免去用户手动拆分 Cookie 与 jwt-token：
 * 1. 完整浏览器/抓包 Cookie 串（如 `acw_tc=...; jwt_auth_domain=MyUser; MyUser_session_id=eyJ...`）
 * 2. cURL 命令或原始 HTTP 请求头片段（自动识别 `-H 'jwt-token: ...'` / `x-user-context` / `Cookie`）
 * 3. 单条 HS256 JWT 字符串（`eyJ...eyJ...sig`），自动包装为 H5 Cookie + jwt-token
 * 4. 微信 WebView `CookieManager.getCookie("https://www.washpayer.com")` 导出的 Cookie 串
 */
object ChargerCredentialParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val JWT_REGEX = Regex("""(eyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,})""")
    private val HEADER_JWT_REGEX = Regex("""(?im)(?:^|['"\s])jwt-token\s*:\s*([^\r\n'"]+)""")
    private val HEADER_CTX_REGEX = Regex("""(?im)(?:^|['"\s])x-user-context\s*:\s*([^\r\n'"]+)""")
    private val HEADER_DOMAIN_REGEX = Regex("""(?im)(?:^|['"\s])jwt-auth-domain\s*:\s*([^\r\n'"]+)""")
    private val HEADER_PLATFORM_REGEX = Regex("""(?im)(?:^|['"\s])platform\s*:\s*([^\r\n'"]+)""")
    private val HEADER_COOKIE_REGEX = Regex("""(?im)(?:^|['"\s])cookie\s*:\s*([^\r\n'"]+)""")
    private val CURL_COOKIE_FLAG_REGEX = Regex("""(?m)(?:-b|--cookie)\s+['"]([^'"]+)['"]""")

    fun parse(rawInput: String, nowMs: Long = System.currentTimeMillis()): Result<ChargerCredential> {
        val text = rawInput.trim()
        if (text.isEmpty()) {
            return Result.failure(IllegalArgumentException("请粘贴你的 Cookie、JWT 或 cURL 请求头"))
        }

        val headerJwt = HEADER_JWT_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val headerCtx = HEADER_CTX_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val headerDomain = HEADER_DOMAIN_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val headerPlatform = HEADER_PLATFORM_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val headerCookie = HEADER_COOKIE_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()
            ?: CURL_COOKIE_FLAG_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()

        // 1) 若检测到微信小程序四件套（含 x-user-context + jwt-token）
        if (headerCtx.isNotBlank() && (headerJwt.isNotBlank() || JWT_REGEX.containsMatchIn(text))) {
            val token = headerJwt.ifBlank { JWT_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty() }
            if (token.isBlank()) {
                return Result.failure(IllegalArgumentException("检测到 x-user-context，但未找到有效的 jwt-token"))
            }
            return Result.success(
                ChargerCredential(
                    mode = ChargerAuthMode.MINI_APP,
                    jwtToken = token,
                    rawCookie = headerCookie.orEmpty(),
                    userContext = headerCtx,
                    authDomain = headerDomain.ifBlank { "miniw" },
                    platform = headerPlatform.ifBlank { "mp-weixin" },
                    expiresAtSec = decodeJwtExpSec(token),
                    savedAt = nowMs
                )
            )
        }

        // 2) H5 Cookie / 原始 Cookie 串 / cURL Cookie / 裸 JWT
        val looksLikeCookie = headerCookie != null ||
            (text.contains("=") && (text.contains(";") || text.contains("session_id", ignoreCase = true) || text.contains("jwt_auth_domain", ignoreCase = true)))

        val cookieStr = when {
            !headerCookie.isNullOrBlank() -> headerCookie
            looksLikeCookie && !text.contains("\n") -> text.removePrefix("Cookie:").removePrefix("cookie:").trim()
            else -> ""
        }

        val extractedJwt = headerJwt.ifBlank {
            extractSessionJwtFromCookie(cookieStr)
                .ifBlank { JWT_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty() }
        }

        if (extractedJwt.isBlank()) {
            return Result.failure(
                IllegalArgumentException(
                    "未识别到有效登录令牌（需包含 MyUser_session_id=eyJ... 或 jwt-token）。仅含 acw_tc / gdt_fp 无法通过鉴权。"
                )
            )
        }

        val domain = headerDomain.ifBlank {
            extractCookieValue(cookieStr, "jwt_auth_domain").ifBlank { "MyUser" }
        }
        val normalizedCookie = normalizeH5Cookie(cookieStr, domain, extractedJwt)

        return Result.success(
            ChargerCredential(
                mode = ChargerAuthMode.H5_COOKIE,
                jwtToken = extractedJwt,
                rawCookie = normalizedCookie,
                userContext = "",
                authDomain = domain,
                platform = "h5",
                expiresAtSec = decodeJwtExpSec(extractedJwt),
                savedAt = nowMs
            )
        )
    }

    /** 从 Cookie 串中优先提取 `MyUser_session_id`（或其他以 `eyJ` 开头的会话 JWT） */
    private fun extractSessionJwtFromCookie(cookie: String): String {
        if (cookie.isBlank()) return ""
        val pairs = cookie.split(";").mapNotNull { seg ->
            val idx = seg.indexOf('=')
            if (idx <= 0) null else seg.substring(0, idx).trim() to seg.substring(idx + 1).trim()
        }
        pairs.firstOrNull { (k, v) -> k.equals("MyUser_session_id", ignoreCase = true) && JWT_REGEX.matches(v) }
            ?.let { return it.second }
        pairs.firstOrNull { (_, v) -> JWT_REGEX.matches(v) }?.let { return it.second }
        return JWT_REGEX.find(cookie)?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun extractCookieValue(cookie: String, key: String): String {
        if (cookie.isBlank()) return ""
        return cookie.split(";").mapNotNull { seg ->
            val idx = seg.indexOf('=')
            if (idx <= 0) null else seg.substring(0, idx).trim() to seg.substring(idx + 1).trim()
        }.firstOrNull { (k, _) -> k.equals(key, ignoreCase = true) }?.second.orEmpty()
    }

    private fun normalizeH5Cookie(rawCookie: String, domain: String, jwt: String): String {
        if (rawCookie.isBlank()) {
            return "jwt_auth_domain=$domain; MyUser_session_id=$jwt"
        }
        val parts = mutableListOf<String>()
        var hasDomain = false
        var hasJwt = false
        for (seg in rawCookie.split(";")) {
            val s = seg.trim()
            if (s.isEmpty() || !s.contains("=")) continue
            val k = s.substringBefore("=").trim()
            val v = s.substringAfter("=").trim()
            if (k.equals("jwt_auth_domain", ignoreCase = true)) hasDomain = true
            if (v == jwt || k.equals("MyUser_session_id", ignoreCase = true)) hasJwt = true
            parts += "$k=$v"
        }
        if (!hasDomain) parts.add(0, "jwt_auth_domain=$domain")
        if (!hasJwt) parts.add("MyUser_session_id=$jwt")
        return parts.joinToString("; ")
    }

    /** 解码 JWT payload 中的 `exp`（Unix 秒级时间戳），失败返回 0。 */
    fun decodeJwtExpSec(jwt: String): Long {
        val segs = jwt.trim().split('.')
        if (segs.size < 2) return 0L
        return runCatching {
            val b64 = segs[1].replace('-', '+').replace('_', '/').let { s ->
                val pad = (4 - s.length % 4) % 4
                s + "=".repeat(pad)
            }
            val payloadBytes = Base64.getDecoder().decode(b64)
            val obj = json.parseToJsonElement(String(payloadBytes, Charsets.UTF_8)).jsonObject
            (obj["exp"] as? JsonPrimitive)?.longOrNull ?: 0L
        }.getOrDefault(0L)
    }
}
