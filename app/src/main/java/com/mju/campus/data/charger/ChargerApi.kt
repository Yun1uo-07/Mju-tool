package com.mju.campus.data.charger

import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 壹米快联（`https://www.washpayer.com`）纯只读 REST 客户端：
 * - 严格仅实现查询类只读接口（端口状态 / 设备元数据 / 余额 / 账单流水 / 充电记录），绝不包含启动充电或扣费写接口；
 * - 支持 H5 Cookie+JWT 与微信小程序鉴权四件套两种用户自有凭证；
 * - 显式区分 401（凭证失效）与 `操作过于频繁`（服务端频率限流）。
 */
class ChargerApi {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http get() = MjuHttp.charger

    class UnauthorizedException(message: String = "登录态已过期或无效，请重新导入你的 Cookie / JWT") : Exception(message)
    class RateLimitedException(message: String = "服务端提示操作过于频繁，已暂停刷新以保护账号配额，请稍后再试") : Exception(message)
    class RelayPayloadException(message: String) : Exception(message)

    /** 按顺序尝试多个国内加速镜像拉取只读快照（自动容灾，仅业务明确返回 ok=false 时中止重试）。 */
    fun fetchRelaySnapshotFromMirrors(mirrorUrls: List<String>, zone: String? = null): ChargerRelaySnapshot {
        var lastError: Exception? = null
        for (url in mirrorUrls) {
            try {
                return fetchRelaySnapshot(url, zone)
            } catch (e: RelayPayloadException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("所有快照镜像源均不可达")
    }

    /** 从项目组只读缓存中转 API（如 Cloudflare Worker / GitHub 快照镜像）一次性拉取全校充电桩实时空闲快照。 */
    fun fetchRelaySnapshot(relayBaseUrl: String, zone: String? = null): ChargerRelaySnapshot {
        if (relayBaseUrl == ChargerCatalog.BUILTIN_SNAPSHOT_KEY) {
            return fetchRelaySnapshotFromMirrors(ChargerCatalog.BUILTIN_SNAPSHOT_MIRRORS, zone)
        }
        val normalized = normalizeRelayEndpoint(relayBaseUrl)
            ?: error("中转接口地址无效，请填写 https:// 开头的项目组接口 URL")
        val urlBuilder = normalized.toHttpUrl().newBuilder()
        if (!zone.isNullOrBlank() && !normalized.endsWith(".json", ignoreCase = true)) {
            urlBuilder.addQueryParameter("zone", zone)
        }
        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json")
            .header("User-Agent", MjuHttp.UA)
            .get()
            .build()
        val (httpCode, body) = http.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty().trim()
        }
        if (httpCode >= 400) {
            error("中转服务返回 HTTP $httpCode，请检查服务是否在线或服务端 Token 是否到期")
        }
        if (!body.startsWith("{")) {
            error("中转服务返回非 JSON 数据，请确认接口地址正确")
        }
        return parseRelaySnapshot(json.parseToJsonElement(body).jsonObject)
    }

    /** 向支持 `/api/admin/token` 的自建/CF 中转服务推送最新 Token（口令鉴权，免重新部署热更新）。 */
    fun updateRelayAdminToken(relayBaseUrl: String, adminSecret: String, rawTokenInput: String): String {
        val endpoint = normalizeAdminTokenEndpoint(relayBaseUrl)
            ?: error("当前地址不支持热更新接口（仅自定义 Worker / 服务器中转支持）")
        val secret = adminSecret.trim()
        if (secret.isEmpty()) error("请填写管理口令（ADMIN_SECRET）")
        val tokenPayload = rawTokenInput.trim()
        if (tokenPayload.isEmpty()) error("请粘贴新的 Cookie 或 JWT")

        val jsonBody = buildString {
            append("{\"token\":")
            append(kotlinx.serialization.json.JsonPrimitive(tokenPayload).toString())
            append("}")
        }
        val req = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $secret")
            .header("X-Admin-Secret", secret)
            .header("User-Agent", MjuHttp.UA)
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val (httpCode, body) = http.newCall(req).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty().trim()
        }
        val root = runCatching {
            if (body.startsWith("{")) json.parseToJsonElement(body).jsonObject else null
        }.getOrNull()
        val ok = (root?.get("ok") as? JsonPrimitive)?.booleanOrNull == true
        if (httpCode in 200..299 && ok) {
            return root?.str("message").orEmpty().ifBlank { "中转服务 Token 热更新成功" }
        }
        val errMsg = root?.str("error").orEmpty().ifBlank {
            root?.str("message").orEmpty().ifBlank { "热更新失败（HTTP $httpCode）" }
        }
        error(errMsg)
    }

    internal fun normalizeAdminTokenEndpoint(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty() || trimmed == ChargerCatalog.BUILTIN_SNAPSHOT_KEY) return null
        val parsed = runCatching { trimmed.toHttpUrl() }.getOrNull() ?: return null
        if (parsed.encodedPath.endsWith(".json", ignoreCase = true)) return null
        val isHttps = parsed.scheme.equals("https", ignoreCase = true)
        val isLocalHttp = parsed.scheme.equals("http", ignoreCase = true) &&
            (parsed.host == "localhost" || parsed.host == "127.0.0.1" || parsed.host.startsWith("10.") || parsed.host.startsWith("192.168."))
        if (!isHttps && !isLocalHttp) return null
        val origin = buildString {
            append(parsed.scheme).append("://").append(parsed.host)
            val isDefaultPort = (parsed.scheme == "https" && parsed.port == 443) ||
                (parsed.scheme == "http" && parsed.port == 80)
            if (!isDefaultPort) append(":").append(parsed.port)
        }
        return "$origin/api/admin/token"
    }

    internal fun normalizeRelayEndpoint(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { trimmed.toHttpUrl() }.getOrNull() ?: return null
        val isHttps = parsed.scheme.equals("https", ignoreCase = true)
        val isLocalHttp = parsed.scheme.equals("http", ignoreCase = true) &&
            (parsed.host == "localhost" || parsed.host == "127.0.0.1" || parsed.host.startsWith("10.") || parsed.host.startsWith("192.168."))
        if (!isHttps && !isLocalHttp) return null
        return if (parsed.encodedPath.contains("/api/status") || parsed.encodedPath.endsWith(".json")) {
            trimmed
        } else {
            "$trimmed/api/status"
        }
    }

    internal fun parseRelaySnapshot(root: JsonObject): ChargerRelaySnapshot {
        val ok = (root["ok"] as? JsonPrimitive)?.booleanOrNull
        if (ok == false) {
            throw RelayPayloadException(
                root.str("error").ifBlank { root.str("message").ifBlank { "中转服务暂时不可用" } }
            )
        }
        val updatedAt = (root["updatedAt"] as? JsonPrimitive)?.longOrNull ?: 0L
        val ttl = (root["cacheTtlSec"] as? JsonPrimitive)?.longOrNull
            ?.coerceIn(0L, ChargerRelaySnapshot.DEFAULT_SNAPSHOT_TTL_MS / 1000)
        val arr = (root["devices"] as? JsonArray) ?: (root["data"] as? JsonArray) ?: JsonArray(emptyList())
        val map = LinkedHashMap<String, ChargerLiveStatus>()
        val discovered = mutableListOf<ChargerDeviceMeta>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val code = o.str("logicalCode").uppercase()
            if (code.isBlank()) continue
            val groupName = o.str("groupName")
            if (groupName.isNotBlank()) {
                discovered += ChargerDeviceMeta(
                    logicalCode = code,
                    groupName = groupName,
                    groupId = o.str("groupId"),
                    address = o.str("address").ifBlank { "闽江学院" },
                    devNo = o.str("devNo"),
                    devName = o.str("devName").ifBlank { "智能C型充电桩" },
                    isCustom = false
                )
            }
            val ports = parseRelayPorts(o["ports"])
            val online = (o["online"] as? JsonPrimitive)?.booleanOrNull
                ?: ((o.int("online") ?: 1) == 1)
            map[code] = ChargerLiveStatus(
                logicalCode = code,
                online = online,
                signal = o.int("signal") ?: 0,
                ports = ports,
                devName = o.str("devName").ifBlank { "智能C型充电桩" },
                priceDescription = o.str("priceDescription"),
                instructions = o.str("instructions"),
                updatedAt = (o["updatedAt"] as? JsonPrimitive)?.longOrNull ?: updatedAt,
                error = o.str("error").takeIf { it.isNotBlank() }
            )
        }
        return ChargerRelaySnapshot(
            updatedAt = updatedAt,
            liveMap = map,
            discoveredDevices = discovered,
            notice = root.str("notice").takeIf { it.isNotBlank() },
            ttlMillis = ttl?.times(1000) ?: ChargerRelaySnapshot.DEFAULT_SNAPSHOT_TTL_MS
        )
    }

    private fun parseRelayPorts(el: JsonElement?): List<ChargerPort> = when (el) {
        is JsonArray -> el.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val pName = o.str("portName").ifBlank { o.int("portNo")?.toString().orEmpty() }
            val pNo = o.int("portNo") ?: pName.toIntOrNull() ?: return@mapNotNull null
            val status = o.str("status").ifBlank { "unknown" }
            ChargerPort(portNo = pNo, portName = pName.ifBlank { pNo.toString() }, status = status)
        }.sortedBy { it.portNo }
        is JsonObject -> parseChargeIndex(el)
        else -> emptyList()
    }

    /** 核心空闲查询：`GET /user/device/refreshPortStatus?logicalCode=...` */
    fun refreshPortStatus(cred: ChargerCredential, logicalCode: String): ChargerLiveStatus {
        val root = getJson(cred, "/user/device/refreshPortStatus", mapOf("logicalCode" to logicalCode))
        return parsePortStatus(logicalCode, root)
    }

    /** 设备元数据查询：`GET /user/message/equipmentPara?logicalCode=...&refresh=false`（注意此接口限流较严，仅用于扫码/新增单台桩） */
    fun fetchEquipmentPara(cred: ChargerCredential, logicalCode: String): Pair<ChargerDeviceMeta, ChargerLiveStatus> {
        val root = getJson(
            cred,
            "/user/message/equipmentPara",
            mapOf("logicalCode" to logicalCode, "refresh" to "false")
        )
        return parseEquipmentPara(logicalCode, root)
    }

    /** 余额查询（只读）：`GET /user/balance?logicalCode=...` */
    fun fetchBalance(cred: ChargerCredential, sampleCode: String = "G581405"): ChargerBalance {
        val root = getJson(cred, "/user/balance", mapOf("logicalCode" to sampleCode))
        val p = root["payload"] as? JsonObject ?: JsonObject(emptyMap())
        return ChargerBalance(
            balance = p.str("balance").ifBlank { "0.00" },
            overallBalance = p.str("overallBalance").ifBlank { p.str("balance").ifBlank { "0.00" } },
            userId = p.str("userId"),
            nickname = p.str("nickname")
        )
    }

    /** 余额账单流水（只读）：`GET /user/balance/getBillList` */
    fun fetchBillList(
        cred: ChargerCredential,
        via: ChargerBillVia = ChargerBillVia.ALL,
        pageIndex: Int = 1,
        pageSize: Int = 30
    ): List<ChargerBillItem> {
        val root = getJson(
            cred,
            "/user/balance/getBillList",
            mapOf(
                "pageIndex" to pageIndex.toString(),
                "pageSize" to pageSize.toString(),
                "groupId" to "all",
                "via" to via.code
            )
        )
        return parseBillList(root)
    }

    /** 充电订单记录（只读）：`GET /user/getChargeRecord` */
    fun fetchChargeRecords(
        cred: ChargerCredential,
        pageIndex: Int = 1,
        pageSize: Int = 30
    ): List<ChargerOrderItem> {
        val root = getJson(
            cred,
            "/user/getChargeRecord",
            mapOf(
                "pageIndex" to pageIndex.toString(),
                "pageSize" to pageSize.toString(),
                "cardId" to "",
                "groupId" to ""
            )
        )
        return parseChargeRecords(root)
    }

    // ── 内部解析（internal 便于单测验证样本 JSON） ──

    internal fun parsePortStatus(logicalCode: String, root: JsonObject): ChargerLiveStatus {
        checkResultOrThrow(root)
        val payload = root["payload"] as? JsonObject ?: JsonObject(emptyMap())
        val devType = payload["devType"] as? JsonObject ?: JsonObject(emptyMap())
        val ports = parseChargeIndex(devType["chargeIndex"] as? JsonObject)
        val onlineInt = payload.int("online")
        val onlineBool = (devType["online"] as? JsonPrimitive)?.booleanOrNull
        val isOnline = when {
            onlineInt != null -> onlineInt == 1
            onlineBool != null -> onlineBool
            else -> ports.isNotEmpty()
        }
        return ChargerLiveStatus(
            logicalCode = logicalCode,
            online = isOnline,
            signal = payload.int("signal") ?: 0,
            ports = ports,
            devName = devType.str("name").ifBlank { devType.str("alias") },
            priceDescription = payload.str("priceDescription"),
            instructions = payload.str("instructions"),
            updatedAt = System.currentTimeMillis()
        )
    }

    internal fun parseEquipmentPara(logicalCode: String, root: JsonObject): Pair<ChargerDeviceMeta, ChargerLiveStatus> {
        checkResultOrThrow(root)
        val payload = root["payload"] as? JsonObject ?: JsonObject(emptyMap())
        val devType = payload["devType"] as? JsonObject ?: JsonObject(emptyMap())
        val ports = parseChargeIndex(devType["chargeIndex"] as? JsonObject)
        val onlineBool = (devType["online"] as? JsonPrimitive)?.booleanOrNull
        val onlineInt = payload.int("online")
        val isOnline = when {
            onlineInt != null -> onlineInt == 1
            onlineBool != null -> onlineBool
            else -> ports.isNotEmpty()
        }
        val code = payload.str("logicalCode").ifBlank { logicalCode }.uppercase()
        val devName = devType.str("name").ifBlank { devType.str("alias") }.ifBlank { "智能C型充电桩" }
        val meta = ChargerDeviceMeta(
            logicalCode = code,
            groupName = payload.str("groupName").ifBlank { payload.str("address").ifBlank { "自定义充电桩" } },
            groupId = payload.str("groupId"),
            address = payload.str("address"),
            devNo = payload.str("devNo"),
            devName = devName,
            isCustom = true
        )
        val status = ChargerLiveStatus(
            logicalCode = code,
            online = isOnline,
            signal = payload.int("signal") ?: 0,
            ports = ports,
            devName = devName,
            priceDescription = payload.str("priceDescription"),
            instructions = payload.str("instructions"),
            updatedAt = System.currentTimeMillis()
        )
        return meta to status
    }

    internal fun parseBillList(root: JsonObject): List<ChargerBillItem> {
        checkResultOrThrow(root)
        val payload = root["payload"] as? JsonObject ?: return emptyList()
        val arr = (payload["dataList"] as? JsonArray) ?: (payload["list"] as? JsonArray) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            val title = o.str("title").ifBlank { o.str("desc") }.ifBlank { o.str("viaName") }
                .ifBlank { o.str("typeName") }.ifBlank { "余额变动" }
            val rawAmt = o.str("money").ifBlank { o.str("amount") }.ifBlank { o.str("fee") }.ifBlank { "0.00" }
            val time = o.str("createTime").ifBlank { o.str("time") }.ifBlank { o.str("payTime") }
            val via = o.str("via").ifBlank { o.str("type") }
            val remark = o.str("groupName").ifBlank { o.str("remark") }.ifBlank { o.str("logicalCode") }
            ChargerBillItem(
                id = o.str("id").ifBlank { "bill_$idx" },
                title = title,
                amountText = rawAmt,
                timeText = time,
                via = via,
                remark = remark
            )
        }
    }

    internal fun parseChargeRecords(root: JsonObject): List<ChargerOrderItem> {
        checkResultOrThrow(root)
        val payload = root["payload"] as? JsonObject ?: return emptyList()
        val arr = (payload["dataList"] as? JsonArray) ?: (payload["list"] as? JsonArray) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            val code = o.str("logicalCode").ifBlank { o.str("devCode") }
            val group = o.str("groupName").ifBlank { o.str("address") }.ifBlank { "充电桩" }
            val port = o.str("portName").ifBlank { o.str("chargeIndex") }
            val amount = o.str("actualMoney").ifBlank { o.str("money") }.ifBlank { o.str("cost") }.ifBlank { o.str("amount") }
            val dur = o.str("useTime").ifBlank { o.str("duration") }.ifBlank { o.str("chargeTime") }
            val status = o.str("statusDesc").ifBlank { o.str("stateDesc") }.ifBlank { o.str("status") }
            val start = o.str("startTime").ifBlank { o.str("createTime") }
            val end = o.str("endTime").ifBlank { o.str("finishTime") }
            ChargerOrderItem(
                id = o.str("id").ifBlank { o.str("orderNo") }.ifBlank { "ord_$idx" },
                logicalCode = code,
                groupName = group,
                portName = port,
                amountText = amount,
                durationText = dur,
                statusText = status,
                startTime = start,
                endTime = end
            )
        }
    }

    private fun parseChargeIndex(obj: JsonObject?): List<ChargerPort> {
        if (obj == null || obj.isEmpty()) return emptyList()
        return obj.entries.mapNotNull { (k, v) ->
            val item = v as? JsonObject ?: return@mapNotNull null
            val pName = item.str("portName").ifBlank { k }
            val pNo = pName.toIntOrNull() ?: k.toIntOrNull() ?: 999
            val status = item.str("status").ifBlank { "unknown" }
            ChargerPort(portNo = pNo, portName = pName, status = status)
        }.sortedBy { it.portNo }
    }

    private fun checkResultOrThrow(root: JsonObject) {
        val res = root.int("result")
        val desc = root.str("description")
        if (res == 0) {
            if (desc.contains("频繁")) throw RateLimitedException(desc)
            if (desc.contains("登录") || desc.contains("授权") || desc.contains("token", true)) {
                throw UnauthorizedException(desc)
            }
            error(desc.ifBlank { "接口返回失败（result=0）" })
        }
    }

    // ── HTTP 基础 ──

    private fun getJson(
        cred: ChargerCredential,
        path: String,
        params: Map<String, String> = emptyMap()
    ): JsonObject {
        if (!cred.isConfigured) throw UnauthorizedException()
        val urlBuilder = "$BASE$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val builder = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json, text/plain, */*")
            .header("charset", "utf-8")
            .header("platform", cred.platform.ifBlank { if (cred.mode == ChargerAuthMode.MINI_APP) "mp-weixin" else "h5" })
            .header("jwt-auth-domain", cred.authDomain.ifBlank { if (cred.mode == ChargerAuthMode.MINI_APP) "miniw" else "MyUser" })
            .header("jwt-token", cred.jwtToken)
            .get()

        if (cred.mode == ChargerAuthMode.MINI_APP) {
            builder
                .header("User-Agent", UA_MINI)
                .header("x-user-context", cred.userContext)
                .header("Referer", "https://servicewechat.com/wxc069c6c6b47ed680/42/page-frame.html")
        } else {
            builder
                .header("User-Agent", UA_WECHAT_H5)
                .header("Referer", "$BASE/user/index.html")
                .header("Origin", BASE)
            if (cred.rawCookie.isNotBlank()) {
                builder.header("Cookie", cred.rawCookie)
            }
        }

        val (httpCode, body) = http.newCall(builder.build()).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty().trim()
        }
        if (httpCode == 401 || httpCode == 403) throw UnauthorizedException()
        if (!body.startsWith("{")) {
            error(if (httpCode >= 400) "充电桩服务异常（HTTP $httpCode）" else "服务返回非 JSON 数据")
        }
        return json.parseToJsonElement(body).jsonObject
    }

    private fun JsonObject.str(key: String): String = this[key]?.asStrOrNull().orEmpty()

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
        ?: (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonElement.asStrOrNull(): String? = when (this) {
        is JsonNull -> null
        is JsonPrimitive -> content.takeIf { it != "null" }
        else -> null
    }

    companion object {
        const val BASE = "https://www.washpayer.com"
        const val UA_WECHAT_H5 =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.50 NetType/WIFI Language/zh_CN"
        private const val UA_MINI =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.50 MiniProgramEnv/android"
    }
}
