package com.mju.sdk.passcode

import com.mju.sdk.core.MjuHttp
import com.mju.sdk.core.readResource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

/** 通行码会话失效（服务端返回 resultCode = -999 或重定向回认证页）。 */
class PassCodeAuthExpiredException(message: String = "通行码登录已失效，请重新认证") : IOException(message)

/** 通行码接口返回业务错误。 */
class PassCodeApiException(message: String) : IOException(message)

/** CAS 票据换取通行码会话的结果。 */
data class PassCodeCasExchange(
    val wxToken: String,
    val cookieHeader: String,
    val userInfo: PassCodeUserInfo?
)

/**
 * 闽江学院校园通行码纯 HTTP 客户端（`doorwx.mju.edu.cn`，纯 JVM，无 Android 依赖）。
 */
class PassCodeClient(
    private val http: OkHttpClient = MjuHttp.doorPass
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun exchangeCasTicket(ticket: String): PassCodeCasExchange {
        val cleanTicket = ticket.trim()
        if (cleanTicket.isBlank()) throw PassCodeApiException("缺少统一身份认证票据")
        val encoded = URLEncoder.encode(cleanTicket, "UTF-8")
        val noRedirectHttp = http.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        val cookies = LinkedHashMap<String, String>()
        var capturedWxToken = ""
        var curUrl = "$BASE_URL/api/wxCas/index?ticket=$encoded"
        var referer = CAS_SERVICE_URL
        var lastCode = 0

        for (hop in 0 until MAX_CAS_REDIRECT_HOPS) {
            val reqBuilder = Request.Builder()
                .url(curUrl)
                .header("User-Agent", MjuHttp.UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .header("Authorization", BASIC_AUTH)
                .header("Referer", referer)
            if (cookies.isNotEmpty()) {
                reqBuilder.header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            if (capturedWxToken.isNotBlank()) {
                reqBuilder.header("wx-token", capturedWxToken)
            }

            noRedirectHttp.newCall(reqBuilder.build()).execute().use { resp ->
                lastCode = resp.code
                mergeSetCookieHeaders(cookies, resp.headers("Set-Cookie"))
                val headerToken = resp.header("wx-token")?.trim().orEmpty()
                    .takeIf { it.isNotBlank() && !it.equals("deleteMe", ignoreCase = true) }
                if (!headerToken.isNullOrBlank()) {
                    capturedWxToken = headerToken
                }

                val location = resp.header("Location")?.trim().orEmpty()
                if (resp.code in REDIRECT_CODES && location.isNotBlank()) {
                    val resolved = resp.request.url.resolve(location)?.toString() ?: location
                    if (resolved.contains("authserver.mju.edu.cn", ignoreCase = true)) {
                        throw PassCodeAuthExpiredException(
                            "统一身份认证票据未通过校验（跳回认证页，hop=${hop + 1}, sess=${cookies.containsKey("SESSION")}），请改用网页认证"
                        )
                    }
                    referer = curUrl
                    curUrl = resolved
                    return@use
                }

                val body = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    throw PassCodeAuthExpiredException("认证票据已被拒绝（HTTP ${resp.code}）")
                }
                if (!resp.isSuccessful) {
                    throw PassCodeApiException("校园通行码认证换票失败（HTTP ${resp.code}）")
                }

                val trimmed = body.trim()
                val effectiveToken = capturedWxToken.ifBlank {
                    cookies["JSESSIONID"].orEmpty()
                        .takeIf { it.isNotBlank() && !it.equals("deleteMe", ignoreCase = true) }
                        .orEmpty()
                }

                if (trimmed.startsWith("{")) {
                    val parsedUser = parseUserInfoPayload(trimmed, allowMissingData = true)
                    if (effectiveToken.isBlank()) {
                        throw PassCodeAuthExpiredException(
                            "认证响应缺少 wx-token（hop=${hop + 1}, sess=${cookies.containsKey("SESSION")}），请改用网页认证"
                        )
                    }
                    return PassCodeCasExchange(
                        wxToken = effectiveToken,
                        cookieHeader = buildCookieHeader(cookies, effectiveToken),
                        userInfo = parsedUser
                    )
                }

                val isAuthScript = trimmed.contains("authserver.mju.edu.cn", ignoreCase = true)
                if (!isAuthScript && effectiveToken.isNotBlank()) {
                    return PassCodeCasExchange(
                        wxToken = effectiveToken,
                        cookieHeader = buildCookieHeader(cookies, effectiveToken),
                        userInfo = null
                    )
                }

                throw PassCodeAuthExpiredException(
                    "会话未建立（hop=${hop + 1}, HTTP $lastCode, sess=${cookies.containsKey("SESSION")}, tok=${effectiveToken.isNotBlank()}），请改用网页认证"
                )
            }
        }

        throw PassCodeAuthExpiredException(
            "认证跳转次数过多（HTTP $lastCode, sess=${cookies.containsKey("SESSION")}），请改用网页认证"
        )
    }

    fun fetchUserInfo(wxToken: String, cookieHeader: String): PassCodeUserInfo {
        val body = getAuthorized("$BASE_URL/api/user/getUserInfo", wxToken, cookieHeader)
        return parseUserInfoPayload(body, allowMissingData = false)
            ?: throw PassCodeApiException("未获取到校园通行证个人信息")
    }

    fun fetchMyQrcode(wxToken: String, cookieHeader: String): String {
        val body = getAuthorized(
            "$BASE_URL/api/user/getMyQrcode?isRefresh=true&refresh=true",
            wxToken,
            cookieHeader
        )
        return parseQrCodePayload(body)
    }

    fun downloadPortrait(photoPath: String, wxToken: String, cookieHeader: String): ByteArray? {
        val url = PassCodeUserInfo(photoPath = photoPath).portraitUrl(BASE_URL)
        if (url.isBlank()) return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", MjuHttp.UA)
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .header("Referer", PAGE_URL)
            .apply {
                val cookie = effectiveCookieHeader(cookieHeader, wxToken)
                if (cookie.isNotBlank()) header("Cookie", cookie)
            }
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val ct = resp.header("Content-Type").orEmpty()
                if (ct.isNotBlank() && !ct.startsWith("image/", ignoreCase = true)) return@use null
                resp.body?.byteStream()?.use { it.readResource(MAX_PORTRAIT_BYTES) }
            }
        }.getOrNull()
    }

    private fun getAuthorized(url: String, wxToken: String, cookieHeader: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", MjuHttp.UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Authorization", BASIC_AUTH)
            .header("wx-token", wxToken)
            .header("Cookie", effectiveCookieHeader(cookieHeader, wxToken))
            .header("Referer", PAGE_URL)
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) {
                throw PassCodeAuthExpiredException("通行码会话已失效（HTTP ${resp.code}）")
            }
            if (!resp.isSuccessful) {
                throw PassCodeApiException("通行码服务异常（HTTP ${resp.code}）")
            }
            return body
        }
    }

    fun parseUserInfoPayload(body: String, allowMissingData: Boolean): PassCodeUserInfo? {
        val root = parseEnvelope(body)
        val data = root["resultData"]?.takeIf { it is JsonObject }?.jsonObject
        if (data == null) {
            if (allowMissingData) return null
            throw PassCodeApiException("个人信息为空，请先在学校通行码中完成身份绑定")
        }
        return PassCodeUserInfo(
            realName = data.str("realname", "realName", "name"),
            schoolNo = data.str("schoolNo", "userNo", "account"),
            orgName = data.str("orgName", "deptName", "department"),
            mobile = data.str("mobile", "phone"),
            photoPath = data.str("photo", "avatar"),
            accessTimeStart = data.str("accessTimeStart"),
            accessTimeEnd = data.str("accessTimeEnd"),
            userType = data["type"]?.jsonPrimitive?.intOrNull ?: 0,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun parseQrCodePayload(body: String): String {
        val root = parseEnvelope(body)
        val qr = root["resultData"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (qr.isBlank()) {
            throw PassCodeApiException("服务端未返回有效通行二维码内容")
        }
        return qr
    }

    private fun parseEnvelope(body: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.isBlank()) throw PassCodeApiException("通行码接口返回空内容")
        if (trimmed.startsWith("<")) {
            throw PassCodeAuthExpiredException("会话已失效，需要重新通过统一身份认证")
        }
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            ?: throw PassCodeApiException("通行码接口返回格式异常")
        val code = root["resultCode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val msg = root["resultMsg"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (code == "-999") {
            throw PassCodeAuthExpiredException(msg.ifBlank { "未登录或会话已过期" })
        }
        if (code.isNotBlank() && code != "0") {
            throw PassCodeApiException(msg.ifBlank { "通行码接口返回错误（$code）" })
        }
        return root
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k]?.jsonPrimitive?.contentOrNull?.trim()
            if (!v.isNullOrBlank() && !v.equals("null", ignoreCase = true)) return v
        }
        return ""
    }

    companion object {
        const val BASE_URL = "http://doorwx.mju.edu.cn"
        const val PAGE_URL = "http://doorwx.mju.edu.cn/wx/myQRCode?isNotScan=true"
        const val CAS_SERVICE_URL = "http://doorwx.mju.edu.cn/wxCas/index"
        const val CAS_LOGIN_WEB_URL =
            "https://authserver.mju.edu.cn/authserver/login?service=http%3A%2F%2Fdoorwx.mju.edu.cn%2FwxCas%2Findex"
        const val BASIC_AUTH = "Basic c2FiZXI6c2FiZXJfc2VjcmV0"
        const val QR_REFRESH_SECONDS = 15
        private const val MAX_PORTRAIT_BYTES = 2 * 1024 * 1024
        private const val MAX_CAS_REDIRECT_HOPS = 6
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal fun mergeSetCookieHeaders(target: LinkedHashMap<String, String>, headers: List<String>) {
            for (h in headers) {
                val pair = h.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (value.equals("deleteMe", ignoreCase = true) || value.isBlank()) {
                    target.remove(name)
                } else {
                    target[name] = value
                }
            }
        }

        internal fun buildCookieHeader(cookies: Map<String, String>, wxToken: String): String {
            val merged = LinkedHashMap<String, String>()
            merged.putAll(cookies)
            if (wxToken.isNotBlank() && !merged.containsKey("JSESSIONID")) {
                merged["JSESSIONID"] = wxToken
            }
            if (!merged.containsKey("wxOpenId")) {
                merged["wxOpenId"] = ""
            }
            return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        fun effectiveCookieHeader(existing: String, wxToken: String): String {
            if (existing.isNotBlank()) return existing
            return if (wxToken.isNotBlank()) "JSESSIONID=$wxToken; wxOpenId=" else ""
        }
    }
}
