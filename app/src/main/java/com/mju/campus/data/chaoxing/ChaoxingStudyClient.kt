package com.mju.campus.data.chaoxing

import com.mju.campus.data.CxCourse
import com.mju.campus.data.CxCourseToken
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.CxWork
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.Request
import java.net.URLEncoder

/**
 * 学习通课程 / 作业 / 考试 / 错题 客户端。
 *
 * 链路（每一段都在 `E:\逆向` 的协议拆解里跑通过）：
 *
 * ```
 * backclazzdata            → 课程列表（courseId / classId / cpi）
 * stucoursemiddle          → 课程令牌（openc / enc / enc2 / workEnc / examEnc / t / userId）
 * mooc2/work/list          → 作业列表（标题 / 状态 / workId / 直达 URL）
 * exam-ans/.../exam-list   → 考试列表
 * wrong-collection/type    → 错题题型
 * wrong-collection/question→ 错题正文
 * reVersionPaperMarkContentNew → 已批答卷（逐题对错 + 解析）
 * ```
 *
 * 解析全部走 [CxHtml] 的线性切块，服务端模板小改不至于整段失效；
 * 真解析不出来时上层 UI 会退化成「打开该课程的网页列表」，不会卡死。
 */
class ChaoxingStudyClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ua = ChaoxingSession.UA
    private val http get() = MjuHttp.chaoxing

    // ---------------------------------------------------------------- 课程

    /** 课程列表：`mycourse/backclazzdata`。 */
    fun fetchCourses(cookie: String): List<CxCourse> {
        val text = get(cookie, "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json")
        return parseCourses(text)
    }

    internal fun parseCourses(text: String): List<CxCourse> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val channels = root["channelList"] as? JsonArray
            ?: (root["data"] as? JsonObject)?.get("channelList") as? JsonArray
            ?: return emptyList()
        val out = ArrayList<CxCourse>()
        for (el in channels) {
            val o = el as? JsonObject ?: continue
            val content = when (val c = o["content"]) {
                is JsonPrimitive -> runCatching { json.parseToJsonElement(c.content).jsonObject }.getOrNull()
                is JsonObject -> c
                else -> null
            } ?: continue
            val courseObj = (content["course"] as? JsonObject)
            val courseData = (courseObj?.get("data") as? JsonArray)?.firstOrNull() as? JsonObject
            val courseId = courseData?.str("id")
                ?: content.str("courseid", "courseId")
            val classId = content.str("id", "classId", "clazzId")
            if (courseId.isBlank() || classId.isBlank()) continue
            val name = courseData?.str("name")
                ?: content.str("name", "courseName")
            if (name.isBlank()) continue
            out.add(
                CxCourse(
                    courseId = courseId,
                    classId = classId,
                    cpi = content.str("cpi"),
                    name = name,
                    teacher = content.str("teacherfactor", "teacherName", "personName"),
                    image = content.str("imageurl", "image")
                )
            )
        }
        return out.distinctBy { it.key }
    }

    /** 课程令牌：`visit/stucoursemiddle` 的隐藏表单 / 内联脚本。 */
    fun fetchToken(cookie: String, course: CxCourse): CxCourseToken {
        val url = "https://mooc1.chaoxing.com/visit/stucoursemiddle" +
            "?courseid=${course.courseId}&clazzid=${course.classId}&cpi=${course.cpi}&v=2"
        val html = get(cookie, url)
        return parseToken(html).copy(
            courseId = course.courseId,
            classId = course.classId,
            cpi = course.cpi
        )
    }

    internal fun parseToken(html: String): CxCourseToken = CxCourseToken(
        userId = extractVar(html, "userId", "uid"),
        openc = extractVar(html, "openc"),
        enc = extractVar(html, "enc"),
        enc2 = extractVar(html, "enc2"),
        workEnc = extractVar(html, "workEnc", "workenc"),
        examEnc = extractVar(html, "examEnc", "examenc"),
        t = extractVar(html, "t")
    )

    // ---------------------------------------------------------------- 作业

    fun fetchWorks(cookie: String, course: CxCourse, token: CxCourseToken): List<CxWork> {
        val base = buildString {
            append("https://mooc1.chaoxing.com/mooc2/work/list")
            append("?courseId=").append(course.courseId)
            append("&classId=").append(course.classId)
            append("&cpi=").append(course.cpi)
            append("&ut=s")
            if (token.t.isNotBlank()) append("&t=").append(token.t)
            if (token.userId.isNotBlank()) append("&userId=").append(token.userId)
            if (token.enc2.isNotBlank()) append("&enc2=").append(token.enc2)
            if (token.enc.isNotBlank()) append("&stuenc=").append(token.enc)
            if (token.workEnc.isNotBlank()) append("&enc=").append(token.workEnc)
            append("&pageHeader=8")
        }
        // 作业列表是分页的，翻到没有新增条目为止（最多 12 页，避免作业多的课程漏抓旧作业）
        val all = LinkedHashMap<String, CxWork>()
        for (page in 1..12) {
            val html = runCatching { get(cookie, "$base&page=$page") }.getOrNull() ?: break
            val list = parseWorks(html, course)
            val before = all.size
            list.forEach { all[it.id] = it }
            if (all.size == before) break
        }
        return all.values.toList()
    }

    internal fun parseWorks(html: String, course: CxCourse): List<CxWork> {
        val items = CxHtml.splitBlocks(html, "<li")
        val out = ArrayList<CxWork>()
        for (raw in items) {
            val li = raw.substringBefore('>') + ">"
            val body = raw
            val title = CxHtml.attr(li, "aria-label").ifBlank {
                CxHtml.byClass(body, "tit").ifBlank { CxHtml.byClass(body, "overHidden") }
            }.trim()
            if (title.isBlank()) continue
            // 真实模板把答卷地址放在 <li data=".../work/task?..."> 里，不一定有 <a href>
            val dataAttr = CxHtml.attr(li, "data")
            val candidates = (CxHtml.links(body) + dataAttr).filter { it.contains("/work/") }
            // 优先带 answerId 的查看页，其次 work/view，最后才是 work/task
            val href = candidates.firstOrNull { it.contains("answerId=") }
                ?: candidates.firstOrNull { it.contains("/work/view") }
                ?: candidates.firstOrNull()
            if (href == null && !body.contains("work")) continue
            val statusText = statusOf(body)
            val workId = CxHtml.query(href.orEmpty(), "workId")
                .ifBlank { CxHtml.query(href.orEmpty(), "id") }
                .ifBlank { if (dataAttr.isNotBlank() && !dataAttr.contains("/")) dataAttr else "" }
            val fullUrl = when {
                href == null -> ""
                href.startsWith("http") -> href
                href.startsWith("/") -> "https://mooc1.chaoxing.com$href"
                else -> "https://mooc1.chaoxing.com/$href"
            }
            out.add(
                CxWork(
                    id = "$workId|${title.hashCode()}".trim('|'),
                    courseId = course.courseId,
                    classId = course.classId,
                    cpi = course.cpi,
                    courseName = course.name,
                    title = title,
                    state = stateOf(statusText),
                    statusText = statusText,
                    deadline = CxHtml.byClass(body, "time").ifBlank { CxHtml.byClass(body, "endTime") },
                    url = fullUrl
                )
            )
        }
        return out.distinctBy { it.id }
    }

    // ---------------------------------------------------------------- 考试

    fun fetchExams(cookie: String, course: CxCourse, token: CxCourseToken): List<CxExam> {
        val query = buildString {
            append("?courseId=").append(course.courseId)
            append("&classId=").append(course.classId)
            append("&cpi=").append(course.cpi)
            append("&ut=s")
            if (token.t.isNotBlank()) append("&t=").append(token.t)
            if (token.userId.isNotBlank()) append("&userId=").append(token.userId)
            if (token.enc.isNotBlank()) append("&enc=").append(token.examEnc.ifBlank { token.enc })
            if (token.openc.isNotBlank()) append("&openc=").append(token.openc)
            append("&pageHeader=9")
        }
        // 考试列表各校入口不一样，而且「已结束」的考试往往在另一个页签里。
        // 三个候选依次试，每页翻到没有新条目为止；都空就返回空，上层再用通知兜底。
        val endpoints = listOf(
            "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list",
            "https://mooc1.chaoxing.com/mooc2/exam/exam-list",
            "https://mooc1.chaoxing.com/exam-ans/exam/test/exam-list"
        )
        val all = LinkedHashMap<String, CxExam>()
        for (base in endpoints) {
            for (page in 1..8) {
                val html = runCatching { get(cookie, "$base$query&page=$page") }.getOrNull() ?: break
                val list = parseExams(html, course)
                val before = all.size
                list.forEach { all[it.id] = it }
                if (all.size == before) break
            }
            if (all.isNotEmpty()) break
        }
        return all.values.toList()
    }

    /**
     * 考试中心（`i.chaoxing.com → examcode`）的考试列表。
     *
     * 各门课的考试分散在课程页里，入口还不统一；考试中心一次给全，
     * 而且带 `status=-1` 可以把已结束的也拉出来。
     */
    fun fetchExamCenter(cookie: String): List<CxExam> {
        val url = "https://mooc1.chaoxing.com/exam-ans/exam/test/examcode/examlist?edition=1&nohead=0&fid="
        val acc = LinkedHashMap<String, CxExam>()
        // 考试中心分页按 start 偏移，最多扫 4 页（每页约 20 条），无新增即停
        for (offset in listOf(0, 20, 40, 60)) {
            val form = FormBody.Builder()
                .add("start", offset.toString())
                .add("nohead", "0")
                .add("fid", "")
                .add("status", "-1")
                .add("clientexam", "-1")
                .add("sw", "")
                .build()
            val direct = runCatching {
                post(cookie, url, form, "https://mooc1.chaoxing.com/exam-ans/exam/test/examcode")
            }.getOrNull()
            if (direct.isNullOrBlank()) break
            val list = parseExamCenter(direct)
            val before = acc.size
            list.forEach { acc[it.id] = it }
            if (list.isEmpty() || acc.size == before) break
        }
        if (acc.isNotEmpty()) return acc.values.toList()
        // 考试中心要经过 i.chaoxing.com → verifyApp → redirectUrl → OAuth → examcode。
        // 照浏览器这条链走一遍，拿到带 examinationRole 的会话后再解析列表。
        runCatching { spaceExamCenter(cookie) }.getOrNull()?.let { html ->
            val list = parseExamCenter(html)
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    /** 按「个人空间 → 应用跳转」的链路取考试中心页面。 */
    private fun spaceExamCenter(cookie: String): String? {
        val base = runCatching {
            get(cookie, "https://i.chaoxing.com/base?ws=1", referer = "https://i.chaoxing.com/")
        }.getOrNull() ?: return null
        val tid = Regex("""["']?tid["']?\s*[:=]\s*["']?(\d+)""")
            .find(base)?.groupValues?.getOrNull(1) ?: return null
        val nappId = Regex("""["']?nappId["']?\s*[:=]\s*["']?(\d+)""")
            .find(base)?.groupValues?.getOrNull(1) ?: return null
        val fid = ChaoxingSession.fid(cookie).ifBlank { "0" }
        val form = FormBody.Builder()
            .add("tid", tid)
            .add("fid", fid)
            .add("nappId", nappId)
            .build()
        val verify = runCatching {
            post(cookie, "https://i.chaoxing.com/wfw/space/verifyApp", form, "https://i.chaoxing.com/")
        }.getOrNull() ?: return null
        val redirect = Regex("""https?:(?:\\?/){2}[^"'\s\\]+redirectUrl[^"'\s\\]*""")
            .find(verify)?.value
            ?.replace("\\/", "/")
            ?: return null
        return runCatching {
            get(cookie, CxHtml.unescape(redirect), referer = "https://i.chaoxing.com/")
        }.getOrNull()
    }

    internal fun parseExamCenter(html: String): List<CxExam> {
        val out = ArrayList<CxExam>()

        // 考试中心真实模板：<tr class="dataTr"> 一行一场，
        // 名称/时间/状态/分数都在 aria-label 里，答卷入口是 go('/exam-ans/mycourse/transfer?...')
        val rowRe = Regex("""(?is)<tr[^>]*class="dataTr"[^>]*>(.*?)</tr>""")
        for (rowMatch in rowRe.findAll(html)) {
            val row = rowMatch.groupValues[1]
            val title = aria(row, "考试名称").ifBlank { CxHtml.text(row).take(40) }
            if (title.isBlank()) continue
            val timeText = aria(row, "考试时间")
                .replace("年", "-").replace("月", "-").replace("日", " ")
                .replace("时", ":").replace("分", "").replace(";至;", " 至 ").trim()
            val examState = aria(row, "考试状态")
            val answerState = aria(row, "作答状态")
            val score = aria(row, "分数").replace("分", "").trim()
            val goPath = Regex("""go\('([^']+)'""").find(row)?.groupValues?.getOrNull(1)
            val decoded = goPath?.let { java.net.URLDecoder.decode(it, "UTF-8") }.orEmpty()
            val courseId = Regex("""courseId=(\d+)""").find(decoded)?.groupValues?.getOrNull(1).orEmpty()
            val classId = Regex("""classId=(\d+)""").find(decoded)?.groupValues?.getOrNull(1).orEmpty()
            val examId = Regex("""examId=(\d+)""").find(decoded)?.groupValues?.getOrNull(1).orEmpty()
            val cpi = Regex("""cpi=(\d+)""").find(decoded)?.groupValues?.getOrNull(1).orEmpty()
            val url = if (goPath.isNullOrBlank()) "" else absolutize(goPath)
            val state = when {
                examState.contains("已结束") || examState.contains("已过期") -> 3
                answerState.contains("已完成") -> 1
                else -> 0
            }
            out.add(
                CxExam(
                    id = "${examId}|${courseId}|${title.hashCode()}",
                    courseId = courseId,
                    classId = classId,
                    cpi = cpi,
                    title = title,
                    state = state,
                    statusText = examState.ifBlank { answerState },
                    timeText = timeText,
                    score = score,
                    url = url
                )
            )
        }
        if (out.isNotEmpty()) return out.distinctBy { "${it.courseId}|${it.title}" }

        // 兼容旧模板：直接给出答卷地址
        val urlRe = Regex("""https?://[^"'\s<>]+reVersionPaperMarkContentNew[^"'\s<>]*""")
        val matches = urlRe.findAll(html).toList()
        matches.forEachIndexed { i, m ->
            val url = CxHtml.unescape(m.value)
            val answerId = CxHtml.query(url, "id")
            val examId = CxHtml.query(url, "examId")
            if (answerId.isBlank()) return@forEachIndexed
            val prevEnd = if (i > 0) matches[i - 1].range.last + 1 else 0
            val start = maxOf(prevEnd, m.range.first - 1200).coerceAtLeast(0)
            val block = html.substring(start, (m.range.first + 200).coerceAtMost(html.length))
            val cut = m.range.first - start
            val title = lastTextBefore(block, cut, "tit")
                .ifBlank { lastTextBefore(block, cut, "overHidden") }
                .ifBlank { lastAriaLabelBefore(block, cut) }
                .ifBlank { "考试 $examId" }
            val statusText = statusBefore(block, cut)
            out.add(
                CxExam(
                    id = "$examId|$answerId",
                    courseId = CxHtml.query(url, "courseId"),
                    classId = CxHtml.query(url, "classId"),
                    cpi = CxHtml.query(url, "cpi"),
                    courseName = lastTextBefore(block, cut, "courseName")
                        .ifBlank { lastTextBefore(block, cut, "course") },
                    title = title,
                    state = stateOf(statusText),
                    statusText = statusText,
                    timeText = lastTextBefore(block, cut, "time"),
                    url = url
                )
            )
        }
        if (out.isNotEmpty()) return out.distinctBy { "${it.courseId}|${it.title}" }

        // 兜底：viewExamAnswer('examId','answerId')，课程上下文可能缺失
        val onclickRe = Regex("""viewExamAnswer\(\s*['"](\d+)['"]\s*,\s*['"](\d+)['"]\s*\)""")
        val pairs = onclickRe.findAll(html).toList()
        pairs.forEachIndexed { i, m ->
            val examId = m.groupValues[1]
            val answerId = m.groupValues[2]
            val prevEnd = if (i > 0) pairs[i - 1].range.last + 1 else 0
            val start = maxOf(prevEnd, m.range.first - 1200).coerceAtLeast(0)
            val block = html.substring(start, (m.range.first + 200).coerceAtMost(html.length))
            val cut = m.range.first - start
            val title = lastTextBefore(block, cut, "tit").ifBlank { "考试 $examId" }
            out.add(
                CxExam(
                    id = "$examId|$answerId",
                    courseName = lastTextBefore(block, cut, "courseName"),
                    title = title,
                    state = stateOf(statusBefore(block, cut)),
                    statusText = statusBefore(block, cut),
                    timeText = lastTextBefore(block, cut, "time")
                )
            )
        }
        return out.distinctBy { "${it.courseId}|${it.title}" }
    }

    internal fun parseExams(html: String, course: CxCourse): List<CxExam> {
        val out = ArrayList<CxExam>()

        // 主入口：考试列表项是 `onclick="viewExamAnswer('examId','answerId')"`，
        // 不是 <a href>。之前只按链接解析，所以只抓到零星几条，甚至 0 条。
        val onclickRe = Regex("""viewExamAnswer\(\s*['"](\d+)['"]\s*,\s*['"](\d+)['"]\s*\)""")
        val matches = onclickRe.findAll(html).toList()
        matches.forEachIndexed { i, m ->
            val examId = m.groupValues[1]
            val answerId = m.groupValues[2]
            if (examId.isBlank() || answerId.isBlank()) return@forEachIndexed
            // 以按钮为锚点往前取一小段，且不跨过上一条的按钮：
            // 只认「离按钮最近」的标题 / 状态，避免把上一条考试的信息算到这一条头上
            val prevEnd = if (i > 0) matches[i - 1].range.last + 1 else 0
            val start = maxOf(prevEnd, m.range.first - 900).coerceAtLeast(0)
            val block = html.substring(start, (m.range.first + 200).coerceAtMost(html.length))
            val cut = m.range.first - start
            val title = lastTextBefore(block, cut, "tit")
                .ifBlank { lastTextBefore(block, cut, "overHidden") }
                .ifBlank { lastAriaLabelBefore(block, cut) }
                .ifBlank { "考试 $examId" }
            val statusText = statusBefore(block, cut)
            out.add(
                CxExam(
                    id = "$examId|$answerId",
                    courseId = course.courseId,
                    classId = course.classId,
                    cpi = course.cpi,
                    courseName = course.name,
                    title = title,
                    state = stateOf(statusText),
                    statusText = statusText,
                    timeText = lastTextBefore(block, cut, "time")
                        .ifBlank { lastTextBefore(block, cut, "examTime") },
                    url = paperUrl(course, answerId, examId)
                )
            )
        }

        // 兼容旧结构：<li> 里带 /exam/ 链接的模板
        for (raw in CxHtml.splitBlocks(html, "<li")) {
            val li = raw.substringBefore('>') + ">"
            val title = CxHtml.attr(li, "aria-label").ifBlank {
                CxHtml.byClass(raw, "tit").ifBlank { CxHtml.byClass(raw, "overHidden") }
            }.trim()
            if (title.isBlank()) continue
            val href = CxHtml.links(raw).firstOrNull {
                it.contains("/exam/") || it.contains("/exam-ans/") || it.contains("examId=")
            } ?: continue
            val statusText = statusOf(raw)
            val examId = CxHtml.query(href, "examId").ifBlank { CxHtml.query(href, "id") }
            val answerId = CxHtml.query(href, "answerId").ifBlank { CxHtml.query(href, "id") }
            val fullUrl = when {
                href.startsWith("http") -> href
                href.startsWith("/") -> "https://mooc1.chaoxing.com$href"
                else -> "https://mooc1.chaoxing.com/$href"
            }
            out.add(
                CxExam(
                    id = "$examId|${title.hashCode()}".trim('|'),
                    courseId = course.courseId,
                    classId = course.classId,
                    cpi = course.cpi,
                    courseName = course.name,
                    title = title,
                    state = stateOf(statusText),
                    statusText = statusText,
                    timeText = CxHtml.byClass(raw, "time").ifBlank { CxHtml.byClass(raw, "examTime") },
                    url = fullUrl.ifBlank { paperUrl(course, answerId, examId) }
                )
            )
        }
        return out.distinctBy { "${it.courseName}|${it.title}|${it.url}" }
    }

    /** 答卷地址：已批考试的逐题解析页。 */
    internal fun paperUrl(course: CxCourse, answerId: String, examId: String = ""): String {
        if (answerId.isBlank()) return ""
        return buildString {
            append("https://mooc1.chaoxing.com/exam-ans/exam/test/reVersionPaperMarkContentNew")
            append("?courseId=").append(course.courseId)
            append("&classId=").append(course.classId)
            append("&p=1&id=").append(answerId)
            append("&ut=s&newMooc=true&qbanksystem=1")
            append("&cpi=").append(course.cpi)
            if (examId.isNotBlank()) append("&examId=").append(examId)
        }
    }

    private fun aria(block: String, label: String): String {
        val re = Regex("""aria-label\s*=\s*["']${Regex.escape(label)}\s*[:：]\s*([^"']+)["']""")
        return re.find(block)?.groupValues?.getOrNull(1)?.let { CxHtml.unescape(it).trim() }.orEmpty()
    }

    private fun absolutize(path: String): String = when {
        path.startsWith("http") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> "https://mooc1.chaoxing.com$path"
        else -> "https://mooc1.chaoxing.com/$path"
    }

    /** 取 cut 之前、离 cut 最近的一个 class 元素的纯文本。 */
    private fun lastTextBefore(block: String, cut: Int, className: String): String {
        val idx = block.lastIndexOf(className, cut)
        if (idx < 0) return ""
        val range = CxHtml.elementRangeAtIndex(block, idx) ?: return ""
        return CxHtml.text(block.substring(range.first, range.last + 1))
    }

    private fun lastAriaLabelBefore(block: String, cut: Int): String {
        val re = Regex("""aria-label\s*=\s*["']([^"']+)["']""")
        return re.findAll(block.substring(0, cut))
            .lastOrNull()?.groupValues?.getOrNull(1)
            ?.let { CxHtml.unescape(it).trim() }
            .orEmpty()
    }

    /** cut 之前最近的考试状态词（比「第一个匹配」更贴近当前条目）。 */
    private fun statusBefore(block: String, cut: Int): String {
        val text = CxHtml.text(block.substring(0, cut))
        val words = listOf(
            "待批阅", "已批阅", "已完成", "已提交", "未提交", "未完成",
            "已结束", "已过期", "进行中", "未开始"
        )
        return words.mapNotNull { w ->
            text.lastIndexOf(w).takeIf { it >= 0 }?.let { pos -> pos to w }
        }.maxByOrNull { it.first }?.second.orEmpty()
    }

    // ---------------------------------------------------------------- 错题

    /** 题型分类：`wrong-collection/type`。 */
    fun fetchWrongTypes(cookie: String, course: CxCourse): List<Pair<String, String>> {
        val url = "https://mooc1-api.chaoxing.com/wrong-collection/type" +
            "?courseId=${course.courseId}&classId=${course.classId}&cpi=${course.cpi}"
        return parseWrongTypes(get(cookie, url))
    }

    internal fun parseWrongTypes(html: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (block in CxHtml.splitBlocks(html, "class=\"topic")) {
            val tag = block.substringBefore('>') + ">"
            val id = CxHtml.attr(tag, "data")
            if (id.isBlank()) continue
            val label = CxHtml.attr(tag, "data1").ifBlank { CxHtml.text(block).take(24) }
            out.add(id to label.ifBlank { "题型$id" })
        }
        return out.distinctBy { it.first }
    }

    /** 错题正文：`wrong-collection/question`。 */
    fun fetchWrongQuestions(
        cookie: String,
        course: CxCourse,
        typeId: String,
        typeLabel: String
    ): List<CxQuestion> {
        val url = "https://mooc1-api.chaoxing.com/mooc-ans/wrong-collection/question" +
            "?courseId=${course.courseId}&classId=${course.classId}&cpi=${course.cpi}" +
            "&type=$typeId&microTopicId=0&wxMicro=false"
        return parseWrongQuestions(get(cookie, url), course, typeLabel)
    }

    /**
     * 拉取一门课的官方错题集（先查题型分类，分类为空时兜底试常见题型 0/1/2/3/4）。
     * 官方错题集里的题目天然标 `correct = false`，即使老师没给标准答案也会完整收进错题本。
     */
    fun fetchAllWrongQuestionsForCourse(cookie: String, course: CxCourse): List<CxQuestion> {
        val types = runCatching { fetchWrongTypes(cookie, course) }.getOrDefault(emptyList())
            .ifEmpty {
                listOf(
                    "0" to "单选题",
                    "1" to "多选题",
                    "2" to "填空题",
                    "3" to "判断题",
                    "4" to "简答题"
                )
            }
        val out = LinkedHashMap<String, CxQuestion>()
        for ((typeId, typeLabel) in types) {
            val list = runCatching {
                fetchWrongQuestions(cookie, course, typeId, typeLabel)
            }.getOrDefault(emptyList())
            list.forEach { q ->
                out[q.id] = q.copy(correct = false)
            }
        }
        return out.values.toList()
    }

    internal fun parseWrongQuestions(html: String, course: CxCourse, typeLabel: String): List<CxQuestion> {
        val safeHtml = CxHtml.stripScriptsAndStyles(html)
        val out = ArrayList<CxQuestion>()
        for (block in CxHtml.splitBlocks(safeHtml, "topic_cell")) {
            val title = CxHtml.byClass(block, "topic_title").ifBlank {
                CxHtml.byClass(block, "questionTitle")
            }
            if (title.isBlank()) continue
            val options = extractOptions(block)
            val my = stripAnswerPrefix(
                sanitizeTextField(
                    CxHtml.byClass(block, "short_my_answer").ifBlank {
                        CxHtml.byClass(block, "my_daan")
                    }
                )
            )
            val right = cleanRightAnswer(
                sanitizeTextField(
                    CxHtml.byClass(block, "short_answer").ifBlank {
                        CxHtml.byClass(block, "zq_daan")
                    }
                )
            )
            val analysis = cleanAnalysis(
                CxHtml.byClass(block, "parsing_text").ifBlank {
                    CxHtml.byClass(block, "analysis")
                }
            )
            // 部分学校的错题集会带「来源：某次作业/章节」，有就记下来
            val sourceTitle = CxHtml.byClass(block, "topic_source").ifBlank {
                CxHtml.byClass(block, "topic_from")
            }
            out.add(
                CxQuestion(
                    id = "wrong|${course.courseId}|${title.hashCode()}",
                    courseId = course.courseId,
                    classId = course.classId,
                    cpi = course.cpi,
                    courseName = course.name,
                    typeLabel = typeLabel,
                    title = title,
                    options = options,
                    myAnswer = my,
                    rightAnswer = right,
                    analysis = analysis,
                    source = "wrong",
                    sourceTitle = sourceTitle,
                    correct = false
                )
            )
        }
        return out.distinctBy { it.id }
    }

    /**
     * 作业答卷地址解析：
     * 不少已批作业在列表里给的是 `/mooc2/work/dowork` 或 `/work/doHomeWorkNew` 跳转链接，
     * 并不直接带 `answerId`；直接跳过会整份作业一道题都拉不到。
     * 先跟随 302 落地拿真实答卷页 URL。
     */
    fun resolveWorkPaperUrl(cookie: String, workUrl: String): String {
        if (workUrl.isBlank()) return ""
        if (workUrl.contains("answerId=", ignoreCase = true) ||
            workUrl.contains("/work/view", ignoreCase = true) ||
            workUrl.contains("reVersionPaperMarkContentNew", ignoreCase = true)
        ) {
            return workUrl
        }
        return runCatching { follow(cookie, workUrl) }.getOrDefault(workUrl)
    }

    /**
     * 直接抓一份答卷页并解析（作业用列表里给的 `work/task` / `work/view` 地址，考试用 reVersion 地址）。
     * 若首跳拿回来是中转壳（0 题且页面里含答卷跳转链接或 answerId），自动再跟一跳补拉。
     */
    fun fetchPaperByUrl(
        cookie: String,
        url: String,
        course: CxCourse,
        sourceTitle: String = "",
        sourceKind: String = "",
        sourceTime: String = ""
    ): List<CxQuestion> {
        if (url.isBlank()) return emptyList()
        var html = get(cookie, url)
        var parsed = parsePaperQuestions(html, course)
        if (parsed.isEmpty()) {
            val redirectUrl = extractEmbeddedPaperUrl(html, url)
            if (!redirectUrl.isNullOrBlank() && redirectUrl != url) {
                html = runCatching { get(cookie, redirectUrl) }.getOrDefault("")
                if (html.isNotBlank()) {
                    parsed = parsePaperQuestions(html, course)
                }
            }
        }
        return parsed.map {
            it.copy(sourceTitle = sourceTitle, sourceKind = sourceKind, sourceTime = sourceTime)
        }
    }

    /** 检查中转壳 HTML 里是否内嵌了真正的答卷查看链接（window.location / href）。 */
    private fun extractEmbeddedPaperUrl(html: String, baseUrl: String): String? {
        val patterns = listOf(
            Regex("""(?i)location\.href\s*=\s*["']([^"']*(?:work/view|reVersionPaperMarkContentNew|doHomeWorkNew)[^"']*)["']"""),
            Regex("""(?i)href\s*=\s*["']([^"']*(?:work/view|reVersionPaperMarkContentNew)[^"']*)["']""")
        )
        for (re in patterns) {
            val raw = re.find(html)?.groupValues?.getOrNull(1)?.let(CxHtml::unescape)?.trim()
            if (!raw.isNullOrBlank()) return absolutize(raw)
        }
        val answerId = extractVar(html, "workAnswerId", "answerId", "examAnswerId")
        val courseId = extractVar(html, "courseId", "courseid").ifBlank { CxHtml.query(baseUrl, "courseId") }
        val classId = extractVar(html, "classId", "clazzid", "classid").ifBlank { CxHtml.query(baseUrl, "classId") }
        val cpi = extractVar(html, "cpi").ifBlank { CxHtml.query(baseUrl, "cpi") }
        val workId = extractVar(html, "workId", "workid").ifBlank { CxHtml.query(baseUrl, "workId") }
        if (answerId.isNotBlank() && courseId.isNotBlank() && classId.isNotBlank() && workId.isNotBlank()) {
            return "https://mooc1.chaoxing.com/mooc-ans/mooc2/work/view" +
                "?courseId=$courseId&classId=$classId&cpi=$cpi&workId=$workId&answerId=$answerId&enc="
        }
        return null
    }

    /** 原始 HTML（诊断用：解析不出题时把页面存下来看结构）。 */
    fun rawHtml(cookie: String, url: String): String = get(cookie, url)

    /**
     * 考试答卷地址解析：
     * 考试中心的入口是 `mycourse/transfer?...`，跟随 302 后会落到
     * `exam/test/look?...&examAnswerId=...`，再从参数里拼出复盘页地址。
     *
     * 复盘页必须带**本课程**的 `openc`，带错课程会返回「该试卷不允许查看」。
     */
    fun resolveExamPaperUrl(cookie: String, examUrl: String, openc: String): String? {
        if (examUrl.isBlank()) return null
        if (examUrl.contains("reVersionPaperMarkContentNew")) return examUrl
        val finalUrl = runCatching { follow(cookie, examUrl) }.getOrNull() ?: return null
        if (finalUrl.contains("reVersionPaperMarkContentNew")) return finalUrl
        val answerId = CxHtml.query(finalUrl, "examAnswerId")
            .ifBlank { CxHtml.query(finalUrl, "answerId") }
            .ifBlank { CxHtml.query(finalUrl, "id") }
        if (answerId.isBlank()) {
            return if (finalUrl.contains("/exam/test/look", ignoreCase = true) ||
                finalUrl.contains("/exam/test/", ignoreCase = true)
            ) finalUrl else null
        }
        val courseId = CxHtml.query(finalUrl, "courseId")
        val classId = CxHtml.query(finalUrl, "classId")
        val cpi = CxHtml.query(finalUrl, "cpi")
        val examId = CxHtml.query(finalUrl, "examId")
        if (courseId.isBlank() || classId.isBlank()) return finalUrl
        return buildString {
            append("https://mooc1.chaoxing.com/exam-ans/exam/test/reVersionPaperMarkContentNew")
            append("?courseId=").append(courseId)
            append("&classId=").append(classId)
            append("&p=1&id=").append(answerId)
            append("&ut=s&newMooc=true&qbanksystem=1")
            append("&cpi=").append(cpi)
            if (examId.isNotBlank()) append("&examId=").append(examId)
            if (openc.isNotBlank()) append("&openc=").append(openc)
        }
    }

    /** 跟随重定向，只取最终 URL（不关心正文）。 */
    private fun follow(cookie: String, url: String): String {
        if (cookie.isBlank()) error("还没有学习通会话")
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("Referer", "https://mooc1.chaoxing.com/exam-ans/exam/test/examcode")
            .get()
            .build()
        return http.newCall(req).execute().use { it.request.url.toString() }
    }

    /** 已批答卷逐题复盘：`reVersionPaperMarkContentNew`。 */
    fun fetchPaperQuestions(
        cookie: String,
        course: CxCourse,
        answerId: String,
        examId: String,
        openc: String = "",
        sourceTitle: String = "",
        sourceKind: String = "",
        sourceTime: String = ""
    ): List<CxQuestion> {
        val url = buildString {
            append("https://mooc1.chaoxing.com/exam-ans/exam/test/reVersionPaperMarkContentNew")
            append("?courseId=").append(course.courseId)
            append("&classId=").append(course.classId)
            append("&p=1&id=").append(answerId)
            append("&ut=s&newMooc=true&qbanksystem=1")
            append("&cpi=").append(course.cpi)
            append("&examId=").append(examId)
            if (openc.isNotBlank()) append("&openc=").append(openc)
        }
        return parsePaperQuestions(get(cookie, url), course).map {
            it.copy(
                sourceTitle = sourceTitle,
                sourceKind = sourceKind,
                sourceTime = sourceTime
            )
        }
    }

    internal fun parsePaperQuestions(html: String, course: CxCourse): List<CxQuestion> {
        // 先剥除整页 <script>/<style>，防止最后一道题的切片末尾吞入 CozeBotSDK / html2canvas 等页面脚本
        val safeHtml = CxHtml.stripScriptsAndStyles(html)
        val out = ArrayList<CxQuestion>()
        // 兼容学习通全部新旧模板：mooc2 新答卷 / AIArea / mark_item / 老版作业 TiMu / questionLi
        var blocks = CxHtml.splitBlocks(safeHtml, "id=\"question")
        if (blocks.isEmpty()) blocks = CxHtml.splitBlocks(safeHtml, "class=\"marBom60")
        if (blocks.isEmpty()) blocks = CxHtml.splitBlocks(safeHtml, "class=\"aiArea")
        if (blocks.isEmpty()) blocks = CxHtml.splitBlocks(safeHtml, "class=\"mark_item")
        if (blocks.isEmpty()) blocks = CxHtml.splitBlocks(safeHtml, "class=\"TiMu")
        if (blocks.isEmpty()) blocks = CxHtml.splitBlocks(safeHtml, "class=\"questionLi")
        var index = 0
        for (block in blocks) {
            index++
            // 切块是按属性名切的，块首可能停在标签中间（id="question...），
            // 先补到下一个 '>'，否则正文会带上 `id="question123" class="...">` 这种残片
            val body = if (block.trimStart().startsWith("<")) block else block.substringAfter('>', block)
            val full = CxHtml.text(body)
            if (full.isBlank()) continue
            // 题干 = 「我的答案 / 学生答案 / 我的作答 / 正确答案 / 参考答案」之前最早出现处的全部文字
            val markers = listOf("我的答案", "学生答案", "我的作答", "正确答案", "参考答案")
            val cut = markers.map { full.indexOf(it) }.filter { it > 0 }.minOrNull() ?: full.length
            val stem = full.substring(0, cut).trim()
            if (stem.length < 4) continue

            val my = stripAnswerPrefix(
                cleanAnswer(
                    CxHtml.byClass(body, "stuAnswerContent")
                        .ifBlank { CxHtml.byClass(body, "myAnswer") }
                        .ifBlank { CxHtml.byClass(body, "Py_answer") }
                        .ifBlank { CxHtml.byClass(body, "mark_key") }
                )
            )
            val right = cleanRightAnswer(
                cleanAnswer(
                    CxHtml.byClass(body, "rightAnswerContent")
                        .ifBlank { CxHtml.byClass(body, "correctAnswer") }
                        .ifBlank { CxHtml.byClass(body, "zq_daan") }
                        .ifBlank { CxHtml.byClass(body, "colorGreen") }
                )
            )
            val analysis = cleanAnalysis(
                CxHtml.byClass(body, "qtAnalysis")
                    .ifBlank { CxHtml.byClass(body, "teacherComment") }
                    .ifBlank { CxHtml.byClass(body, "parsing_text") }
                    .ifBlank { CxHtml.byClass(body, "analysis") }
                    .ifBlank { CxHtml.byClass(body, "mark_fill") }
            )

            val meta = questionMeta(stem)
            val earnedStr = extractEarnedScore(body, full)
            val earnedVal = earnedStr.toDoubleOrNull()
            val fullVal = meta.score.toDoubleOrNull()

            // 对错与半对判定：优先看图标类名，其次看「实得分 vs 题目满分」（无标准答案时也能精准抓出错题/半对！）
            val isHalfIcon = body.contains("marking_bandui") ||
                body.contains("icon-bandui") ||
                body.contains("half_dui") ||
                body.contains("半对")
            val isWrongIcon = body.contains("marking_cuo") ||
                body.contains("icon-cuo") ||
                body.contains("cuo_icon") ||
                body.contains("answer_cuo")
            val isRightIcon = body.contains("marking_dui") ||
                body.contains("icon-dui") ||
                body.contains("dui_icon")

            val partialByScore = earnedVal != null && fullVal != null && fullVal > 0.0 &&
                earnedVal > 0.0 && earnedVal < fullVal - 1e-4
            val partial = isHalfIcon || partialByScore

            val correct: Boolean? = when {
                isHalfIcon || isWrongIcon -> false
                isRightIcon -> true
                // 即使老师没公开标准答案，只要「实得分 < 满分」就明确属于扣分错题！
                earnedVal != null && fullVal != null && fullVal > 0.0 -> {
                    earnedVal >= fullVal - 1e-4
                }
                right.isBlank() -> null
                my.isBlank() -> false
                answersEqual(my, right) -> true
                else -> false
            }

            out.add(
                CxQuestion(
                    id = "paper|${course.courseId}|${meta.num.takeIf { it > 0 } ?: index}|${stem.hashCode()}",
                    courseId = course.courseId,
                    classId = course.classId,
                    cpi = course.cpi,
                    courseName = course.name,
                    num = meta.num.takeIf { it > 0 } ?: index,
                    score = meta.score,
                    typeLabel = meta.type.ifBlank { "题目" },
                    title = stem,
                    options = extractOptions(body),
                    myAnswer = my,
                    rightAnswer = right,
                    analysis = analysis,
                    source = "paper",
                    correct = correct,
                    earnedScore = earnedStr,
                    partialCorrect = partial
                )
            )
        }
        return out.distinctBy { it.id }
    }

    /** 提取本题实际得分（如 `0.0` / `2.0`），用于无标准答案时按「得分 < 满分」识别错题与半对题。 */
    private fun extractEarnedScore(body: String, fullText: String): String {
        val fromClass = CxHtml.byClass(body, "mark_score")
            .ifBlank { CxHtml.byClass(body, "stuScore") }
            .ifBlank { CxHtml.byClass(body, "score_num") }
            .ifBlank { CxHtml.byClass(body, "totalScore") }
        if (fromClass.isNotBlank()) {
            val m = Regex("""(\d+(?:\.\d+)?)""").find(fromClass)
            if (m != null) return m.groupValues[1]
        }
        val m = Regex("""(?:得分|本题得分|实得|分数)\s*[:：]?\s*(\d+(?:\.\d+)?)\s*分?""").find(fullText)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    /**
     * 从题干首行抠「题号 / 题型 / 分值」，格式如：
     * `1. (单选题, 4.0 分) Every few years ...`
     */
    private fun questionMeta(stem: String): QuestionMeta {
        val head = stem.lineSequence().firstOrNull().orEmpty()
        val num = Regex("""^\s*(\d+)\s*[.、]""").find(head)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val typeRe = Regex("""[(（]\s*(单选题|多选题|判断题|填空题|简答题|论述题|不定项选择题|名词解释|翻译题|计算题|阅读理解|完形填空|写作题|综合题|程序题|连线题|排序题)\s*[,，]?\s*([\d.]+)?\s*分?\s*[)）]""")
        val m = typeRe.find(head) ?: typeRe.find(stem)
        return QuestionMeta(
            num = num,
            type = m?.groupValues?.getOrNull(1).orEmpty(),
            score = m?.groupValues?.getOrNull(2).orEmpty()
        )
    }

    /**
     * 选项提取：错题集用 `.selection_answer`，考试/作业答卷用
     * `<ul class="mark_letter">` 或 `<ul class="Zy_ulTop">`，三种都认。
     */
    private fun extractOptions(block: String): List<String> {
        val selected = CxHtml.allByClass(block, "selection_answer")
        if (selected.isNotEmpty()) return selected.take(10)
        val ul = Regex("""(?is)<ul[^>]*class="[^"]*(?:mark_letter|Zy_ulTop)[^"]*"[^>]*>([\s\S]*?)</ul>""")
            .find(block)?.groupValues?.getOrNull(1) ?: return emptyList()
        return Regex("""(?is)<li[^>]*>([\s\S]*?)</li>""")
            .findAll(ul)
            .map { CxHtml.text(it.groupValues[1]) }
            .filter { it.isNotBlank() }
            .take(10)
            .toList()
    }

    private fun stripAnswerPrefix(raw: String): String =
        raw.replace(Regex("""^(?:我的答案|学生答案|我的作答|正确答案|参考答案)\s*[:：]\s*"""), "").trim()

    private fun cleanRightAnswer(raw: String): String {
        val s = stripAnswerPrefix(raw)
        val lower = s.lowercase()
        if (lower in setOf("", "无", "暂无", "暂未公布", "不公开", "无标准答案", "略", "null", "none")) {
            return ""
        }
        return s
    }

    private fun normalizeAnswer(s: String): String =
        s.replace(Regex("""[\s,，;；、]+"""), "").trim().lowercase()

    /** 对比答案：兼容多选题字母顺序差异（如 "B,A" vs "AB"）以及判断题同义词。 */
    internal fun answersEqual(my: String, right: String): Boolean {
        val a = canonicalAnswer(my)
        val b = canonicalAnswer(right)
        if (a.isBlank() || b.isBlank()) return false
        return a == b
    }

    private fun canonicalAnswer(s: String): String {
        val n = normalizeAnswer(s)
        return when (n) {
            "对", "正确", "√", "true", "yes", "t" -> "true"
            "错", "错误", "×", "false", "no", "f" -> "false"
            else -> if (n.matches(Regex("""^[a-h]{2,8}$"""))) {
                n.toCharArray().sorted().joinToString("")
            } else {
                n
            }
        }
    }

    private fun cleanAnalysis(raw: String): String =
        sanitizeTextField(raw)
            .replace(Regex("""^(?:答案解析|官方解析|题目解析|解析)\s*[:：]\s*"""), "")
            .trim()

    /**
     * 清洗答案/解析文本：剔除学习通页面混入的 JS 片段（如 CozeBotSDK / html2canvas / new Image）。
     */
    private fun cleanAnswer(raw: String): String = sanitizeTextField(raw)

    companion object {
        private val RE_SCRIPT = Regex("""(?is)<script[\s\S]*?</script>""")
        private val RE_VAR_ASSIGN = Regex("""(?is)var\s+[A-Za-z_]\w*\s*=[\s\S]*?(;|$)""")
        private val RE_NEW_IMAGE = Regex("""(?is)new\s+Image\s*\([^)]*\)""")
        private val RE_BRACES = Regex("""[{}]""")
        private val RE_MULTI_SPACE = Regex("""[ \t]+""")
        private val RE_MULTI_NEWLINE = Regex("""\n{3,}""")

        private val JS_POLLUTION_MARKERS = listOf(
            "CozeBotSDK",
            "html2canvas",
            "convertDivToImage",
            "showAssistant(",
            "imgPromises",
            "sendToIframeMessage",
            "sendToIframeImageBase64",
            "var newImg",
            "newImg.onload",
            "Promise.all(",
            "ignoreElements:",
            "document.getElementById",
            "document.querySelector",
            "window.addEventListener"
        )

        /**
         * 清洗答案/解析字段中可能混入的网页 JS 脚本垃圾（也用于读取本地旧缓存时自动自愈）。
         * 正常短答案/纯中文文本直接 O(1) 字符短路返回，避免在长列表反序列化时触发无意义正则。
         */
        fun sanitizeTextField(raw: String): String {
            if (raw.isBlank()) return ""
            // 超快短路：既不含脚本标点也不含可疑字母特征的普通答案（如 "A"、"AB"、"对"、纯中文）直接返回
            val maybeScript = raw.indexOf('{') >= 0 ||
                raw.indexOf('}') >= 0 ||
                raw.indexOf('<') >= 0 ||
                raw.indexOf(';') >= 0 ||
                raw.indexOf('(') >= 0 ||
                raw.indexOf("=>") >= 0 ||
                raw.contains("CozeBotSDK", ignoreCase = true) ||
                raw.contains("html2canvas", ignoreCase = true)
            if (!maybeScript) return raw.trim()

            // 若整段文本命中学习通 AI 助手/截图脚本特征，直接判定为污染脚本并丢弃
            val hitCount = JS_POLLUTION_MARKERS.count { raw.contains(it, ignoreCase = true) }
            if (hitCount >= 1) {
                val firstScriptPos = listOf(
                    raw.indexOf("function "),
                    raw.indexOf("var newImg"),
                    raw.indexOf("CozeBotSDK"),
                    raw.indexOf("html2canvas"),
                    raw.indexOf("convertDivToImage"),
                    raw.indexOf("{")
                ).filter { it >= 0 }.minOrNull() ?: 0
                val prefix = raw.substring(0, firstScriptPos).trim()
                return if (prefix.length >= 2 && !looksLikeJsBlob(prefix)) prefix else ""
            }
            if (looksLikeJsBlob(raw)) return ""
            var s = raw
            if (s.indexOf('<') >= 0) s = RE_SCRIPT.replace(s, " ")
            if (s.contains("var ", ignoreCase = true)) s = RE_VAR_ASSIGN.replace(s, " ")
            if (s.contains("Image", ignoreCase = true)) s = RE_NEW_IMAGE.replace(s, " ")
            if (s.indexOf('{') >= 0 || s.indexOf('}') >= 0) s = RE_BRACES.replace(s, " ")
            return RE_MULTI_NEWLINE.replace(RE_MULTI_SPACE.replace(s, " "), "\n\n").trim()
        }

        private fun looksLikeJsBlob(text: String): Boolean {
            var score = 0
            if (text.contains("function ") || text.contains("function(")) score += 2
            if (text.contains("=> {") || text.contains(")=>{")) score += 2
            if (text.contains("setTimeout(") || text.contains("setInterval(")) score += 2
            if (text.contains("return ") && text.contains(";")) score += 1
            if (text.contains("var ") && text.contains(" = ")) score += 1
            if (text.contains("try {") && text.contains("}")) score += 1
            if (text.count { it == ';' } >= 4 && text.count { it == '{' } >= 2) score += 2
            return score >= 3
        }
    }

    private data class QuestionMeta(val num: Int, val type: String, val score: String)

    // ---------------------------------------------------------------- 内部

    private fun statusOf(block: String): String {
        val text = CxHtml.text(block)
        return listOf(
            "待批阅", "已批阅", "已完成", "已提交", "未提交", "未完成",
            "已结束", "已过期", "进行中", "未开始"
        ).firstOrNull { text.contains(it) }.orEmpty()
    }

    private fun stateOf(status: String): Int = when {
        status.contains("待批阅") -> 2
        status.contains("已批阅") || status.contains("已完成") || status.contains("已提交") -> 1
        status.contains("结束") || status.contains("过期") -> 3
        else -> 0
    }

    /**
     * 从 HTML 里抠变量：三种常见写法都试一遍
     * （隐藏 input、内联脚本赋值、URL 参数）。
     */
    internal fun extractVar(html: String, vararg names: String): String {
        for (name in names) {
            val patterns = listOf(
                Regex("""(?i)name\s*=\s*["']$name["']\s+value\s*=\s*["']([^"']+)["']"""),
                Regex("""(?i)value\s*=\s*["']([^"']+)["']\s+name\s*=\s*["']$name["']"""),
                Regex("""(?i)\b$name\s*[:=]\s*["']([^"']+)["']"""),
                Regex("""(?i)[?&]$name=([^&"'\s]+)""")
            )
            for (p in patterns) {
                val v = p.find(html)?.groupValues?.getOrNull(1)?.trim()
                if (!v.isNullOrBlank() && v != "null" && v != "undefined") return CxHtml.unescape(v)
            }
        }
        return ""
    }

    private fun post(
        cookie: String,
        url: String,
        form: FormBody,
        referer: String = "https://mooc1.chaoxing.com/"
    ): String {
        if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
            .post(form)
            .build()
        val body = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        if (body.isBlank()) error("学习通返回空响应，稍后再试")
        return body
    }

    private fun get(cookie: String, url: String, referer: String = "https://mooc1.chaoxing.com/"): String {
        if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
            .get()
            .build()
        val body = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        if (body.isBlank()) error("学习通返回空响应，稍后再试")
        // 只把「短页面 + 登录字样」判成掉登录。
        // 之前只要页面里出现 passport2 和「登录」就抛错，而答卷页脚常带登录链接，
        // 结果 19 份答卷全被判成会话失效，一道题都没解析。
        val looksLogin = body.length < 4000 && (
            body.contains("passport2.chaoxing.com") ||
                body.contains("请先登录") ||
                body.contains("用户登录")
            )
        if (looksLogin) error("学习通会话已失效，请重新登录一次")
        return body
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

    @Suppress("unused")
    private fun JsonElement.compact(): String = toString()

    @Suppress("unused")
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    @Suppress("unused")
    private fun JsonArray.firstObject(): JsonObject? = firstOrNull()?.jsonObject
}
