package com.mju.campus.data.chaoxing

import com.mju.campus.data.ChaoxingNotice
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 学习通通知客户端：用 WebView 登录后取得的 chaoxing 会话 Cookie，
 * POST https://notice.chaoxing.com/pc/notice/getNoticeList 拉取通知/作业/考试/签到。
 */
class ChaoxingClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    fun fetchNotices(cookie: String, year: String): List<ChaoxingNotice> {
        val c = MjuHttp.chaoxing
        val body = "type=2&notice_type=&lastValue=&sort=&folderUUID=&kw=&startTime=&endTime=&gKw=&gName=" +
            "&year=$year&tag=&fidsCode=&queryFolderNoticePrevYear=0&filterSenderPuids=&filterTags="
        val req = Request.Builder()
            .url("https://notice.chaoxing.com/pc/notice/getNoticeList")
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://notice.chaoxing.com/pc/notice/myNotice")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val resp = c.newCall(req).execute().use { it.body?.string().orEmpty() }
        val t = resp.trim()
        if (!t.startsWith("{")) error("学习通会话失效或未登录，请重新在网页里登录一次")
        return parseNotices(t)
    }

    /** 解析通知列表 JSON（便于单测）。 */
    internal fun parseNotices(text: String): List<ChaoxingNotice> {
        val root = json.parseToJsonElement(text).jsonObject
        val listArr = (root["notices"] as? JsonObject)?.get("list") as? JsonArray ?: return emptyList()
        val out = ArrayList<ChaoxingNotice>()
        for (el in listArr) {
            val o = el.jsonObject
            val title = o.str("title")
            val content = o.str("content").replace("\r", "\n").trim()
            val sender = o.str("createrName")
            val time = o.str("sendTime").ifBlank { o.str("insertTime") }
            val att = o.str("attachment")
            var kind = "notice"; var label = "通知"
            // 附件是 JSON 文本，但服务端空格不固定（`{"examOrWork": "work"}` 也出现过），
            // 用子串匹配会在模板微调后静默失效 → 作业全被当成普通通知。这里真解析。
            when (attachmentKind(att)) {
                "work" -> { kind = "work"; label = "作业" }
                "exam" -> { kind = "exam"; label = "考试" }
            }
            if (content.contains("签到")) { kind = "sign"; label = "签到" }
            val idc = o.str("idCode").ifBlank { (title + time).hashCode().toString() }
            out.add(
                ChaoxingNotice(
                    id = idc,
                    title = title,
                    content = content,
                    kind = kind,
                    kindLabel = label,
                    sender = sender,
                    time = time,
                    url = pickUrl(att, o)
                )
            )
        }
        return out
    }

    /**
     * 从附件 JSON / 正文里提取可打开的详情地址。
     * 学习通附件常见字段：`url`、`objectId` + `objectType`、`courseId` + `workId`。
     */
    private fun pickUrl(att: String, o: JsonObject): String {
        // 1) 附件里直接给 url
        ATT_URL_REGEX.find(att)?.groupValues?.getOrNull(1)
            ?.takeIf { it.startsWith("http") }
            ?.let { return it }

        // 2) 正文里带链接
        BODY_URL_REGEX.find(o.str("content"))?.value?.let { return it }

        // 3) 按 idCode 拼通知详情页
        val idCode = o.str("idCode")
        if (idCode.isNotBlank()) {
            return "https://notice.chaoxing.com/pc/notice/detail?id=$idCode"
        }
        return ""
    }

    private fun JsonObject.str(k: String): String {
        val v = this[k] ?: return ""
        return if (v is JsonPrimitive) v.content else ""
    }

    /** 在附件 JSON 里递归找 `examOrWork`，返回 `work` / `exam` / 空串。 */
    internal fun attachmentKind(att: String): String {
        if (att.isBlank()) return ""
        val root = runCatching { json.parseToJsonElement(att.trim()) }.getOrNull() ?: return ""
        return findExamOrWork(root).orEmpty()
    }

    private fun findExamOrWork(el: JsonElement?): String? {
        when (el) {
            is JsonObject -> {
                (el["examOrWork"] as? JsonPrimitive)?.content?.let { return it }
                for (v in el.values) findExamOrWork(v)?.let { return it }
            }
            is JsonArray -> {
                for (v in el) findExamOrWork(v)?.let { return it }
            }
            else -> return null
        }
        return null
    }

    private companion object {
        val ATT_URL_REGEX = Regex(""""url"\s*:\s*"([^"]+)"""")
        val BODY_URL_REGEX = Regex("""https?://[^\s"'<>）)]+""")
    }
}
