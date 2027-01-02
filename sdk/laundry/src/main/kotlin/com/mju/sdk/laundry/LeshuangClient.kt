package com.mju.sdk.laundry

import com.mju.sdk.core.MjuHttp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit

open class LeshuangException(
    message: String,
    val needA1Cmd: Int = 0
) : IOException(message)

class LeshuangTokenExpiredException(message: String = "登录状态已超时") : LeshuangException(message)

/**
 * 乐爽洗衣纯 JVM HTTP 客户端（`https://applet.cooleasy.net`，零 Android 依赖）。
 */
object LeshuangClient {

    private const val BASE_URL = "https://applet.cooleasy.net"
    private const val PAY_BALANCE = "0"

    const val DEFAULT_GITHUB_CONFIG_URL =
        "https://raw.githubusercontent.com/Yun1uo-07/Mju-tool/main/config/leshuang-query.json"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 11; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/146.0.7680.178 Mobile Safari/537.36 " +
            "MicroMessenger/8.0.65.2960 WeChat/arm64 Weixin MiniProgramEnv/android"

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    private val http by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // 下单、启动和停止没有幂等保证，不自动重发也不跟跳转
    private val commands by lazy {
        http.newBuilder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val configRaceHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** 用 userId 签发新的 loginStatusId（token）。 */
    suspend fun issueToken(userId: String): String = withContext(Dispatchers.IO) {
        val url = "$BASE_URL/Login/CheckUserPlusLogin".toHttpUrl().newBuilder()
            .addQueryParameter("userId", userId.trim())
            .build()
        val o = execute(Request.Builder().url(url).header("User-Agent", UA).get().build())
        val d = unwrap(o)
        val token = d.str("LoginStatusId").trim()
        if (token.isEmpty()) throw LeshuangException("未能获取到登录令牌，请确认账号 ID 有效")
        token
    }

    suspend fun getUserProfile(token: String): LeshuangProfile {
        val d = unwrap(get(token, "/Home/GetUserInfo"))
        return LeshuangProfile(
            userId = d.str("UserId"),
            userName = d.str("UserName"),
            realName = d.str("RealName"),
            mobile = d.str("Mobile"),
            balance = d.dbl("Balance", 0.0),
            giveBalance = d.dbl("GiveBalance", 0.0)
        )
    }

    suspend fun getMachine(token: String, sn: Int, payName: String = "wxPay"): LeshuangMachine {
        val o = get(token, "/Home/GetPriceList", mapOf("machineSn" to sn.toString(), "payName" to payName))
        val d = unwrap(o)
        val arr = (d["data"] as? JsonArray) ?: (o["data"] as? JsonArray)
        val prices = ArrayList<LeshuangPriceTier>()
        if (arr != null) {
            for (el in arr) {
                val p = el as? JsonObject ?: continue
                prices += LeshuangPriceTier(
                    priceId = p.str("PriceId"),
                    name = p.str("PriceName"),
                    money = p.dbl("Money", 0.0),
                    memberMoney = p.dbl("MemberPrice", 0.0),
                    times = p.int("PriceTimes", 0)
                )
            }
        }
        val stateCode = d.int("MachineStatus", o.int("MachineStatus", 0))
        val resolvedSn = d.int("MachineSn", o.int("MachineSn", sn)).takeIf { it > 0 } ?: sn
        val address = d.str("Address").ifBlank { o.str("Address") }
        val typeName = d.str("MachineTypeName").ifBlank { o.str("MachineTypeName") }
        val stateLabel = d.str("MachineStatusMsg").ifBlank { o.str("MachineStatusMsg") }
        val online = if (d.containsKey("IsOnlineMachine")) d.bool("IsOnlineMachine", false)
        else o.bool("IsOnlineMachine", false)
        val remain = if (d.containsKey("RemainingTimeL")) d.int("RemainingTimeL", 0)
        else o.int("RemainingTimeL", 0)
        return LeshuangMachine(
            sn = resolvedSn,
            typeName = typeName.ifBlank { if (resolvedSn in LeshuangCatalog.DRYERS) "烘干机" else "洗衣机" },
            address = address.ifBlank { "未知位置" },
            state = LeshuangMachineState.of(stateCode),
            stateLabel = stateLabel.ifBlank { LeshuangMachineState.of(stateCode).label },
            online = online,
            remainingMinutes = remain,
            prices = prices,
            serviceMobile = d.str("Mobile")
        )
    }

    /** 并发批量查询设备，默认 8 并发防止触发风控。 */
    suspend fun getMachines(token: String, snList: List<Int>, concurrency: Int = 8): List<LeshuangMachine> =
        withContext(Dispatchers.IO) {
            val out = Collections.synchronizedList(ArrayList<LeshuangMachine>())
            val sem = Semaphore(concurrency)
            var expiredError: LeshuangTokenExpiredException? = null
            coroutineScope {
                snList.map { sn ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            if (expiredError != null) return@withPermit
                            try {
                                out += getMachine(token, sn)
                            } catch (e: LeshuangTokenExpiredException) {
                                expiredError = e
                            } catch (_: Throwable) {
                                // 单台异常跳过，不影响其余机器
                            }
                        }
                    }
                }.forEach { it.await() }
            }
            expiredError?.let { throw it }
            sortMachines(out)
        }

    /**
     * 并发竞速拉取只读查询配置（`config/leshuang-query.json`）。
     * 镜像列表由调用方通过 [mirrorUrlsBuilder] 注入（解耦 `:app` 的 `UpdateManager`）。
     */
    suspend fun fetchRemoteReadOnlyUserId(
        rawConfigUrl: String = DEFAULT_GITHUB_CONFIG_URL,
        mirrorUrlsBuilder: (String) -> List<String> = { listOf(it) }
    ): String = withContext(Dispatchers.IO) {
        val target = rawConfigUrl.trim().ifBlank { DEFAULT_GITHUB_CONFIG_URL }
        val urls = mirrorUrlsBuilder(target).ifEmpty { listOf(target) }.distinct()

        val winner = CompletableDeferred<String?>()
        var emptyConfigured = false
        coroutineScope {
            val jobs = urls.map { url ->
                launch(Dispatchers.IO) {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "MjuCampus-SDK")
                        .header("Accept", "application/json, text/plain, */*")
                        .get()
                        .build()
                    val text = runCatching {
                        configRaceHttp.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            resp.body?.string()
                        }
                    }.getOrNull() ?: return@launch

                    val uid = parseRemoteReadOnlyUserId(text)
                    if (uid != null) {
                        winner.complete(uid)
                    } else if (text.contains("readOnlyUserId")) {
                        emptyConfigured = true
                    }
                }
            }
            val watcher = launch {
                jobs.forEach { it.join() }
                if (!winner.isCompleted) winner.complete(null)
            }
            val resolved = winner.await()
            jobs.forEach { it.cancel() }
            watcher.cancel()
            resolved ?: throw LeshuangException(
                if (emptyConfigured) {
                    "仓库 config/leshuang-query.json 中 readOnlyUserId 为空，请先填入只读小号 userId 或在底部绑定个人账号"
                } else {
                    "未能从配置镜像拉取到乐爽只读配置，请检查网络或确认配置地址有效"
                }
            )
        }
    }

    fun parseRemoteReadOnlyUserId(rawText: String): String? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val fromJson = runCatching {
            val o = jsonParser.parseToJsonElement(text).jsonObject
            o.str("readOnlyUserId").ifBlank { o.str("userId") }
        }.getOrNull()
        if (!fromJson.isNullOrBlank()) {
            return LeshuangCatalog.extractUserId(fromJson)
        }
        return LeshuangCatalog.extractUserId(text)
    }

    private fun sortMachines(list: List<LeshuangMachine>): List<LeshuangMachine> =
        list.sortedWith(
            compareBy(
                { LeshuangCatalog.FLOOR_ORDER.indexOf(it.address).let { i -> if (i < 0) Int.MAX_VALUE else i } },
                { it.address },
                { it.sn }
            )
        )

    /** 单次发送余额订单，由业务层显示待核对的结果。 */
    suspend fun createOrder(
        token: String,
        priceId: String,
        sn: Int,
        amount: Double
    ): LeshuangCreateOrderResult {
        val o = post(
            token,
            "/Home/CreateOrder",
            mapOf(
                "machineSn" to sn.toString(),
                "MachineSn" to sn.toString(),
                "priceId" to priceId,
                "payMent" to PAY_BALANCE,
                "TotalPayment" to String.format(Locale.US, "%.2f", amount),
                "IsNeedToRecharge" to "false"
            )
        )
        checkTimeout(o)
        if (o.int("success", 0) == 1 || o.str("success") == "1") {
            val d = (o["data"] as? JsonObject) ?: JsonObject(emptyMap())
            return LeshuangCreateOrderResult(
                orderId = d.str("orderId"),
                payMent = d.str("payMent"),
                needDelay = d.bool("IsNeedDelay", false),
                needA1Cmd = d.int("Need_A1_CMD", 0)
            )
        }
        throw LeshuangException(
            o.str("msg").ifBlank { "下单失败" },
            needA1Cmd = o.int("Need_A1_CMD", 0)
        )
    }

    suspend fun startMachine(token: String, orderId: String) {
        unwrap(get(token, "/Home/StartMachine", mapOf("orderId" to orderId)))
    }

    suspend fun stopMachine(token: String, orderId: String) {
        unwrap(post(token, "/PaySuccess/ApiOverMachine", mapOf("orderId" to orderId)))
    }

    private suspend fun get(token: String, path: String, params: Map<String, String> = emptyMap()): JsonObject =
        withContext(Dispatchers.IO) {
            val url = "$BASE_URL$path".toHttpUrl().newBuilder()
                .addQueryParameter("loginStatusId", token)
                .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
                .build()
            execute(Request.Builder().url(url).header("User-Agent", UA).get().build())
        }

    private suspend fun post(token: String, path: String, form: Map<String, String> = emptyMap()): JsonObject =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                .add("loginStatusId", token)
                .apply { form.forEach { (k, v) -> add(k, v) } }
                .build()
            execute(Request.Builder().url("$BASE_URL$path").header("User-Agent", UA).post(body).build())
        }

    private fun execute(req: Request): JsonObject {
        val transport = when (req.url.encodedPath) {
            "/Home/CreateOrder", "/Home/StartMachine", "/PaySuccess/ApiOverMachine" -> commands
            else -> http
        }
        transport.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 404) throw LeshuangException("接口不存在：${req.url.encodedPath}")
            if (!resp.isSuccessful) throw LeshuangException("HTTP ${resp.code}")
            return try {
                jsonParser.parseToJsonElement(text).jsonObject
            } catch (_: Exception) {
                throw LeshuangException("服务端返回非 JSON 数据")
            }
        }
    }

    private fun checkTimeout(o: JsonObject) {
        val msg = o.str("msg").ifBlank { o.str("message") }
        if (msg.equals("timeout", ignoreCase = true) ||
            msg.contains("登录超时") ||
            msg.contains("未登录") ||
            msg.contains("重新登录")
        ) {
            throw LeshuangTokenExpiredException(msg.ifBlank { "登录已超时" })
        }
    }

    private fun unwrap(o: JsonObject): JsonObject {
        checkTimeout(o)
        val ok = o.int("success", 0) == 1 ||
            o.str("success") == "1" ||
            o.int("code", -1) == 0
        if (!ok) {
            val msg = o.str("msg").ifEmpty { o.str("message") }.ifEmpty { "请求失败" }
            throw LeshuangException(msg, needA1Cmd = o.int("Need_A1_CMD", 0))
        }
        return (o["data"] as? JsonObject) ?: o
    }

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()

    private fun JsonObject.int(key: String, default: Int): Int {
        val p = this[key]?.jsonPrimitive ?: return default
        return p.intOrNull ?: p.contentOrNull?.toIntOrNull() ?: default
    }

    private fun JsonObject.dbl(key: String, default: Double): Double {
        val p = this[key]?.jsonPrimitive ?: return default
        return p.doubleOrNull ?: p.contentOrNull?.toDoubleOrNull() ?: default
    }

    private fun JsonObject.bool(key: String, default: Boolean): Boolean {
        val p = this[key]?.jsonPrimitive ?: return default
        return p.booleanOrNull
            ?: p.contentOrNull?.let { it.equals("true", ignoreCase = true) || it == "1" }
            ?: default
    }
}
