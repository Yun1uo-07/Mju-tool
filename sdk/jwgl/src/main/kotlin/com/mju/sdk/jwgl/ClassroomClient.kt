package com.mju.sdk.jwgl

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/**
 * 闽江大学正方教务「查询空闲教室」（cdjy）。
 */
class ClassroomClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val indexUrl = "$baseUrl/jwglxt/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default"
    private val queryUrl = "$baseUrl/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"
    private val dictSeatUrl = "$baseUrl/jwglxt/cdjy/cdjy_cxSfkfyuy.html?gnmkdm=N2155"
    private val dictBuildingUrl = "$baseUrl/jwglxt/xtgl/zdpz_cxZdpzList.html?gnmkdm=N2155"
    private val dictPeriodBase = "$baseUrl/jwglxt/cdjy/cdjy_cxXqjc.html"
    private val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"

    fun warmUpSessionWithCookie(cookie: String, year: String, term: String): String {
        return runCatching {
            val (c, jar) = JwglSession.client(cookie)
            if (warmUp(c, year, term, "1")) jar.header() else ""
        }.getOrDefault("")
    }

    fun warmUpSession(cookie: String, year: String, term: String) {
        warmUpSessionWithCookie(cookie, year, term)
    }

    /** 查询空闲教室，并返回刷新后的完整会话 Cookie。 */
    fun pageWithSession(
        cookie: String,
        year: String,
        term: String,
        weeks: Set<Int>,
        periods: Set<Int>,
        dayOfWeek: Int,
        keyword: String = "",
        campusId: String = "1",
        minSeats: Int = 0,
        buildingId: String = "",
        categoryId: String = "",
        pageSize: Int = 200,
        page: Int = 1
    ): Pair<ClassroomPage, String> {
        val (c, jar) = JwglSession.client(cookie)
        val warmed = page > 1 || warmUp(c, year, term, campusId)
        if (!warmed) {
            error("教务会话已失效或未完全登录：请先在「教务同步」登录一次")
        }

        val form = classroomForm(
            year, term, weekMask(weeks), periodMask(periods), dayOfWeek,
            keyword, minSeats, buildingId, categoryId, campusId, pageSize, page
        )

        fun request() = JwglSession.postForm(c, queryUrl, indexUrl, form, baseUrl, strict = true)
        var body = request()
        if (JwglSession.isLoginHtml(body) && warmUp(c, year, term, campusId)) body = request()
        return parsePage(body, page) to jar.header()
    }

    /** 兼容旧签名：查询空闲教室。 */
    fun query(
        cookie: String,
        year: String,
        term: String,
        weeks: Set<Int>,
        periods: Set<Int>,
        dayOfWeek: Int,
        keyword: String = "",
        campusId: String = "1",
        minSeats: Int = 0,
        buildingId: String = "",
        categoryId: String = "",
        pageSize: Int = 200
    ): List<Classroom> = pageWithSession(
        cookie = cookie,
        year = year,
        term = term,
        weeks = weeks,
        periods = periods,
        dayOfWeek = dayOfWeek,
        keyword = keyword,
        campusId = campusId,
        minSeats = minSeats,
        buildingId = buildingId,
        categoryId = categoryId,
        pageSize = pageSize
    ).first.rooms

    private fun warmUp(c: OkHttpClient, year: String, term: String, campusId: String): Boolean {
        val menuHtml = runCatching { JwglSession.getPage(c, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(menuHtml)) return false
        val idxHtml = runCatching { JwglSession.getPage(c, indexUrl, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(idxHtml)) return false
        runCatching {
            JwglSession.getJson(
                c,
                "$dictPeriodBase?xqh_id=$campusId&xnm=$year&xqm=$term&gnmkdm=N2155",
                indexUrl
            )
        }
        runCatching { JwglSession.postForm(c, dictSeatUrl, indexUrl, "xnm=$year&xqm=$term", baseUrl) }
        runCatching {
            JwglSession.postForm(c, dictBuildingUrl, indexUrl, "zd_fzdm=N211205-kxcdlb", baseUrl)
        }
        return true
    }

    /** 拉取楼栋字典（id → 名称）。 */
    fun fetchBuildings(cookie: String): List<Pair<String, String>> {
        val (c, _) = JwglSession.client(cookie)
        runCatching { JwglSession.getPage(c, initMenuUrl) }
        runCatching { JwglSession.getPage(c, indexUrl, initMenuUrl) }
        val body = JwglSession.postForm(c, dictBuildingUrl, indexUrl, "zd_fzdm=N211205-kxcdlb", baseUrl)
        return parseDict(body, "zdmc", "zd_id", "zdz")
    }

    /** 拉取场地类别字典（id → 名称）。 */
    fun fetchCategories(cookie: String, year: String, term: String): List<Pair<String, String>> {
        val (c, _) = JwglSession.client(cookie)
        runCatching { JwglSession.getPage(c, initMenuUrl) }
        runCatching { JwglSession.getPage(c, indexUrl, initMenuUrl) }
        val body = JwglSession.postForm(c, dictSeatUrl, indexUrl, "xnm=$year&xqm=$term", baseUrl)
        return parseDict(body, "cdlbmc", "cdlb_id", "cdlbmc_like")
    }

    /** 解析字典接口（返回 id → 名称）。 */
    fun parseDict(text: String, nameKey: String, idKey: String, altNameKey: String): List<Pair<String, String>> {
        val root = runCatching { json.parseToJsonElement(text.trim()).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = findItems(root) ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val id = o.str(idKey, "id", "value")
            val name = o.str(nameKey, altNameKey, "text", "label")
            if (id.isNotBlank() && name.isNotBlank()) out.add(id to name)
        }
        return out.distinctBy { it.first }
    }

    /** 只有明确的空列表代表当时段无空教室，错误页和结构变化须走失败分支。 */
    fun parse(text: String): List<Classroom> = parsePage(text, null).rooms

    fun parsePage(text: String, expected: Int? = 1): ClassroomPage {
        val page = parseAcademicPage(text, expected)
        val arr = page.rows
        val out = ArrayList<Classroom>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val code = o.str("cdbh", "cddm", "cd_id", "jsh")
            val name = o.str("cdmc", "cdmc_like", "cd_mc").ifBlank { code }
            if (name.isBlank()) throw AcademicQueryException.Incomplete()
            out.add(
                Classroom(
                    id = code.ifBlank { name },
                    code = code,
                    name = name,
                    campus = o.str("xqmc", "xqm"),
                    category = o.str("cdlbmc", "cdlbmc_like", "cdlxmc", "cdlb"),
                    seats = o.int("zws", "zws_num", "zwsl", "skzws"),
                    building = o.str("jxlmc", "lhmc", "jzwmc", "lh"),
                    note = o.str("cdjylxmc", "cdjylx", "bz")
                )
            )
        }
        return ClassroomPage(out.distinctBy { it.id }, page.number, arr.size, page.total, page.pages)
    }

    private fun findItems(o: JsonObject): JsonArray? {
        (o["items"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { return findItems(it) }
        (o["result"] as? JsonObject)?.let { return findItems(it) }
        return o.values.firstOrNull { v ->
            v is JsonArray && (v.firstOrNull() as? JsonObject)?.let {
                it.containsKey("cdmc") || it.containsKey("cdbh") || it.containsKey("zdmc") ||
                    it.containsKey("cdlbmc")
            } == true
        } as? JsonArray
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) {
                val c = v.content
                if (c.isNotBlank() && c != "null") return c
            }
        }
        return ""
    }

    private fun JsonObject.int(vararg keys: String): Int {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) v.content.toIntOrNull()?.let { return it }
        }
        return 0
    }

    companion object {
        /** 周次集合 → `zcd` 位掩码：第 N 周 = 1 shl (N-1)。 */
        fun weekMask(weeks: Set<Int>): Int =
            weeks.filter { it in 1..32 }.fold(0) { acc, w -> acc or (1 shl (w - 1)) }

        /** 节次集合 → `jcd` 位掩码：第 N 节 = 1 shl (N-1)。 */
        fun periodMask(periods: Set<Int>): Int =
            periods.filter { it in 1..32 }.fold(0) { acc, p -> acc or (1 shl (p - 1)) }
    }
}
