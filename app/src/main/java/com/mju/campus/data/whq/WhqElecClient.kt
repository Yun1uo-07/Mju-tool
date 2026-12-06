package com.mju.campus.data.whq

import com.mju.campus.data.net.MjuHttp
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 闽江学院「微后勤」电费只读客户端。
 *
 * 依据 HAR 抓包与实测结论：
 *  - `op=getelec` 与 `op=getelecday` 均为公开只读查询接口，不校验 Cookie、微信 UA 或签名；
 *  - 请求体为 `application/x-www-form-urlencoded`，重复 3 次 `room_id[]`（依次为 区域 / 楼栋 / 房间）；
 *  - 全校 6 区 / 66 栋 / 5614 间宿舍索引已内置于 `assets/whq_rooms.json`；
 *  - 本客户端只做查询，绝不调用充值写接口 `op=post`。
 */
object WhqElecClient {

    private const val BASE = "https://www.weihouqin.cn/agent/app/index.php"
    private const val QUERY_URL = "$BASE?i=191&c=entry&op=getelec&do=rechargeelec&m=maihu_yktservice"
    private const val DAYS_URL = "$BASE?i=191&c=entry&op=getelecday&do=rechargeelec&m=maihu_yktservice"

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val balanceRegex = Regex("""(-?\d+(?:\.\d+)?)""")

    private val http by lazy {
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

    internal fun parseBalanceJson(body: String, roomPath: String): WhqReading {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("{")) {
            throw IOException("电费接口返回了非 JSON 内容，请稍后重试")
        }
        val json = runCatching { JSONObject(trimmed) }.getOrElse {
            throw IOException("电费接口返回了无法解析的内容", it)
        }
        // 微后勤服务端字段名为 "sucess"（缺少一个 c），同时兼容标准 "success"
        val ok = json.optBoolean("sucess", false) || json.optBoolean("success", false)
        if (!ok) {
            val message = json.optString("elec")
                .ifBlank { json.optString("msg") }
                .ifBlank { json.optString("message", "查询失败") }
            throw IOException(message)
        }
        val text = json.optString("elec")
        if (text.contains("未查到电量信息") || text.contains("未查到")) {
            throw IOException("这间房没有电量数据，请重新选择房间（$roomPath）")
        }
        val balance = balanceRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?: throw IOException("没有从「$text」里解析出电量")
        return WhqReading(balance = balance, raw = text)
    }

    internal fun parseDaysJson(body: String): List<WhqDayUsage> {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("{")) return emptyList()
        val json = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
        if (json.optInt("code", -1) != 0) return emptyList()
        val list = json.optJSONArray("list") ?: return emptyList()
        val result = ArrayList<WhqDayUsage>(list.length())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val date = item.optString("elecdate")
            if (date.isBlank()) continue
            val kwh = item.optString("useelec").toDoubleOrNull() ?: continue
            result += WhqDayUsage(date = date, kwh = kwh)
        }
        return result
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

        // 复用全局连接池；MjuHttp 自带同主机节流，避免高频请求
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("电费接口异常：HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }
}
