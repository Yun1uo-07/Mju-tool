package com.mju.campus.data.net

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * 全局 HTTP 客户端。
 *
 * ## 为什么要有这个对象
 *
 * 之前代码里散着 6 处 `OkHttpClient.Builder()`：`SignClient` 每次调用都 new 一个，
 * `JwglxtClient` 里有 3 处，`JwglSession` 有 1 处。每个 client 都有自己的连接池、
 * Dispatcher 和线程池 —— 用完就扔意味着**连接不复用、DNS 不复用、线程反复创建**。
 *
 * ## 限流拦截器
 *
 * 学校服务器不是给我们压测用的。`syncSignTasks` 手动连点就能打出一串请求，
 * 一旦被按请求特征识别，这类第三方客户端是第一个被点名的。所以在网络层
 * 从架构上兜住"同一主机最小间隔"，而不是靠每个调用点自觉。
 *
 * 300ms 是照 ZZUPocket 的口径定的：正常交互完全感知不到，
 * 但能挡住"手滑连点"和"循环里忘了 sleep"这两种最常见的失控。
 */
object MjuHttp {

    /** 同一主机的两次请求最小间隔 */
    private const val MIN_INTERVAL_MS = 300L
    private const val MAX_BODY_BYTES = 5L * 1024 * 1024

    private val lastCallAt = HashMap<String, Long>()

    internal fun isAllowedJwglUrl(url: String): Boolean = MjuLinks.allowedJwglOnly(url)

    private fun jwglSecurityInterceptor() = Interceptor { chain ->
        val req = chain.request()
        val urlStr = req.url.toString()
        if (!isAllowedJwglUrl(urlStr)) {
            throw java.io.IOException("拦截非教务/校内域名请求: ${req.url.host}")
        }
        val resp = chain.proceed(req)
        val location = resp.header("Location")
        if (!location.isNullOrBlank()) {
            val resolved = req.url.resolve(location)?.toString().orEmpty()
            if (resolved.isNotBlank() && !isAllowedJwglUrl(resolved)) {
                resp.close()
                throw java.io.IOException("拦截教务请求跳出校内域名: $resolved")
            }
        }
        val len = resp.body?.contentLength() ?: -1L
        if (len > MAX_BODY_BYTES) {
            resp.close()
            throw java.io.IOException("响应体积超过 5MB 上限")
        }
        resp
    }

    /**
     * 每主机节流。
     *
     * 用 `synchronized` 而不是 `ConcurrentHashMap` 的原子操作：
     * 要保证"睡够 + 记时间"是一个整体，否则两个线程可能同时判定"还差 100ms"然后一起睡。
     */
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

    /**
     * 默认 UA。
     *
     * 正方和超星都会看 UA：给个明显的非浏览器串，有些接口直接返回错误页。
     * 这里统一成桌面 Chrome，各 client 不用再各自拼。
     */
    const val UA: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0 Safari/537.36"

    /**
     * 共享底层连接池与 Dispatcher：OkHttp 的 `newBuilder()` 会复用同一个连接池与线程池，
     * 避免每次调用 `jwgl()` 都新建一整套线程与 Socket 池。
     */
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

    /**
     * 教务专用（jwgl 只有 http，需要允许明文——由 network_security_config 白名单兜住）。
     *
     * 教务的会话是 Cookie 驱动的，调用方传入独立的 CookieJar，共享底层连接池与节流。
     */
    fun jwgl(cookieJar: okhttp3.CookieJar): OkHttpClient =
        sharedBase.newBuilder()
            .cookieJar(cookieJar)
            .addNetworkInterceptor(jwglSecurityInterceptor())
            .build()

    /** 学习通专用（全 https） */
    val chaoxing: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 图书馆预约专用（reserve.mju.edu.cn:7090，共享连接池与 300ms 节流） */
    val reserve: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 校园充电桩只读查询专用（www.washpayer.com，共享连接池与 300ms 节流） */
    val charger: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** 通用只读请求（公告、静态资源） */
    val plain: OkHttpClient by lazy { sharedBase.newBuilder().build() }

    /** AI 解答专用（长读超时以适配深度思考模型，独立于校内限流拦截器） */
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
