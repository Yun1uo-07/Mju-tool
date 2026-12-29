package com.mju.campus.feature.pickup

import com.mju.campus.data.net.readResource
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class ResourceBytesTest {
    @Test fun decodesExactLimitIncludingMultipleChunks() {
        val data = ByteArray(16_384) { (it % 127).toByte() }
        assertArrayEquals(data, data.inputStream().readResource(data.size))
        assertNull(data.inputStream().readResource(data.size - 1))
        assertArrayEquals(byteArrayOf(), byteArrayOf().inputStream().readResource(5))
    }

    @Test fun doesNotTrustTheAdvertisedRemainingLength() {
        val input = object : ByteArrayInputStream(ByteArray(200)) {
            override fun available(): Int = 0
        }
        assertNull(input.readResource(128))
    }
}
