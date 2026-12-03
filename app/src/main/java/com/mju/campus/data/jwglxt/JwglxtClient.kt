package com.mju.campus.data.jwglxt

import android.util.Base64
import com.mju.campus.data.Course
import com.mju.campus.data.CourseSource
import com.mju.campus.data.Grade
import com.mju.campus.data.GradeCalculator
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.Weeks
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.math.BigInteger
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher

/**
 * 闽江大学 正方教务（jwglxt）客户端。
 * 登录：GET 公钥 -> 构造 RSA 公钥 -> PKCS#1 v1.5 加密密码 -> base64 -> POST login_slogin（带 csrftoken）。
 * 课表：POST /jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151（xnm 学年 / xqm 学期）-> JSON.kbList。
 */
class JwglxtClient(private val baseUrl: String = "http://jwgl.mju.edu.cn") {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    private val client: OkHttpClient by lazy { MjuHttp.jwgl(MemoryCookieJar()) }

    /**
     * 正方「本地密码」登录。
     *
     * @Deprecated 闽江的教务**没有独立密码**：`jwgl/sso/zfiotlogin` 一律 302 到
     * `authserver.mju.edu.cn`（统一身份认证），学生手里只有学校主密码这一套凭据。
     * 这个接口在多数账号上会被 SSO 拦住，保留它只是因为某些部署可能还开着本地登录。
     *
     * 正常路径请用：
     *  - [MjuCasClient.login] 纯 HTTP 走统一身份认证；
     *  - 或 WebView 登录后拿 Cookie 交给 [fetchCoursesWithCookie]。
     */
    @Deprecated("闽江教务走统一身份认证，没有本地密码；请用 MjuCasClient")
    fun login(username: String, password: String) {
        // 1) 公钥
        val pkUrl = "$baseUrl/jwglxt/xtgl/login_getPublicKey.html?time=${System.currentTimeMillis()}"
        val (_, pkBody) = execute(Request.Builder().url(pkUrl).header("User-Agent", ua).get().build())
        val pkObj = json.parseToJsonElement(pkBody).jsonObject
        val modulus = pkObj["modulus"]?.jsonPrimitive?.content ?: error("未获取到 RSA 公钥")
        val exponent = pkObj["exponent"]?.jsonPrimitive?.content ?: "AQAB"
        val encPwd = encryptPassword(password, modulus, exponent)

        // 2) 登录页，取 csrftoken
        val (_, loginPage) = execute(
            Request.Builder().url("$baseUrl/jwglxt/xtgl/login_slogin.html").header("User-Agent", ua).get().build()
        )
        val csrf = Regex("""id="csrftoken"[^>]*value="([^"]+)""")
            .find(loginPage)?.groupValues?.getOrNull(1).orEmpty()

        // 3) 提交登录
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
        // 先试 POST（多数正方版本）
        val postForm = FormBody.Builder().add("xnm", xnm).add("xqm", xqm).build()
        val postReq = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", ua)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", pageUrl)
            .post(postForm)
            .build()
        var (_, body) = execute(postReq)
        // 兜底：POST 未返回 JSON 时改 GET 带参数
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

    /** 课表查询页（必须先 GET，服务端才会生成查询所需的会话状态）。 */
    private val kbIndexUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"

    /** 课表数据接口（HAR 实测：POST 表单 xnm/xqm/kzlx/xsdm/kclbdm/kclxdm）。 */
    private val kbDataUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"

    data class ParsedSchedule(
        val courses: List<Course>,
        val practiceCourses: List<PracticeCourse>,
        val xnm: String = "",
        val xqm: String = ""
    )

    data class FetchedSchedule(
        val courses: List<Course>,
        val practiceCourses: List<PracticeCourse>,
        val cookie: String,
        val xnm: String,
        val xqm: String
    )

    /**
     * 用已知的会话 Cookie（SSO / CAS 登录后取得）拉取课表及实践课，同时返回刷新后的完整 Cookie。
     *
     * 必须严格按浏览器顺序走四步，否则正方会返回 HTML 错误页或判定"会话未完全登录"：
     *  0. GET 教务首页 `index_initMenu.html` —— 登记会话已进入主菜单；
     *  1. GET 课表查询页 `xskbcx_cxXskbcxIndex.html` —— 建立课表菜单服务端状态；
     *  2. POST `bjkbdy_cxKbzdxsxx.html`（`kbzl=xscx&doType=query`）—— 查询前必发；
     *  3. POST 数据接口 `xskbcx_cxXsgrkb.html`，带完整参数。
     */
    fun fetchScheduleWithSession(cookie: String, xnm: String, xqm: String): FetchedSchedule {
        val (c, jar) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"

        // 0) 先访问教务首页（普通 HTML 请求），确认会话已过 SSO 进入 jwglxt
        val menuHtml = runCatching { JwglSession.getPage(c, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(menuHtml)) {
            error("课表接口未返回 JSON：教务会话尚未完成登录或已过期，请重新登录")
        }

        // 1) 预热课表查询页（普通 HTML 请求）
        val indexHtml = runCatching { JwglSession.getPage(c, kbIndexUrl, initMenuUrl) }.getOrDefault("")
        if (JwglSession.isLoginHtml(indexHtml)) {
            error("课表接口未返回 JSON：会话可能未完全登录，请重新登录")
        }

        // 2) 课表绑定信息
        runCatching {
            JwglSession.postForm(
                c,
                "$baseUrl/jwglxt/kbdy/bjkbdy_cxKbzdxsxx.html?gnmkdm=N2151",
                kbIndexUrl,
                "kbzl=xscx&doType=query",
                baseUrl
            )
        }

        // 3) 真实数据
        val form = "xnm=$xnm&xqm=$xqm&kzlx=ck&xsdm=&kclbdm=&kclxdm="
        var body = JwglSession.postForm(c, kbDataUrl, kbIndexUrl, form, baseUrl)
        if (!body.trimStart().startsWith("{")) {
            // 兜底 1：补拉首页/查询页与节次字典，并用与网页版相同的完整 queryModel 表单重试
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
            // 兜底 2：GET 带参数
            val alt = JwglSession.getJson(c, "$kbDataUrl&xnm=$xnm&xqm=$xqm&kzlx=ck", kbIndexUrl)
            if (alt.trimStart().startsWith("{")) {
                val parsed = parseScheduleJson(alt, xnm, xqm)
                return FetchedSchedule(parsed.courses, parsed.practiceCourses, jar.header(), xnm, xqm)
            }
            // 兜底 3：通用正方备用端点 xskbcx_cxXsKb.html
            val backupUrl = "$baseUrl/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151"
            val backupBody = JwglSession.postForm(c, backupUrl, kbIndexUrl, "xnm=$xnm&xqm=$xqm&kzlx=ck", baseUrl)
            if (!backupBody.trimStart().startsWith("{")) {
                error("课表接口未返回 JSON：会话可能未完全登录，或学年/学期参数不对")
            }
            val parsed = parseScheduleJson(backupBody, xnm, xqm)
            return FetchedSchedule(parsed.courses, parsed.practiceCourses, jar.header(), xnm, xqm)
        }
        val parsed = parseScheduleJson(body, xnm, xqm)
        return FetchedSchedule(parsed.courses, parsed.practiceCourses, jar.header(), xnm, xqm)
    }

    fun fetchCoursesWithSession(cookie: String, xnm: String, xqm: String): Pair<List<Course>, String> {
        val res = fetchScheduleWithSession(cookie, xnm, xqm)
        return res.courses to res.cookie
    }

    /** 兼容旧签名：只返回课表列表。 */
    fun fetchCoursesWithCookie(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchCoursesWithSession(cookie, xnm, xqm).first

    /** 自动尝试多个学年/学期，返回首个非空课表（SSO Cookie 场景用）。 */
    fun fetchCoursesAuto(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchKbSsoAutoWithSession(cookie, xnm, xqm).first

    /** 用会话 Cookie 拉取真实课表（闽江 jwgl 数据接口 xskbcx_cxXsgrkb）。*/
    fun fetchKbSso(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchCoursesWithCookie(cookie, xnm, xqm)

    /** 预热教务课表页，让服务端会话进入「可查询」状态。 */
    fun warmUpCoursePage(cookie: String) {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        runCatching { JwglSession.getPage(c, initMenuUrl) }
        runCatching { JwglSession.getPage(c, kbIndexUrl, initMenuUrl) }
    }

    private fun getText(c: OkHttpClient, url: String, cookie: String, referer: String?): String {
        val b = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
        if (referer != null) b.header("Referer", referer)
        return c.newCall(b.get().build()).execute().use { it.body?.string().orEmpty() }
    }

    private fun postForm(
        c: OkHttpClient,
        url: String,
        cookie: String,
        referer: String,
        form: String
    ): String {
        val body = form.toRequestBody("application/x-www-form-urlencoded;charset=UTF-8".toMediaType())
        val req = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept", "*/*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
            .post(body)
            .build()
        return c.newCall(req).execute().use { it.body?.string().orEmpty() }
    }

    /** 自动尝试多个学期，返回首个非空课表（含实践课）及刷新后的 Cookie。 */
    fun fetchScheduleAutoWithSession(cookie: String, xnm: String, xqm: String): FetchedSchedule {
        val terms = TermCalculator.candidateJwglTerms(xnm, xqm)
        var curCookie = cookie
        var sawJson = false
        for ((xn, xq) in terms) {
            val res = try { fetchScheduleWithSession(curCookie, xn, xq) } catch (e: Exception) { null }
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

    /** 自动尝试多个学期，返回首个非空课表及刷新后的 Cookie。*/
    fun fetchKbSsoAutoWithSession(cookie: String, xnm: String, xqm: String): Pair<List<Course>, String> {
        val res = fetchScheduleAutoWithSession(cookie, xnm, xqm)
        return res.courses to res.cookie
    }

    /** 自动尝试多个学期，返回首个非空课表（SSO Cookie 场景）。*/
    fun fetchKbSsoAuto(cookie: String, xnm: String, xqm: String): List<Course> =
        fetchKbSsoAutoWithSession(cookie, xnm, xqm).first

    /**
     * 用会话 Cookie 拉取成绩（正方教务「学生个人成绩查询」cjcx_cxXsgrcj）。
     * studentId 对应接口的 su 参数；部分学校可省略，留空时会先不带 su 尝试。
     */
    fun fetchGrades(cookie: String, xnm: String, xqm: String, studentId: String = ""): List<Grade> {
        val (c, _) = JwglSession.client(cookie)
        val initMenuUrl = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        val indexBase = "$baseUrl/jwglxt/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005&layout=default"
        val base = "$baseUrl/jwglxt/cjcx/cjcx_cxXsgrcj.html?gnmkdm=N305000"
        val url = if (studentId.isNotBlank()) "$base&su=$studentId" else base
        runCatching { JwglSession.getPage(c, initMenuUrl) }
        runCatching { JwglSession.getPage(c, indexBase, initMenuUrl) }
        val form = "xnm=$xnm&xqm=$xqm&kcmc=&_search=false&nd=${System.currentTimeMillis()}" +
            "&queryModel.showCount=500&queryModel.currentPage=1" +
            "&queryModel.sortName=&queryModel.sortOrder=asc&time=1"
        var body = JwglSession.postForm(c, url, indexBase, form, baseUrl)
        if (!body.trimStart().startsWith("{")) {
            body = JwglSession.getJson(c, "$url&xnm=$xnm&xqm=$xqm", indexBase)
        }
        if (!body.trimStart().startsWith("{")) {
            error("成绩接口未返回 JSON：教务会话可能已失效，或该教务版本未开放成绩查询")
        }
        return parseGrades(body, xnm, xqm)
    }

    /** 拉取多个学年/学期的成绩并去重（默认从当前学年往前 4 年）。 */
    fun fetchGradesAuto(cookie: String, xnm: String, xqm: String, studentId: String = ""): List<Grade> {
        val terms = LinkedHashSet<Pair<String, String>>()
        terms.add(xnm to xqm)
        val year = xnm.toIntOrNull() ?: TermCalculator.autoTerm().xnm
        for (y in year downTo year - 3) {
            terms.add(y.toString() to "3")
            terms.add(y.toString() to "12")
        }
        val all = LinkedHashMap<String, Grade>()
        var sawJson = false
        for ((xn, xq) in terms) {
            val list = try { fetchGrades(cookie, xn, xq, studentId) } catch (e: Exception) { null }
            if (list != null) {
                sawJson = true
                for (g in list) all[gradeKey(g)] = g
            }
        }
        if (!sawJson) error("成绩接口没有返回 JSON：教务会话可能已失效，请重新登录")
        return all.values.sortedWith(
            compareByDescending<Grade> { it.xnm.toIntOrNull() ?: 0 }
                .thenByDescending { it.xqm.toIntOrNull() ?: 0 }
                .thenBy { it.courseName }
        )
    }

    internal fun parseGradesJson(text: String, xnm: String = "", xqm: String = ""): List<Grade> =
        parseGrades(text, xnm, xqm)

    private fun parseGrades(text: String, defaultXnm: String, defaultXqm: String): List<Grade> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
        val arr = findGradeArray(root) ?: return emptyList()
        val out = ArrayList<Grade>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val name = o.str("kcmc", "kcbmc")
            if (name.isBlank()) continue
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

    private fun findGradeArray(o: JsonObject): JsonArray? {
        (o["items"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { return findGradeArray(it) }
        (o["result"] as? JsonObject)?.let { return findGradeArray(it) }
        return null
    }

    internal fun parseKbJson(text: String): List<Course> = parseKb(text)

    /** 供 ViewModel 直接解析 WebView 取回的课表 JSON。 */
    fun parseKbJsonPublic(text: String, xnm: String = "", xqm: String = ""): List<Course> =
        parseKb(text, xnm, xqm)

    /** 同时解析周课表（kbList）与实践教学（sjkList），并提取 JSON 里的 __xnm/__xqm 或 xsxx 学年学期。 */
    fun parseScheduleJson(text: String, xnm: String = "", xqm: String = ""): ParsedSchedule {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) {
            error("课表接口未返回 JSON（可能登录失效，或学年/学期参数不对）")
        }
        val root = json.parseToJsonElement(trimmed).jsonObject
        val xsxx = root["xsxx"] as? JsonObject
        val resolvedXnm = xnm.ifBlank { root.str("__xnm").ifBlank { xsxx?.str("XNM", "xnm").orEmpty() } }
        val resolvedXqm = xqm.ifBlank { root.str("__xqm").ifBlank { xsxx?.str("XQM", "xqm").orEmpty() } }
        return ParsedSchedule(
            courses = parseKbRoot(root, resolvedXnm, resolvedXqm),
            practiceCourses = parsePracticeRoot(root, resolvedXnm, resolvedXqm),
            xnm = resolvedXnm,
            xqm = resolvedXqm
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
            // 兜底：找第一个「元素是含 kcmc 的对象」的数组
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
                        // 稳定主键：周次先归一化再入 id，避免 "1-16周" / "1-16" 生成两个 id。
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
        // 注意：同一门课在同一时段可能有不同的周次（如 1-8周 / 10-16周），
        // 去重必须带上 weeks，否则会把不同周次的课合并成一条。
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

    /**
     * 教务课的稳定 id。
     *
     * 不用随机 UUID：每次同步都换 id 的话，课表里的手动改色、组件缓存、笔记关联
     * 全都会在下次同步后失效。这里用「学年|学期|课程号|星期|节次|周次」拼，
     * 只有这门课本身变了 id 才会变。
     */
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

    // ---------- 工具 ----------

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
            if (v is JsonPrimitive) return v.content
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

    internal fun parsePeriodSpans(s: String): List<Pair<Int, Int>> {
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
        val modBytes = Base64.decode(modulusB64, Base64.NO_WRAP)
        val expBytes = Base64.decode(exponentB64, Base64.NO_WRAP)
        val modulus = BigInteger(1, modBytes)
        val exponent = BigInteger(1, expBytes)
        val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pub)
        val enc = cipher.doFinal(pwd.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(enc, Base64.NO_WRAP)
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
