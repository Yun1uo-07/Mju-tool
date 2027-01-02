package com.mju.sdk.electricity

import com.mju.sdk.core.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 闽江学院「微后勤」电费只读客户端（纯 JVM，免登录直连）。
 *
 * - `op=getelec` 与 `op=getelecday` 均为公开只读查询接口，不校验 Cookie、微信 UA 或签名；
 * - 本客户端仅做只读查询，不包含充值写接口。
 */
object WhqElecClient {

    private const val BASE = "https://www.weihouqin.cn/agent/app/index.php"
    private const val QUERY_URL = "$BASE?i=191&c=entry&op=getelec&do=rechargeelec&m=maihu_yktservice"
    private const val DAYS_URL = "$BASE?i=191&c=entry&op=getelecday&do=rechargeelec&m=maihu_yktservice"

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
    private val balanceRegex = Regex("""(-?\d+(?:\.\d+)?)""")

    private val http: OkHttpClient by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /** 查询指定房间的剩余电量（度）。无需登录或 Cookie。 */
    fun query(room: WhqRoom): WhqReading {
        val body = postForm(QUERY_URL, room)
        return parseBalanceJson(body, room.path)
    }

    /** 查询指定房间最近 30 天逐日用量；接口无数据时返回空列表。无需登录或 Cookie。 */
    fun queryDays(room: WhqRoom): List<WhqDayUsage> {
        val body = postForm(DAYS_URL, room)
        return parseDaysJson(body)
    }

    fun parseBalanceJson(body: String, roomPath: String): WhqReading {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("{")) {
            throw IOException("电费接口返回了非 JSON 内容，请稍后重试")
        }
        val obj = runCatching { jsonParser.parseToJsonElement(trimmed).jsonObject }.getOrElse {
            throw IOException("电费接口返回了无法解析的内容", it)
        }
        // 微后勤服务端字段名为 "sucess"（缺少一个 c），同时兼容标准 "success"
        val ok = obj.boolField("sucess") || obj.boolField("success")
        if (!ok) {
            val message = obj.strField("elec")
                .ifBlank { obj.strField("msg") }
                .ifBlank { obj.strField("message").ifBlank { "查询失败" } }
            throw IOException(message)
        }
        val text = obj.strField("elec")
        if (text.contains("未查到电量信息") || text.contains("未查到")) {
            throw IOException("这间房没有电量数据，请重新选择房间（$roomPath）")
        }
        val balance = balanceRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?: throw IOException("没有从「$text」里解析出电量")
        return WhqReading(balance = balance, raw = text)
    }

    fun parseDaysJson(body: String): List<WhqDayUsage> {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("{")) return emptyList()
        val obj = runCatching { jsonParser.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
        val code = obj["code"]?.jsonPrimitive?.intOrNull ?: obj["code"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: -1
        if (code != 0) return emptyList()
        val list = obj["list"] as? JsonArray ?: return emptyList()
        val result = ArrayList<WhqDayUsage>(list.size)
        for (el in list) {
            val item = el as? JsonObject ?: continue
            val date = item.strField("elecdate")
            if (date.isBlank()) continue
            val kwh = item.strField("useelec").toDoubleOrNull() ?: continue
            result += WhqDayUsage(date = date, kwh = kwh)
        }
        return result
    }

    private fun JsonObject.strField(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()

    private fun JsonObject.boolField(key: String): Boolean {
        val p = this[key]?.jsonPrimitive ?: return false
        return p.booleanOrNull ?: p.contentOrNull.equals("true", ignoreCase = true)
    }

    private fun postForm(url: String, room: WhqRoom): String {
        val form = FormBody.Builder()
            .add("room_id[]", room.areaId)
            .add("room_id[]", room.buildingId)
            .add("room_id[]", room.roomId)
            .build()
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("电费接口异常：HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }
}
