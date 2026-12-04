package com.mju.campus.data.jwglxt

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

data class CourseScope(
    val id: String,
    val name: String,
    val xnm: String = "",
    val xqm: String = "",
    val params: Map<String, String> = emptyMap()
)

data class CourseOffer(
    val stableId: String,
    val name: String,
    val teacher: String = "",
    val time: String = "",
    val location: String = "",
    val credit: String = "",
    val capacity: Int? = null,
    val selected: Int? = null,
    val scopeId: String = "",
    val raw: Map<String, String> = emptyMap()
)

data class CourseSection(
    val stableId: String,
    val courseStableId: String,
    val name: String,
    val teacher: String = "",
    val time: String = "",
    val location: String = "",
    val capacity: Int? = null,
    val selected: Int? = null,
    val selectionId: String = "",
    val raw: Map<String, String> = emptyMap()
)

data class SelectedCourse(
    val stableId: String,
    val courseId: String,
    val sectionId: String,
    val name: String,
    val teacher: String = "",
    val time: String = "",
    val location: String = "",
    val credit: String = "",
    val xnm: String = "",
    val xqm: String = "",
    val raw: Map<String, String> = emptyMap()
)

data class CourseSelectionContext(
    val roundOpen: Boolean,
    val message: String = "",
    val scopes: List<CourseScope> = emptyList(),
    val baseParams: Map<String, String> = emptyMap()
)

/** 选课筛选下拉项（开课学院 / 年级 / 学院 / 有无余量）。 */
data class CourseFilterOption(val value: String, val label: String)

data class SelectionOutcome(
    val success: Boolean,
    val uncertain: Boolean = false,
    val message: String
)

/**
 * 新正方自主选课客户端（N253512）：
 * - 按账号串行（[serialMutex]），避免会话/表单隐藏域并发覆盖；
 * - 写操作（选课 / 退课）必须二次确认、绝不自动重试；结果未知时引导先刷新已选列表。
 */
class CourseSelectionClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val serialMutex = Mutex()

    private val indexBase = "$baseUrl/jwglxt/xsxk/zzxkyzb_cxZzxkYzbIndex.html?gnmkdm=N253512&layout=default"
    private val displayUrl = "$baseUrl/jwglxt/xsxk/zzxkyzb_cxZzxkYzbDisplay.html?gnmkdm=N253512"
    private val listUrl = "$baseUrl/jwglxt/xsxk/zzxkyzb_cxZzxkYzbPartDisplay.html?gnmkdm=N253512"
    private val sectionsUrl = "$baseUrl/jwglxt/xsxk/zzxkyzbjk_cxJxbWithKchZzxkYzb.html?gnmkdm=N253512"
    private val selectUrl = "$baseUrl/jwglxt/xsxk/zzxkyzbjk_xkBcZyZzxkYzb.html?gnmkdm=N253512"
    private val selectedUrl = "$baseUrl/jwglxt/xsxk/zzxkyzb_cxZzxkYzbChoosedDisplay.html?gnmkdm=N253512"
    private val dropUrl = "$baseUrl/jwglxt/xsxk/zzxkyzb_tuikBcZzxkYzb.html?gnmkdm=N253512"

    suspend fun loadContext(cookie: String, studentId: String = ""): CourseSelectionContext = serialMutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        val menuHtml = runCatching { JwglSession.getPage(c, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(menuHtml)) error("教务会话已失效，请重新登录")

        val url = if (studentId.isNotBlank()) "$indexBase&su=${JwglSession.enc(studentId)}" else indexBase
        val html = JwglSession.getPage(c, url, initMenuUrl)
        if (JwglSession.isLoginHtml(html)) error("教务会话已失效，请重新登录")

        val hidden = extractHiddenInputs(html)
        if (hidden["xkxnm"].isNullOrBlank()) {
            val closedMsg = extractClosedReason(html).ifBlank { "当前不在选课开放窗口" }
            return@withLock CourseSelectionContext(roundOpen = false, message = closedMsg)
        }

        // 新版选课页的 tab 不在 HTML 里，而是 hidden 的 firstKklxdm/firstXkkzId/firstXkkzXh。
        // 不补这几个字段，列表请求会带空的 kklxdm/xkkz_id，永远查不到课。
        val merged = LinkedHashMap(hidden)
        if (merged["xkkz_id"].isNullOrBlank() && !merged["firstXkkzId"].isNullOrBlank()) {
            merged["kklxdm"] = merged["firstKklxdm"].orEmpty()
            merged["kklxmc"] = merged["firstKklxmc"].orEmpty()
            merged["xkkz_id"] = merged["firstXkkzId"].orEmpty()
            merged["njdm_id"] = merged["firstNjdmId"].orEmpty().ifBlank { merged["njdm_id"].orEmpty() }
            merged["zyh_id"] = merged["firstZyhId"].orEmpty().ifBlank { merged["zyh_id"].orEmpty() }
            merged["xkkz_xh"] = merged["firstXkkzXh"].orEmpty()
        }
        val baseParams = buildBaseParams(merged)

        val tabs = extractCourseTabs(html, baseParams)
        val scopes = if (tabs.isEmpty()) {
            listOf(
                CourseScope(
                    id = "default",
                    name = baseParams["kklxmc"].orEmpty().ifBlank { "可选课程" },
                    xnm = baseParams["xkxnm"].orEmpty(),
                    xqm = baseParams["xkxqm"].orEmpty(),
                    params = baseParams
                )
            )
        } else {
            tabs.mapIndexed { idx, tabParams ->
                val mergedTab = baseParams + tabParams
                val dispForm = buildDisplayForm(mergedTab)
                val dispBody = runCatching {
                    JwglSession.postForm(c, displayUrl, url, dispForm, baseUrl)
                }.getOrDefault("")
                val dispHidden = if (dispBody.isNotBlank() && !dispBody.trimStart().startsWith("{")) {
                    extractHiddenInputs(dispBody)
                } else emptyMap()
                val full = mergedTab + dispHidden
                val kklxdm = full["kklxdm"].orEmpty().ifBlank { "$idx" }
                val label = full["kklxmc"].orEmpty().ifBlank { "类别 $kklxdm" }
                CourseScope(
                    id = "scope-$idx-$kklxdm",
                    name = label,
                    xnm = full["xkxnm"].orEmpty(),
                    xqm = full["xkxqm"].orEmpty(),
                    params = full
                )
            }
        }
        CourseSelectionContext(roundOpen = true, scopes = scopes, baseParams = baseParams)
    }

    suspend fun listOffers(
        cookie: String,
        scope: CourseScope,
        keyword: String = "",
        start: Int = 0,
        pageSize: Int = 10
    ): List<CourseOffer> = serialMutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val form = LinkedHashMap<String, String>(scope.params)
        if (keyword.isNotBlank()) form["filter_list[0]"] = keyword
        form["kspage"] = (start + 1).toString()
        form["jspage"] = (start + pageSize).toString()
        val body = JwglSession.postForm(c, listUrl, indexBase, encodeForm(form), baseUrl)
        if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
        parseOffersJson(body, scope)
    }

    /**
     * 拉取筛选项：开课学院（kkbm_id_list）、年级（njdm_id_list）、学院（jg_id_list）。
     * 有无余量是固定选项（有/无）。
     */
    suspend fun loadFilterOptions(cookie: String): Map<String, List<CourseFilterOption>> = serialMutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val result = LinkedHashMap<String, List<CourseFilterOption>>()

        fun query(path: String, sort: String, valueKey: String, labelKey: String): List<CourseFilterOption> {
            val body = buildString {
                append("queryModel.currentPage=1&queryModel.showCount=50&minNum=0&maxNum=50")
                append("&queryModel.sortOrder=asc&queryModel.sortName=").append(JwglSession.enc(sort))
                append("&rangeable=true")
            }
            val text = JwglSession.postForm(c, "$baseUrl/jwglxt/xkgl/$path", indexBase, body, baseUrl)
            if (JwglSession.isLoginHtml(text)) error("教务会话已失效，请重新登录")
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
            val arr = (root["items"] as? JsonArray)
                ?: (root["rows"] as? JsonArray)
                ?: (root["data"] as? JsonArray)
                ?: return emptyList()
            return arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val v = o.str(valueKey)
                if (v.isBlank()) null else CourseFilterOption(v, o.str(labelKey).ifBlank { v })
            }.distinctBy { it.value }
        }

        // 每个下拉独立失败，某个接口 500 不影响其它筛选项
        result["kkbm"] = runCatching {
            query("common_queryKkbmPaged.html?localeKey=zh_CN&gnmkdm=N253512", "jgxh", "jg_id", "jgmc")
        }.getOrDefault(emptyList())
            .ifEmpty {
                // 接口异常时至少给出常用部门（ID 取自教务真实返回）
                listOf(
                    CourseFilterOption("57", "大学外语教学部"),
                    CourseFilterOption("1009", "保卫处（人民武装部）"),
                    CourseFilterOption("1042", "继续教育学院"),
                    CourseFilterOption("65", "实验室与设备管理处"),
                    CourseFilterOption("17", "新华都商学院")
                )
            }
        result["nj"] = runCatching {
            query("common_queryNjPaged.html?njdm_id=w&gnmkdm=N253512", "njxh", "njdm_id", "njmc")
        }.getOrDefault(emptyList())
            .ifEmpty { (2029 downTo 2020).map { CourseFilterOption(it.toString(), it.toString()) } }
        result["xy"] = runCatching {
            query("common_queryXyPaged.html?localeKey=zh_CN&jg_id=w&gnmkdm=N253512", "jgxh", "jg_id", "jgmc")
        }.getOrDefault(emptyList())
            .ifEmpty {
                listOf(
                    CourseFilterOption("503193D9651D625EE0639A14140AFC49", "网络空间安全学院"),
                    CourseFilterOption("55ED4A7F38C46266E0639A14140A4FE6", "先进制造学院"),
                    CourseFilterOption("1042", "继续教育学院"),
                    CourseFilterOption("62", "马克思主义学院"),
                    CourseFilterOption("17", "新华都商学院")
                )
            }
        result["yl"] = listOf(CourseFilterOption("1", "有"), CourseFilterOption("0", "无"))
        result
    }

    /**
     * 拉取全部可选课程（自动翻页）。
     *
     * 真实接口的 `kspage/jspage` 是 1-based 的记录区间：1-10、11-20……
     * 只请求第一页会漏掉后面所有课程，看起来就像「没有课」。
     */
    suspend fun listAllOffers(
        cookie: String,
        scope: CourseScope,
        keyword: String = "",
        filters: Map<String, String> = emptyMap(),
        pageSize: Int = 10,
        maxPages: Int = 20
    ): List<CourseOffer> = serialMutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val out = LinkedHashMap<String, CourseOffer>()
        var start = 0
        var prevIds: Set<String> = emptySet()
        var page = 0
        while (page < maxPages) {
            val form = LinkedHashMap<String, String>(scope.params)
            if (keyword.isNotBlank()) form["filter_list[0]"] = keyword
            filters["kkbm"]?.takeIf { it.isNotBlank() }?.let { form["kkbm_id_list"] = it }
            filters["nj"]?.takeIf { it.isNotBlank() }?.let { form["njdm_id_list"] = it }
            filters["xy"]?.takeIf { it.isNotBlank() }?.let { form["jg_id_list"] = it }
            filters["yl"]?.takeIf { it.isNotBlank() }?.let { form["yl_list"] = it }
            form["kspage"] = (start + 1).toString()
            form["jspage"] = (start + pageSize).toString()
            val body = JwglSession.postForm(c, listUrl, indexBase, encodeForm(form), baseUrl)
            if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
            val list = parseOffersJson(body, scope)
            if (list.isEmpty()) break
            val ids = list.map { it.stableId }.toSet()
            if (ids == prevIds) break
            prevIds = ids
            list.forEach { out[it.stableId] = it }
            if (list.size < pageSize) break
            start += pageSize
            page++
        }
        out.values.toList()
    }

    suspend fun listSections(cookie: String, offer: CourseOffer): List<CourseSection> = serialMutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val form = LinkedHashMap<String, String>(offer.raw)
        form["kch_id"] = offer.stableId
        val body = JwglSession.postForm(c, sectionsUrl, indexBase, encodeForm(form), baseUrl)
        if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
        parseSectionsJson(body, offer)
    }

    suspend fun listSelected(cookie: String, context: CourseSelectionContext): List<SelectedCourse> = serialMutex.withLock {
        val (c, _) = JwglSession.client(cookie)
        val p = context.baseParams
        // 已选列表接口要的是固定的一组身份参数，不是随便拿一个 scope 的 params 丢过去
        val form = linkedMapOf(
            "jg_id" to p["jg_id"].orEmpty().ifBlank { p["jg_id_1"].orEmpty() },
            "zyh_id" to p["zyh_id"].orEmpty(),
            "njdm_id" to p["njdm_id"].orEmpty(),
            "zyfx_id" to p["zyfx_id"].orEmpty(),
            "bh_id" to p["bh_id"].orEmpty(),
            "xz" to p["xz"].orEmpty(),
            "ccdm" to p["ccdm"].orEmpty(),
            "xqh_id" to p["xqh_id"].orEmpty(),
            "xkxnm" to p["xkxnm"].orEmpty(),
            "xkxqm" to p["xkxqm"].orEmpty(),
            "xkly" to "0"
        )
        val body = JwglSession.postForm(c, selectedUrl, indexBase, encodeForm(form), baseUrl)
        if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
        parseSelectedJson(body, form)
    }

    /** 选课提交：必须 confirmed=true，且不做自动重试。 */
    suspend fun selectCourse(
        cookie: String,
        offer: CourseOffer,
        section: CourseSection,
        confirmed: Boolean
    ): SelectionOutcome = serialMutex.withLock {
        if (!confirmed) return@withLock SelectionOutcome(false, false, "需要二次确认后再提交选课")
        if (section.selectionId.isBlank()) {
            return@withLock SelectionOutcome(false, false, "缺少教学班选课标识，请刷新后重试")
        }
        val (c, _) = JwglSession.client(cookie)
        val form = LinkedHashMap<String, String>()
        form.putAll(offer.raw)
        form.putAll(section.raw)
        form["jxb_ids"] = section.selectionId
        form["kch_id"] = offer.stableId
        form["kcmc"] = offer.name
        form["kklxdm"] = offer.raw["kklxdm"].orEmpty()

        val body = runCatching {
            JwglSession.postForm(c, selectUrl, indexBase, encodeForm(form), baseUrl)
        }.getOrElse { e ->
            return@withLock SelectionOutcome(false, true, "网络异常，选课结果未知，请先刷新已选列表：${e.message.orEmpty()}")
        }
        parseSelectionOutcome(body, actionLabel = "选课")
    }

    /** 退课提交：必须 confirmed=true，且不做自动重试。 */
    suspend fun dropCourse(
        cookie: String,
        course: SelectedCourse,
        confirmed: Boolean
    ): SelectionOutcome = serialMutex.withLock {
        if (!confirmed) return@withLock SelectionOutcome(false, false, "需要二次确认后再提交退课")
        val (c, _) = JwglSession.client(cookie)
        // 退课也要带完整的身份参数，只发 kch_id/jxb_ids 会被判「参数异常」
        val form = LinkedHashMap<String, String>(course.raw)
        form["kch_id"] = course.courseId
        form["jxb_ids"] = course.sectionId
        form["xkxnm"] = course.xnm
        form["xkxqm"] = course.xqm
        form["txbsfrl"] = "0"
        val body = runCatching {
            JwglSession.postForm(c, dropUrl, indexBase, encodeForm(form), baseUrl)
        }.getOrElse { e ->
            return@withLock SelectionOutcome(false, true, "网络异常，退课结果未知，请先刷新已选列表：${e.message.orEmpty()}")
        }
        parseSelectionOutcome(body, actionLabel = "退课")
    }

    // ==================== 纯函数解析（方便单测） ====================

    internal fun parseOffersJson(text: String, scope: CourseScope): List<CourseOffer> {
        val arr = extractArray(text, "tmpList", "courses", "items", "data") ?: return emptyList()
        val out = ArrayList<CourseOffer>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val kchId = o.str("kch_id", "kch")
            val name = o.str("kcmc", "kcbmc")
            if (kchId.isBlank() || name.isBlank()) continue
            val rawMap = scope.params + o.toStringMap()
            out.add(
                CourseOffer(
                    stableId = kchId,
                    name = name,
                    teacher = o.str("jsxx", "jsxm", "xm").cleanHtml(),
                    time = o.str("sksj", "kssj").cleanHtml(),
                    location = o.str("jxdd", "cdmc").cleanHtml(),
                    credit = o.str("xf"),
                    capacity = o.int("jxbrl", "zrl", "rl"),
                    selected = o.int("yxzrs", "yxrs"),
                    scopeId = scope.id,
                    raw = rawMap
                )
            )
        }
        return out.distinctBy { "${it.scopeId}|${it.stableId}" }
    }

    internal fun parseSectionsJson(text: String, offer: CourseOffer): List<CourseSection> {
        val arr = extractArray(text, "tmpList", "data", "courses", "jxbList") ?: return emptyList()
        val out = ArrayList<CourseSection>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val jxbId = o.str("jxb_id", "jxbmc")
            val doId = o.str("do_jxb_id", "jxb_ids").ifBlank { jxbId }
            if (doId.isBlank()) continue
            out.add(
                CourseSection(
                    stableId = jxbId.ifBlank { doId },
                    courseStableId = offer.stableId,
                    name = o.str("jxbmc").ifBlank { offer.name },
                    teacher = o.str("jsxx", "jsxm", "xm").cleanHtml(),
                    time = o.str("sksj", "sksj_t").cleanHtml(),
                    location = o.str("jxdd", "cdmc").cleanHtml(),
                    capacity = o.int("jxbrl", "zrl", "rl"),
                    selected = o.int("yxzrs", "yxrs"),
                    selectionId = doId,
                    raw = o.toStringMap()
                )
            )
        }
        return out
    }

    internal fun parseSelectedJson(text: String, baseParams: Map<String, String>): List<SelectedCourse> {
        val arr = extractArray(text, "tmpList", "courses", "items", "data") ?: return emptyList()
        val out = ArrayList<SelectedCourse>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val name = o.str("kcmc", "kcbmc")
            if (name.isBlank()) continue
            val sectionId = o.str("do_jxb_id", "jxb_id", "jxb_ids")
            val courseId = o.str("kch_id", "kch")
            out.add(
                SelectedCourse(
                    stableId = sectionId.ifBlank { "$courseId|$name" },
                    courseId = courseId,
                    sectionId = sectionId,
                    name = name,
                    teacher = o.str("jsxx", "jsxm", "xm").cleanHtml(),
                    time = o.str("sksj").cleanHtml(),
                    location = o.str("jxdd", "cdmc").cleanHtml(),
                    credit = o.str("xf"),
                    xnm = o.str("xkxnm").ifBlank { baseParams["xkxnm"].orEmpty() },
                    xqm = o.str("xkxqm").ifBlank { baseParams["xkxqm"].orEmpty() },
                    raw = baseParams + o.toStringMap()
                )
            )
        }
        return out
    }

    internal fun parseSelectionOutcome(body: String, actionLabel: String): SelectionOutcome {
        val trimmed = body.trim()
        if (!trimmed.startsWith("{")) {
            return SelectionOutcome(false, true, "${actionLabel}返回非 JSON，结果待确认，请先刷新已选列表")
        }
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            ?: return SelectionOutcome(false, true, "${actionLabel}响应解析异常，请先刷新已选列表")
        val flag = root.str("flag")
        val msg = root.str("msg", "message").cleanHtml()
        return when (flag) {
            "1", "true" -> SelectionOutcome(true, false, msg.ifBlank { "${actionLabel}成功" })
            "-1", "0", "false" -> SelectionOutcome(false, false, msg.ifBlank { "${actionLabel}未成功" })
            else -> SelectionOutcome(false, true, msg.ifBlank { "${actionLabel}结果待确认，请刷新已选列表" })
        }
    }

    private fun extractArray(text: String, vararg keys: String): JsonArray? {
        val t = text.trim()
        if (t.startsWith("[")) return runCatching { json.parseToJsonElement(t) as? JsonArray }.getOrNull()
        if (!t.startsWith("{")) return null
        val root = runCatching { json.parseToJsonElement(t).jsonObject }.getOrNull() ?: return null
        for (k in keys) {
            (root[k] as? JsonArray)?.let { return it }
        }
        (root["data"] as? JsonObject)?.let { d ->
            for (k in keys) (d[k] as? JsonArray)?.let { return it }
        }
        return null
    }

    /**
     * 选课列表接口的完整参数集。
     *
     * 注意：不是「把 index 页所有 hidden 全发过去」——多发的 `csrftoken/currentsj/first*`
     * 会让服务端直接回「系统异常」。这里按真实请求的 49 个字段重建一份最小集合。
     */
    internal fun buildBaseParams(hidden: Map<String, String>): Map<String, String> {
        fun get(k: String, fallback: String = ""): String =
            hidden[k].orEmpty().ifBlank { fallback }
        return linkedMapOf(
            "njdm_id_list[0]" to get("njdm_id"),
            "rwlx" to "2",
            "xklc" to "1",
            "xkly" to "0",
            "bklx_id" to "0",
            "sfkkjyxdxnxq" to "0",
            "kzkcgs" to "0",
            "xqh_id" to get("xqh_id", "1"),
            "jg_id" to get("jg_id").ifBlank { get("jg_id_1") },
            "njdm_id_1" to get("njdm_id"),
            "zyh_id_1" to get("zyh_id"),
            "gnjkxdnj" to "0",
            "zyh_id" to get("zyh_id"),
            "zyfx_id" to get("zyfx_id"),
            "njdm_id" to get("njdm_id"),
            "bh_id" to get("bh_id"),
            "bjgkczxbbjwcx" to "0",
            "xbm" to get("xbm"),
            "xslbdm" to get("xslbdm"),
            "mzm" to get("mzm"),
            "xz" to get("xz"),
            "ccdm" to get("ccdm"),
            "xsbj" to get("xsbj", "0"),
            "sfkknj" to "0",
            "sfkkzy" to "0",
            "kzybkxy" to "0",
            "sfznkx" to "0",
            "zdkxms" to "0",
            "sfkxq" to "0",
            "bhbcyxkjxb" to "0",
            "sfkcfx" to "0",
            "kkbk" to "0",
            "kkbkdj" to "0",
            "bklbkcj" to "0",
            "sfkgbcx" to "0",
            "sfrxtgkcxd" to "0",
            "xkkz_xh" to get("xkkz_xh").ifBlank { get("firstXkkzXh") },
            "tykczgxdcs" to "0",
            "xkxnm" to get("xkxnm"),
            "xkxqm" to get("xkxqm"),
            "kklxdm" to get("kklxdm").ifBlank { get("firstKklxdm") },
            "bbhzxjxb" to "0",
            "zxgbxkkg" to "0",
            "xkkz_id" to get("xkkz_id").ifBlank { get("firstXkkzId") },
            "rlkz" to "0",
            "xkzgbj" to "0",
            "jxbzb" to ""
        )
    }

    private fun buildDisplayForm(params: Map<String, String>): String {
        val copy = LinkedHashMap<String, String>(params)
        copy["xszxzt"] = "1"
        copy["kspage"] = "0"
        copy["jspage"] = "0"
        return encodeForm(copy)
    }

    private fun extractCourseTabs(html: String, baseHidden: Map<String, String>): List<Map<String, String>> {
        val out = ArrayList<Map<String, String>>()
        val regex = Regex("""queryCourse\s*\(\s*this\s*,\s*['"]([^'"]*)['"]\s*,\s*['"]([^'"]*)['"]""")
        for (m in regex.findAll(html)) {
            val kklxdm = m.groupValues[1]
            val xkkzId = m.groupValues[2]
            if (kklxdm.isBlank() && xkkzId.isBlank()) continue
            out.add(
                baseHidden + mapOf(
                    "kklxdm" to kklxdm,
                    "xkkz_id" to xkkzId
                )
            )
        }
        return out.distinctBy { it["kklxdm"] to it["xkkz_id"] }
    }

    private fun extractClosedReason(html: String): String {
        val text = html.cleanHtml()
        return listOf("非选课时间", "不在选课", "未开放", "暂未开始", "已结束").firstOrNull { text.contains(it) }
            ?.let { "当前${it}，请留意学校教务通知" }
            ?: ""
    }

    private fun extractHiddenInputs(html: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val inputRegex = Regex("""<input\b[^>]*type=["']hidden["'][^>]*>""", RegexOption.IGNORE_CASE)
        val nameRegex = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val valRegex = Regex("""value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        for (tag in inputRegex.findAll(html)) {
            val name = nameRegex.find(tag.value)?.groupValues?.getOrNull(1) ?: continue
            val value = valRegex.find(tag.value)?.groupValues?.getOrNull(1).orEmpty()
            out[name] = value
        }
        return out
    }

    private fun encodeForm(map: Map<String, String>): String =
        map.entries.joinToString("&") { (k, v) -> "${JwglSession.enc(k)}=${JwglSession.enc(v)}" }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) return v.content.trim()
        }
        return ""
    }

    private fun JsonObject.int(vararg keys: String): Int? {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) v.content.trim().toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun JsonObject.toStringMap(): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for ((k, v) in this) {
            if (v is JsonPrimitive) map[k] = v.content
        }
        return map
    }

    private fun String.cleanHtml(): String =
        replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
