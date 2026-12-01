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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 学习通签到客户端。
 *
 * 参考 [CofbroTeam/Doraemon](https://github.com/CofbroTeam/Doraemon) 的签到接口流程，
 * 适配本项目的 OkHttp + Cookie 架构。
 *
 * 主要接口：
 *  - 活动列表：`POST https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist`
 *  - 签到详情：`POST https://mobilelearn.chaoxing.com/v2/apis/sign/signDetail`
 *  - 普通签到：`GET  https://mobilelearn.chaoxing.com/pptSign/stuSignajax`
 *  - 签到码签到：同上，带 `signCode`
 *
 * 说明：普通签到 / 签到码签到不需要定位，可纯接口完成；
 * 定位签到、手势签到、拍照签到、扫码签到依赖设备能力或服务端校验，
 * 这里只做**状态查询 + 跳转到网页版**，不伪造结果。
 */
class SignClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    /**
     * 复用全局 client（连接池共享 + 每主机 300ms 节流）。
     *
     * 之前这里是 `private fun http() = OkHttpClient.Builder()...build()`——
     * 每次 fetch/doSign 都新建一个，连接和线程池用完就扔。
     */
    private val http: OkHttpClient get() = MjuHttp.chaoxing

    /** 拉取待签到活动列表。 */
    fun fetchSignTasks(cookie: String): List<SignTask> {
        val c = http
        val form = FormBody.Builder()
            .add("fid", "0")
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
        val resp = c.newCall(req).execute().use { it.body?.string().orEmpty() }
        val t = resp.trim()
        if (!t.startsWith("{")) error("学习通会话失效或未登录，请重新登录一次")
        return parseSignTasks(t)
    }

    /** 解析活动列表（便于单测）。 */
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
            val name = o.str("name", "title")
            val type = o.str("otherId", "signType", "sign_type")
            val (signType, label) = classify(type, name)
            out.add(
                SignTask(
                    id = activeId,
                    activeId = activeId,
                    courseId = o.str("courseId", "course_id"),
                    classId = o.str("classId", "clazzId", "class_id"),
                    courseName = o.str("courseName", "course_name"),
                    title = name,
                    teacher = o.str("teacherName", "createrName"),
                    state = o.int("status", "state"),
                    signType = signType,
                    signTypeLabel = label,
                    startTime = o.str("startTime", "start_time"),
                    endTime = o.str("endTime", "end_time"),
                    raw = o.toString()
                )
            )
        }
        return out.distinctBy { it.activeId }
    }

    /**
     * 普通签到 / 签到码签到。
     *
     * @param signCode 签到码（普通签到传空串）
     * @return true 表示服务端返回 success
     */
    fun doSign(
        cookie: String,
        activeId: String,
        courseId: String,
        classId: String,
        signCode: String = ""
    ): Boolean {
        val c = http
        val url = buildString {
            append("https://mobilelearn.chaoxing.com/pptSign/stuSignajax")
            append("?activeId=").append(activeId)
            append("&uid=&clientip=&useragent=&latitude=-1&longitude=-1&appType=15")
            append("&fid=0&name=")
            if (signCode.isNotBlank()) append("&signCode=").append(signCode)
            if (courseId.isNotBlank()) append("&courseId=").append(courseId)
            if (classId.isNotBlank()) append("&classId=").append(classId)
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Cookie", cookie)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "https://mobilelearn.chaoxing.com/page/active/list")
            .get()
            .build()
        val resp = c.newCall(req).execute().use { it.body?.string().orEmpty() }
        return resp.contains("success") || resp.contains("\"result\":1")
    }

    private fun classify(type: String, name: String): Pair<String, String> {
        val t = type.lowercase()
        return when {
            t.contains("2") && t.contains("location") -> "location" to "定位签到"
            t.contains("gesture") || name.contains("手势") -> "gesture" to "手势签到"
            t.contains("code") || name.contains("签到码") -> "code" to "签到码签到"
            t.contains("qr") || name.contains("扫码") -> "qr" to "扫码签到"
            t.contains("photo") || name.contains("拍照") -> "photo" to "拍照签到"
            name.contains("定位") -> "location" to "定位签到"
            else -> "normal" to "普通签到"
        }
    }

    private fun findActiveArray(o: JsonObject): JsonArray? {
        (o["data"] as? JsonArray)?.let { return it }
        (o["activeList"] as? JsonArray)?.let { return it }
        (o["data"] as? JsonObject)?.let { d ->
            (d["activeList"] as? JsonArray)?.let { return it }
            (d["list"] as? JsonArray)?.let { return it }
        }
        return o.values.firstOrNull { v ->
            v is JsonArray && (v.firstOrNull() as? JsonObject)?.let {
                it.containsKey("id") || it.containsKey("activeId") || it.containsKey("name")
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

    /** 把任意 JsonElement 转成紧凑字符串（调试用）。 */
    @Suppress("unused")
    private fun JsonElement.compact(): String = this.toString()
}
