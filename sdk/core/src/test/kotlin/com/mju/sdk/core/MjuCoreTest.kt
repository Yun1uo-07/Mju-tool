package com.mju.sdk.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MjuCoreTest {

    @Test
    fun urlRulesEnforceCampusAllowlists() {
        assertTrue(MjuUrlRules.allowedJwglOnly("http://jwgl.mju.edu.cn/jwglxt/xtgl/index_initMenu.html"))
        assertTrue(MjuUrlRules.allowedJwglOnly("https://authserver.mju.edu.cn/authserver/login"))
        assertFalse(MjuUrlRules.allowedJwglOnly("http://authserver.mju.edu.cn/authserver/login"))
        assertFalse(MjuUrlRules.allowedJwglOnly("https://evil.example.com/jwglxt"))

        assertTrue(MjuUrlRules.allowedDoorPass("http://doorwx.mju.edu.cn/wx/myQRCode?isNotScan=true"))
        assertTrue(MjuUrlRules.allowedDoorPass("https://authserver.mju.edu.cn/authserver/login"))
        assertFalse(MjuUrlRules.allowedDoorPass("http://doorwx.mju.edu.cn@evil.com/wx"))
        assertFalse(MjuUrlRules.allowedDoorPass("javascript:alert(1)"))
    }

    @Test
    fun readResourceRespectsHardByteLimit() {
        val bytes = ByteArray(64) { it.toByte() }
        assertArrayEquals(bytes, bytes.inputStream().readResource(64))
        assertNull(bytes.inputStream().readResource(63))
    }
}
