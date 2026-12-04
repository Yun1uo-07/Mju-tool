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
 * 关键事实（已用真实 HAR 验证）：
 *  - `getelec` 的 body 是三级地址数组：room_id[]=区域&room_id[]=楼栋&room_id[]=房间；
 *  - 查询本身不需要登录，但服务端要求一个有效的 PHPSESSID（微信 OAuth 会话）；
 *  - 页面 HTML 内嵌全部 5614 个房间，App 已把它打进 `assets/whq_rooms.json`。
 *
 * 这里只做查询，不碰 `op=post`（充值下单）。充值请在微信内完成。
 */
object WhqElecClient {

    private const val BASE = "https://www.weihouqin.cn/agent/app/index.php"
    private const val PAGE_URL = "$BASE?i=191&c=entry&eid=279&t=289&mh_skipLoading=1"
    private const val QUERY_URL = "$BASE?i=191&c=entry&op=getelec&do=rechargeelec&m=maihu_yktservice"
    private const val DAYS_URL = "$BASE?i=191&c=entry&op=getelecday&do=rechargeelec&m=maihu_yktservice"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.178 " +
            "Mobile Safari/537.36 XWEB/1460265 MMWEBSDK/20250904 MMWEBID/2576 " +
            "MicroMessenger/8.0.65.2960(0x28004153) WeChat/arm64 Weixin NetType/WIFI " +
            "Language/zh_CN ABI/arm64"

    private val balanceRegex = Regex("""(-?\d+(?:\.\d+)?)""")

    /** 查询一个房间的剩余电量（度）。 */
    fun query(cookie: String, room: WhqRoom): WhqReading {
        val body = postForm(cookie, QUERY_URL, room)
        if (!body.trimStart().startsWith("{")) {
            throw WhqSessionExpiredException()
        }
        val json = runCatching { JSONObject(body) }.getOrElse {
            throw IOException("电费接口返回了无法解析的内容", it)
        }
        if (!json.optBoolean("sucess")) {
            val message = json.optString("elec").ifBlank { json.optString("msg", "查询失败") }
            throw IOException(message)
        }
        val text = json.optString("elec")
        if (text.contains("未查到电量信息") || text.contains("未查到")) {
            throw IOException("这间房没有电量数据，请重新选择房间（${room.path}）")
        }
        val balance = balanceRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?: throw IOException("没有从「$text」里解析出电量")
        return WhqReading(balance = balance, raw = text)
    }

    /**
     * 只请求电费页，不查具体房间；用于后台保活 PHPSESSID。
     * 页面能返回完整 `yd_roominfo` 说明会话仍有效，同时服务端会把它当作一次活动续期。
     */
    fun touch(cookie: String): Boolean {
        val request = Request.Builder()
            .url(PAGE_URL)
            .get()
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", PAGE_URL)
            .header("Cookie", cookie)
            .build()
        val client = MjuHttp.plain.newBuilder()
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return false
            val body = response.body?.string().orEmpty()
            return body.length > 10_000 && body.contains("yd_roominfo")
        }
    }

    /** 查询某房间最近 30 天逐日用量；接口未配置时返回空列表。 */
    fun queryDays(cookie: String, room: WhqRoom): List<WhqDayUsage> {
        val body = postForm(cookie, DAYS_URL, room)
        if (!body.trimStart().startsWith("{")) throw WhqSessionExpiredException()
        val json = runCatching { JSONObject(body) }.getOrElse {
            throw IOException("日用量接口返回了无法解析的内容", it)
        }
        if (json.optInt("code", -1) != 0) return emptyList()
        val list = json.optJSONArray("list") ?: return emptyList()
        val result = ArrayList<WhqDayUsage>(list.length())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val date = item.optString("elecdate")
            val kwh = item.optString("useelec").toDoubleOrNull() ?: continue
            result += WhqDayUsage(date = date, kwh = kwh)
        }
        return result
    }

    private fun postForm(cookie: String, url: String, room: WhqRoom): String {
        val form = FormBody.Builder()
            .add("room_id[]", room.areaId)
            .add("room_id[]", room.buildingId)
            .add("room_id[]", room.roomId)
            .build()
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", PAGE_URL)
            .header("Origin", "https://www.weihouqin.cn")
            .header("Cookie", cookie)
            .build()

        // 复用全局连接池；MjuHttp 自带同主机 300ms 节流，避免误触批量扫房间。
        val client = MjuHttp.plain.newBuilder()
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }
}
