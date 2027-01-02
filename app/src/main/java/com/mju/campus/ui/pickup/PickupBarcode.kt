package com.mju.campus.ui.pickup

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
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
import com.mju.campus.data.pickup.PickupImages
import com.mju.campus.data.pickup.model.Platform
import com.mju.design.components.BarcodeImage
import com.mju.design.components.CodeBitmapRenderer
import com.mju.design.components.QrCodeImage

/** 兼容既有取件弹窗调用，底层统一复用 [CodeBitmapRenderer]。 */
typealias PickupCodeRenderer = CodeBitmapRenderer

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

@Composable
fun PickupBarcodeImage(
    content: String,
    modifier: Modifier = Modifier,
    width: Int = 1000,
    height: Int = 300,
    contentDescription: String? = "取件身份条码",
    contentScale: ContentScale = ContentScale.Fit
) = BarcodeImage(
    content = content,
    modifier = modifier,
    width = width,
    height = height,
    contentDescription = contentDescription,
    contentScale = contentScale
)

@Composable
fun PickupQrImage(
    content: String,
    modifier: Modifier = Modifier,
    size: Int = 560,
    contentDescription: String? = "二维码"
) = QrCodeImage(
    content = content,
    modifier = modifier,
    size = size,
    contentDescription = contentDescription
)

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
