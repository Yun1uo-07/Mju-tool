package com.mju.sdk.core

import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 闽江校园 SDK 共享 HTTP 客户端工厂（纯 JVM）。
 *
 * - 全部子客户端共用底层连接池、Dispatcher 与每主机 300ms 限流保护；
 * - `jwgl(cookieJar)` 额外挂载校内域名拦截与 5MB 响应体积上限。
 */
object MjuHttp {

    private const val MIN_INTERVAL_MS = 300L
    private const val MAX_BODY_BYTES = 5L * 1024 * 1024

    private val lastCallAt = HashMap<String, Long>()

    fun isAllowedJwglUrl(url: String): Boolean = MjuUrlRules.allowedJwglOnly(url)

    private fun jwglSecurityInterceptor() = Interceptor { chain ->
        val req = chain.request()
        val urlStr = req.url.toString()
        if (!isAllowedJwglUrl(urlStr)) {
            throw IOException("拦截非教务/校内域名请求: ${req.url.host}")
        }
        val resp = chain.proceed(req)
        val location = resp.header("Location")
        if (!location.isNullOrBlank()) {
            val resolved = req.url.resolve(location)?.toString().orEmpty()
            if (resolved.isNotBlank() && !isAllowedJwglUrl(resolved)) {
                resp.close()
                throw IOException("拦截教务请求跳出校内域名: $resolved")
            }
        }
        val len = resp.body?.contentLength() ?: -1L
        if (len > MAX_BODY_BYTES) {
            resp.close()
            throw IOException("响应体积超过 5MB 上限")
        }
        resp
    }

    private fun throttle(minIntervalMs: Long = MIN_INTERVAL_MS) = Interceptor { chain ->
        val host = chain.request().url.host
        synchronized(lastCallAt) {
            val now = System.currentTimeMillis()
            val last = lastCallAt[host] ?: 0L
            val wait = minIntervalMs - (now - last)
            if (wait > 0) {
                runCatching { Thread.sleep(wait) }
            }
            lastCallAt[host] = System.currentTimeMillis()
        }
        chain.proceed(chain.request())
    }

    const val UA: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0 Safari/537.36"

    private val sharedBase: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(throttle())
            .build()
    }

    /** 教务专用（挂校内域名安全拦截与调用方传入的 CookieJar）。 */
    fun jwgl(cookieJar: CookieJar): OkHttpClient =
        sharedBase.newBuilder()
            .cookieJar(cookieJar)
            .addNetworkInterceptor(jwglSecurityInterceptor())
            .build()

    /** 学习通专用（全 HTTPS）。 */
    val chaoxing: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 图书馆预约专用（reserve.mju.edu.cn:7090）。 */
    val reserve: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 校园通行码专用（doorwx.mju.edu.cn）。 */
    val doorPass: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 校园充电桩只读查询专用。 */
    val charger: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 通用只读请求（公告、静态资源、自定义协议复用）。 */
    val plain: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** AI 解答专用（长读超时，独立于校内限流拦截器）。 */
    val ai: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}
