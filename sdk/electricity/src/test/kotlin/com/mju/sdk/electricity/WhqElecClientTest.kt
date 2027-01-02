package com.mju.sdk.electricity

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class WhqElecClientTest {

    @Test
    fun parsesBalanceAndDailyUsage() {
        val reading = WhqElecClient.parseBalanceJson(
            """{"sucess":true,"elec":"剩余电量 42.58 度"}""",
            "1区/1区1/101"
        )
        assertEquals(42.58, reading.balance, 0.001)

        val days = WhqElecClient.parseDaysJson(
            """{"code":0,"list":[{"elecdate":"2026-12-29","useelec":"3.20"},{"elecdate":"2026-12-30","useelec":"2.85"}]}"""
        )
        assertEquals(2, days.size)
        assertEquals("2026-12-29", days[0].date)
        assertEquals(3.20, days[0].kwh, 0.001)

        try {
            WhqElecClient.parseBalanceJson("""{"sucess":false,"msg":"房间不存在"}""", "1区/1区1/999")
            fail("Expected IOException")
        } catch (e: IOException) {
            assertEquals("房间不存在", e.message)
        }
    }
}
