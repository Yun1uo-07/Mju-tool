package com.mju.campus.feature.passcode

import com.mju.campus.data.net.MjuLinks
import com.mju.campus.platform.web.PassCodePortal
import com.mju.sdk.cas.MjuCasClient
import com.mju.sdk.passcode.PassCodeApiException
import com.mju.sdk.passcode.PassCodeAuthExpiredException
import com.mju.sdk.passcode.PassCodeCasExchange
import com.mju.sdk.passcode.PassCodeClient
import com.mju.sdk.passcode.PassCodeSession
import com.mju.sdk.passcode.PassCodeUserInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId

class PassCodeFeatureTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun clientParsesUserInfoAndQrAndDetectsAuthExpiry() {
        val client = PassCodeClient()
        val userJson = """
            {
              "resultCode": "0",
              "resultData": {
                "realname": "张三",
                "schoolNo": "3230001001",
                "orgName": "计算机与大数据学院",
                "mobile": "13800138000",
                "photo": "/20260906/avatar.jpg",
                "accessTimeStart": "2026-09-01 00:00:00",
                "accessTimeEnd": "2027-07-01 23:59:59",
                "type": 2
              }
            }
        """.trimIndent()

        val info = client.parseUserInfoPayload(userJson, allowMissingData = false)!!
        assertEquals("张三", info.realName)
        assertEquals("3230001001", info.schoolNo)
        assertEquals("138****8000", info.maskedMobile)
        assertEquals("2026-09-01 至 2027-07-01", info.validityLabel)
        assertEquals("http://doorwx.mju.edu.cn/portrait/20260906/avatar.jpg", info.portraitUrl())

        val validNow = LocalDateTime.of(2026, 12, 30, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val expiredNow = LocalDateTime.of(2027, 8, 1, 12, 0).atZone(zone).toInstant().toEpochMilli()
        assertFalse(info.isExpired(validNow, zone))
        assertTrue(info.isExpired(expiredNow, zone))

        val qr = client.parseQrCodePayload("""{"resultCode":"0","resultData":"MJU_PASS_QR_9988"}""")
        assertEquals("MJU_PASS_QR_9988", qr)

        try {
            client.parseQrCodePayload("""{"errorType":"1","resultCode":"-999","resultMsg":"未登录"}""")
            fail("Expected PassCodeAuthExpiredException")
        } catch (_: PassCodeAuthExpiredException) {
            // expected
        }

        try {
            client.parseQrCodePayload("""{"resultCode":"500","resultMsg":"参数错误"}""")
            fail("Expected PassCodeApiException")
        } catch (_: PassCodeApiException) {
            // expected
        }
    }

    @Test
    fun doorPassUrlWhitelistAndTicketExtractionWork() {
        assertTrue(MjuLinks.allowedDoorPass("http://doorwx.mju.edu.cn/wx/myQRCode?isNotScan=true"))
        assertTrue(MjuLinks.allowedDoorPass("https://authserver.mju.edu.cn/authserver/login?service=http://doorwx.mju.edu.cn/wxCas/index"))
        assertFalse(MjuLinks.allowedDoorPass("https://evil.example.com/wx/myQRCode"))
        assertFalse(MjuLinks.allowedDoorPass("http://doorwx.mju.edu.cn@evil.com/wx/myQRCode"))
        assertFalse(MjuLinks.allowedDoorPass("javascript:alert(1)"))

        assertEquals(
            "ST-12345-abc",
            PassCodePortal.extractTicket("http://doorwx.mju.edu.cn/wxCas/index?ticket=ST-12345-abc")
        )
        assertNull(PassCodePortal.extractTicket("http://doorwx.mju.edu.cn/wx/myQRCode?isNotScan=true"))
    }

    @Test
    fun exchangeCasTicketCarriesSetCookieAcross302Redirect() {
        var hop = 0
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                hop++
                if (hop == 1) {
                    assertTrue(req.url.toString().contains("ticket=ST-MOCK-1"))
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "/api/wxCas/index")
                        .addHeader("Set-Cookie", "SESSION=sess-abc; Path=/; HttpOnly")
                        .addHeader("Set-Cookie", "JSESSIONID=tok-xyz; Path=/")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    val cookie = req.header("Cookie").orEmpty()
                    assertTrue("2nd hop must carry SESSION cookie: $cookie", cookie.contains("SESSION=sess-abc"))
                    assertTrue("2nd hop must carry JSESSIONID cookie: $cookie", cookie.contains("JSESSIONID=tok-xyz"))
                    assertEquals(PassCodeClient.BASIC_AUTH, req.header("Authorization"))
                    val body = """{"resultCode":"0","resultData":{"realname":"王五","schoolNo":"3230002002","orgName":"物电学院","accessTimeStart":"2026-09-01","accessTimeEnd":"2027-07-01","type":2}}"""
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("wx-token", "tok-xyz")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()

        val client = PassCodeClient(http = mockHttp)
        val exchanged = client.exchangeCasTicket("ST-MOCK-1")
        assertEquals(2, hop)
        assertEquals("tok-xyz", exchanged.wxToken)
        assertTrue(exchanged.cookieHeader.contains("SESSION=sess-abc"))
        assertTrue(exchanged.cookieHeader.contains("JSESSIONID=tok-xyz"))
        assertEquals("王五", exchanged.userInfo?.realName)
    }

    @Test
    fun featureSilentlyUsesSavedCasCredentialsAndRenewsExpiredSession(): Unit = runBlocking {
        val tempDir = Files.createTempDirectory("passcode-test").toFile()
        val store = FakePassCodeStore(
            portrait = File(tempDir, "portrait.jpg"),
            savedUser = "3230001001",
            savedPwd = "secret123"
        )
        var failFirstQr = false
        var casCalls = 0
        val sampleUser = PassCodeUserInfo(
            realName = "李四",
            schoolNo = "3230001001",
            orgName = "软件工程",
            accessTimeStart = "2026-09-01 00:00:00",
            accessTimeEnd = "2028-09-01 00:00:00",
            userType = 2,
            updatedAt = 1_000L
        )
        val gateway = object : PassCodeGateway {
            override fun requestCasTicket(username: String, password: String): String {
                casCalls++
                return "ST-TICKET-$casCalls"
            }

            override fun exchangeCasTicket(ticket: String): PassCodeCasExchange =
                PassCodeCasExchange("tok-$casCalls", "JSESSIONID=tok-$casCalls", sampleUser)

            override fun fetchUserInfo(wxToken: String, cookieHeader: String): PassCodeUserInfo = sampleUser

            override fun fetchMyQrcode(wxToken: String, cookieHeader: String): String {
                if (failFirstQr) {
                    failFirstQr = false
                    throw PassCodeAuthExpiredException()
                }
                return "QR-$wxToken"
            }

            override fun downloadPortrait(photoPath: String, wxToken: String, cookieHeader: String): ByteArray? = null
        }

        val feature = PassCodeFeature(
            store = store,
            gateway = gateway,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            nowProvider = { 2_000L }
        )

        // 首次进入无缓存，自动静默走 CAS 换票并拉码
        feature.ensureLoadedInternal(forceUserInfo = false, allowSilentCas = true)
        assertEquals(1, casCalls)
        assertEquals("QR-tok-1", feature.state.value.qrContent)
        assertTrue(feature.summary.value.ready)
        assertEquals("李四", feature.summary.value.realName)

        // 模拟会话过期，刷新动态码应自动静默续期一次
        failFirstQr = true
        feature.refreshQrInternal(manual = true)
        assertEquals(2, casCalls)
        assertEquals("QR-tok-2", feature.state.value.qrContent)
        assertFalse(feature.state.value.needAuth)

        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun featurePromptsWebAuthWhenCaptchaIsRequired(): Unit = runBlocking {
        val tempDir = Files.createTempDirectory("passcode-captcha").toFile()
        val store = FakePassCodeStore(
            portrait = File(tempDir, "portrait.jpg"),
            savedUser = "3230001001",
            savedPwd = "secret123"
        )
        val gateway = object : PassCodeGateway {
            override fun requestCasTicket(username: String, password: String): String {
                throw MjuCasClient.CasException(MjuCasClient.Reason.CAPTCHA_REQUIRED, "需要图形验证码")
            }

            override fun exchangeCasTicket(ticket: String): PassCodeCasExchange = error("unused")
            override fun fetchUserInfo(wxToken: String, cookieHeader: String): PassCodeUserInfo = error("unused")
            override fun fetchMyQrcode(wxToken: String, cookieHeader: String): String = error("unused")
            override fun downloadPortrait(photoPath: String, wxToken: String, cookieHeader: String): ByteArray? = null
        }

        val feature = PassCodeFeature(
            store = store,
            gateway = gateway,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        feature.ensureLoadedInternal(forceUserInfo = false, allowSilentCas = true)
        assertTrue(feature.state.value.needAuth)
        assertTrue(feature.state.value.preferWebAuth)
        tempDir.deleteRecursively()
        Unit
    }

    private class FakePassCodeStore(
        private val portrait: File,
        private val savedUser: String,
        private val savedPwd: String
    ) : PassCodeStore {
        private var session: PassCodeSession? = null

        override suspend fun loadSession(): PassCodeSession? = session
        override suspend fun saveSession(session: PassCodeSession) {
            this.session = session
        }

        override suspend fun clearSession() {
            session = null
            portrait.delete()
        }

        override suspend fun loadSavedCasCredentials(): Triple<String, String, Boolean> =
            Triple(savedUser, savedPwd, savedUser.isNotBlank() && savedPwd.isNotBlank())

        override fun portraitFile(): File = portrait
    }
}
