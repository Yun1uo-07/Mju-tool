package com.mju.campus.data.chaoxing

/**
 * 学习通会话解析。
 *
 * 为什么单独抽出来：`uid` / `fid` 是所有签到接口的必填项，之前 [SignClient] 里
 * 写死成 `uid=&fid=0`，服务端会当匿名请求处理，普通签到也可能返回失败。
 * 这两个值就在 WebView 登录后拿到的 Cookie 里（`_uid` / `_d` / `fid`），
 * 解析出来一路带下去即可，不需要再登录一次。
 */
object ChaoxingSession {

    const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    /** Cookie 串里取某个键；没有返回空串。 */
    fun value(cookie: String, vararg keys: String): String {
        if (cookie.isBlank()) return ""
        val wanted = keys.map { it.lowercase() }.toSet()
        for (part in cookie.split(";")) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val k = part.substring(0, idx).trim().lowercase()
            if (k in wanted) {
                val v = part.substring(idx + 1).trim()
                if (v.isNotBlank() && v != "null") return v
            }
        }
        return ""
    }

    /** 用户 id。学习通网页端是 `_uid`，App 端是 `UID`，两个都认。 */
    fun uid(cookie: String): String = value(cookie, "_uid", "uid", "userid")

    /** 学校 fid。移动端 Cookie 里是 `_d`，部分账号只有 `fid`。 */
    fun fid(cookie: String): String = value(cookie, "fid", "_d")

    /**
     * 拼签到接口公共参数。
     *
     * `fid=0` 在老版本能用，但定位签到会做学校校验，所以能解析到真实 fid 就带真实值。
     */
    fun commonQuery(cookie: String): String {
        val uid = uid(cookie)
        val fid = fid(cookie)
        return buildString {
            append("&uid=").append(uid)
            append("&fid=").append(fid.ifBlank { "0" })
        }
    }
}
