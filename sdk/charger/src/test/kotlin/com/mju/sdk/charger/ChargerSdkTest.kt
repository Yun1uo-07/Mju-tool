package com.mju.sdk.charger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargerSdkTest {

    @Test
    fun parsesLogicalCodeAndAlipayUrl() {
        assertEquals("G581405", ChargerCatalog.parseLogicalCode("https://www.washpayer.com/userLogin?l=G581405&chargeIndex=3"))
        assertEquals("G581405", ChargerCatalog.parseLogicalCode("581405"))
        assertTrue(ChargerCatalog.buildAlipaySchemeUrl("G581405", "2").startsWith("alipays://platformapi/startapp"))
    }
}
