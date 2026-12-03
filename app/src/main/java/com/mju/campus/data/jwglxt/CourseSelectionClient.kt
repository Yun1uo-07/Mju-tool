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

        val tabs = extractCourseTabs(html, hidden)
        val scopes = if (tabs.isEmpty()) {
            listOf(
                CourseScope(
                    id = "default",
                    name = hidden["kklxmc"].orEmpty().ifBlank { "可选课程" },
                    xnm = hidden["xkxnm"].orEmpty(),
                    xqm = hidden["xkxqm"].orEmpty(),
                    params = hidden
                )
            )
        } else {
            tabs.mapIndexed { idx, tabParams ->
                val merged = hidden + tabParams
                val dispForm = buildDisplayForm(merged)
                val dispBody = runCatching {
                    JwglSession.postForm(c, displayUrl, url, dispForm, baseUrl)
                }.getOrDefault("")
                val dispHidden = if (dispBody.isNotBlank() && !dispBody.trimStart().startsWith("{")) {
                    extractHiddenInputs(dispBody)
                } else emptyMap()
                val full = merged + dispHidden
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
        CourseSelectionContext(roundOpen = true, scopes = scopes, baseParams = hidden)
    }

    suspend fun listOffers(
        cookie: String,
        scope: CourseScope,
        keyword: String = "",
        start: Int = 0,
        pageSize: Int = 30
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
        val params = context.scopes.firstOrNull()?.params ?: context.baseParams
        val body = JwglSession.postForm(c, selectedUrl, indexBase, encodeForm(params), baseUrl)
        if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
        parseSelectedJson(body, params)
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
        val form = linkedMapOf(
            "kch_id" to course.courseId,
            "jxb_ids" to course.sectionId,
            "xkxnm" to course.xnm,
            "xkxqm" to course.xqm,
            "txbsfrl" to "0"
        )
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
