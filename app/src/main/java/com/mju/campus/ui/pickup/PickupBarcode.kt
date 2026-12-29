package com.mju.campus.ui.pickup

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitArray
import com.google.zxing.oned.Code128Writer
import com.google.zxing.qrcode.QRCodeWriter
import com.mju.campus.data.pickup.PickupImages
import com.mju.campus.data.pickup.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 五大驿站/快递平台品牌主色 */
fun Platform.accentColor(): Color = when (this) {
    Platform.TAOBAO -> Color(0xFFFF6A00)
    Platform.PDD -> Color(0xFFE02E24)
    Platform.JD -> Color(0xFFD9261C)
    Platform.SF -> Color(0xFF1F2329)
    Platform.RYLL -> Color(0xFF5E5CE6)
}

fun Platform.shortName(): String = when (this) {
    Platform.TAOBAO -> "淘宝菜鸟"
    Platform.PDD -> "拼多多"
    Platform.JD -> "京东"
    Platform.SF -> "顺丰"
    Platform.RYLL -> "如意邻里"
}

/** 本地条码和二维码按内容与尺寸复用位图。远程图片由 PickupImages 负责。 */
object PickupCodeRenderer {

    private val codeCache = object : LruCache<String, Bitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun cachedCode(key: String): Bitmap? = codeCache.get(key)

    fun renderBarcode(content: String, width: Int = 1000, height: Int = 300): Bitmap? {
        val key = "BAR|$content|$width|$height"
        codeCache.get(key)?.let { return it }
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
            codeCache.put(key, bmp)
            bmp
        }.getOrNull()
    }

    fun renderQr(content: String, size: Int = 560): Bitmap? {
        val key = "QR|$content|$size"
        codeCache.get(key)?.let { return it }
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 2)
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
            val row = BitArray(size)
            val pixels = IntArray(size * size)
            var idx = 0
            for (y in 0 until size) {
                matrix.getRow(y, row)
                for (x in 0 until size) {
                    pixels[idx++] = if (row.get(x)) AndroidColor.BLACK else AndroidColor.WHITE
                }
            }
            bmp.setPixels(pixels, 0, size, 0, 0, size, size)
            codeCache.put(key, bmp)
            bmp
        }.getOrNull()
    }
}

@Composable
fun PickupBarcodeImage(
    content: String,
    modifier: Modifier = Modifier,
    width: Int = 1000,
    height: Int = 300,
    contentDescription: String? = "取件身份条码",
    contentScale: ContentScale = ContentScale.Fit
) {
    val key = "BAR|$content|$width|$height"
    var bmp by remember(key) { mutableStateOf(PickupCodeRenderer.cachedCode(key)) }
    var failed by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        if (bmp == null) {
            val rendered = withContext(Dispatchers.Default) {
                PickupCodeRenderer.renderBarcode(content, width, height)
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
fun PickupQrImage(
    content: String,
    modifier: Modifier = Modifier,
    size: Int = 560,
    contentDescription: String? = "二维码"
) {
    val key = "QR|$content|$size"
    var bmp by remember(key) { mutableStateOf(PickupCodeRenderer.cachedCode(key)) }
    var failed by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        if (bmp == null) {
            val rendered = withContext(Dispatchers.Default) {
                PickupCodeRenderer.renderQr(content, size)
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
            if (failed) {
                Text("二维码生成失败", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun RemoteUrlImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallback: @Composable () -> Unit = {}
) {
    var bmp by remember(url) { mutableStateOf(PickupImages.cached(url)) }
    var done by remember(url) { mutableStateOf(bmp != null) }

    LaunchedEffect(url) {
        if (bmp == null && url.isNotBlank()) {
            bmp = PickupImages.load(url)
            done = true
        }
    }

    val img = bmp?.asImageBitmap()
    if (img != null) {
        Image(
            bitmap = img,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            if (done) fallback()
        }
    }
}
