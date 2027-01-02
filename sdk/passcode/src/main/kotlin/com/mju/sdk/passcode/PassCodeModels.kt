package com.mju.sdk.passcode

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 校园通行证个人资料（对应 `doorwx.mju.edu.cn/api/user/getUserInfo` 与 CAS 换票响应）。 */
@Serializable
data class PassCodeUserInfo(
    val realName: String = "",
    val schoolNo: String = "",
    val orgName: String = "",
    val mobile: String = "",
    val photoPath: String = "",
    val accessTimeStart: String = "",
    val accessTimeEnd: String = "",
    val userType: Int = 0,
    val updatedAt: Long = 0L
) {
    val validityLabel: String
        get() {
            val s = accessTimeStart.trim().take(10)
            val e = accessTimeEnd.trim().take(10)
            return if (s.isNotBlank() && e.isNotBlank()) "$s 至 $e" else "未配置"
        }

    val maskedMobile: String
        get() {
            val digits = mobile.trim()
            return if (digits.length >= 11) "${digits.take(3)}****${digits.takeLast(4)}" else digits
        }

    fun isExpired(nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val start = accessTimeStart.trim()
        val end = accessTimeEnd.trim()
        if (start.isBlank() || end.isBlank()) return true
        val endMillis = parseAccessDateTimeMillis(end, endOfDayIfDateOnly = true, zone = zone) ?: return false
        return endMillis < nowMillis
    }

    fun portraitUrl(baseUrl: String = PassCodeClient.BASE_URL): String {
        val raw = photoPath.trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            return raw
        }
        val normalized = if (raw.startsWith("/")) raw else "/$raw"
        return if (normalized.startsWith("/portrait/", ignoreCase = true)) {
            baseUrl.trimEnd('/') + normalized
        } else {
            baseUrl.trimEnd('/') + "/portrait" + normalized
        }
    }

    companion object {
        private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

        internal fun parseAccessDateTimeMillis(
            raw: String,
            endOfDayIfDateOnly: Boolean,
            zone: ZoneId = ZoneId.systemDefault()
        ): Long? {
            val cleaned = raw.trim().replace('/', '-')
            if (cleaned.isBlank()) return null
            runCatching {
                val ldt = LocalDateTime.parse(cleaned, DATE_TIME_FMT)
                return ldt.atZone(zone).toInstant().toEpochMilli()
            }
            val datePart = cleaned.take(10)
            return runCatching {
                val ld = LocalDate.parse(datePart, DATE_FMT)
                val ldt = if (endOfDayIfDateOnly) ld.atTime(23, 59, 59) else ld.atStartOfDay()
                ldt.atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
    }
}

/** 校园通行码会话凭证。 */
@Serializable
data class PassCodeSession(
    val wxToken: String = "",
    val cookieHeader: String = "",
    val userInfo: PassCodeUserInfo? = null,
    val savedAt: Long = 0L
) {
    val hasToken: Boolean get() = wxToken.isNotBlank()
}

/** [MjuPassCodeSdk] 一步登录后的聚合结果。 */
data class PassCodeLoginResult(
    val session: PassCodeSession,
    val userInfo: PassCodeUserInfo,
    val qrContent: String
)
