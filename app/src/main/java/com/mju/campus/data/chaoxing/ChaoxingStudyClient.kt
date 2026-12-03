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
        val url = buildString {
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
        val html = get(cookie, url)
        return parseWorks(html, course)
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
            // 只收作业行：带 work 链接或含「作业/测验」字样
            val href = CxHtml.links(body).firstOrNull { it.contains("/work/") }
            if (href == null && !body.contains("work")) continue
            val statusText = statusOf(body)
            val workId = CxHtml.attr(li, "data").ifBlank {
                href?.let { CxHtml.query(it, "workId").ifBlank { CxHtml.query(it, "id") } }.orEmpty()
            }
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
        // 三个候选依次试，谁先解析出东西用谁；都空就返回空，上层再用通知兜底。
        val endpoints = listOf(
            "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list",
            "https://mooc1.chaoxing.com/mooc2/exam/exam-list",
            "https://mooc1.chaoxing.com/exam-ans/exam/test/exam-list"
        )
        for (base in endpoints) {
            val html = runCatching { get(cookie, base + query) }.getOrNull() ?: continue
            val list = parseExams(html, course)
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    internal fun parseExams(html: String, course: CxCourse): List<CxExam> {
        val out = ArrayList<CxExam>()
        for (raw in CxHtml.splitBlocks(html, "<li")) {
            val li = raw.substringBefore('>') + ">"
            val title = CxHtml.attr(li, "aria-label").ifBlank {
                CxHtml.byClass(raw, "tit").ifBlank { CxHtml.byClass(raw, "overHidden") }
            }.trim()
            if (title.isBlank()) continue
            // 进行中的考试链到 /exam/test，已结束的链到 /exam-ans/.../reVersionPaperMarkContentNew
            val href = CxHtml.links(raw).firstOrNull {
                it.contains("/exam/") || it.contains("/exam-ans/") || it.contains("examId=")
            } ?: continue
            val statusText = statusOf(raw)
            val examId = CxHtml.query(href, "examId").ifBlank { CxHtml.query(href, "id") }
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
                    url = fullUrl
                )
            )
        }
        return out.distinctBy { it.id }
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

    internal fun parseWrongQuestions(html: String, course: CxCourse, typeLabel: String): List<CxQuestion> {
        val out = ArrayList<CxQuestion>()
        for (block in CxHtml.splitBlocks(html, "topic_cell")) {
            val title = CxHtml.byClass(block, "topic_title").ifBlank {
                CxHtml.byClass(block, "questionTitle")
            }
            if (title.isBlank()) continue
            val options = CxHtml.allByClass(block, "selection_answer").take(10)
            val my = CxHtml.byClass(block, "short_my_answer").ifBlank {
                CxHtml.byClass(block, "my_daan")
            }
            val right = CxHtml.byClass(block, "short_answer").ifBlank {
                CxHtml.byClass(block, "zq_daan")
            }
            val analysis = CxHtml.byClass(block, "parsing_text").ifBlank {
                CxHtml.byClass(block, "analysis")
            }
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
                    sourceTitle = sourceTitle
                )
            )
        }
        return out.distinctBy { it.id }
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
        val out = ArrayList<CxQuestion>()
        val blocks = CxHtml.splitBlocks(html, "class=\"aiArea")
            .ifEmpty { CxHtml.splitBlocks(html, "id=\"question") }
        for (block in blocks) {
            val title = CxHtml.byClass(block, "questionTitle").ifBlank {
                CxHtml.byClass(block, "topic_title")
            }.ifBlank { CxHtml.byClass(block, "mark_name") }
            if (title.isBlank()) continue
            val my = CxHtml.byClass(block, "stuAnswerContent")
            val right = CxHtml.byClass(block, "rightAnswerContent")
            val analysis = CxHtml.byClass(block, "qtAnalysis").ifBlank {
                CxHtml.byClass(block, "teacherComment")
            }.ifBlank { CxHtml.byClass(block, "analysis") }
            val correct = when {
                block.contains("marking_dui") -> true
                block.contains("marking_cuo") -> false
                else -> null
            }
            out.add(
                CxQuestion(
                    id = "paper|${course.courseId}|${title.hashCode()}",
                    courseId = course.courseId,
                    classId = course.classId,
                    cpi = course.cpi,
                    courseName = course.name,
                    typeLabel = CxHtml.byClass(block, "mark_name").ifBlank { "答卷" },
                    title = title,
                    options = CxHtml.allByClass(block, "selection_answer").take(10),
                    myAnswer = my,
                    rightAnswer = right,
                    analysis = analysis,
                    source = "paper",
                    correct = correct
                )
            )
        }
        return out.distinctBy { it.id }
    }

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
        if (body.contains("passport2.chaoxing.com") && body.contains("登录")) {
            error("学习通会话已失效，请重新登录一次")
        }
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
