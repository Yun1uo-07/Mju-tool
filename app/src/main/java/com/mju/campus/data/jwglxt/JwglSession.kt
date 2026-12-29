package com.mju.campus.data.jwglxt

import com.mju.campus.data.net.MjuHttp
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 正方教务会话工具。
 *
 * 关键修复：以前每次都只把 Cookie 字符串塞进 `Cookie` 请求头，
 * **完全忽略服务端返回的 `Set-Cookie`**。正方在每次请求里都会刷新
 * `JSESSIONID` / `route` 等会话 Cookie，丢掉这些更新后，
 * 后续的 `doType=query` 就会被认为是「未访问过该页面」而返回 HTML 错误页，
 * 表现就是「必须先点进课表 / 空闲教室页面，接口才肯返回数据」。
 *
 * 这里用一个带初始 Cookie 的 [CookieJar]：首次请求带上全部 Cookie，
 * 之后自动接收并保存服务端下发的新 Cookie，后续请求自动使用最新会话。
 */
internal class SeededCookieJar(seed: String, private val host: String) : CookieJar {

    private val store = LinkedHashMap<String, Cookie>()

    init {
        for (part in seed.split(";")) {
            val s = part.trim()
            if (s.isEmpty()) continue
            val i = s.indexOf('=')
            if (i <= 0) continue
            val name = s.substring(0, i).trim()
            val value = s.substring(i + 1).trim()
            if (name.isEmpty()) continue
            val c = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(host)
                    .path("/")
                    .build()
            }.getOrNull()
            if (c != null) store[name] = c
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            if (c.value.equals("deleteMe", ignoreCase = true) || c.expiresAt <= System.currentTimeMillis()) {
                store.remove(c.name)
            } else {
                store[c.name] = c
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        store.values.filter { it.matches(url) }.ifEmpty { store.values.toList() }

    /** 当前完整 Cookie 串，便于回写持久化。 */
    fun header(): String = store.values.joinToString("; ") { "${it.name}=${it.value}" }
}

internal object JwglSession {

    const val UA = MjuHttp.UA

    fun client(cookie: String, host: String = "jwgl.mju.edu.cn"): Pair<OkHttpClient, SeededCookieJar> {
        val jar = SeededCookieJar(cookie, host)
        // 复用全局 client（连接池/线程池共享 + 每主机 300ms 节流），
        // 只挂上本次会话自己的 CookieJar —— 会话之间不能互相污染。
        val c = MjuHttp.jwgl(jar)
        return c to jar
    }

    /**
     * 加载 HTML 页面。
     *
     * 注意：这里**不能**带 `X-Requested-With: XMLHttpRequest`。
     * 正方会据此判断为 AJAX 请求并返回片段或错误页，
     * 导致页面对应的会话状态没被建立，后续查询接口直接失败。
     */
    fun getPage(c: OkHttpClient, url: String, referer: String? = null): String {
        val b = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Upgrade-Insecure-Requests", "1")
        if (referer != null) b.header("Referer", referer)
        return c.newCall(b.get().build()).execute().use { it.body?.string().orEmpty() }
    }

    /** 发送表单 POST（AJAX）。 */
    fun postForm(
        c: OkHttpClient,
        url: String,
        referer: String,
        form: String,
        origin: String? = null,
        strict: Boolean = false
    ): String {
        val rb = form.toRequestBody("application/x-www-form-urlencoded;charset=UTF-8".toMediaType())
        val b = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
        if (origin != null) b.header("Origin", origin)
        return c.newCall(b.post(rb).build()).execute().use { response ->
            if (strict && !response.isSuccessful) {
                when (response.code) {
                    401 -> throw AcademicQueryException.SignedOut()
                    403 -> throw AcademicQueryException.Denied()
                    else -> error("教务查询失败（HTTP ${response.code}）")
                }
            }
            response.body?.string().orEmpty()
        }
    }

    fun getJson(c: OkHttpClient, url: String, referer: String): String {
        val b = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
        return c.newCall(b.get().build()).execute().use { it.body?.string().orEmpty() }
    }

    fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    /** 判断服务端是否把请求重回到了统一身份认证 / 正方登录页（说明会话未就绪或已过期）。 */
    fun isLoginHtml(body: String): Boolean {
        if (body.isBlank()) return false
        val t = body.trimStart()
        if (t.startsWith("{") || t.startsWith("[")) return false
        return t.contains("authserver/login") ||
            t.contains("login_slogin") ||
            t.contains("统一身份认证")
    }
}
