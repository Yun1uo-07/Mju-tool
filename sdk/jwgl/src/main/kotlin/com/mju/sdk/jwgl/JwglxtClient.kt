package com.mju.sdk.jwgl

import com.mju.sdk.core.MjuHttp
import java.math.BigInteger
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 闽江大学 正方教务（jwglxt）客户端（纯 JVM，零 Android 依赖）。
 */
class JwglxtClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    private val client: OkHttpClient by lazy { MjuHttp.jwgl(MemoryCookieJar()) }

    @Deprecated("闽江教务走统一身份认证，没有本地密码；请用 MjuCasClient")
    fun login(username: String, password: String) {
        val pkUrl = "$baseUrl/jwglxt/xtgl/login_getPublicKey.html?time=${System.currentTimeMillis()}"
        val (_, pkBody) = execute(Request.Builder().url(pkUrl).header("User-Agent", ua).get().build())
        val pkObj = json.parseToJsonElement(pkBody).jsonObject
        val modulus = pkObj["modulus"]?.jsonPrimitive?.content ?: error("未获取到 RSA 公钥")
        val exponent = pkObj["exponent"]?.jsonPrimitive?.content ?: "AQAB"
        val encPwd = encryptPassword(password, modulus, exponent)

        val (_, loginPage) = execute(
            Request.Builder().url("$baseUrl/jwglxt/xtgl/login_slogin.html").header("User-Agent", ua).get().build()
        )
        val csrf = Regex("""id="csrftoken"[^>]*value="([^"]+)""")
            .find(loginPage)?.groupValues?.getOrNull(1).orEmpty()

        val form = FormBody.Builder()
            .add("csrftoken", csrf)
            .add("yhm", username)
            .add("mm", encPwd)
            .add("language", "zh_CN")
            .build()
        val loginReq = Request.Builder()
            .url("$baseUrl/jwglxt/xtgl/login_slogin.html")
            .header("User-Agent", ua)
            .header("Referer", "$baseUrl/jwglxt/xtgl/login_slogin.html")
            .header("Origin", baseUrl)
            .post(form)
            .build()
        val (finalUrl, body) = execute(loginReq)

        val ok = finalUrl.contains("index_initMenu") || finalUrl.contains("index_cx")
        if (!ok) {
            val msg = when {
                body.contains("用户名或密码") || body.contains("密码错误") || body.contains("用户名或密码不正确") -> "账号或密码错误"
                body.contains("验证码") -> "该账号登录需要验证码，请先在电脑端关闭/联系管理员"
                else -> "登录失败（未进入主界面，接口可能改版）"
            }
            error(msg)
        }
    }

    /** 拉取课表并解析为 Course 列表。 */
    fun fetchCourses(xnm: String, xqm: String): List<Course> {
        val pageUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151"
        val postForm = FormBody.Builder().add("xnm", xnm).add("xqm", xqm).build()
        val postReq = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", ua)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", pageUrl)
            .post(postForm)
            .build()
        var (_, body) = execute(postReq)
        if (!body.trimStart().startsWith("{")) {
            val getUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXsKb.html?" +
                "gnmkdm=N2151&xnm=$xnm&xqm=$xqm"
            val getReq = Request.Builder()
                .url(getUrl)
                .header("User-Agent", ua)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", pageUrl)
                .get()
                .build()
            body = execute(getReq).second
        }
        return parseKb(body, xnm, xqm)
    }

    private val kbIndexUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
    private val kbDataUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"

    data class ParsedSchedule(
        val courses: List<Course>,
        val practiceCourses: List<PracticeCourse>,
        val xnm: String = "",
        val xqm: String = "",
        val studentId: String = ""
    )

    data class FetchedSchedule(
        val courses: List<Course>,
        val practiceCourses: List<PracticeCourse>,
        val cookie: String,
        val xnm: String,
        val xqm: String,
        val studentId: String = ""
    )

    /** 用已知的会话 Cookie 拉取课表及实践课，同时返回刷新后的完整 Cookie。 */
    fun fetchScheduleWithSession(cookie: String, xnm: String, xqm: String): FetchedSchedule {
        val (c, jar) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"

        val menuHtml = runCatching { JwglSession.getPage(c, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(menuHtml)) {
            error("课表接口未返回 JSON：教务会话尚未完成登录或已过期，请重新登录")
        }

        val indexHtml = runCatching { JwglSession.getPage(c, kbIndexUrl, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(indexHtml)) {
            error("课表接口未返回 JSON：会话可能未完全登录，请重新登录")
        }

        runCatching {
            JwglSession.postForm(
                c,
                "$baseUrl/jwglxt/kbdy/bjkbdy_cxKbzdxsxx.html?gnmkdm=N2151",
                kbIndexUrl,
                "kbzl=xscx&doType=query",
                baseUrl
            )
        }

        val form = "xnm=$xnm&xqm=$xqm&kzlx=ck&xsdm=&kclbdm=&kclxdm="
        var body = JwglSession.postForm(c, kbDataUrl, kbIndexUrl, form, baseUrl)
        if (!body.trimStart().startsWith("{")) {
            runCatching { JwglSession.getPage(c, initMenuUrl) }
            runCatching { JwglSession.getPage(c, kbIndexUrl, initMenuUrl) }
            runCatching {
                JwglSession.postForm(
                    c,
                    "$baseUrl/jwglxt/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151",
                    kbIndexUrl,
                    "xnm=$xnm&xqm=$xqm&xqh_id=1",
                    baseUrl
                )
            }
            val fullForm = "$form&_search=false&nd=${System.currentTimeMillis()}" +
                "&queryModel.showCount=300&queryModel.currentPage=1" +
                "&queryModel.sortName=&queryModel.sortOrder=asc&time=0"
            body = JwglSession.postForm(c, kbDataUrl, kbIndexUrl, fullForm, baseUrl)
        }
        if (!body.trimStart().startsWith("{")) {
            val alt = JwglSession.getJson(c, "$kbDataUrl&xnm=$xnm&xqm=$xqm&kzlx=ck", kbIndexUrl)
            if (alt.trimStart().startsWith("{")) {
                val parsed = parseScheduleJson(alt, xnm, xqm)
                return FetchedSchedule(parsed.courses, parsed.practiceCourses, jar.header(), xnm, xqm, parsed.studentId)
            }
            val backupUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151"
            val backupBody = JwglSession.postForm(c, backupUrl, kbIndexUrl, "xnm=$xnm&xqm=$xqm&kzlx=ck", baseUrl)
            if (!backupBody.trimStart().startsWith("{")) {
                error("课表接口未返回 JSON：会话可能未完全登录，或学年/学期参数不对")
            }
            val parsed = parseScheduleJson(backupBody, xnm, xqm)
            return FetchedSchedule(parsed.courses, parsed.practiceCourses, jar.header(), xnm, xqm, parsed.studentId)
        }
        val parsed = parseScheduleJson(body, xnm, xqm)
        return FetchedSchedule(parsed.courses, parsed.practiceCourses, jar.header(), xnm, xqm, parsed.studentId)
    }

    fun fetchCoursesWithSession(cookie: String, xnm: String, xqm: String): Pair<List<Course>, String> {
        val res = fetchScheduleWithSession(cookie, xnm, xqm)
        return res.courses to res.cookie
    }

    fun fetchCoursesWithCookie(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchCoursesWithSession(cookie, xnm, xqm).first

    fun fetchCoursesAuto(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchKbSsoAutoWithSession(cookie, xnm, xqm).first

    fun fetchKbSso(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchCoursesWithCookie(cookie, xnm, xqm)

    fun warmUpCoursePage(cookie: String) {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        runCatching { JwglSession.getPage(c, initMenuUrl) }
        runCatching { JwglSession.getPage(c, kbIndexUrl, initMenuUrl) }
    }

    /** 自动尝试多个学期，返回首个非空课表（含实践课）及刷新后的 Cookie。 */
    fun fetchScheduleAutoWithSession(cookie: String, xnm: String, xqm: String): FetchedSchedule {
        val terms = TermCalculator.candidateJwglTerms(xnm, xqm)
        var curCookie = cookie
        var sawJson = false
        for ((xn, xq) in terms) {
            val res = try { fetchScheduleWithSession(curCookie, xn, xq) } catch (_: Exception) { null }
            if (res != null) {
                sawJson = true
                if (res.cookie.isNotBlank()) curCookie = res.cookie
                if (res.courses.isNotEmpty() || res.practiceCourses.isNotEmpty()) {
                    return res.copy(cookie = curCookie)
                }
            }
        }
        if (!sawJson) error("教务会话已失效或未登录，请重新在网页里登录一次")
        return FetchedSchedule(emptyList(), emptyList(), curCookie, xnm, xqm)
    }

    fun fetchKbSsoAutoWithSession(cookie: String, xnm: String, xqm: String): Pair<List<Course>, String> {
        val res = fetchScheduleAutoWithSession(cookie, xnm, xqm)
        return res.courses to res.cookie
    }

    fun fetchKbSsoAuto(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchKbSsoAutoWithSession(cookie, xnm, xqm).first

    /** Query the signed-in student's own grades. Reuse the same menu session across semesters. */
    fun fetchGrades(cookie: String, terms: List<TermSpec>): List<Grade> {
        require(terms.isNotEmpty())
        val query = StudentQuery.GRADES.open(baseUrl, cookie)
        return terms.distinct().flatMap { term ->
            collectAcademicPages(term, { page -> query(term, page) }) { rows ->
                decodeGrades(rows, term.xnm.toString(), term.jwglXqm)
            }
        }.distinctBy { gradeKey(it) }.sortedWith(
            compareByDescending<Grade> { it.xnm.toIntOrNull() ?: 0 }
                .thenByDescending { it.xqm.toIntOrNull() ?: 0 }
                .thenBy { it.courseName }
        )
    }

    fun parseGradesJson(text: String, xnm: String = "", xqm: String = ""): List<Grade> {
        val page = parseAcademicPage(text)
        if (xnm.isNotBlank() && xqm.isNotBlank()) page.checkTerm(TermSpec.fromJwgl(xnm, xqm))
        return decodeGrades(page.rows, xnm, xqm)
    }

    private fun decodeGrades(arr: JsonArray, defaultXnm: String, defaultXqm: String): List<Grade> {
        val out = ArrayList<Grade>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val name = o.str("kcmc", "kcbmc")
            if (name.isBlank()) throw AcademicQueryException.Incomplete()
            val xnmVal = o.str("xnm").ifBlank { defaultXnm }
            val xqmVal = o.str("xqm").ifBlank { defaultXqm }
            val scoreText = o.str("cj", "zscj", "cjfs")
            val scoreValue = GradeCalculator.parseScore(scoreText)
            val point = o.dbl("jd", "xfjd")
            val passFailText = scoreText.contains("合格") || scoreText.contains("通过") ||
                scoreText.contains("不合格") || scoreText.contains("未通过")
            val passed = when {
                o.str("sfjg", "jg").contains("否") || o.str("sfjg", "jg").contains("不及格") -> false
                scoreValue != null -> scoreValue >= 60.0
                point != null -> point > 0.0
                scoreText.contains("不及格") || scoreText.contains("不合格") || scoreText.contains("未通过") -> false
                scoreText.isBlank() -> true
                else -> true
            }
            out.add(
                Grade(
                    id = "$xnmVal|$xqmVal|${o.str("kch")}|$name",
                    courseName = name,
                    courseNo = o.str("kch", "kcbh"),
                    credit = o.dbl("xf", "xfzs") ?: 0.0,
                    scoreText = scoreText,
                    scoreValue = scoreValue,
                    gradePoint = point,
                    courseType = o.str("kcxzmc", "kclbmc", "kcxz"),
                    examType = o.str("khfsmc", "ksfsmc", "khfs"),
                    xnm = xnmVal,
                    xqm = xqmVal,
                    passed = passed,
                    includeInGpa = point != null || !passFailText
                )
            )
        }
        return out.distinctBy { gradeKey(it) }
    }

    private fun gradeKey(g: Grade): String = "${g.xnm}|${g.xqm}|${g.courseNo}|${g.courseName}"

    fun parseKbJson(text: String): List<Course> = parseKb(text)

    /** 供上层直接解析 WebView 取回的课表 JSON。 */
    fun parseKbJsonPublic(text: String, xnm: String = "", xqm: String = ""): List<Course> =
        parseKb(text, xnm, xqm)

    /** 同时解析周课表（kbList）与实践教学（sjkList），并提取 JSON 里的 __xnm/__xqm 或 xsxx 学年学期。 */
    fun parseScheduleJson(text: String, xnm: String = "", xqm: String = ""): ParsedSchedule {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) {
            error("课表接口未返回 JSON（可能登录失效，或学年/学期参数不对）")
        }
        val root = json.parseToJsonElement(trimmed).jsonObject
        val payload = schedulePayload(root) ?: throw AcademicQueryException.Invalid()
        val xsxx = (payload["xsxx"] ?: root["xsxx"]) as? JsonObject
        val markedYear = root.str("__xnm")
        val markedTerm = root.str("__xqm")
        val studentYear = xsxx?.str("XNM", "xnm").orEmpty()
        val studentTerm = xsxx?.str("XQM", "xqm").orEmpty()
        val resolvedXnm = xnm.ifBlank { markedYear.ifBlank { studentYear } }
        val resolvedXqm = xqm.ifBlank { markedTerm.ifBlank { studentTerm } }
        val expected = if (resolvedXnm.isNotBlank() && resolvedXqm.isNotBlank()) {
            TermSpec.fromJwgl(resolvedXnm, resolvedXqm)
        } else null
        expected?.checkResponseTerm(markedYear, markedTerm)
        var hasRowTerm = false
        for (key in listOf("kbList", "sjkList")) {
            val rows = payload[key] ?: continue
            if (rows is JsonNull) continue
            if (rows !is JsonArray) throw AcademicQueryException.Invalid()
            rows.forEach { row ->
                if (row !is JsonObject) throw AcademicQueryException.Incomplete()
                val year = row.str("xnm", "XNM")
                val term = row.str("xqm", "XQM")
                if (year.isNotBlank() && term.isNotBlank()) hasRowTerm = true
                expected?.checkResponseTerm(year, term)
            }
        }
        if (!hasRowTerm) expected?.checkResponseTerm(studentYear, studentTerm)
        return ParsedSchedule(
            courses = parseKbRoot(payload, resolvedXnm, resolvedXqm),
            practiceCourses = parsePracticeRoot(payload, resolvedXnm, resolvedXqm),
            xnm = resolvedXnm,
            xqm = resolvedXqm,
            studentId = xsxx?.str("XH", "xh").orEmpty().trim()
        )
    }

    fun parsePracticeCoursesJson(text: String, xnm: String = "", xqm: String = ""): List<PracticeCourse> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
        return parsePracticeRoot(root, xnm, xqm)
    }

    private fun parseKb(text: String, xnm: String = "", xqm: String = ""): List<Course> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) {
            error("课表接口未返回 JSON（可能登录失效，或学年/学期参数不对）")
        }
        val root = json.parseToJsonElement(trimmed).jsonObject
        return parseKbRoot(root, xnm, xqm)
    }

    private fun parseKbRoot(root: JsonObject, xnm: String, xqm: String): List<Course> {
        val arr: JsonArray = findKbArray(root) ?: run {
            root.values.firstOrNull { v ->
                v is JsonArray && (v.firstOrNull() is JsonObject) && ((v.first() as JsonObject).containsKey("kcmc"))
            } as? JsonArray
        } ?: return emptyList()
        val out = ArrayList<Course>()
        for (el in arr) {
            val o = el.jsonObject
            val name = o.str("kcmc", "kcbmc")
            if (name.isBlank()) continue
            val day = o.str("xqj", "xingqi", "weekday").toIntOrNull() ?: dayFromCn(o.str("xqj"))
            if (day == null || day < 1 || day > 7) continue
            val spans = parsePeriodSpans(o.str("jcs", "jcor", "jc"))
            val rawWeeks = o.str("zcd", "zc")
            val weeks = rawWeeks.replace("周", "").ifBlank { "1-20" }
            val resolvedXnm = xnm.ifBlank { o.str("xnm") }
            val resolvedXqm = xqm.ifBlank { o.str("xqm") }
            val kch = o.str("kch", "kcbh")
            val teacher = o.str("xm", "jsxm", "jsmc")
            val location = o.str("cdmc", "jxdd")
            val credit = o.str("xf")
            val className = o.str("jxbmc", "jxbzc")
            val campus = o.str("xqmc")
            val colorIdx = (name.hashCode() and 0x7fffffff) % 6
            for ((sp, ep) in spans) {
                out.add(
                    Course(
                        id = jwglCourseId(
                            xnm = resolvedXnm,
                            xqm = resolvedXqm,
                            kch = kch,
                            day = day,
                            startPeriod = sp,
                            endPeriod = ep,
                            weeks = weeks
                        ),
                        name = name,
                        teacher = teacher,
                        location = location,
                        dayOfWeek = day,
                        startPeriod = sp,
                        endPeriod = ep,
                        weeks = weeks,
                        colorIndex = colorIdx,
                        weekText = rawWeeks,
                        source = CourseSource.JWGL,
                        credit = credit,
                        className = className,
                        campus = campus
                    )
                )
            }
        }
        return out.distinctBy { "${it.name}|${it.dayOfWeek}|${it.startPeriod}-${it.endPeriod}|${it.weeks}" }
    }

    private fun parsePracticeRoot(root: JsonObject, xnm: String, xqm: String): List<PracticeCourse> {
        val arr = findPracticeArray(root) ?: return emptyList()
        val out = ArrayList<PracticeCourse>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val name = o.str("kcmc", "kcbmc")
            if (name.isBlank()) continue
            val weeksText = o.str("qsjsz", "zcd", "zc")
            val teacher = o.str("jsxm", "xm", "jsmc")
            val xn = xnm.ifBlank { o.str("xnm", "year") }
            val xq = xqm.ifBlank { o.str("xqm", "xqmmc") }
            out.add(
                PracticeCourse(
                    id = "sjk|$xn|$xq|$name|$teacher|$weeksText",
                    name = name,
                    teacher = teacher,
                    weeksText = weeksText,
                    credit = o.str("xf"),
                    category = o.str("kclb", "kcxz", "khfsmc"),
                    campus = o.str("xqmc")
                )
            )
        }
        return out.distinctBy { "${it.name}|${it.teacher}|${it.weeksText}" }
    }

    private fun jwglCourseId(
        xnm: String,
        xqm: String,
        kch: String,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: String
    ): String {
        val canonicalWeeks = Weeks.parse(weeks).sorted().joinToString(",")
            .ifBlank { weeks.trim() }
        return "jwgl|$xnm|$xqm|$kch|$day|$startPeriod-$endPeriod|$canonicalWeeks"
    }

    private fun schedulePayload(o: JsonObject, depth: Int = 0): JsonObject? {
        if (o["kbList"] is JsonArray || o["sjkList"] is JsonArray) return o
        if (depth >= 3) return null
        return listOf("data", "result").firstNotNullOfOrNull { key ->
            (o[key] as? JsonObject)?.let { schedulePayload(it, depth + 1) }
        }
    }

    private fun findKbArray(o: JsonObject): JsonArray? {
        (o["kbList"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { return findKbArray(it) }
        (o["result"] as? JsonObject)?.let { return findKbArray(it) }
        return null
    }

    private fun findPracticeArray(o: JsonObject): JsonArray? {
        (o["sjkList"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { return findPracticeArray(it) }
        (o["result"] as? JsonObject)?.let { return findPracticeArray(it) }
        return null
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive && v !is JsonNull && v.content.isNotBlank()) return v.content.trim()
        }
        return ""
    }

    private fun JsonObject.dbl(vararg keys: String): Double? {
        for (k in keys) {
            val v = this[k] ?: continue
            if (v is JsonPrimitive) v.content.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    fun parsePeriodSpans(s: String): List<Pair<Int, Int>> {
        val normalized = s.trim()
            .replace('—', '-')
            .replace('–', '-')
            .replace('~', '-')
            .replace('至', '-')
            .replace("第", "")
            .replace("节", "")
        if (normalized.isEmpty()) return listOf(1 to 1)
        val numbers = sortedSetOf<Int>()
        for (part in normalized.split(',', '，', '、', ';', '；')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val m = SPAN_REGEX.matchEntire(trimmed)
            if (m != null) {
                val start = m.groupValues[1].toIntOrNull() ?: continue
                val end = m.groupValues[2].toIntOrNull() ?: start
                if (start in 1..30 && end in start..30) {
                    for (n in start..end) numbers.add(n)
                }
            }
        }
        if (numbers.isEmpty()) {
            val nums = DIGITS_REGEX.findAll(normalized).mapNotNull { it.value.toIntOrNull() }
                .filter { it in 1..30 }.toList()
            return when {
                nums.isEmpty() -> listOf(1 to 1)
                nums.size == 1 -> listOf(nums[0] to nums[0])
                else -> listOf(minOf(nums[0], nums[1]) to maxOf(nums[0], nums[1]))
            }
        }
        val result = ArrayList<Pair<Int, Int>>()
        for (number in numbers) {
            val prev = result.lastOrNull()
            if (prev != null && prev.second + 1 == number) {
                result[result.lastIndex] = prev.first to number
            } else {
                result.add(number to number)
            }
        }
        return result
    }

    private companion object {
        val DIGITS_REGEX = Regex("\\d+")
        val SPAN_REGEX = Regex("""^(\d+)(?:\s*-\s*(\d+))?$""")
    }

    private fun dayFromCn(s: String): Int? = when {
        s.contains("一") -> 1
        s.contains("二") -> 2
        s.contains("三") -> 3
        s.contains("四") -> 4
        s.contains("五") -> 5
        s.contains("六") -> 6
        s.contains("日") || s.contains("天") -> 7
        else -> null
    }

    private fun encryptPassword(pwd: String, modulusB64: String, exponentB64: String): String {
        val modBytes = Base64.getMimeDecoder().decode(modulusB64)
        val expBytes = Base64.getMimeDecoder().decode(exponentB64)
        val modulus = BigInteger(1, modBytes)
        val exponent = BigInteger(1, expBytes)
        val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pub)
        val enc = cipher.doFinal(pwd.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(enc)
    }

    private fun execute(req: Request): Pair<String, String> {
        val r = client.newCall(req).execute()
        try {
            val url = r.request.url.toString()
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code}")
            return url to body
        } finally {
            r.close()
        }
    }

    private class MemoryCookieJar : CookieJar {
        private val store = HashMap<String, MutableList<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = store.getOrPut(url.host) { mutableListOf() }
            for (c in cookies) {
                list.removeAll { it.name == c.name && it.path == c.path }
                list.add(c)
            }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store[url.host]?.filter { it.matches(url) } ?: emptyList()
    }
}
