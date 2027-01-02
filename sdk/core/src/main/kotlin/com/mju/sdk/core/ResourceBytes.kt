package com.mju.sdk.core

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 不依赖 Content-Length，对分块或解压后的二进制资源做硬字节上限读取。 */
fun InputStream.readResource(limit: Int): ByteArray? {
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
