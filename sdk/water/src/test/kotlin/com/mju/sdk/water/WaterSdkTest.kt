package com.mju.sdk.water

import org.junit.Assert.assertEquals
import org.junit.Test

class WaterSdkTest {

    @Test
    fun normalizesPhoneAndParsesWalletLogs() {
        assertEquals("13800138000", WaterClient.normalizePhone("+86 138-0013-8000"))
        assertEquals("13800138000", WaterClient.normalizePhone("138 0013 8000"))
        val page = WaterClient.parseWalletLogsJson(
            """{"total":1,"data":[{"id":1,"type":"微信充值","money":"2.50","balance":"18.00","create_time":"2026-12-30 12:00:00"}]}""",
            fallbackPage = 1
        )
        assertEquals(1, page.logs.size)
        assertEquals("微信充值", page.logs.first().typeTitle)
    }
}
