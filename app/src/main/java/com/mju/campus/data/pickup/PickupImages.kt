package com.mju.campus.data.pickup

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import com.mju.campus.data.net.readResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 取件缩略图专用缓存。请求无需也不会携带教务或快递平台的登录信息。 */
internal object PickupImages {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_EDGE = 2048
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount + key.length * 2
    }
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(16, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
    }

    fun cached(url: String): Bitmap? = cache.get(url)

    suspend fun load(url: String): Bitmap? = withContext(Dispatchers.IO) {
        cached(url)?.let { return@withContext it }
        val image = when {
            url.startsWith("data:") -> decodeBase64(url)
            url.isBlank() || url.length > 8192 -> null
            else -> download(url)
        }
        if (image != null && url.length <= 8192) cache.put(url, image)
        image
    }

    private fun download(url: String): Bitmap? = try {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body ?: return@use null
            if (body.contentLength() > MAX_BYTES) return@use null
            body.byteStream().readResource(MAX_BYTES)?.let(::decode)
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun decodeBase64(data: String): Bitmap? {
        if (data.length > MAX_BYTES * 3 / 2) return null
        val payload = if (data.startsWith("data:")) data.substringAfter("base64,", "") else data
        if (payload.isBlank()) return null
        return try {
            decode(Base64.decode(payload, Base64.DEFAULT))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        val longest = maxOf(options.outWidth, options.outHeight)
        while (longest / options.inSampleSize.coerceAtLeast(1) > MAX_EDGE) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
