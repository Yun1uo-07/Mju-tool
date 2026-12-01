package com.mju.campus.data.whq

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 微后勤微信会话 Cookie 智能解析器。
 *
 * 目标是把「从抓包里抠 PHPSESSID」的门槛压到最低，支持用户直接传入：
 * 1. 标准 Cookie 串：`PHPSESSID=...; 4581___multiid=289`
 * 2. 抓包软件复制的整段 HTTP 请求头（含 `Cookie: ...` 或多行 Header）
 * 3. `curl ... -H 'cookie: ...'` / `-b '...'` 命令
 * 4. Reqable / Chrome / Charles 导出的 `.har` 文件全文
 * 5. 纯 32 位 `PHPSESSID` 值（自动补全 `PHPSESSID=` 与默认 `4581___multiid=289`）
 */
object WhqCookieParser {

    private const val DEFAULT_MULTI_ID = "289"

    private val phpSessIdRegex = Regex("""(?:^|[;\s'"`])PHPSESSID\s*=\s*([A-Za-z0-9,_-]{12,128})""")
    private val multiIdRegex = Regex("""(?:^|[;\s'"`])4581___multiid\s*=\s*([A-Za-z0-9_-]{1,32})""")
    private val bareTokenRegex = Regex("""^[A-Za-z0-9]{24,64}$""")
    private val jsonParser = Json { ignoreUnknownKeys = true }

    data class ParsedCookie(
        val cookieHeader: String,
        val phpSessId: String,
        val multiId: String,
        val sourceHint: String
    )

    fun parse(rawInput: String): ParsedCookie? {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return null

        // 1) HAR JSON（优先找 weihouqin.cn 的 getelec / rechargeelec 请求）
        if (raw.startsWith("{")) {
            parseHar(raw)?.let { return it }
        }

        // 2) 文本 / 请求头 / cURL / Cookie 串里直接匹配键值
        val sessMatch = phpSessIdRegex.find(raw)
        if (sessMatch != null) {
            val sessId = sessMatch.groupValues[1]
            val multiId = multiIdRegex.find(raw)?.groupValues?.get(1) ?: DEFAULT_MULTI_ID
            val hint = when {
                raw.contains("curl ", ignoreCase = true) -> "cURL 命令"
                raw.contains('\n') -> "请求头"
                else -> "Cookie"
            }
            return ParsedCookie(
                cookieHeader = "PHPSESSID=$sessId; 4581___multiid=$multiId",
                phpSessId = sessId,
                multiId = multiId,
                sourceHint = hint
            )
        }

        // 3) 纯 PHPSESSID 值（例如直接复制了 32 位十六进制值）
        val compact = raw.trim('"', '\'', ' ', '\r', '\n')
        if (bareTokenRegex.matches(compact)) {
            return ParsedCookie(
                cookieHeader = "PHPSESSID=$compact; 4581___multiid=$DEFAULT_MULTI_ID",
                phpSessId = compact,
                multiId = DEFAULT_MULTI_ID,
                sourceHint = "PHPSESSID 纯值"
            )
        }

        return null
    }

    /** 脱敏展示，方便用户在界面确认已导入哪个会话。 */
    fun mask(cookie: String): String {
        val sessId = phpSessIdRegex.find(cookie)?.groupValues?.get(1) ?: return "已保存会话"
        val masked = if (sessId.length <= 8) "****"
        else "${sessId.take(4)}****${sessId.takeLast(4)}"
        return "PHPSESSID=$masked"
    }

    private fun parseHar(harText: String): ParsedCookie? {
        val root = runCatching { jsonParser.parseToJsonElement(harText).jsonObject }.getOrNull()
            ?: return null
        val entries = root["log"]?.let { runCatching { it.jsonObject["entries"]?.jsonArray }.getOrNull() }
            ?: return null

        var fallback: ParsedCookie? = null
        for (element in entries) {
            val entry = runCatching { element.jsonObject }.getOrNull() ?: continue
            val req = runCatching { entry["request"]?.jsonObject }.getOrNull() ?: continue
            val url = req.stringProp("url")
            if (!url.contains("weihouqin.cn", ignoreCase = true)) continue

            val cookies = LinkedHashMap<String, String>()
            val cookieArr = runCatching { req["cookies"]?.jsonArray }.getOrNull()
            if (cookieArr != null) {
                for (itemEl in cookieArr) {
                    val item = runCatching { itemEl.jsonObject }.getOrNull() ?: continue
                    val name = item.stringProp("name")
                    val value = item.stringProp("value")
                    if (name.isNotBlank() && value.isNotBlank()) {
                        cookies[name] = value
                    }
                }
            }
            if (!cookies.containsKey("PHPSESSID")) {
                val headersArr = runCatching { req["headers"]?.jsonArray }.getOrNull()
                if (headersArr != null) {
                    for (hEl in headersArr) {
                        val h = runCatching { hEl.jsonObject }.getOrNull() ?: continue
                        if (h.stringProp("name").equals("cookie", ignoreCase = true)) {
                            h.stringProp("value").split(";").forEach { part ->
                                val idx = part.indexOf('=')
                                if (idx > 0) {
                                    val k = part.substring(0, idx).trim()
                                    val v = part.substring(idx + 1).trim()
                                    if (k.isNotBlank() && v.isNotBlank()) cookies[k] = v
                                }
                            }
                        }
                    }
                }
            }

            val sessId = cookies["PHPSESSID"]?.takeIf { it.isNotBlank() } ?: continue
            val multiId = cookies["4581___multiid"]?.takeIf { it.isNotBlank() } ?: DEFAULT_MULTI_ID
            val parsed = ParsedCookie(
                cookieHeader = "PHPSESSID=$sessId; 4581___multiid=$multiId",
                phpSessId = sessId,
                multiId = multiId,
                sourceHint = "HAR 文件"
            )
            if (url.contains("getelec", ignoreCase = true) || url.contains("rechargeelec", ignoreCase = true)) {
                return parsed
            }
            fallback = parsed
        }
        return fallback
    }

    private fun JsonObject.stringProp(key: String): String =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
}
