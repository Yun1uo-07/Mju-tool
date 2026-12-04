package com.mju.campus.data.jwglxt

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** 一条教材预订记录（`xsjcyd_cxXsjcydIndex`）。 */
data class TextbookItem(
    val id: String,
    val xnm: String,
    val xqm: String,
    val courseName: String,
    val bookName: String,
    val author: String = "",
    val publisher: String = "",
    val edition: String = "",
    val isbn: String = "",
    val price: String = "",
    val discount: String = "",
    val discountPrice: String = "",
    val status: String = "0",
    val statusLabel: String = "",
    val classId: String = "",
    val courseId: String = "",
    val time: String = "",
    val location: String = ""
) {
    val booked: Boolean get() = status == "1"
}

/** 教材预订页数据：列表 + 操作时间提示。 */
data class TextbookPage(
    val items: List<TextbookItem>,
    val total: Int,
    val notice: String = ""
)

/**
 * 学生教材预订（`jcydgl`，gnmkdm=N253545）。
 *
 * 与选课类似，列表接口是 POST 表单；预订/退订动作需要整行教材字段，
 * 不能只传一个 id。
 */
class TextbookClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mutex = Mutex()
    private val indexUrl = "$baseUrl/jwglxt/jcydgl/xsjcyd_cxXsjcydIndex.html?gnmkdm=N253545&layout=default"

    suspend fun load(
        cookie: String,
        xnm: String,
        xqm: String,
        courseKeyword: String = "",
        bookKeyword: String = "",
        page: Int = 1,
        pageSize: Int = 50
    ): TextbookPage = mutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val form = buildString {
            append("xnm=").append(JwglSession.enc(xnm))
            append("&autocomplete=")
            append("&xqm=").append(JwglSession.enc(xqm))
            append("&kch=").append(JwglSession.enc(courseKeyword))
            append("&jcmc=").append(JwglSession.enc(bookKeyword))
            append("&jczz=&cbs=&bbh=&isbn=")
            append("&doType=query&_search=false&nd=").append(System.currentTimeMillis())
            append("&queryModel.showCount=").append(pageSize)
            append("&queryModel.currentPage=").append(page)
            append("&queryModel.sortName=").append(JwglSession.enc("xnmmc,xqmmc,kcmc,jcmc "))
            append("&queryModel.sortOrder=asc&time=0")
        }
        val body = JwglSession.postForm(c, indexUrl.substringBefore("&layout"), indexUrl, form, baseUrl)
        if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
        val items = parseItems(body)
        val notice = runCatching {
            JwglSession.postForm(
                c,
                "$baseUrl/jwglxt/jcydgl/xsjcyd_cxJcydsjkztsxx.html?gnmkdm=N253545",
                indexUrl,
                "xnm=${JwglSession.enc(xnm)}&xqm=${JwglSession.enc(xqm)}",
                baseUrl
            ).trim().trim('"')
        }.getOrDefault("")
        TextbookPage(items = items, total = parseTotal(body, items.size), notice = notice)
    }

    suspend fun book(cookie: String, item: TextbookItem, confirmed: Boolean): SelectionOutcome = mutex.withLock {
        if (!confirmed) return@withLock SelectionOutcome(false, false, "需要二次确认后再提交预订")
        action(cookie, "xsjcyd_ydXsJcxx.html", item, "预订")
    }

    suspend fun unbook(cookie: String, item: TextbookItem, confirmed: Boolean): SelectionOutcome = mutex.withLock {
        if (!confirmed) return@withLock SelectionOutcome(false, false, "需要二次确认后再提交退订")
        action(cookie, "xsjcyd_tdXsJcxx.html", item, "退订")
    }

    private fun action(cookie: String, endpoint: String, item: TextbookItem, label: String): SelectionOutcome {
        val (c, _) = JwglSession.client(cookie)
        val form = buildString {
            append("xnm=").append(JwglSession.enc(item.xnm))
            append("&xqm=").append(JwglSession.enc(item.xqm))
            append("&ly=xs")
            append("&jxb_id=").append(JwglSession.enc(item.classId))
            append("&kch_id=").append(JwglSession.enc(item.courseId))
            append("&jcmc=").append(JwglSession.enc(item.bookName))
            append("&jczz=").append(JwglSession.enc(item.author))
            append("&cbs=").append(JwglSession.enc(item.publisher))
            append("&bbh=").append(JwglSession.enc(item.edition))
            append("&isbn=").append(JwglSession.enc(item.isbn))
            if (endpoint.contains("ydXsJcxx")) {
                append("&price=").append(JwglSession.enc(item.price))
                append("&zk=").append(JwglSession.enc(item.discount))
            }
        }
        val body = runCatching {
            JwglSession.postForm(c, "$baseUrl/jwglxt/jcydgl/$endpoint?gnmkdm=N253545", indexUrl, form, baseUrl)
        }.getOrElse { e ->
            return SelectionOutcome(false, true, "网络异常，${label}结果未知，请刷新后确认：${e.message.orEmpty()}")
        }
        return parseOutcome(body, label)
    }

    internal fun parseItems(text: String): List<TextbookItem> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val arr = (root["items"] as? JsonArray) ?: (root["rows"] as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val book = o.str("jcmc")
            if (book.isBlank()) return@mapNotNull null
            TextbookItem(
                id = o.str("row_id").ifBlank { "${o.str("kch_id")}|${book.hashCode()}" },
                xnm = o.str("xnm"),
                xqm = o.str("xqm"),
                courseName = o.str("kcmc"),
                bookName = book,
                author = o.str("jczz"),
                publisher = o.str("cbs"),
                edition = o.str("bbh"),
                isbn = o.str("isbn"),
                price = o.str("price"),
                discount = o.str("zk"),
                discountPrice = o.str("discount_price"),
                status = o.str("jcydzt"),
                statusLabel = o.str("jcydztmc"),
                classId = o.str("jxb_id"),
                courseId = o.str("kch_id"),
                time = o.str("sksj"),
                location = o.str("jxdd")
            )
        }
    }

    internal fun parseTotal(text: String, fallback: Int): Int {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return fallback
        return root.int("totalResult") ?: root.int("totalCount") ?: fallback
    }

    internal fun parseOutcome(body: String, label: String): SelectionOutcome {
        val t = body.trim()
        if (!t.startsWith("{")) {
            return if (t.isBlank()) SelectionOutcome(false, true, "${label}无响应，请刷新后确认")
            else SelectionOutcome(false, false, t.take(200))
        }
        val root = runCatching { json.parseToJsonElement(t).jsonObject }.getOrNull()
            ?: return SelectionOutcome(false, true, "${label}响应解析异常，请刷新后确认")
        val status = root.str("status")
        val msg = root.str("message").ifBlank { root.str("msg") }
        return when (status) {
            "success" -> SelectionOutcome(true, false, msg.ifBlank { "${label}成功" })
            "none", "error", "fail" -> SelectionOutcome(false, false, msg.ifBlank { "${label}失败" })
            else -> SelectionOutcome(false, true, msg.ifBlank { "${label}结果待确认，请刷新后确认" })
        }
    }

    private fun JsonObject.str(k: String): String {
        val v = this[k] ?: return ""
        return if (v is JsonPrimitive) v.content.trim() else ""
    }

    private fun JsonObject.int(k: String): Int? {
        val v = this[k] ?: return null
        return if (v is JsonPrimitive) v.content.trim().toIntOrNull() else null
    }
}
