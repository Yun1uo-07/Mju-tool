package com.mju.sdk.cas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MjuCasClientTest {

    @Test
    fun rawRsaEncryptPadsToMultipleOfFourHexChars() {
        val cas = MjuCasClient()
        // 512-bit 模数，验证输出长度必为 4 的倍数且全小写十六进制
        val modulus = "b".repeat(128)
        val hex = cas.rawRsaEncrypt("pass123", modulus, "10001")
        assertTrue(hex.isNotBlank())
        assertEquals(0, hex.length % 4)
        assertTrue(hex.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun extractTicketAndOAuthCodeAndClassifyErrors() {
        val cas = MjuCasClient()
        assertEquals("ST-9988-xyz", cas.extractTicket("http://doorwx.mju.edu.cn/wxCas/index?ticket=ST-9988-xyz"))
        assertNull(cas.extractTicket("http://doorwx.mju.edu.cn/wxCas/index"))
        assertEquals("CODE-123", cas.extractOAuthCode("http://reserve.mju.edu.cn:7090/?code=CODE-123"))
        assertEquals(MjuCasClient.Reason.CAPTCHA_REQUIRED, cas.classify(200, "请输入验证码"))
        assertEquals(MjuCasClient.Reason.BAD_CREDENTIALS, cas.classify(200, "用户名或密码有误"))
        assertEquals(MjuCasClient.Reason.PROTOCOL_CHANGED, cas.classify(200, "登录页面闲置时间过长"))
    }
}
