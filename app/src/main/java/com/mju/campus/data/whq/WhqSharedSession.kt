package com.mju.campus.data.whq

import com.mju.campus.BuildConfig

/**
 * 可选的「共享授权会话」。
 *
 * 电费接口只要求一个有效的微信 OAuth 会话，并不把房间和账号绑定。对于给同学
 * 用的场景，可以让管理员在构建 APK 时把一个只读的 PHPSESSID 写进
 * `local.properties` 的 `whq.sharedCookie`，所有用户安装后直接查询，不需要
 * 每个人抓包。此处只读取构建时注入的 BuildConfig，不把真实会话写进源码。
 */
object WhqSharedSession {
    val cookie: String
        get() = BuildConfig.WHQ_SHARED_COOKIE.trim()

    val configured: Boolean
        get() = cookie.isNotBlank()
}
