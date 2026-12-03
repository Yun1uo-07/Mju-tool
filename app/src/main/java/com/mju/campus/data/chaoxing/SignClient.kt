package com.mju.campus.data.chaoxing

import com.mju.campus.data.SignTask
import com.mju.campus.data.net.MjuHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.Request
import java.net.URLEncoder

/**
 * 学习通签到客户端。
 *
 * 两条数据源合并：
 *  1. `POST /v2/apis/active/student/activelist`（旧链路，只有状态，没有精确地址）；
 *  2. `GET  /ppt/activeAPI/courseactivelist`（新链路，带 `url` / `enc` / `nameOne`，
 *     能精确打开某一次签到，而不是跳到泛列表页）。
 *
 * 签到分流：
 *  - 普通 / 签到码 / 定位 → `pptSign/stuSignajax` 纯接口，`uid`、`fid`、经纬度都取真实值；
 *  - 扫码 → `newsign/studentSign?rcode=`（WebView 里打开，见 [qrSignUrl]）；
 *  - 手势 / 拍照 / 其他 → 直接开该活动的 `url`，WebView 补了相机与定位能力。
 */
class SignClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ua = ChaoxingSession.UA
    private val http get() = MjuHttp.chaoxing

    /** 拉取待签到活动列表（两路合并，按 activeId 去重，优先带 url 的那条）。 */
    fun fetchSignTasks(cookie: String): List<SignTask> {
        if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
        val legacy = runCatching { fetchFromActiveList(cookie) }.getOrDefault(emptyList())
        val precise = runCatching { fetchFromCourseActive(cookie) }.getOrDefault(emptyList())
        if (legacy.isEmpty() && precise.isEmpty()) {
            // 两路都空：把旧链路真正的错误抛出来，避免误报「没有签到」
            return fetchFromActiveList(cookie)
        }
        return merge(legacy, precise)
    }

    /** 旧链路：只用来兜底状态。 */
    private fun fetchFromActiveList(cookie: String): List<SignTask> {
        val form = FormBody.Builder()
            .add("fid", ChaoxingSession.fid(cookie).ifBlank { "0" })
            .add("time", System.currentTimeMillis().toString())
            .build()
        val req = Request.Builder()
            .url("https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist")
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://mobilelearn.chaoxing.com/page/active/list")
            .post(form)
            .build()
        val text = http.newCall(req).execute().use { it.body?.string().orEmpty() }.trim()
        if (!text.startsWith("{")) error("学习通会话失效或未登录，请重新登录一次")
        return parseSignTasks(text)
    }

    /**
     * 新链路：按课程维度拿签到活动，带 `url` 与 `enc`。
     * 只保留 `activeType == 2`（签到），其余是讨论/测验，不该混进签到面板。
     */
    private fun fetchFromCourseActive(cookie: String): List<SignTask> {
        val uid = ChaoxingSession.uid(cookie)
        if (uid.isBlank()) return emptyList()
        val req = Request.Builder()
            .url(
                "https://mobilelearn.chaoxing.com/ppt/activeAPI/courseactivelist" +
                    "?puid=$uid&status=1&page=1&pageSize=50"
            )
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://mobilelearn.chaoxing.com/page/active/list")
            .get()
            .build()
        val text = http.newCall(req).execute().use { it.body?.string().orEmpty() }.trim()
        if (!text.startsWith("{")) return emptyList()
        return parseCourseActive(text)
    }

    /** 解析 `courseactivelist`（便于单测）。 */
    internal fun parseCourseActive(text: String): List<SignTask> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val arr = findActiveArray(root) ?: return emptyList()
        val out = ArrayList<SignTask>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val activeType = o.str("activeType", "active_type")
            if (activeType.isNotBlank() && activeType != "2") continue
            val activeId = o.str("id", "activeId")
            if (activeId.isBlank()) continue
            val title = o.str("nameOne", "name", "title")
            val courseName = o.str("nameTwo", "courseName")
            val teacher = o.str("nameThree", "teacherName", "createrName")
            val otherId = o.str("otherId", "signType", "sign_type")
            val (signType, label) = classify(otherId, title)
            out.add(
                SignTask(
                    id = activeId,
                    activeId = activeId,
                    courseId = o.str("courseId", "course_id"),
                    classId = o.str("classId", "clazzId", "class_id"),
                    courseName = courseName,
                    title = title,
                    teacher = teacher,
                    state = normalizeStateFromText(o.str("signStatus", "statusText", "status")),
                    signType = signType,
                    signTypeLabel = label,
                    startTime = o.str("startTime", "start_time"),
                    endTime = o.str("endTime", "end_time"),
                    url = o.str("url"),
                    enc = o.str("enc"),
                    activeType = activeType,
                    raw = o.toString()
                )
            )
        }
        return out.distinctBy { it.activeId }
    }

    /** 解析活动列表 JSON（便于单测）。 */
    fun parseSignTasks(text: String): List<SignTask> {
        if (text.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(text.trim()).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = findActiveArray(root) ?: return emptyList()
        val out = ArrayList<SignTask>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val activeId = o.str("id", "activeId", "active_id")
            if (activeId.isBlank()) continue
            val name = o.str("nameOne", "name", "title")
            val type = o.str("otherId", "signType", "sign_type")
            val (signType, label) = classify(type, name)
            out.add(
                SignTask(
                    id = activeId,
                    activeId = activeId,
                    courseId = o.str("courseId", "course_id"),
                    classId = o.str("classId", "clazzId", "class_id"),
                    courseName = o.str("nameTwo", "courseName", "course_name"),
                    title = name,
                    teacher = o.str("nameThree", "teacherName", "createrName"),
                    state = normalizeState(o.int("status", "state"), o.str("status")),
                    signType = signType,
                    signTypeLabel = label,
                    startTime = o.str("startTime", "start_time"),
                    endTime = o.str("endTime", "end_time"),
                    url = o.str("url"),
                    enc = o.str("enc"),
                    activeType = o.str("activeType"),
                    raw = o.toString()
                )
            )
        }
        return out.distinctBy { it.activeId }
    }

    /**
     * 合并两路结果：以 `courseactivelist` 为主（有 url/enc），
     * 旧链路里独有的活动补进来，状态取两者较新的（已签到优先）。
     */
    internal fun merge(legacy: List<SignTask>, precise: List<SignTask>): List<SignTask> {
        val byId = LinkedHashMap<String, SignTask>()
        for (t in precise) byId[t.activeId] = t
        for (t in legacy) {
            val cur = byId[t.activeId]
            byId[t.activeId] = if (cur == null) {
                t
            } else {
                cur.copy(
                    state = if (cur.state == 1 || t.state == 1) 1 else maxOf(cur.state, t.state),
                    courseId = cur.courseId.ifBlank { t.courseId },
                    classId = cur.classId.ifBlank { t.classId },
                    courseName = cur.courseName.ifBlank { t.courseName },
                    teacher = cur.teacher.ifBlank { t.teacher },
                    signType = if (cur.signType == "normal" && t.signType != "normal") t.signType else cur.signType,
                    signTypeLabel = if (cur.signType == "normal" && t.signType != "normal") t.signTypeLabel else cur.signTypeLabel
                )
            }
        }
        return byId.values.sortedWith(compareBy({ it.state != 0 }, { it.startTime }))
    }

    /**
     * 普通 / 签到码 / 定位签到。
     *
     * @param latitude  定位签到传真实纬度；普通签到传 null（服务端要 `-1`）
     * @param longitude 同上
     * @param address   定位签到可带地址名，部分学校校验
     */
    fun doSign(
        cookie: String,
        activeId: String,
        courseId: String,
        classId: String,
        signCode: String = "",
        latitude: Double? = null,
        longitude: Double? = null,
        address: String = "",
        enc: String = ""
    ): Boolean {
        if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
        val uid = ChaoxingSession.uid(cookie)
        val fid = ChaoxingSession.fid(cookie).ifBlank { "0" }
        val lat = latitude?.toString() ?: "-1"
        val lng = longitude?.toString() ?: "-1"
        val url = buildString {
            append("https://mobilelearn.chaoxing.com/pptSign/stuSignajax")
            append("?activeId=").append(activeId)
            append("&uid=").append(uid)
            append("&clientip=&useragent=&appType=15")
            append("&latitude=").append(lat)
            append("&longitude=").append(lng)
            if (address.isNotBlank()) append("&address=").append(URLEncoder.encode(address, "UTF-8"))
            append("&fid=").append(fid)
            append("&name=")
            if (signCode.isNotBlank()) append("&signCode=").append(URLEncoder.encode(signCode, "UTF-8"))
            if (courseId.isNotBlank()) append("&courseId=").append(courseId)
            if (classId.isNotBlank()) append("&classId=").append(classId)
            if (enc.isNotBlank()) append("&enc=").append(URLEncoder.encode(enc, "UTF-8"))
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://mobilelearn.chaoxing.com/page/active/list")
            .get()
            .build()
        val resp = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        return resp.contains("success") || resp.contains("\"result\":1") || resp.contains("签到成功")
    }

    /**
     * 扫码签到的提交地址。
     *
     * 扫码得到的文本可能是 `SIGNIN:xxxx`、纯 `xxxx` 或一个整 URL，
     * 三种都归一化成 `rcode`，再拼 `studentSign`，在 WebView 里带着会话打开即可。
     */
    fun qrSignUrl(cookie: String, scanned: String): String {
        val raw = scanned.trim()
        val rcode = when {
            raw.contains("rcode=") -> raw.substringAfter("rcode=").substringBefore('&')
            raw.startsWith("SIGNIN:", ignoreCase = true) -> raw.substring(7)
            raw.contains("/") -> raw
            else -> raw
        }
        val uid = ChaoxingSession.uid(cookie)
        val encoded = URLEncoder.encode(rcode, "UTF-8")
        return "https://mobilelearn.chaoxing.com/newsign/studentSign?rcode=$encoded&uid=$uid"
    }

    /**
     * 旧链路 `activelist` 的状态归一：这里的 `status` 就是签到状态（1=已签）。
     * 文字兜一层，兼容只给文案的返回。
     */
    private fun normalizeState(num: Int, text: String): Int = when {
        num == 1 -> 1
        num == 2 -> 2
        text.contains("已签") -> 1
        text.contains("过期") || text.contains("结束") -> 2
        else -> 0
    }

    /**
     * `courseactivelist` 的 `status` 是**活动状态**（1=进行中），不是签到状态。
     * 这里只认文案，避免把「正在进行」误标成「已签到」。
     */
    private fun normalizeStateFromText(text: String): Int = when {
        text.contains("已签") || text.contains("success") -> 1
        text.contains("过期") || text.contains("结束") -> 2
        else -> 0
    }

    private fun classify(type: String, name: String): Pair<String, String> {
        val t = type.lowercase()
        // 文案优先：签到码 / 手势 / 定位 / 扫码 / 拍照 这五个词在活动名里最可靠
        if (name.contains("签到码") || name.contains("签到口令")) return "code" to "签到码签到"
        if (name.contains("手势")) return "gesture" to "手势签到"
        if (name.contains("二维码") || name.contains("扫码")) return "qr" to "扫码签到"
        if (name.contains("拍照") || name.contains("人脸")) return "photo" to "拍照签到"
        if (name.contains("位置") || name.contains("定位")) return "location" to "定位签到"
        // 其次看 otherId / signType 的数字口径
        return when (t) {
            "1" -> "gesture" to "手势签到"
            "2" -> "location" to "定位签到"
            "3" -> "code" to "签到码签到"
            "4" -> "qr" to "扫码签到"
            "5" -> "photo" to "拍照签到"
            else -> "normal" to "普通签到"
        }
    }

    private fun findActiveArray(o: JsonObject): JsonArray? {
        (o["data"] as? JsonArray)?.let { return it }
        (o["activeList"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { d ->
            (d["activeList"] as? JsonArray)?.let { return it }
            (d["list"] as? JsonArray)?.let { return it }
            (d["data"] as? JsonArray)?.let { return it }
        }
        return o.values.firstOrNull { v ->
            v is JsonArray && (v.firstOrNull() as? JsonObject)?.let {
                it.containsKey("id") || it.containsKey("activeId") || it.containsKey("nameOne")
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

    @Suppress("unused")
    private fun JsonElement.compact(): String = this.toString()
}
