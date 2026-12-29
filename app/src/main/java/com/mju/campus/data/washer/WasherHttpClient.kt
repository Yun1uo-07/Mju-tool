package com.mju.campus.data.washer

import android.os.Build
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 小依洗衣机 HTTP 薄客户端（`https://qtx2015.com`）。
 *
 * 严格遵循 HAR 实测请求头与字段规范：
 * - 登录、余额、计费策略、记录、联网控制与云端 BLE 授信发帧均走官方服务端；
 * - 图形验证码直接下载原图由用户手动输入，不做任何自动识别或绕过；
 * - 不涉及充值、下单或资金流转。
 */
object WasherHttpClient {

    private const val BASE = "https://qtx2015.com"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val http by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private fun deviceModelLabel(): String =
        runCatching { Build.MODEL?.takeIf { it.isNotBlank() } }.getOrNull() ?: "Android"

    private fun deviceOsVersion(): String =
        runCatching { Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } }.getOrNull() ?: "13"

    // ============================================================ 登录与验证码
    /**
     * 拉取图形验证码图片（客户端本地生成 `uuid`，直接请求 `ImageServlet/getImg?uuid=`）。
     * 服务端按传入的 `uuid` 绑定本次图形验证码答案，后续登录/发短信携带同一个 `uuid`。
     */
    fun fetchCaptcha(existingUuid: String? = null): WasherCaptcha {
        val uuid = existingUuid?.trim()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val url = "$BASE/api/ImageServlet/getImg?uuid=$uuid"
        // 官方客户端 BitMapUtil 使用 POST 请求该接口
        val postReq = Request.Builder()
            .url(url)
            .post(ByteArray(0).toRequestBody(null))
            .header("User-Agent", "okhttp/4.9.1")
            .build()
        http.newCall(postReq).execute().use { r ->
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (r.isSuccessful && bytes.size > 64) {
                return WasherCaptcha(uuid = uuid, imageBytes = bytes)
            }
            if (r.code != 405) {
                throw IOException("加载图形验证码图片失败（HTTP ${r.code}）")
            }
        }
        val getReq = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", "okhttp/4.9.1")
            .build()
        http.newCall(getReq).execute().use { r ->
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (!r.isSuccessful || bytes.size <= 64) {
                throw IOException("加载图形验证码图片失败（HTTP ${r.code}）")
            }
            return WasherCaptcha(uuid = uuid, imageBytes = bytes)
        }
    }

    /** 提交图形验证码，触发短信验证码下发。 */
    fun sendSmsCode(phone: String, uuid: String, imageCode: String): String {
        val resp = postForm(
            path = "/api/validCode/getValidCode",
            phone = phone.trim(),
            token = "",
            fields = mapOf(
                "phone" to phone.trim(),
                "uuid" to uuid.trim(),
                "validCode" to imageCode.trim()
            )
        )
        unwrapElement(resp)
        return str(resp, "msg").ifBlank { "短信验证码已发送" }
    }

    /** 手机号 + 密码 + 图形验证码登录（密码在客户端做 MD5）。 */
    fun loginWithPassword(
        phone: String,
        passwordPlain: String,
        uuid: String,
        validCode: String
    ): WasherLoginResult {
        val cleanPhone = phone.trim()
        val resp = postForm(
            path = "/api/account/pwdLogin",
            phone = cleanPhone,
            token = "",
            fields = mapOf(
                "phone" to cleanPhone,
                "password" to md5Hex(passwordPlain),
                "uuid" to uuid.trim(),
                "validCode" to validCode.trim(),
                "phoneModel" to deviceModelLabel(),
                "phoneSystemVersion" to deviceOsVersion()
            )
        )
        val obj = unwrapElement(resp) as? JsonObject
            ?: throw IOException("登录返回数据为空")
        return parseLoginResult(cleanPhone, obj, fallbackToken = "")
    }

    /** 手机号 + 短信验证码登录。 */
    fun loginWithSms(phone: String, uuid: String, smsCode: String): WasherLoginResult {
        val cleanPhone = phone.trim()
        val resp = postForm(
            path = "/api/account/codeLogin",
            phone = cleanPhone,
            token = "",
            fields = mapOf(
                "areaCode" to "",
                "phone" to cleanPhone,
                "uuid" to uuid.trim(),
                "validCode" to smsCode.trim(),
                "phoneModel" to deviceModelLabel(),
                "phoneSystemVersion" to deviceOsVersion()
            )
        )
        val obj = unwrapElement(resp) as? JsonObject
            ?: throw IOException("短信登录返回数据为空")
        return parseLoginResult(cleanPhone, obj, fallbackToken = "")
    }

    /** Token 免密校验 / 续登。 */
    fun autoLogin(phone: String, token: String): WasherLoginResult {
        val cleanPhone = phone.trim()
        val cleanToken = token.trim()
        val resp = postForm(
            path = "/api/account/autoLogin",
            phone = cleanPhone,
            token = cleanToken,
            fields = mapOf("loginType" to "1")
        )
        val obj = unwrapElement(resp) as? JsonObject
            ?: throw IOException("Token 已失效，请重新登录")
        return parseLoginResult(cleanPhone, obj, fallbackToken = cleanToken)
    }

    // ============================================================ 余额 / 设备 / 策略 / 历史
    fun getUserInfo(
        phone: String,
        token: String,
        areaCode: String = "",
        device: WasherDevice? = null
    ): WasherBalance {
        val resp = postForm(
            path = "/api/userInfo/getUserInfo",
            phone = phone,
            token = token,
            fields = mapOf("areaCode" to areaCode)
        )
        val obj = unwrapElement(resp) as? JsonObject
        return parseBalance(obj, device)
    }

    fun getDevice(phone: String, token: String, deviceName: String): WasherDevice? {
        if (deviceName.isBlank()) return null
        val resp = postForm(
            path = "/api/device/getDevice",
            phone = phone,
            token = token,
            fields = mapOf("deviceName" to deviceName.trim())
        )
        val obj = unwrapElement(resp, allowEmpty = setOf(601, 401)) as? JsonObject ?: return null
        return parseDevice(obj)
    }

    fun getStrategy(phone: String, token: String, deviceName: String): WasherPriceTable? {
        if (deviceName.isBlank()) return null
        val resp = postForm(
            path = "/api/strategyInfo/getStrategy",
            phone = phone,
            token = token,
            fields = mapOf("deviceName" to deviceName.trim())
        )
        val obj = unwrapElement(resp, allowEmpty = setOf(601, 401)) as? JsonObject ?: return null
        return parsePriceTable(obj)
    }

    fun getHistory(phone: String, token: String, page: Int = 1, size: Int = 15): List<WasherRecord> {
        val resp = postForm(
            path = "/api/operInfo/getOperList2",
            phone = phone,
            token = token,
            fields = mapOf("pageSize" to size.toString(), "pageNum" to page.toString())
        )
        val arr = unwrapElement(resp, allowEmpty = setOf(601)) as? JsonArray ?: return emptyList()
        return parseRecords(arr)
    }

    // ============================================================ 云端授权控制
    /**
     * 联网远程启动洗衣机（走小依服务端校验余额/月卡并扣费下发）。
     */
    fun controlOnline(
        phone: String,
        token: String,
        deviceName: String,
        washingMode: Int,
        waterLevel: Int
    ): String {
        val resp = postForm(
            path = "/api/ble/control",
            billable = true,
            phone = phone,
            token = token,
            fields = mapOf(
                "deviceName" to deviceName.trim(),
                "washingMode" to washingMode.toString(),
                "waterLevel" to waterLevel.toString()
            )
        )
        unwrapElement(resp)
        return str(resp, "msg").ifBlank { "启动指令已下发，请留意机器提示" }
    }

    /**
     * 云端授权 BLE 发帧接口（`/api/operInfo/bleControl`）：
     * 由小依服务端校验账号权益与设备状态后返回待写入 GATT 的帧 hex。
     *
     * @param stepType 0=建链帧，1=收到设备 PN 后推进，2=控制帧
     */
    fun fetchCloudBleFrame(
        phone: String,
        token: String,
        deviceName: String,
        washingMode: Int,
        waterLevel: Int,
        stepType: Int,
        receivedHex: String = ""
    ): String {
        val resp = postForm(
            path = "/api/operInfo/bleControl",
            phone = phone,
            token = token,
            fields = mapOf(
                "deviceName" to deviceName.trim(),
                "reviceCode" to receivedHex,
                "washingMode" to washingMode.toString(),
                "waterLevel" to waterLevel.toString(),
                "type" to stepType.toString()
            )
        )
        val obj = unwrapElement(resp)
        return when (obj) {
            is JsonPrimitive -> obj.contentOrNull.orEmpty().trim()
            is JsonObject -> str(obj, "msg").ifBlank { str(obj, "data") }
            else -> ""
        }
    }

    /** 蓝牙洗衣状态上报（`opType`: 0=开始，1=进行中，2=结束）。 */
    fun reportOper(
        phone: String,
        token: String,
        deviceName: String,
        washingMode: Int,
        waterLevel: Int,
        startTime: String,
        opType: Int,
        leftMinutes: Int = 0
    ) {
        runCatching {
            postForm(
                path = "/api/operInfo/setOper",
                phone = phone,
                token = token,
                fields = mapOf(
                    "deviceName" to deviceName.trim(),
                    "startTime" to startTime,
                    "washingMode" to washingMode.toString(),
                    "waterLevel" to waterLevel.toString(),
                    "timeRemain" to leftMinutes.toString(),
                    "type" to opType.toString()
                )
            )
        }
    }

    // ============================================================ HTTP 底层
    private fun postForm(
        path: String,
        phone: String,
        token: String,
        fields: Map<String, String>,
        billable: Boolean = false
    ): JsonObject {
        val form = FormBody.Builder()
        fields.forEach { (k, v) -> form.add(k, v) }
        val req = Request.Builder()
            .url(BASE + path)
            .post(form.build())
            .header("User-Agent", "okhttp/4.9.1")
            .header("phone", phone)
            .header("token", token)
            .header("phoneModel", deviceModelLabel())
            .build()
        val transport = if (billable) http.newBuilder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .build() else http
        transport.newCall(req).execute().use { response ->
            val text = response.body?.string().orEmpty().trim()
            if (!response.isSuccessful) {
                throw IOException("小依服务返回 HTTP ${response.code}")
            }
            if (!text.startsWith("{")) {
                throw IOException("小依服务返回了非预期响应")
            }
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw IOException("无法解析小依服务响应")
        }
    }

    internal fun unwrapElement(resp: JsonObject, allowEmpty: Set<Int> = setOf(601)): JsonElement? {
        val code = intVal(resp, "success", -1)
        if (code in allowEmpty) return null
        if (code == 1 || code == 0) return resp["rsObj"]?.takeUnless { it is JsonNull }
        val msg = str(resp, "msg").ifBlank { "请求失败（错误码 $code）" }
        throw IOException(msg)
    }

    // ============================================================ JSON 解析（可单测）
    internal fun parseLoginResult(
        phone: String,
        obj: JsonObject,
        fallbackToken: String
    ): WasherLoginResult {
        val token = str(obj, "token").ifBlank { str(obj, "accessToken") }.ifBlank { fallbackToken }
        if (token.isBlank()) throw IOException("登录成功但未返回会话 Token")
        return WasherLoginResult(
            phone = str(obj, "phone").ifBlank { phone },
            token = token,
            nickname = str(obj, "nickname"),
            areaCode = str(obj, "areaCode"),
            areaName = str(obj, "areaName")
        )
    }

    internal fun parseBalanceJson(text: String, device: WasherDevice? = null): WasherBalance {
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return parseBalance(obj, device)
    }

    internal fun parseBalance(obj: JsonObject?, device: WasherDevice? = null): WasherBalance {
        if (obj == null) {
            return WasherBalance(
                deviceRemainDays = device?.remainDays ?: 0,
                deviceBorrowMoney = device?.borrowMoney ?: 0.0
            )
        }
        return WasherBalance(
            remainMoney = dblVal(obj, "remainMoney"),
            offlineMoney = dblVal(obj, "offlineMoney"),
            returnMoney = dblVal(obj, "returnMoney"),
            cardCounts = intVal(obj, "cardCounts"),
            card1num = intVal(obj, "card1num"),
            card2num = intVal(obj, "card2num"),
            monthCount = intVal(obj, "monthCount"),
            monthMoney = dblVal(obj, "monthMoney"),
            isFreeze = intVal(obj, "isFreeze"),
            nickname = str(obj, "nickname"),
            areaCode = str(obj, "areaCode"),
            areaName = str(obj, "areaName"),
            deviceRemainDays = device?.remainDays ?: 0,
            deviceBorrowMoney = device?.borrowMoney ?: 0.0
        )
    }

    internal fun parseDeviceJson(text: String): WasherDevice? {
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        return parseDevice(obj)
    }

    internal fun parseDevice(obj: JsonObject): WasherDevice {
        val rawStatus = str(obj, "status")
        val statusCode = parseStatusCode(rawStatus, intVal(obj, "status", 0))
        val onlinePrim = obj["online"] as? JsonPrimitive
        val online = onlinePrim?.booleanOrNull
            ?: (onlinePrim?.intOrNull == 1)
            || (onlinePrim?.contentOrNull?.equals("true", ignoreCase = true) == true)
            || (onlinePrim?.contentOrNull == "1")
        return WasherDevice(
            id = str(obj, "id"),
            name = str(obj, "name").ifBlank { str(obj, "deviceName") },
            hardType = intVal(obj, "hardType"),
            type = intVal(obj, "type"),
            three = intVal(obj, "three"),
            online = online,
            statusCode = statusCode,
            areaCode = str(obj, "areaCode"),
            areaName = str(obj, "areaName"),
            remainDays = intVal(obj, "remainDays"),
            borrowMoney = dblVal(obj, "borrowMoney"),
            freezen = intVal(obj, "freezen"),
            firmwareVersion = str(obj, "freezenTime"),
            washMode = intVal(obj, "washMode"),
            waterLevel = intVal(obj, "waterLevel"),
            washStatus = intVal(obj, "washStatus"),
            leftMinutes = intVal(obj, "leftMinutes"),
            strongTime = intVal(obj, "strongTime", 60).takeIf { it > 0 } ?: 60,
            standTime = intVal(obj, "standTime", 41).takeIf { it > 0 } ?: 41,
            fastTime = intVal(obj, "fastTime", 23).takeIf { it > 0 } ?: 23,
            dryerTime = intVal(obj, "dryerTime", 15).takeIf { it > 0 } ?: 15
        )
    }

    internal fun parsePriceTableJson(text: String): WasherPriceTable {
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return WasherPriceTable()
        return parsePriceTable(obj)
    }

    internal fun parsePriceTable(obj: JsonObject): WasherPriceTable {
        val nums = obj["numStrategy"] as? JsonArray
        val firstNum = nums?.firstOrNull() as? JsonObject
        val cash = obj["cashStrategy"] as? JsonArray
        val firstCash = cash?.firstOrNull() as? JsonObject
        return WasherPriceTable(
            strong = dblVal(firstNum, "priceStrong"),
            standard = dblVal(firstNum, "priceStandard"),
            fast = dblVal(firstNum, "priceFast"),
            drain = dblVal(firstNum, "priceDrain"),
            clean = dblVal(firstNum, "priceClean"),
            defaultWash = intVal(firstNum, "defaultWash", 2),
            monthlyTotal = dblVal(firstCash, "cashTotal"),
            monthlyDays = intVal(firstCash, "dayNum"),
            deposit = dblVal(firstNum, "deposit")
        )
    }

    internal fun parseRecordsJson(text: String): List<WasherRecord> {
        val elem = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val arr = when (elem) {
            is JsonArray -> elem
            is JsonObject -> unwrapElement(elem, allowEmpty = setOf(601)) as? JsonArray
            else -> null
        } ?: return emptyList()
        return parseRecords(arr)
    }

    internal fun parseRecords(arr: JsonArray): List<WasherRecord> {
        val out = ArrayList<WasherRecord>(arr.size)
        for (elem in arr) {
            val item = elem as? JsonObject ?: continue
            out += WasherRecord(
                id = longVal(item, "id"),
                deviceName = str(item, "deviceName"),
                areaName = str(item, "areaName"),
                useType = str(item, "defineUseType"),
                detail = str(item, "washDetail"),
                statusTime = str(item, "defineUseStatus"),
                statusText = str(item, "defineUseStatusDetail"),
                price = dblVal(item, "price"),
                realPay = dblVal(item, "realPayPrice"),
                begTime = str(item, "begTime"),
                endTime = str(item, "endTime"),
                payTime = str(item, "payTime"),
                returnId = str(item, "returnId")
            )
        }
        return out
    }

    /** 兼容 hex 字符串（如 `"02"` / `"10"`）与十进制整数。 */
    internal fun parseStatusCode(raw: String, fallback: Int): Int {
        val s = raw.trim()
        if (s.isEmpty()) return fallback
        if (s.length == 2 && s.startsWith("0")) {
            return s.toIntOrNull(16) ?: fallback
        }
        return s.toIntOrNull() ?: s.toIntOrNull(16) ?: fallback
    }

    internal fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun str(obj: JsonObject?, key: String): String {
        val el = obj?.get(key) ?: return ""
        if (el is JsonNull) return ""
        return (el as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun intVal(obj: JsonObject?, key: String, default: Int = 0): Int {
        val el = obj?.get(key) ?: return default
        if (el is JsonNull) return default
        val p = el as? JsonPrimitive ?: return default
        return p.intOrNull ?: p.contentOrNull?.trim()?.toIntOrNull() ?: default
    }

    private fun longVal(obj: JsonObject?, key: String, default: Long = 0L): Long {
        val el = obj?.get(key) ?: return default
        if (el is JsonNull) return default
        val p = el as? JsonPrimitive ?: return default
        return p.longOrNull ?: p.contentOrNull?.trim()?.toLongOrNull() ?: default
    }

    private fun dblVal(obj: JsonObject?, key: String, default: Double = 0.0): Double {
        val el = obj?.get(key) ?: return default
        if (el is JsonNull) return default
        val p = el as? JsonPrimitive ?: return default
        return p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull() ?: default
    }
}
