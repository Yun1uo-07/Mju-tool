package com.mju.campus.data.leshuang

import com.mju.campus.data.net.MjuHttp
import com.mju.campus.data.update.UpdateManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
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
 * 乐爽洗衣 HTTP 客户端（`https://applet.cooleasy.net`，复用 MjuHttp，零新依赖）。
 */
object LeshuangClient {

    private const val BASE_URL = "https://applet.cooleasy.net"
    private const val PAY_BALANCE = "0"
    private const val MAX_ORDER_RETRY = 3

    private const val UA =
        "Mozilla/5.0 (Linux; Android 11; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/146.0.7680.178 Mobile Safari/537.36 " +
            "MicroMessenger/8.0.65.2960 WeChat/arm64 Weixin MiniProgramEnv/android"

    private val http by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** 用 userId 签发新的 loginStatusId（token）。 */
    suspend fun issueToken(userId: String): String = withContext(Dispatchers.IO) {
        val url = "$BASE_URL/Login/CheckUserPlusLogin".toHttpUrl().newBuilder()
            .addQueryParameter("userId", userId.trim())
            .build()
        val o = execute(Request.Builder().url(url).header("User-Agent", UA).get().build())
        val d = unwrap(o)
        val token = d.optString("LoginStatusId").trim()
        if (token.isEmpty()) throw LeshuangException("未能获取到登录令牌，请确认账号 ID 有效")
        token
    }

    suspend fun getUserProfile(token: String): LeshuangProfile {
        val d = unwrap(get(token, "/Home/GetUserInfo"))
        return LeshuangProfile(
            userId = d.optString("UserId"),
            userName = d.optString("UserName"),
            realName = d.optString("RealName"),
            mobile = d.optString("Mobile"),
            balance = d.optDouble("Balance", 0.0),
            giveBalance = d.optDouble("GiveBalance", 0.0)
        )
    }

    suspend fun getMachine(token: String, sn: Int, payName: String = "wxPay"): LeshuangMachine {
        val o = get(token, "/Home/GetPriceList", mapOf("machineSn" to sn.toString(), "payName" to payName))
        val d = unwrap(o)
        val arr = d.optJSONArray("data") ?: o.optJSONArray("data")
        val prices = ArrayList<LeshuangPriceTier>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                prices += LeshuangPriceTier(
                    priceId = p.optString("PriceId"),
                    name = p.optString("PriceName"),
                    money = p.optDouble("Money", 0.0),
                    memberMoney = p.optDouble("MemberPrice", 0.0),
                    times = p.optInt("PriceTimes", 0)
                )
            }
        }
        val stateCode = d.optInt("MachineStatus", o.optInt("MachineStatus", 0))
        val resolvedSn = d.optInt("MachineSn", o.optInt("MachineSn", sn)).takeIf { it > 0 } ?: sn
        val address = d.optString("Address").ifBlank { o.optString("Address") }
        val typeName = d.optString("MachineTypeName").ifBlank { o.optString("MachineTypeName") }
        val stateLabel = d.optString("MachineStatusMsg").ifBlank { o.optString("MachineStatusMsg") }
        val online = if (d.has("IsOnlineMachine")) d.optBoolean("IsOnlineMachine", false)
        else o.optBoolean("IsOnlineMachine", false)
        val remain = if (d.has("RemainingTimeL")) d.optInt("RemainingTimeL", 0)
        else o.optInt("RemainingTimeL", 0)
        return LeshuangMachine(
            sn = resolvedSn,
            typeName = typeName.ifBlank { if (resolvedSn in LeshuangCatalog.DRYERS) "烘干机" else "洗衣机" },
            address = address.ifBlank { "未知位置" },
            state = LeshuangMachineState.of(stateCode),
            stateLabel = stateLabel.ifBlank { LeshuangMachineState.of(stateCode).label },
            online = online,
            remainingMinutes = remain,
            prices = prices,
            serviceMobile = d.optString("Mobile")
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

    const val DEFAULT_GITHUB_CONFIG_URL =
        "https://raw.githubusercontent.com/${UpdateManager.REPO}/main/config/leshuang-query.json"

    private val configRaceHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * 通过内置 8 路国内高速 GitHub 镜像并发竞速拉取只读查询配置（`config/leshuang-query.json`），
     * 拉到本地加密保存后，后续查空闲全部直接直连国内 `https://applet.cooleasy.net`（约 50ms，不经海外代理）。
     */
    suspend fun fetchRemoteReadOnlyUserId(rawConfigUrl: String = DEFAULT_GITHUB_CONFIG_URL): String =
        withContext(Dispatchers.IO) {
            val target = rawConfigUrl.trim().ifBlank { DEFAULT_GITHUB_CONFIG_URL }
            val isGithub = target.contains("github.com", ignoreCase = true) ||
                target.contains("githubusercontent.com", ignoreCase = true)
            val urls = if (isGithub) {
                UpdateManager.MIRRORS.map { it.wrap(target) }.distinct()
            } else {
                listOf(target)
            }

            val winner = CompletableDeferred<String?>()
            var emptyConfigured = false
            coroutineScope {
                val jobs = urls.map { url ->
                    launch(Dispatchers.IO) {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "MjuCampus-Android")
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
                        "未能从 GitHub 镜像拉取到乐爽只读配置，请检查网络或确认仓库已存在 config/leshuang-query.json"
                    }
                )
            }
        }

    internal fun parseRemoteReadOnlyUserId(rawText: String): String? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val fromJson = runCatching {
            val o = JSONObject(text)
            o.optString("readOnlyUserId").ifBlank { o.optString("userId") }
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

    /** 余额下单，内置 Need_A1_CMD 退避重试（最多 3 次）。 */
    suspend fun createOrder(
        token: String,
        priceId: String,
        sn: Int,
        amount: Double
    ): LeshuangCreateOrderResult {
        var lastMsg = "下单失败"
        var lastA1 = 0
        repeat(MAX_ORDER_RETRY + 1) { attempt ->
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
            if (o.optInt("success", 0) == 1 || o.optString("success") == "1") {
                val d = o.optJSONObject("data") ?: JSONObject()
                return LeshuangCreateOrderResult(
                    orderId = d.optString("orderId"),
                    payMent = d.optString("payMent"),
                    needDelay = d.optBoolean("IsNeedDelay", false),
                    needA1Cmd = d.optInt("Need_A1_CMD", 0)
                )
            }
            lastMsg = o.optString("msg").ifEmpty { "下单失败" }
            lastA1 = o.optInt("Need_A1_CMD", 0)
            if (lastA1 != 0 && attempt < MAX_ORDER_RETRY) {
                delay(1_500L * (attempt + 1))
                return@repeat
            }
            throw LeshuangException(lastMsg, needA1Cmd = lastA1)
        }
        throw LeshuangException(lastMsg, needA1Cmd = lastA1)
    }

    suspend fun startMachine(token: String, orderId: String) {
        unwrap(get(token, "/Home/StartMachine", mapOf("orderId" to orderId)))
    }

    /** 停止运行：接口位于 PaySuccess 控制器下。 */
    suspend fun stopMachine(token: String, orderId: String) {
        unwrap(post(token, "/PaySuccess/ApiOverMachine", mapOf("orderId" to orderId)))
    }

    private suspend fun get(token: String, path: String, params: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val url = "$BASE_URL$path".toHttpUrl().newBuilder()
                .addQueryParameter("loginStatusId", token)
                .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
                .build()
            execute(Request.Builder().url(url).header("User-Agent", UA).get().build())
        }

    private suspend fun post(token: String, path: String, form: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                .add("loginStatusId", token)
                .apply { form.forEach { (k, v) -> add(k, v) } }
                .build()
            execute(Request.Builder().url("$BASE_URL$path").header("User-Agent", UA).post(body).build())
        }

    private fun execute(req: Request): JSONObject {
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 404) throw LeshuangException("接口不存在：${req.url.encodedPath}")
            if (!resp.isSuccessful) throw LeshuangException("HTTP ${resp.code}")
            return try {
                JSONObject(text)
            } catch (_: Exception) {
                throw LeshuangException("服务端返回非 JSON 数据")
            }
        }
    }

    private fun checkTimeout(o: JSONObject) {
        val msg = o.optString("msg").ifBlank { o.optString("message") }
        if (msg.equals("timeout", ignoreCase = true) ||
            msg.contains("登录超时") ||
            msg.contains("未登录") ||
            msg.contains("重新登录")
        ) {
            throw LeshuangTokenExpiredException(msg.ifBlank { "登录已超时" })
        }
    }

    private fun unwrap(o: JSONObject): JSONObject {
        checkTimeout(o)
        val ok = o.optInt("success", 0) == 1 ||
            o.optString("success") == "1" ||
            o.optInt("code", -1) == 0
        if (!ok) {
            val msg = o.optString("msg").ifEmpty { o.optString("message") }.ifEmpty { "请求失败" }
            throw LeshuangException(msg, needA1Cmd = o.optInt("Need_A1_CMD", 0))
        }
        return o.optJSONObject("data") ?: o
    }
}
