package com.mju.sdk.passcode

import com.mju.sdk.cas.MjuCasClient

/**
 * 闽江学院校园通行码高层极简 SDK 入口（纯 JVM，同步阻塞，调用方放到 IO 线程即可）。
 *
 * 使用示例：
 * ```kotlin
 * val sdk = MjuPassCodeSdk()
 * val login = sdk.login("学号", "统一身份密码")
 * val qr = sdk.refreshQrcode(login.session)
 * ```
 */
class MjuPassCodeSdk(
    private val client: PassCodeClient = PassCodeClient(),
    private val casFactory: () -> MjuCasClient = { MjuCasClient() }
) {
    /** 使用统一身份认证账号密码一步拿到通行码会话、个人资料与实时动态码。 */
    fun login(username: String, password: String): PassCodeLoginResult {
        val ticket = casFactory().loginForServiceTicket(username, password, PassCodeClient.CAS_SERVICE_URL)
        return exchangeTicket(ticket)
    }

    /** 使用一次性 CAS `ticket=ST-...` 换取通行码会话、个人资料与实时动态码。 */
    fun exchangeTicket(ticket: String): PassCodeLoginResult {
        val exchanged = client.exchangeCasTicket(ticket)
        val info = runCatching {
            client.fetchUserInfo(exchanged.wxToken, exchanged.cookieHeader)
        }.getOrElse { e ->
            if (e is PassCodeAuthExpiredException) throw e
            exchanged.userInfo ?: throw e
        }
        val qr = client.fetchMyQrcode(exchanged.wxToken, exchanged.cookieHeader)
        val session = PassCodeSession(
            wxToken = exchanged.wxToken,
            cookieHeader = exchanged.cookieHeader,
            userInfo = info,
            savedAt = System.currentTimeMillis()
        )
        return PassCodeLoginResult(session = session, userInfo = info, qrContent = qr)
    }

    /** 使用已保存的会话拉取最新个人资料。 */
    fun refreshUserInfo(session: PassCodeSession): PassCodeUserInfo =
        client.fetchUserInfo(session.wxToken, session.cookieHeader)

    /** 使用已保存的会话刷新一次 15 秒动态通行码字符串。 */
    fun refreshQrcode(session: PassCodeSession): String =
        client.fetchMyQrcode(session.wxToken, session.cookieHeader)

    /** 下载个人证件照字节数组（硬上限 2MB）。 */
    fun downloadPortrait(session: PassCodeSession, photoPath: String): ByteArray? =
        client.downloadPortrait(photoPath, session.wxToken, session.cookieHeader)
}
