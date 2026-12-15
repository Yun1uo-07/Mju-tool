package com.mju.campus.data.shower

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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 趣智校园 HTTP 客户端（复用 MjuHttp + kotlinx.serialization，零新增依赖）。
 *
 * 严格遵守：
 * 1. HTTP 200 不等于成功，统一解包 JSON 顶层 `success` / `errorCode` / `errorMessage`；
 * 2. GET/POST 均通过 [ShowerSession.fields] 同时传递 `telephone` 与 `telPhone`；
 * 3. 请求最小间隔节流，避免高频撞阿里云盾；
 * 4. 金额单位严格区分 `Li`（厘）与 `Yuan`（元）。
 */
class ShowerHttpClient(
    private val sessionProvider: () -> ShowerSession
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client: OkHttpClient = MjuHttp.plain.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val throttleLock = Any()
    @Volatile
    private var lastRequestAt = 0L

    private fun throttle(minIntervalMs: Long = ShowerConstants.MIN_REQUEST_INTERVAL_MS) {
        synchronized(throttleLock) {
            val now = System.currentTimeMillis()
            val wait = minIntervalMs - (now - lastRequestAt)
            if (wait > 0) {
                try {
                    Thread.sleep(wait)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            lastRequestAt = System.currentTimeMillis()
        }
    }

    private fun buildRequest(
        method: String,
        path: String,
        params: Map<String, String>,
        withAuth: Boolean,
        overrideSession: ShowerSession? = null
    ): Request {
        val session = if (withAuth) (overrideSession ?: sessionProvider()) else ShowerSession.EMPTY
        val all = if (withAuth) session.fields() + params else params

        val builder = Request.Builder()
            .header("User-Agent", ShowerConstants.USER_AGENT)
            .header("Accept-Encoding", "identity")
            .header("charset", "utf-8")

        if (withAuth && session.projectId > 0L) {
            builder.header("Config-Project", session.projectId.toString())
            builder.header("Config-Keys", ShowerConstants.CONFIG_KEYS)
        }

        if (method == "GET") {
            val urlBuilder = (ShowerConstants.BASE_URL + path).toHttpUrlOrNull()?.newBuilder()
                ?: throw IllegalStateException("非法 URL: $path")
            all.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            builder.url(urlBuilder.build()).get()
        } else {
            val form = FormBody.Builder()
            all.forEach { (k, v) -> form.add(k, v) }
            builder.url(ShowerConstants.BASE_URL + path)
                .header("content-type", "application/x-www-form-urlencoded")
                .post(form.build())
        }
        return builder.build()
    }

    private fun executeRaw(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        withAuth: Boolean = true,
        overrideSession: ShowerSession? = null,
        minIntervalMs: Long = ShowerConstants.MIN_REQUEST_INTERVAL_MS
    ): JsonObject {
        if (minIntervalMs > 0L) throttle(minIntervalMs)
        val req = buildRequest(method, path, params, withAuth, overrideSession)
        val (httpCode, body) = client.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.string() ?: "")
        }
        if (httpCode == 401 || httpCode == 403) {
            throw ShowerApiException(ShowerErrorCode.SESSION_EXPIRED, "登录已失效", path, withAuth = withAuth)
        }
        if (httpCode == 404) {
            throw ShowerApiException(-404, "接口不存在", path, withAuth = withAuth)
        }
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw ShowerApiException(-1, "服务端返回非 JSON 数据", path, withAuth = withAuth)
        }
        return root
    }

    private fun executeData(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        withAuth: Boolean = true,
        overrideSession: ShowerSession? = null,
        minIntervalMs: Long = ShowerConstants.MIN_REQUEST_INTERVAL_MS
    ): JsonElement? {
        val root = executeRaw(method, path, params, withAuth, overrideSession, minIntervalMs)
        val ok = root["success"]?.asBool() == true
        if (!ok) {
            val code = root["errorCode"]?.asInt() ?: -1
            val msg = root["errorMessage"]?.asStr()
                ?: root["msg"]?.asStr()
                ?: ""
            throw ShowerApiException(code, msg, path, withAuth = withAuth)
        }
        val data = root["data"]
        return if (data == null || data is JsonNull) null else data
    }

    private inline fun <T> guarded(snHint: String = "", block: () -> T): ShowerResult<T> = try {
        ShowerResult.Ok(block())
    } catch (e: ShowerApiException) {
        mapError(e, snHint)
    } catch (e: IOException) {
        ShowerResult.Network(e)
    } catch (e: Exception) {
        ShowerResult.Network(e)
    }

    internal fun mapError(e: ShowerApiException, snHint: String = ""): ShowerResult<Nothing> {
        val msg = e.message
        if (e.withAuth && e.code == ShowerErrorCode.SESSION_EXPIRED) {
            return if (msg.contains("项目权限")) {
                ShowerResult.NoProjectAccess(sessionProvider().projectId.toString())
            } else {
                ShowerResult.SessionExpired
            }
        }
        // 非 8 错误码但文案明确提示登录失效/过期/挤号时（仅针对需鉴权接口，避免把登录/发验证码错误误判成 SessionExpired）
        if (e.withAuth &&
            e.code != ShowerErrorCode.BAD_PASSWORD &&
            e.code != ShowerErrorCode.ACCOUNT_LOCKED &&
            e.code != ShowerErrorCode.SMS_EXPIRED &&
            isKickOutMessage(msg)
        ) {
            return ShowerResult.SessionExpired
        }
        return when (e.code) {
            ShowerErrorCode.ACCOUNT_LOCKED -> ShowerResult.AccountLocked
            ShowerErrorCode.BAD_PASSWORD -> ShowerResult.BadCredentials
            ShowerErrorCode.SMS_EXPIRED -> ShowerResult.SmsCodeExpired
            ShowerErrorCode.DEVICE_OFFLINE -> ShowerResult.DeviceOffline(snHint, msg)
            ShowerErrorCode.DEVICE_BUSY -> ShowerResult.DeviceBusy(snHint, msg)
            ShowerErrorCode.DEVICE_NOT_FOUND -> ShowerResult.DeviceNotFound(snHint)
            else -> ShowerResult.Remote(e.code, msg)
        }
    }

    private fun isKickOutMessage(msg: String): Boolean {
        if (msg.isBlank()) return false
        return KICK_KEYWORDS.any { msg.contains(it, ignoreCase = true) }
    }

    // ══════════════════════════════════════════════════════════
    //  登录与短信验证码
    // ══════════════════════════════════════════════════════════

    fun sendSmsCode(telephone: String, typeId: Int = 3): ShowerResult<Unit> = guarded {
        executeData(
            method = "GET",
            path = "/user/verification/code/get",
            params = mapOf(
                "telephone" to telephone.trim(),
                "secret" to ShowerCrypto.smsSecret(telephone.trim()),
                "typeId" to typeId.toString(),
                "platform" to "1"
            ),
            withAuth = false,
            minIntervalMs = 500L
        )
        Unit
    }

    fun loginByPassword(telephone: String, password: String): ShowerResult<ShowerSession> = guarded {
        val cleanPhone = telephone.trim()
        val data = executeData(
            method = "POST",
            path = "/user/login",
            params = mapOf(
                "telephone" to cleanPhone,
                "password" to ShowerCrypto.encryptPassword(password),
                "phoneSystem" to ShowerConstants.PHONE_SYSTEM,
                "type" to "0",
                "version" to ShowerConstants.CLIENT_VERSION
            ),
            withAuth = false,
            minIntervalMs = 500L
        )?.asObj() ?: throw ShowerApiException(-1, "登录响应为空", "/user/login", withAuth = false)
        parseLoginSession(data, cleanPhone)
    }

    fun loginBySms(telephone: String, smsCode: String): ShowerResult<ShowerSession> = guarded {
        val cleanPhone = telephone.trim()
        val data = executeData(
            method = "POST",
            path = "/user/registerAndLogin",
            params = mapOf(
                "telephone" to cleanPhone,
                "smsCode" to smsCode.trim(),
                "type" to "5",
                "phoneSystem" to ShowerConstants.PHONE_SYSTEM,
                "version" to ShowerConstants.CLIENT_VERSION
            ),
            withAuth = false,
            minIntervalMs = 500L
        )?.asObj() ?: throw ShowerApiException(-1, "登录响应为空", "/user/registerAndLogin", withAuth = false)
        parseLoginSession(data, cleanPhone)
    }

    private fun parseLoginSession(obj: JsonObject, fallbackPhone: String): ShowerSession {
        val ua = obj["userAccount"]?.asObj()
            ?: throw ShowerApiException(-1, "未获取到账户信息", "/user/login")
        val loginCode = obj["loginCode"]?.asStr().orEmpty()
        if (loginCode.isBlank()) throw ShowerApiException(-1, "缺少会话令牌", "/user/login")
        return ShowerSession(
            loginCode = loginCode,
            userId = obj["userId"]?.asLong() ?: ua["userId"]?.asLong() ?: 0L,
            accountId = ua["accountId"]?.asLong() ?: 0L,
            projectId = ua["projectId"]?.asLong() ?: 0L,
            telephone = obj["telephone"]?.asStr()?.takeIf { it.isNotBlank() } ?: fallbackPhone
        )
    }

    // ══════════════════════════════════════════════════════════
    //  账户、余额与项目
    // ══════════════════════════════════════════════════════════

    data class WalletSnapshot(val real: Money, val given: Money)

    fun getWallet(overrideSession: ShowerSession? = null): ShowerResult<WalletSnapshot> = guarded {
        val obj = executeData("GET", "/account/wallet", overrideSession = overrideSession)?.asObj()
            ?: throw ShowerApiException(-1, "钱包数据为空", "/account/wallet")
        // 优先使用服务端已格式化的元字符串，避免不同学校 accountRealMoney 厘/元口径混用
        val realMoney = obj["accountRealMoneyStr"]?.asStr()?.let { Money.fromYuan(it) }
            ?: obj["money"]?.asStr()?.let { Money.fromYuan(it) }
            ?: parseAmbiguousWalletField(obj["accountRealMoney"])
            ?: Money.ZERO
        val givenMoney = obj["accountGivenMoneyStr"]?.asStr()?.let { Money.fromYuan(it) }
            ?: parseAmbiguousWalletField(obj["accountGivenMoney"])
            ?: Money.ZERO
        WalletSnapshot(real = realMoney, given = givenMoney)
    }

    private fun parseAmbiguousWalletField(el: JsonElement?): Money? {
        val prim = el as? JsonPrimitive ?: return null
        val raw = prim.content
        return if (raw.contains('.')) {
            Money.fromYuan(raw)
        } else {
            raw.toLongOrNull()?.let { Money.fromLi(it) }
        }
    }

    data class CampusBalanceInfo(
        val studentNo: String?,
        val studentName: String?,
        val amount: Money?,
        val signed: Boolean
    )

    fun getCampusBalance(overrideSession: ShowerSession? = null): ShowerResult<CampusBalanceInfo> = guarded {
        val obj = executeData("GET", "/settlement/campus/userInfo", overrideSession = overrideSession)?.asObj()
            ?: return@guarded CampusBalanceInfo(null, null, null, false)
        val signStatus = obj["signStatus"]?.asInt() ?: 0
        val amount = if (signStatus == 0) null else obj["amount"]?.asStr()?.let { Money.fromYuan(it) }
        CampusBalanceInfo(
            studentNo = obj["studentNumber"]?.asStr(),
            studentName = obj["studentName"]?.asStr(),
            amount = amount,
            signed = signStatus == 1
        )
    }

    data class AccountBasicInfo(val name: String?, val studentNo: String?, val telephone: String?)

    fun getAccountInfo(overrideSession: ShowerSession? = null): ShowerResult<AccountBasicInfo> = guarded {
        val obj = executeData("GET", "/account/info", overrideSession = overrideSession)?.asObj()
            ?: return@guarded AccountBasicInfo(null, null, null)
        AccountBasicInfo(
            name = obj["name"]?.asStr(),
            studentNo = obj["idCardNumber"]?.asStr(),
            telephone = obj["telephone"]?.asStr()
        )
    }

    fun getProjectName(overrideSession: ShowerSession? = null): ShowerResult<String?> = guarded {
        val obj = executeData("GET", "/project/info/triple", overrideSession = overrideSession)?.asObj()
        obj?.get("projectName")?.asStr()
    }

    fun getProjects(): ShowerResult<List<ShowerProjectAccount>> = guarded {
        val arr = executeData("GET", "/user/project/list")?.asArr() ?: return@guarded emptyList()
        arr.mapNotNull { el ->
            val o = el.asObj() ?: return@mapNotNull null
            val pid = o["projectId"]?.asLong() ?: return@mapNotNull null
            val aid = o["accountId"]?.asLong() ?: return@mapNotNull null
            ShowerProjectAccount(
                userId = o["userId"]?.asLong() ?: 0L,
                projectId = pid,
                accountId = aid
            )
        }
    }

    // ══════════════════════════════════════════════════════════
    //  设备查询
    // ══════════════════════════════════════════════════════════

    fun getDeviceByMac(mac: String): ShowerResult<ShowerDevice?> = guarded {
        val obj = executeData(
            method = "GET",
            path = "/device/info/mac",
            params = mapOf("macAddress" to mac),
            minIntervalMs = 300L
        )?.asObj() ?: return@guarded null

        val sn = obj["snCode"]?.asStr().orEmpty()
        val macAddr = obj["macAddress"]?.asStr().orEmpty()
        if (sn.isBlank() && macAddr.isBlank()) return@guarded null

        ShowerDevice(
            deviceId = obj["deviceId"]?.asLong() ?: 0L,
            snCode = sn,
            macAddress = macAddr.ifBlank { mac },
            realMac = obj["realMac"]?.asStr()?.takeIf { it.isNotBlank() },
            rawName = obj["deviceName"]?.asStr()
                ?: obj["deviceDesc"]?.asStr()
                ?: sn,
            bigTypeId = obj["bigTypeId"]?.asInt() ?: 0,
            smallTypeId = obj["smallTypeId"]?.asInt() ?: 0,
            projectId = obj["projectId"]?.asLong() ?: sessionProvider().projectId,
            projectName = obj["projectName"]?.asStr(),
            withhold = Money.fromYuan(obj["withholdMoney"]?.asDouble() ?: 0.0),
            online = (obj["onlineStatusId"]?.asInt() ?: 0) == 1,
            feeDescription = obj["feeDescription"]?.asStr()?.takeIf { it.isNotBlank() },
            isBleHint = obj["isBle"]?.asBool() == true,
            disableTip = obj["disableTip"]?.asStr()?.takeIf { it.isNotBlank() }
        )
    }

    // ══════════════════════════════════════════════════════════
    //  4G 云端开关阀与结算
    // ══════════════════════════════════════════════════════════

    fun openValve(
        snCode: String,
        xfModel: Int = 0,
        overrideSession: ShowerSession? = null
    ): ShowerResult<Unit> = guarded(snHint = snCode) {
        executeData(
            method = "POST",
            path = "/order/tcpDevice/downRate/rateOrder",
            params = mapOf("xfModel" to xfModel.toString(), "snCode" to snCode),
            overrideSession = overrideSession,
            minIntervalMs = 300L
        )
        Unit
    }

    fun queryDownRateResult(
        snCode: String,
        overrideSession: ShowerSession? = null
    ): ShowerResult<DownRateStatus?> = guarded(snHint = snCode) {
        val obj = executeData(
            method = "POST",
            path = "/order/tcpDevice/query/downRateResult",
            params = mapOf("snCode" to snCode),
            overrideSession = overrideSession,
            minIntervalMs = 200L
        )?.asObj() ?: return@guarded null
        DownRateStatus(
            orderNo = obj["orderNo"]?.asStr()?.takeIf { it.isNotBlank() },
            preDeduct = Money.fromLi(obj["preDeductMoney"]?.asLong() ?: 0L),
            state = obj["state"]?.asInt() ?: -1,
            result = obj["result"]?.asInt() ?: -1,
            autoCloseSeconds = obj["autoDisConTime"]?.asInt()?.takeIf { it > 0 },
            consumeDate = obj["consumeDate"]?.asStr()
        )
    }

    fun closeValve(
        snCode: String,
        orderNo: String,
        overrideSession: ShowerSession? = null
    ): ShowerResult<Unit> = guarded(snHint = snCode) {
        executeData(
            method = "POST",
            path = "/order/tcpDevice/closeOrder",
            params = mapOf("snCode" to snCode, "orderNo" to orderNo),
            overrideSession = overrideSession,
            minIntervalMs = 200L
        )
        Unit
    }

    fun queryUsing(
        snCode: String,
        xfModel: Int = 0,
        overrideSession: ShowerSession? = null
    ): ShowerResult<UsingOrderStatus?> = guarded(snHint = snCode) {
        val obj = executeData(
            method = "POST",
            path = "/order/tcpDevice/query/rateOrder/using",
            params = mapOf("xfModel" to xfModel.toString(), "snCode" to snCode),
            overrideSession = overrideSession,
            minIntervalMs = 250L
        )?.asObj() ?: return@guarded null
        UsingOrderStatus(
            orderNo = obj["orderNo"]?.asStr()?.takeIf { it.isNotBlank() },
            state = obj["state"]?.asInt() ?: 0,
            snCode = obj["snCode"]?.asStr(),
            isOwner = obj["isOwner"]?.asBool(),
            preDeduct = Money.fromLi(obj["preDeductMoney"]?.asLong() ?: 0L)
        )
    }

    /** 消费结算结果：consumeMoney 单位为**厘**。 */
    fun queryConsumeResult(
        snCode: String,
        orderNo: String,
        overrideSession: ShowerSession? = null
    ): ShowerResult<ConsumeSettlement?> = guarded(snHint = snCode) {
        val obj = executeData(
            method = "POST",
            path = "/order/consumeOrder/result/query",
            params = mapOf("snCode" to snCode, "orderNo" to orderNo),
            overrideSession = overrideSession,
            minIntervalMs = 300L
        )?.asObj() ?: return@guarded null
        ConsumeSettlement(
            orderNo = obj["orderNo"]?.asStr() ?: orderNo,
            cost = Money.fromLi(obj["consumeMoney"]?.asLong() ?: 0L),
            preDeduct = Money.fromLi(obj["preDeductMoney"]?.asLong() ?: 0L),
            preDeductAfter = Money.fromLi(obj["preDeductMoneyAfter"]?.asLong() ?: 0L)
        )
    }

    data class BillMatchItem(
        val orderNo: String?,
        val consumeDate: String?,
        val amount: Money?
    )

    /** 仅用于结算结果延迟/回零时的兜底对账：consumeMoney 单位为**元字符串**。 */
    fun getRecentBillsForSettlement(
        month: String,
        billRequestType: Int = 2,
        overrideSession: ShowerSession? = null
    ): ShowerResult<List<BillMatchItem>> = guarded {
        val arr = executeData(
            method = "GET",
            path = "/order/query/account/bill/list",
            params = mapOf("month" to month, "billRequestType" to billRequestType.toString()),
            overrideSession = overrideSession,
            minIntervalMs = 300L
        )?.asArr() ?: return@guarded emptyList()
        arr.mapNotNull { el ->
            val consume = el.asObj()?.get("consumeBillDTO")?.asObj() ?: return@mapNotNull null
            BillMatchItem(
                orderNo = consume["orderNo"]?.asStr(),
                consumeDate = consume["consumeDate"]?.asStr(),
                amount = consume["consumeMoney"]?.asStr()?.let { Money.fromYuan(it) }
            )
        }
    }

    /**
     * 查询账户月度完整账单流水（包含消费、充值、退款、月卡、洗衣）。
     * `billRequestType = 0` 为全类型；`1` 为充值；`2` 为消费。
     */
    fun getAccountBills(
        month: String,
        billRequestType: Int = 0,
        overrideSession: ShowerSession? = null
    ): ShowerResult<List<ShowerBillRecord>> = guarded {
        val arr = executeData(
            method = "GET",
            path = "/order/query/account/bill/list",
            params = mapOf("month" to month, "billRequestType" to billRequestType.toString()),
            overrideSession = overrideSession,
            minIntervalMs = 300L
        )?.asArr() ?: return@guarded emptyList()
        ShowerBillParser.parseBillList(arr)
    }

    // ══════════════════════════════════════════════════════════
    //  BLE 蓝牙水表通道接口
    // ══════════════════════════════════════════════════════════

    /**
     * 仅覆写蓝牙三接口的 `phoneSystem` / `version`（同步 linyu v3.2.2 #25/#26/#27）：
     * 服务端已拦截旧版蓝牙接口的 `phoneSystem=android` 请求并返回「系统版本错误,请更新到最新版本」，
     * 这两个字段不参与蓝牙签名，覆写为 `ios` + `6.5.34` 即可恢复开阀、上传与失败上报。
     */
    internal fun bleCompatParams(params: Map<String, String>): Map<String, String> =
        params + mapOf(
            "phoneSystem" to ShowerConstants.BLE_COMPAT_PHONE_SYSTEM,
            "version" to ShowerConstants.BLE_COMPAT_VERSION
        )

    fun bleRateOrder(
        deviceId: String,
        macAddressNoColon: String,
        macType: String,
        bigTypeId: String,
        smallTypeId: String,
        protocolType: String,
        randomNumber: String,
        xfModel: String = "0",
        overrideSession: ShowerSession? = null
    ): ShowerResult<BleRatePackage> = guarded {
        val s = overrideSession ?: sessionProvider()
        val sig = ShowerCrypto.signRateOrder(
            loginCode = s.loginCode,
            telephone = s.telephone,
            deviceId = deviceId,
            xfModel = xfModel,
            randomNumber = randomNumber
        )
        val obj = executeData(
            method = "POST",
            path = "/order/downRate/bluetooth/rateOrder",
            params = bleCompatParams(
                mapOf(
                    "deviceId" to deviceId,
                    "macAddress" to macAddressNoColon,
                    "macType" to macType,
                    "bigTypeId" to bigTypeId,
                    "smallTypeId" to smallTypeId,
                    "protocolType" to protocolType,
                    "randomNumber" to randomNumber.lowercase(),
                    "xfModel" to xfModel,
                    "signature" to sig
                )
            ),
            overrideSession = s,
            minIntervalMs = 300L
        )?.asObj() ?: throw ShowerApiException(-1, "获取蓝牙费率包为空", "/order/downRate/bluetooth/rateOrder")

        val downData = obj["downData"]?.asStr().orEmpty()
        if (downData.isBlank()) throw ShowerApiException(-1, "服务端未返回费率包", "/order/downRate/bluetooth/rateOrder")
        BleRatePackage(
            downDataHex = downData,
            consumeDate = obj["consumeDate"]?.asStr().orEmpty(),
            orderNo = obj["orderNo"]?.asStr().orEmpty().ifBlank { obj["liquidOrderNo"]?.asStr().orEmpty() }
        )
    }

    /**
     * 上传蓝牙消费数据。服务端 errorCode ∈ {0, 206, 209} 均视为已入账。
     * ⚠️ xfData 必须小写，否则服务端会报 170 签名错误。
     */
    fun bleUploadData(
        protocolType: String,
        randomNumber: String,
        xfDataLowercase: String,
        overrideSession: ShowerSession? = null
    ): ShowerResult<BleUploadResult> = guarded {
        val s = overrideSession ?: sessionProvider()
        val xfLower = xfDataLowercase.lowercase()
        val sig = ShowerCrypto.signUpload(s.loginCode, s.telephone, xfLower)
        val root = executeRaw(
            method = "POST",
            path = "/order/upload/bluetooth/data",
            params = bleCompatParams(
                mapOf(
                    "protocolType" to protocolType,
                    "randomNumber" to randomNumber.lowercase(),
                    "xfData" to xfLower,
                    "signature" to sig
                )
            ),
            overrideSession = s,
            minIntervalMs = 300L
        )
        val code = root["errorCode"]?.asInt() ?: -1
        val ok = root["success"]?.asBool() == true || code in BLE_UPLOAD_OK_CODES
        if (!ok) {
            val msg = root["errorMessage"]?.asStr() ?: root["msg"]?.asStr() ?: "蓝牙消费上传失败"
            throw ShowerApiException(code, msg, "/order/upload/bluetooth/data")
        }
        val obj = root["data"]?.asObj()
        val upMoney = obj?.get("upMoney")?.asLong() ?: obj?.get("consumeMoney")?.asLong()
        BleUploadResult(
            clData = obj?.get("clData")?.asStr(),
            upMoneyLi = upMoney
        )
    }

    /** 蓝牙失败订单作废上报（未成功记账时必调，防预扣金额长期挂起）。 */
    fun bleFailOrder(
        consumeDate: String,
        overrideSession: ShowerSession? = null
    ): ShowerResult<Unit> = guarded {
        val s = overrideSession ?: sessionProvider()
        val sig = ShowerCrypto.signFail(s.loginCode, s.telephone, consumeDate)
        executeData(
            method = "POST",
            path = "/order/upload/bluetooth/fail",
            params = bleCompatParams(
                mapOf(
                    "consumeDate" to consumeDate,
                    "signature" to sig
                )
            ),
            overrideSession = s,
            minIntervalMs = 300L
        )
        Unit
    }

    // ── JSON 提取小工具 ──

    private fun JsonElement.asObj(): JsonObject? = if (this is JsonObject) this else null
    private fun JsonElement.asArr(): JsonArray? = if (this is JsonArray) this else null
    private fun JsonElement.asStr(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.asInt(): Int? = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement.asLong(): Long? = (this as? JsonPrimitive)?.longOrNull
    private fun JsonElement.asDouble(): Double? = (this as? JsonPrimitive)?.doubleOrNull
    private fun JsonElement.asBool(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

    private companion object {
        val BLE_UPLOAD_OK_CODES = setOf(0, 206, 209)
        val KICK_KEYWORDS = listOf("登录", "token", "失效", "过期", "认证", "未登录", "请重新")
    }
}
