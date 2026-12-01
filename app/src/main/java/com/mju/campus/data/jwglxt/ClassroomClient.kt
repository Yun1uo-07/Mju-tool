package com.mju.campus.data.jwglxt

import com.mju.campus.data.Classroom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/**
 * 闽江大学正方教务「查询空闲教室」（cdjy）。
 *
 * 真实调用链（HAR 实测）：
 * ```
 * GET  /jwglxt/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default
 * GET  /jwglxt/cdjy/cdjy_cxXqjc.html?xqh_id=1&xnm=..&xqm=..&gnmkdm=N2155      校区/节次字典
 * POST /jwglxt/cdjy/cdjy_cxSfkfyuy.html?gnmkdm=N2155                         场地类别
 * POST /jwglxt/xtgl/zdpz_cxZdpzList.html?gnmkdm=N2155  zd_fzdm=N211205-kxcdlb 楼栋字典
 * POST /jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155             真正查询
 * ```
 *
 * 位掩码（HAR 实测）：
 *  - `zcd` 周次：第 N 周 → `1 shl (N-1)`，第 14 周 = 8192
 *  - `jcd` 节次：第 N 节 → `1 shl (N-1)`，9、10 节 = 768
 *  - `xqj` 星期：1=周一 … 7=周日
 *
 * 关键点：查询前**按顺序把查询页和几个字典接口都请求一遍**，
 * 让服务端把这些菜单标记为已访问；同时用带 CookieJar 的客户端
 * 接收服务端刷新的 Set-Cookie，否则正方会返回 HTML 错误页。
 */
class ClassroomClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val indexUrl = "$baseUrl/jwglxt/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default"
    private val queryUrl = "$baseUrl/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"
    private val dictSeatUrl = "$baseUrl/jwglxt/cdjy/cdjy_cxSfkfyuy.html?gnmkdm=N2155"
    private val dictBuildingUrl = "$baseUrl/jwglxt/xtgl/zdpz_cxZdpzList.html?gnmkdm=N2155"
    private val dictPeriodBase = "$baseUrl/jwglxt/cdjy/cdjy_cxXqjc.html"

    /**
     * 教务首页。**必须先访问它**，服务端才会把「空闲教室」这个菜单
     * 标记成"这个会话访问过"，后面的查询接口才肯返回 JSON。
     *
     * 这就是"手动点一下网页版才出结果"的真正原因：
     * 不是需要人点，而是需要**先用同一个会话把菜单页走一遍**。
     * 我们在后台按顺序 GET 一遍即可，不需要真的开 WebView。
     */
    private val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"

    /**
     * 预先给会话"预热"：把空闲教室相关的页面和字典接口按浏览器顺序走一遍，并返回刷新后的 Cookie。
     *
     * 如果发现 Cookie 已重定向回登录页，返回空串；否则返回最新 `jar.header()` 供上层持久化。
     */
    fun warmUpSessionWithCookie(cookie: String, year: String, term: String): String {
        return runCatching {
            val (c, jar) = JwglSession.client(cookie)
            if (warmUp(c, year, term, "1")) jar.header() else ""
        }.getOrDefault("")
    }

    /** 兼容旧签名：静默预热空闲教室会话。 */
    fun warmUpSession(cookie: String, year: String, term: String) {
        warmUpSessionWithCookie(cookie, year, term)
    }

    /** 查询空闲教室，并返回刷新后的完整会话 Cookie。 */
    fun queryWithSession(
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
    ): Pair<List<Classroom>, String> {
        val (c, jar) = JwglSession.client(cookie)
        val warmed = warmUp(c, year, term, campusId)
        if (!warmed) {
            error("教务会话已失效或未完全登录：请先在「教务同步」登录一次")
        }

        val zcd = weekMask(weeks)
        val jcd = periodMask(periods)
        val form = buildString {
            append("xqh_id=").append(campusId)
            append("&xnm=").append(year)
            append("&xqm=").append(term)
            append("&cdlb_id=").append(categoryId)
            append("&cdejlb_id=")
            append("&qszws=").append(if (minSeats > 0) minSeats else "")
            append("&jszws=")
            append("&cdmc=").append(JwglSession.enc(keyword))
            append("&lh=").append(buildingId)
            append("&jyfs=0&cdjylx=&sfbhkc=")
            append("&zcd=").append(zcd)
            append("&xqj=").append(dayOfWeek)
            append("&jcd=").append(jcd)
            append("&_search=false")
            append("&nd=").append(System.currentTimeMillis())
            append("&queryModel.showCount=").append(pageSize)
            append("&queryModel.currentPage=1")
            append("&queryModel.sortName=cdbh+")
            append("&queryModel.sortOrder=asc")
            append("&time=1")
        }

        var body = JwglSession.postForm(c, queryUrl, indexUrl, form, baseUrl)

        var attempts = 0
        while (!body.trimStart().startsWith("{") && attempts < 2) {
            attempts++
            if (!warmUp(c, year, term, campusId)) break
            body = JwglSession.postForm(c, queryUrl, indexUrl, form, baseUrl)
        }

        if (!body.trimStart().startsWith("{")) {
            error("空闲教室接口未返回 JSON：教务会话可能已失效，请到「教务同步」重新登录")
        }
        return parse(body) to jar.header()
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
    ): List<Classroom> = queryWithSession(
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
    ).first

    /**
     * 预热：按浏览器的真实顺序把页面和字典都走一遍。
     * 返回 false 表示服务端明确把页面重定向回了登录页（会话已失效）。
     */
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

    /** 解析 jqGrid 响应（便于单测）。 */
    fun parse(text: String): List<Classroom> {
        val root = runCatching { json.parseToJsonElement(text.trim()).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = findItems(root) ?: return emptyList()
        val out = ArrayList<Classroom>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val code = o.str("cdbh", "cddm", "cd_id", "jsh")
            val name = o.str("cdmc", "cdmc_like", "cd_mc").ifBlank { code }
            if (name.isBlank()) continue
            out.add(
                Classroom(
                    id = code.ifBlank { name },
                    code = code,
                    name = name,
                    campus = o.str("xqmc", "xqm"),
                    category = o.str("cdlbmc", "cdlbmc_like", "cdlxmc", "cdlb"),
                    seats = o.int("zws", "zws_num", "zwsl", "skzws"),
                    building = o.str("lhmc", "lh", "jzwmc"),
                    note = o.str("cdjylxmc", "cdjylx", "bz")
                )
            )
        }
        return out.distinctBy { it.id }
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
