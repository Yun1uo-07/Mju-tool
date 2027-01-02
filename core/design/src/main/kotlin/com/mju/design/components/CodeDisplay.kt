package com.mju.design.components

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitArray
import com.google.zxing.oned.Code128Writer
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 通用本地条码 / 二维码渲染缓存器（供驿站取件码、校园通行码等共用）。
 * 支持自定义前景色 / 背景色 / 静区边距并按内容尺寸复用位图。
 */
object CodeBitmapRenderer {

    private val cache = object : LruCache<String, Bitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun cached(key: String): Bitmap? = cache.get(key)

    fun renderBarcode(content: String, width: Int = 1000, height: Int = 300): Bitmap? {
        val key = "BAR|$content|$width|$height"
        cache.get(key)?.let { return it }
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 10)
            val matrix = Code128Writer().encode(content, BarcodeFormat.CODE_128, width, height, hints)
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            val row = BitArray(width)
            val pixels = IntArray(width * height)
            var idx = 0
            for (y in 0 until height) {
                matrix.getRow(y, row)
                for (x in 0 until width) {
                    pixels[idx++] = if (row.get(x)) AndroidColor.BLACK else AndroidColor.WHITE
                }
            }
            bmp.setPixels(pixels, 0, width, 0, 0, width, height)
            cache.put(key, bmp)
            bmp
        }.getOrNull()
    }

    fun renderQr(
        content: String,
        size: Int = 560,
        foregroundArgb: Int = AndroidColor.BLACK,
        backgroundArgb: Int = AndroidColor.WHITE,
        margin: Int = 2
    ): Bitmap? {
        val key = "QR|$content|$size|$foregroundArgb|$backgroundArgb|$margin"
        cache.get(key)?.let { return it }
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to margin)
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
            val config = if (foregroundArgb == AndroidColor.BLACK && backgroundArgb == AndroidColor.WHITE) {
                Bitmap.Config.RGB_565
            } else {
                Bitmap.Config.ARGB_8888
            }
            val bmp = Bitmap.createBitmap(size, size, config)
            val row = BitArray(size)
            val pixels = IntArray(size * size)
            var idx = 0
            for (y in 0 until size) {
                matrix.getRow(y, row)
                for (x in 0 until size) {
                    pixels[idx++] = if (row.get(x)) foregroundArgb else backgroundArgb
                }
            }
            bmp.setPixels(pixels, 0, size, 0, 0, size, size)
            cache.put(key, bmp)
            bmp
        }.getOrNull()
    }
}

@Composable
fun BarcodeImage(
    content: String,
    modifier: Modifier = Modifier,
    width: Int = 1000,
    height: Int = 300,
    contentDescription: String? = "条码",
    contentScale: ContentScale = ContentScale.Fit
) {
    val key = "BAR|$content|$width|$height"
    var bmp by remember(key) { mutableStateOf(CodeBitmapRenderer.cached(key)) }
    var failed by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        if (bmp == null) {
            val rendered = withContext(Dispatchers.Default) {
                CodeBitmapRenderer.renderBarcode(content, width, height)
            }
            if (rendered != null) bmp = rendered else failed = true
        }
    }

    val image = bmp?.asImageBitmap()
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (failed) {
                Text("条码渲染失败", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun QrCodeImage(
    content: String,
    modifier: Modifier = Modifier,
    size: Int = 560,
    foregroundArgb: Int = AndroidColor.BLACK,
    backgroundArgb: Int = AndroidColor.WHITE,
    margin: Int = 2,
    contentDescription: String? = "二维码",
    loadingPlaceholder: (@Composable () -> Unit)? = null
) {
    val key = "QR|$content|$size|$foregroundArgb|$backgroundArgb|$margin"
    var bmp by remember(key) { mutableStateOf(CodeBitmapRenderer.cached(key)) }
    var failed by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        if (bmp == null) {
            val rendered = withContext(Dispatchers.Default) {
                CodeBitmapRenderer.renderQr(content, size, foregroundArgb, backgroundArgb, margin)
            }
            if (rendered != null) bmp = rendered else failed = true
        }
    }

    val image = bmp?.asImageBitmap()
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            when {
                failed -> Text("二维码生成失败", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                loadingPlaceholder != null -> loadingPlaceholder()
            }
        }
    }
}

/** 亮码页通用屏幕亮度提升副作用：进入自动拉高亮度，退出恢复原亮度。 */
@Composable
fun ScreenBrightnessEffect(brightness: Float = 0.92f) {
    val context = LocalContext.current
    DisposableEffect(context, brightness) {
        val window = (context as? Activity)?.window
        val prev = window?.attributes?.screenBrightness
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = brightness
            window.attributes = lp
        }
        onDispose {
            if (window != null && prev != null) {
                val lp = window.attributes
                lp.screenBrightness = prev
                window.attributes = lp
            }
        }
    }
}
