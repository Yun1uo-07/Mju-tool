package com.mju.campus.data.jwglxt

import com.mju.campus.data.AcademicCategoryProgress
import com.mju.campus.data.AcademicProgress
import com.mju.campus.data.Exam
import com.mju.campus.data.GradeDetail
import com.mju.campus.data.StudentProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.util.Locale

/**
 * 新正方只读扩展查询（考试安排、学籍信息、成绩分项、学业完成情况）。
 */
class JwglxtStudyClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ==================== 1. 考试安排 (N358105) ====================

    fun fetchExams(
        cookie: String,
        xnm: String,
        xqm: String,
        studentId: String = ""
    ): List<Exam> {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        val indexUrl = "$baseUrl/jwglxt/kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105&layout=default" +
            if (studentId.isNotBlank()) "&su=${JwglSession.enc(studentId)}" else ""
        val queryUrl = "$baseUrl/jwglxt/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105" +
            if (studentId.isNotBlank()) "&su=${JwglSession.enc(studentId)}" else ""

        val menuHtml = runCatching { JwglSession.getPage(c, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(menuHtml)) error("教务会话已失效，请重新登录")
        val indexHtml = runCatching { JwglSession.getPage(c, indexUrl, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(indexHtml)) error("教务会话已失效，请重新登录")

        val form = "xnm=$xnm&xqm=$xqm&ksmcdmb_id=&kch=&kc=&ksrq=&kkbm_id=&_search=false" +
            "&nd=${System.currentTimeMillis()}&queryModel.showCount=100" +
            "&queryModel.currentPage=1&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
        val body = JwglSession.postForm(c, queryUrl, indexUrl, form, baseUrl)
        if (!body.trimStart().startsWith("{")) {
            if (JwglSession.isLoginHtml(body)) error("教务会话已失效，请重新登录")
            error("考试安排接口未返回 JSON（学校可能暂未开放或参数有误）")
        }
        return parseExamsJson(body, xnm, xqm)
    }

    fun parseExamsJson(text: String, defaultXnm: String = "", defaultXqm: String = ""): List<Exam> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
        val arr = findItems(root) ?: return emptyList()
        val out = ArrayList<Exam>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val courseName = o.str("kcmc", "kcbmc")
            if (courseName.isBlank()) continue
            val rawTime = o.str("kssj", "ksrq")
            val (date, start, end) = parseExamTime(rawTime)
            val xnmVal = o.str("xnm").ifBlank { defaultXnm }
            val xqmVal = o.str("xqm").ifBlank { defaultXqm }
            val location = o.str("cdmc", "jxdd", "jsmc")
            val seat = o.str("zwh")
            out.add(
                Exam(
                    id = "$xnmVal|$xqmVal|${o.str("kch")}|$courseName|$rawTime|$location",
                    courseName = courseName,
                    examTimeText = rawTime,
                    date = date,
                    startTime = start,
                    endTime = end,
                    location = location,
                    seat = seat,
                    campus = o.str("cdxqmc", "xqmc"),
                    college = o.str("xymc", "kkxy"),
                    examName = o.str("ksmc", "ksxz", "kslx"),
                    teacher = o.str("jsxm", "xm"),
                    xnm = xnmVal,
                    xqm = xqmVal
                )
            )
        }
        return out.distinctBy { it.id }.sortedWith(compareBy<Exam>({ it.date.ifBlank { "9999-99-99" } }, { it.startTime }, { it.courseName }))
    }

    // ==================== 2. 个人信息 / 学籍 (N100801) ====================

    fun fetchStudentProfile(cookie: String, studentId: String = ""): StudentProfile? {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        runCatching { JwglSession.getPage(c, initMenuUrl) }
        val yhxxHtml = runCatching {
            JwglSession.getPage(c, "$baseUrl/jwglxt/xtgl/index_cxYhxxIndex.html?gnmkdm=index", initMenuUrl)
        }.getOrDefault("")
        val sid = studentId.ifBlank { extractStudentIdFromMenu(yhxxHtml) }
        val profileUrl = if (sid.isNotBlank()) {
            "$baseUrl/jwglxt/xsxxxggl/xsgrxxwh_cxXsgrxx.html?gnmkdm=N100801&layout=default&su=${JwglSession.enc(sid)}"
        } else {
            "$baseUrl/jwglxt/xsxxxggl/xsgrxxwh_cxXsgrxx.html?gnmkdm=N100801&layout=default"
        }
        val profileHtml = runCatching { JwglSession.getPage(c, profileUrl, initMenuUrl) }.getOrDefault("")
        return parseStudentProfileHtml(yhxxHtml, profileHtml, sid)
    }

    internal fun parseStudentProfileHtml(
        yhxxHtml: String,
        profileHtml: String,
        fallbackId: String = ""
    ): StudentProfile? {
        if (JwglSession.isLoginHtml(profileHtml) && JwglSession.isLoginHtml(yhxxHtml)) return null

        val menuHeading = Regex("""<h4[^>]*class="[^"]*media-heading[^"]*"[^>]*>(.*?)</h4>""", RegexOption.DOT_MATCHES_ALL)
            .find(yhxxHtml)?.groupValues?.getOrNull(1)?.cleanHtml().orEmpty()
        val menuName = menuHeading.substringBefore("（").substringBefore("(").trim()
        val menuId = Regex("""[（(](\d{5,20})[)）]""").find(menuHeading)?.groupValues?.getOrNull(1)
            ?: extractStudentIdFromMenu(yhxxHtml)

        val studentId = extractProfileField(profileHtml, listOf("col_xh"), listOf("学号"))
            .ifBlank { menuId }
            .ifBlank { fallbackId }
        val name = extractProfileField(profileHtml, listOf("col_xm"), listOf("姓名"))
            .ifBlank { menuName }
        val department = extractProfileField(profileHtml, listOf("col_jg_id", "col_xymc", "col_xy"), listOf("学院", "院系", "所在学院"))
        val major = extractProfileField(profileHtml, listOf("col_zyh_id", "col_zymc", "col_zy"), listOf("专业", "专业名称"))
        val className = extractProfileField(profileHtml, listOf("col_bh_id", "col_bjmc", "col_bj"), listOf("班级", "行政班", "所在班级"))
        val grade = extractProfileField(profileHtml, listOf("col_njdm_id", "col_nj"), listOf("年级"))
        val gender = extractProfileField(profileHtml, listOf("col_xbm", "col_xb"), listOf("性别"))

        val profile = StudentProfile(
            studentId = studentId,
            name = name,
            department = department,
            className = className,
            grade = grade,
            major = major,
            gender = gender
        )
        return if (
            profile.studentId.isBlank() &&
            profile.name.isBlank() &&
            profile.department.isBlank() &&
            profile.major.isBlank() &&
            profile.className.isBlank()
        ) null else profile
    }

    // ==================== 3. 成绩分项 (N305099) ====================

    fun fetchGradeDetails(
        cookie: String,
        xnm: String,
        xqm: String,
        studentId: String = ""
    ): List<GradeDetail> {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        val gradeIndex = "$baseUrl/jwglxt/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005&layout=default"
        val detailIndex = "$baseUrl/jwglxt/cjcx/cjjdcx_cxXsjdxmcjIndex.html?gnmkdm=N305099&layout=default"
        val su = if (studentId.isNotBlank()) "&su=${JwglSession.enc(studentId)}" else ""
        val queryUrl = "$baseUrl/jwglxt/cjcx/cjjdcx_cxXsjdxmcjIndex.html?doType=query&gnmkdm=N305099$su"

        runCatching { JwglSession.getPage(c, initMenuUrl) }
        runCatching { JwglSession.getPage(c, gradeIndex, initMenuUrl) }
        runCatching { JwglSession.getPage(c, detailIndex + su, initMenuUrl) }

        val form = "xnm=$xnm&xqm=$xqm&_search=false&nd=${System.currentTimeMillis()}" +
            "&queryModel.showCount=1500&queryModel.currentPage=1" +
            "&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
        val body = runCatching { JwglSession.postForm(c, queryUrl, detailIndex, form, baseUrl) }.getOrDefault("")
        if (!body.trimStart().startsWith("{")) return emptyList()
        return parseGradeDetailsJson(body, xnm, xqm)
    }

    fun parseGradeDetailsJson(text: String, defaultXnm: String = "", defaultXqm: String = ""): List<GradeDetail> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
        val arr = findItems(root) ?: return emptyList()

        data class Acc(
            var courseName: String,
            var courseNo: String,
            var sectionId: String,
            var regular: String = "",
            var midterm: String = "",
            var finalExam: String = "",
            var experiment: String = "",
            var practice: String = "",
            var total: String = "",
            var xnm: String,
            var xqm: String
        )

        val map = LinkedHashMap<String, Acc>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val name = o.str("kcmc", "kcbmc")
            if (name.isBlank()) continue
            val courseNo = o.str("kch", "kcbh")
            val sectionId = o.str("jxbmc", "jxb_id", "jxb")
            val xnmVal = o.str("xnm").ifBlank { defaultXnm }
            val xqmVal = o.str("xqm").ifBlank { defaultXqm }
            val key = "$xnmVal|$xqmVal|$courseNo|$name"
            val acc = map.getOrPut(key) {
                Acc(
                    courseName = name,
                    courseNo = courseNo,
                    sectionId = sectionId,
                    xnm = xnmVal,
                    xqm = xqmVal
                )
            }

            // 形式 A：同一门课拆成多条分项记录（xmblmc + xmcj）
            val itemLabel = o.str("xmblmc", "xmmc", "cjfxmc")
            val itemScore = o.str("xmcj", "fxcj")
            if (itemLabel.isNotBlank() && itemScore.isNotBlank()) {
                when {
                    itemLabel.contains("平时") -> acc.regular = itemScore
                    itemLabel.contains("期中") -> acc.midterm = itemScore
                    itemLabel.contains("期末") -> acc.finalExam = itemScore
                    itemLabel.contains("实验") -> acc.experiment = itemScore
                    itemLabel.contains("实践") -> acc.practice = itemScore
                    itemLabel.contains("总评") || itemLabel.contains("最终") -> acc.total = itemScore
                }
            }

            // 形式 B：单行直接包含分项字段
            o.str("pscj").takeIf { it.isNotBlank() }?.let { acc.regular = it }
            o.str("qzcj").takeIf { it.isNotBlank() }?.let { acc.midterm = it }
            o.str("qmcj").takeIf { it.isNotBlank() }?.let { acc.finalExam = it }
            o.str("sycj").takeIf { it.isNotBlank() }?.let { acc.experiment = it }
            o.str("sjcj").takeIf { it.isNotBlank() }?.let { acc.practice = it }
            o.str("zcj", "cj", "zscj").takeIf { it.isNotBlank() }?.let { acc.total = it }
        }

        return map.values.map {
            GradeDetail(
                courseName = it.courseName,
                courseNo = it.courseNo,
                sectionId = it.sectionId,
                regular = it.regular,
                midterm = it.midterm,
                finalExam = it.finalExam,
                experiment = it.experiment,
                practice = it.practice,
                total = it.total,
                xnm = it.xnm,
                xqm = it.xqm
            )
        }
    }

    // ==================== 4. 总体成绩 / 学业完成情况 (N105515) ====================

    fun fetchAcademicProgress(cookie: String, studentId: String = ""): AcademicProgress? {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        val su = if (studentId.isNotBlank()) "&su=${JwglSession.enc(studentId)}" else ""
        val indexUrl = "$baseUrl/jwglxt/xsxy/xsxyqk_cxXsxyqkIndex.html?gnmkdm=N105515&layout=default$su"
        val dataUrl = "$baseUrl/jwglxt/xsxy/xsxyqk_cxJxzxjhxfyqKcxx.html?gnmkdm=N105515$su"

        val menuHtml = runCatching { JwglSession.getPage(c, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(menuHtml)) error("教务会话已失效，请重新登录")
        val indexHtml = runCatching { JwglSession.getPage(c, indexUrl, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(indexHtml)) error("教务会话已失效，请重新登录")
        if (indexHtml.isBlank()) return null

        val hidden = extractHiddenInputs(indexHtml)
        val formParts = listOf(
            "xfyqjd_id" to (hidden["xfyqjd_id"] ?: ""),
            "xh_id" to (hidden["xh_id"] ?: studentId),
            "cjlrxn" to (hidden["cjlrxn"] ?: ""),
            "cjlrxq" to (hidden["cjlrxq"] ?: ""),
            "bkcjlrxn" to (hidden["bkcjlrxn"] ?: ""),
            "bkcjlrxq" to (hidden["bkcjlrxq"] ?: ""),
            "xscjcxkz" to (hidden["xscjcxkz"] ?: "0"),
            "cjcxkzzt" to (hidden["cjcxkzzt"] ?: "2"),
            "cjztkz" to (hidden["cjztkz"] ?: "0"),
            "cjzt" to (hidden["cjzt"] ?: "")
        ).joinToString("&") { (k, v) -> "$k=${JwglSession.enc(v)}" }

        val coursesJson = runCatching {
            JwglSession.postForm(c, dataUrl, indexUrl, formParts, baseUrl)
        }.getOrDefault("")

        return parseAcademicProgress(indexHtml, coursesJson)
    }

    internal fun parseAcademicProgress(indexHtml: String, coursesJson: String): AcademicProgress? {
        val avgGpa = Regex("""平均学分绩点[：:\s]*</[^>]+>\s*<[^>]+>\s*([0-9]+(?:\.[0-9]+)?)""")
            .find(indexHtml)?.groupValues?.getOrNull(1)
            ?: Regex("""平均学分绩点[：:\s]*([0-9]+(?:\.[0-9]+)?)""").find(indexHtml.cleanHtml())?.groupValues?.getOrNull(1).orEmpty()

        val avgScore = Regex("""平均成绩[：:\s]*([0-9]+(?:\.[0-9]+)?)""")
            .find(indexHtml.cleanHtml())?.groupValues?.getOrNull(1).orEmpty()

        val warningText = Regex("""学业预警[：:\s]*([^\n\r<]{2,40})""")
            .find(indexHtml.cleanHtml())?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val categories = LinkedHashMap<String, AcademicCategoryProgress>()

        // 方式 1：从 coursesJson 聚合各课程类别或直接提取类别汇总
        val trimmedJson = coursesJson.trim()
        if (trimmedJson.startsWith("{") || trimmedJson.startsWith("[")) {
            val arr = if (trimmedJson.startsWith("[")) {
                runCatching { json.parseToJsonElement(trimmedJson) as? JsonArray }.getOrNull()
            } else {
                val root = runCatching { json.parseToJsonElement(trimmedJson).jsonObject }.getOrNull()
                root?.let { findItems(it) }
            }
            if (arr != null) {
                for (el in arr) {
                    val o = el as? JsonObject ?: continue
                    val catName = o.str("kcxzmc", "kclbmc", "xfyqjd_mc", "yqmc", "kcxz")
                        .ifBlank { "其他课程" }
                    val req = o.dbl("yqzxf", "zxf", "yqxf")
                    val earnedDirect = o.dbl("yxxf", "hdxf")
                    val courseCredit = o.dbl("xf") ?: 0.0
                    val status = o.str("xdzt", "sfjg", "cj", "xszd")
                    val passed = status.contains("已修") || status.contains("通过") ||
                        status.contains("合格") || status == "1" ||
                        (o.dbl("cj")?.let { it >= 60.0 } == true) ||
                        (o.dbl("jd")?.let { it > 0.0 } == true)

                    val prev = categories[catName]
                    if (req != null && earnedDirect != null) {
                        categories[catName] = AcademicCategoryProgress(
                            category = catName,
                            requiredCredits = req,
                            earnedCredits = earnedDirect,
                            remainingCredits = (req - earnedDirect).coerceAtLeast(0.0),
                            passedCount = (prev?.passedCount ?: 0) + if (passed) 1 else 0,
                            totalCount = (prev?.totalCount ?: 0) + 1
                        )
                    } else {
                        val curReq = (prev?.requiredCredits ?: 0.0) + courseCredit
                        val curEarned = (prev?.earnedCredits ?: 0.0) + if (passed) courseCredit else 0.0
                        categories[catName] = AcademicCategoryProgress(
                            category = catName,
                            requiredCredits = curReq,
                            earnedCredits = curEarned,
                            remainingCredits = (curReq - curEarned).coerceAtLeast(0.0),
                            passedCount = (prev?.passedCount ?: 0) + if (passed) 1 else 0,
                            totalCount = (prev?.totalCount ?: 0) + 1
                        )
                    }
                }
            }
        }

        // 方式 2：从页面 HTML 中抽取常见 "要求学分 X / 已修学分 Y"（正方 xsxyqk 树节点文本）
        if (categories.isEmpty() && indexHtml.isNotBlank()) {
            val plain = indexHtml.cleanHtml()
            val catRegex = Regex("""([^\s；;，,。:：]{2,20})\s*[(（]\s*要求学分[：:]\s*([0-9.]+)\s*[,，/]?\s*(?:已修|获得)学分[：:]\s*([0-9.]+)""")
            for (m in catRegex.findAll(plain)) {
                val cat = m.groupValues[1].trim()
                val req = m.groupValues[2].toDoubleOrNull() ?: 0.0
                val earned = m.groupValues[3].toDoubleOrNull() ?: 0.0
                categories[cat] = AcademicCategoryProgress(
                    category = cat,
                    requiredCredits = req,
                    earnedCredits = earned,
                    remainingCredits = (req - earned).coerceAtLeast(0.0)
                )
            }
        }

        val list = categories.values.toList()
        val totalReq = list.sumOf { it.requiredCredits }.let { sum ->
            if (sum > 0) sum else Regex("""要求总学分[：:\s]*([0-9]+(?:\.[0-9]+)?)""")
                .find(indexHtml.cleanHtml())?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
        }
        val totalEarned = list.sumOf { it.earnedCredits }.let { sum ->
            if (sum > 0) sum else Regex("""已修总学分[：:\s]*([0-9]+(?:\.[0-9]+)?)""")
                .find(indexHtml.cleanHtml())?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
        }

        if (list.isEmpty() && totalReq == 0.0 && totalEarned == 0.0 && avgGpa.isBlank()) {
            return null
        }
        return AcademicProgress(
            totalRequiredCredits = totalReq,
            totalEarnedCredits = totalEarned,
            averageGpa = avgGpa,
            averageScore = avgScore,
            warningText = warningText,
            categories = list,
            updatedAt = System.currentTimeMillis()
        )
    }

    // ==================== 内部工具 ====================

    internal fun parseExamTime(raw: String): Triple<String, String, String> {
        val m = EXAM_TIME_REGEX.find(raw.trim())
            ?: return Triple(
                Regex("""(\d{4}-\d{2}-\d{2})""").find(raw)?.groupValues?.getOrNull(1).orEmpty(),
                "",
                ""
            )
        val date = m.groupValues[1]
        val start = padClock(m.groupValues[2])
        val end = padClock(m.groupValues[3])
        return Triple(date, start, end)
    }

    private fun padClock(hhmm: String): String {
        val parts = hhmm.split(":")
        if (parts.size != 2) return hhmm
        val h = parts[0].toIntOrNull() ?: return hhmm
        val m = parts[1].toIntOrNull() ?: return hhmm
        return String.format(Locale.ROOT, "%02d:%02d", h, m)
    }

    private fun extractStudentIdFromMenu(html: String): String =
        Regex("""name="su"\s+value="([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
            ?: Regex("""\b(20\d{6,12})\b""").find(html)?.groupValues?.getOrNull(1).orEmpty()

    private fun extractProfileField(html: String, ids: List<String>, labels: List<String>): String {
        for (id in ids) {
            val byId = Regex(
                """id="$id"[^>]*>([^<]+)</""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.getOrNull(1)?.cleanHtml().orEmpty()
            if (byId.isNotBlank()) return byId

            val bySpanP = Regex(
                """id="$id"[^>]*>.*?<p[^>]*class="[^"]*form-control-static[^"]*"[^>]*>(.*?)</p>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.getOrNull(1)?.cleanHtml().orEmpty()
            if (bySpanP.isNotBlank()) return bySpanP
        }
        for (label in labels) {
            val byLabel = Regex(
                """<label[^>]*>\s*$label\s*[：:]?\s*</label>\s*<div[^>]*>(.*?)</div>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.getOrNull(1)?.cleanHtml().orEmpty()
            if (byLabel.isNotBlank()) return byLabel

            val byThTd = Regex(
                """<t[hd][^>]*>\s*$label\s*[：:]?\s*</t[hd]>\s*<td[^>]*>(.*?)</td>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.getOrNull(1)?.cleanHtml().orEmpty()
            if (byThTd.isNotBlank()) return byThTd
        }
        return ""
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

    private fun String.cleanHtml(): String =
        replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun findItems(o: JsonObject): JsonArray? {
        (o["items"] as? JsonArray)?.let { return it }
        (o["tmpList"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { return findItems(it) }
        (o["data"] as? JsonArray)?.let { return it }
        (o["result"] as? JsonObject)?.let { return findItems(it) }
        return null
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) return v.content.trim()
        }
        return ""
    }

    private fun JsonObject.dbl(vararg keys: String): Double? {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) v.content.trim().toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private companion object {
        val EXAM_TIME_REGEX = Regex("""(\d{4}-\d{2}-\d{2})\D*(\d{1,2}:\d{2})\s*[-~～]\s*(\d{1,2}:\d{2})""")
    }
}
