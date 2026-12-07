package com.mju.campus.data.chaoxing

import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Request
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class SavedChaoxingPassword(
    val phone: String = "",
    val password: String = ""
)

sealed class ChaoxingLoginResult {
    data class Success(val cookie: String, val phone: String) : ChaoxingLoginResult()
    data class Failure(
        val message: String,
        val suggestWebFallback: Boolean = false
    ) : ChaoxingLoginResult()
}

/**
 * 超星学习通原生直连登录客户端（无需 WebView）：
 * - POST `https://passport2.chaoxing.com/fanyalogin`
 * - 使用超星标准 AES-128-CBC / PKCS5Padding（key = iv = `u2oh6Vu^HWe4_0Ev`）加密手机号与密码
 * - 成功后轻量预热 `i.chaoxing.com` 与 `notice.chaoxing.com`，合并完整会话 Cookie 返回
 * - 遇到验证码/滑块/短信/学校机构认证时返回 `suggestWebFallback = true`，由 UI 引导切网页兜底
 */
class ChaoxingLoginClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun login(phone: String, password: String): ChaoxingLoginResult {
        val cleanPhone = phone.trim()
        if (cleanPhone.isBlank() || password.isBlank()) {
            return ChaoxingLoginResult.Failure("请输入手机号和密码")
        }

        val jar = MemoryChaoxingCookieJar()
        val client = MjuHttp.chaoxing.newBuilder()
            .cookieJar(jar)
            .build()

        val form = FormBody.Builder()
            .add("fid", "-1")
            .add("uname", encryptAes(cleanPhone))
            .add("password", encryptAes(password))
            .add("refer", "https%3A%2F%2Fi.chaoxing.com")
            .add("t", "true")
            .add("forbidotherlogin", "0")
            .add("validate", "")
            .add("doubleFactorLogin", "0")
            .add("independentId", "0")
            .add("independentNameId", "0")
            .build()

        val loginReq = Request.Builder()
            .url(LOGIN_URL)
            .header("User-Agent", MjuHttp.UA)
            .header("Referer", LOGIN_REFERER)
            .header("Origin", "https://passport2.chaoxing.com")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form)
            .build()

        val bodyText = try {
            client.newCall(loginReq).execute().use { resp ->
                resp.body?.string().orEmpty().trim()
            }
        } catch (e: Exception) {
            return ChaoxingLoginResult.Failure("网络连接失败：${e.message ?: "请检查网络"}")
        }

        val parsed = parseLoginResponse(bodyText)
        if (parsed != null) return parsed

        // 预热 i.chaoxing.com 与 notice.chaoxing.com，补齐通知与课程域会话 Cookie
        runCatching {
            client.newCall(
                Request.Builder()
                    .url("https://i.chaoxing.com/base")
                    .header("User-Agent", MjuHttp.UA)
                    .get()
                    .build()
            ).execute().close()
        }
        runCatching {
            client.newCall(
                Request.Builder()
                    .url("https://notice.chaoxing.com/pc/notice/myNotice")
                    .header("User-Agent", MjuHttp.UA)
                    .get()
                    .build()
            ).execute().close()
        }

        val mergedCookie = jar.mergedCookieHeader()
        if (!hasValidSession(mergedCookie)) {
            return ChaoxingLoginResult.Failure(
                message = "未获取到有效会话，可能触发了二次验证",
                suggestWebFallback = true
            )
        }
        return ChaoxingLoginResult.Success(cookie = mergedCookie, phone = cleanPhone)
    }

    /** 解析 fanyalogin 响应 JSON；返回 null 表示登录成功，否则返回具体失败原因。 */
    internal fun parseLoginResponse(bodyText: String): ChaoxingLoginResult.Failure? {
        if (!bodyText.startsWith("{")) {
            return ChaoxingLoginResult.Failure(
                message = "登录接口返回异常，请改用网页兜底登录",
                suggestWebFallback = true
            )
        }
        val obj: JsonObject = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            ?: return ChaoxingLoginResult.Failure("响应解析失败，请稍后重试", suggestWebFallback = true)

        val ok = (obj["status"] as? JsonPrimitive)?.booleanOrNull == true
        if (ok) {
            val twoFactor = (obj["containTwoFactorLogin"] as? JsonPrimitive)?.booleanOrNull == true
            if (twoFactor) {
                return ChaoxingLoginResult.Failure(
                    message = "账号已开启双因子安全验证，请点击下方「网页兜底登录」完成验证",
                    suggestWebFallback = true
                )
            }
            return null
        }

        val msg = ((obj["msg2"] as? JsonPrimitive)?.content.orEmpty())
            .ifBlank { (obj["msg"] as? JsonPrimitive)?.content.orEmpty() }
            .ifBlank { "登录失败，请检查账号或密码" }
        val suggestWeb = msg.contains("验证") ||
            msg.contains("滑块") ||
            msg.contains("短信") ||
            msg.contains("机构") ||
            msg.contains("安全") ||
            msg.contains("频繁")
        return ChaoxingLoginResult.Failure(message = msg, suggestWebFallback = suggestWeb)
    }

    private fun hasValidSession(cookie: String): Boolean =
        cookie.contains("_uid=") || cookie.contains("UID=") || cookie.contains("uf=") || cookie.contains("_d=")

    private class MemoryChaoxingCookieJar : CookieJar {
        private val store = LinkedHashMap<String, Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) {
                for (c in cookies) {
                    if (c.value.isBlank() || c.value == "deleted") {
                        store.remove(c.name)
                    } else {
                        store[c.name] = c
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            synchronized(store) {
                return store.values.filter { c ->
                    val host = url.host.lowercase()
                    val domain = c.domain.lowercase().trimStart('.')
                    host == domain || host.endsWith(".$domain")
                }
            }
        }

        fun mergedCookieHeader(): String = synchronized(store) {
            store.values.joinToString("; ") { "${it.name}=${it.value}" }
        }
    }

    companion object {
        private const val LOGIN_URL = "https://passport2.chaoxing.com/fanyalogin"
        private const val LOGIN_REFERER =
            "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com"
        private const val TRANSFER_KEY = "u2oh6Vu^HWe4_AES"
        private const val BASE64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        /** 超星 passport2 标准 AES-128-CBC / PKCS5Padding 加密 + Base64（兼容全 Android API 与 JVM 单测）。 */
        internal fun encryptAes(plain: String): String {
            val keyBytes = TRANSFER_KEY.toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            return encodeBase64(encrypted)
        }

        internal fun encodeBase64(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val out = StringBuilder(((bytes.size + 2) / 3) * 4)
            var i = 0
            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
                val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
                out.append(BASE64_CHARS[b0 ushr 2])
                out.append(BASE64_CHARS[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                out.append(if (i + 1 < bytes.size) BASE64_CHARS[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                out.append(if (i + 2 < bytes.size) BASE64_CHARS[b2 and 0x3F] else '=')
                i += 3
            }
            return out.toString()
        }
    }
}
