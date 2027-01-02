package com.mju.sdk.laundry

import org.junit.Assert.assertEquals
import org.junit.Test

class LaundrySdkTest {

    @Test
    fun extractsReadOnlyUserIdFromJsonOrRawText() {
        val uuid = "12345678-1234-1234-1234-123456789abc"
        assertEquals(uuid, LeshuangClient.parseRemoteReadOnlyUserId("""{"readOnlyUserId":"$uuid"}"""))
        assertEquals(uuid, LeshuangClient.parseRemoteReadOnlyUserId("userId=$uuid"))
    }
}
