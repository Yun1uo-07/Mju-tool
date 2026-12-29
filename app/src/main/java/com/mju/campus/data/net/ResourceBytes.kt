package com.mju.campus.data.net

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 不依赖 Content-Length，分块和解压后的资源同样受限。 */
internal fun InputStream.readResource(limit: Int): ByteArray? {
    require(limit > 0)
    val output = ByteArrayOutputStream(minOf(DEFAULT_BUFFER_SIZE, limit))
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        if (count > limit - output.size()) return null
        output.write(buffer, 0, count)
    }
}
