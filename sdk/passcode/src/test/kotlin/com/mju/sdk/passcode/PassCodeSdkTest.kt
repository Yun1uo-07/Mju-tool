package com.mju.sdk.passcode

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PassCodeSdkTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun parsesUserInfoAndQrAndDetectsExpiry() {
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
        assertEquals("138****8000", info.maskedMobile)
        assertEquals("2026-09-01 至 2027-07-01", info.validityLabel)
        assertEquals("http://doorwx.mju.edu.cn/portrait/20260906/avatar.jpg", info.portraitUrl())

        val validNow = LocalDateTime.of(2026, 12, 30, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val expiredNow = LocalDateTime.of(2027, 8, 1, 12, 0).atZone(zone).toInstant().toEpochMilli()
        assertFalse(info.isExpired(validNow, zone))
        assertTrue(info.isExpired(expiredNow, zone))

        assertEquals("QR_123", client.parseQrCodePayload("""{"resultCode":"0","resultData":"QR_123"}"""))

        try {
            client.parseQrCodePayload("""{"resultCode":"-999","resultMsg":"未登录"}""")
            fail("Expected PassCodeAuthExpiredException")
        } catch (_: PassCodeAuthExpiredException) {
            // expected
        }
    }

    @Test
    fun exchangeCasTicketCarriesSetCookieAcross302Redirect() {
        var hop = 0
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                hop++
                if (hop == 1) {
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
                    assertTrue(cookie.contains("SESSION=sess-abc"))
                    assertTrue(cookie.contains("JSESSIONID=tok-xyz"))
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

        val exchanged = PassCodeClient(http = mockHttp).exchangeCasTicket("ST-MOCK-1")
        assertEquals(2, hop)
        assertEquals("tok-xyz", exchanged.wxToken)
        assertEquals("王五", exchanged.userInfo?.realName)
    }
}
