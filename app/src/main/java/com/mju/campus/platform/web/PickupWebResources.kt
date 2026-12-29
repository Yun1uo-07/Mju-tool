package com.mju.campus.platform.web

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import com.mju.campus.data.net.readResource
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 只为本地验证页面提供原有的官方静态资源，实际验证仍由用户在页面里完成。 */
internal class PickupWebResources(context: Context) {
    private val assets = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        assets.shouldInterceptRequest(url)?.let { return it }
        if (request.method != "GET" || url.scheme != "https" || url.userInfo != null ||
            url.port !in setOf(-1, 443) || url.host !in resourceHosts
        ) return null
        return try {
            val connection = URL(url.toString()).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.instanceFollowRedirects = false
                if (connection.responseCode !in 200..299) return null
                val bytes = connection.inputStream.use { it.readResource(2 * 1024 * 1024) } ?: return null
                WebResourceResponse(
                    connection.contentType?.substringBefore(';') ?: "text/javascript",
                    "utf-8",
                    ByteArrayInputStream(bytes)
                )
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        }
    }

    private companion object {
        val resourceHosts = setOf("gcaptcha4.geetest.com", "gstatic.geetest.com")
    }
}
