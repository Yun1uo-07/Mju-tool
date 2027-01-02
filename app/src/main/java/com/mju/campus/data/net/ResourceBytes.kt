package com.mju.campus.data.net

import com.mju.sdk.core.readResource as sdkReadResource
import java.io.InputStream

/** 已下沉至 `:sdk:core`，此处保留包内委派以兼容既有调用与测试。 */
internal fun InputStream.readResource(limit: Int): ByteArray? = sdkReadResource(limit)
