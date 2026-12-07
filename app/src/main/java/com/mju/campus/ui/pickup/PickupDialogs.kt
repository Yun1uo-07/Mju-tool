package com.mju.campus.ui.pickup

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mju.campus.data.pickup.PickupLoginUiState
import com.mju.campus.data.pickup.api.AppLog
import com.mju.campus.data.pickup.model.CodeType
import com.mju.campus.data.pickup.model.Credential
import com.mju.campus.data.pickup.model.ExpressDetail
import com.mju.campus.data.pickup.model.ExpressItem
import com.mju.campus.data.pickup.model.ExpressStatus
import com.mju.campus.data.pickup.model.IdentityCode
import com.mju.campus.data.pickup.taobao.TbAccountOption
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全屏高亮亮码弹窗（方便驿站高拍仪/扫码枪识别） */
@Composable
fun PickupFullscreenCodeDialog(
    code: IdentityCode,
    remainingSec: Long?,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
                .clickable { onDismiss() }
                .padding(horizontal = 20.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(code.platform.accentColor())
                    )
                    Text(
                        "${code.platform.shortName()} 身份码",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF16181D)
                    )
                    if (remainingSec != null) {
                        Text(
                            "${remainingSec}s 后自动刷新",
                            fontSize = 12.sp,
                            color = Color(0xFF60646C)
                        )
                    }
                }

                when (code.type) {
                    CodeType.BARCODE -> {
                        PickupBarcodeImage(
                            content = code.content,
                            width = 1600,
                            height = 520,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(168.dp)
                        )
                    }
                    CodeType.QR -> {
                        PickupQrImage(
                            content = code.content,
                            size = 640,
                            modifier = Modifier.size(260.dp)
                        )
                    }
                    CodeType.IMAGE_URL -> {
                        RemoteUrlImage(
                            url = code.content,
                            contentDescription = "身份码图片",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                        )
                    }
                }

                if (code.type != CodeType.IMAGE_URL) {
                    Text(
                        code.content.chunked(4).joinToString(" "),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF16181D),
                        textAlign = TextAlign.Center
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    TextButton(onClick = onRefresh) {
                        Text("立即刷新", color = LiquidColors.Blue, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("轻触任意处退出", color = Color(0xFF60646C))
                    }
                }
            }
        }
    }
}

/** 拼多多扫码登录 + 二次验证（短信 / 原生知识题）底部弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickupPddQrSheet(
    state: PickupLoginUiState,
    onVerifySms: (String) -> Unit,
    onAnswerQuiz: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var smsCode by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("拼多多 · 扫码登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
            }

            if (!state.pddQrHint.isNullOrBlank()) {
                Text(
                    state.pddQrHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(14.dp))

            if (!state.pddSmsVerifySent && state.pddQuiz == null) {
                val qrContent = state.pddQrContent
                if (qrContent != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp)
                    ) {
                        PickupQrImage(content = qrContent, size = 560, modifier = Modifier.size(220.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    GlassButton(
                        text = "保存二维码到相册",
                        icon = Icons.Outlined.Download,
                        primary = true,
                        onClick = {
                            scope.launch {
                                val bmp = withContext(Dispatchers.Default) {
                                    PickupCodeRenderer.renderQr(qrContent, 560)
                                }
                                val ok = bmp != null && saveQrToGallery(context, bmp)
                                Toast.makeText(
                                    context,
                                    if (ok) "已保存到相册，请打开拼多多 App 扫一扫 → 相册选择确认"
                                    else "保存失败，请直接截图扫码",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(8.dp))
                    Text("正在生成登录二维码…", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (state.pddSmsVerifySent) {
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = smsCode,
                    onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                    label = "短信验证码",
                    keyboardType = KeyboardType.NumberPassword,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = if (state.busy) "验证中…" else "验证并登录",
                    primary = true,
                    enabled = smsCode.isNotBlank() && !state.busy,
                    onClick = { onVerifySms(smsCode) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            state.pddQuiz?.let { q ->
                val multi = q.correctAnswerCnt > 1
                var single by remember(q.questionId) { mutableStateOf<String?>(null) }
                var multiSet by remember(q.questionId) { mutableStateOf(setOf<String>()) }
                Spacer(Modifier.height(8.dp))
                Text(
                    q.desc.ifBlank { "请选择正确答案" } + if (multi) "（需选 ${q.correctAnswerCnt} 项）" else "（单选）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!state.pddQuizMsg.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        state.pddQuizMsg,
                        color = LiquidColors.Red,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                val selected = if (multi) multiSet.toList() else listOfNotNull(single)
                val canSubmit = selected.isNotEmpty() && (!multi || selected.size == q.correctAnswerCnt) && !state.busy
                val allImages = q.options.values.all { it.startsWith("http") }

                if (allImages) {
                    val rows = q.options.entries.chunked(3)
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (key, url) ->
                                val checked = if (multi) key in multiSet else single == key
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (checked) 2.dp else 1.dp,
                                            color = if (checked) LiquidColors.Blue else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            if (multi) {
                                                multiSet = if (key in multiSet) multiSet - key
                                                else if (multiSet.size < q.correctAnswerCnt) multiSet + key else multiSet
                                            } else single = key
                                        }
                                ) {
                                    RemoteUrlImage(
                                        url = url,
                                        contentDescription = "选项",
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                        contentScale = ContentScale.Crop
                                    )
                                    if (checked) {
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(LiquidColors.Blue),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                } else {
                    q.options.forEach { (key, text) ->
                        val checked = if (multi) key in multiSet else single == key
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (multi) {
                                        multiSet = if (key in multiSet) multiSet - key
                                        else if (multiSet.size < q.correctAnswerCnt) multiSet + key else multiSet
                                    } else single = key
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp)
                        ) {
                            if (multi) Checkbox(checked = checked, onCheckedChange = null)
                            else RadioButton(selected = checked, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            if (text.startsWith("http")) {
                                RemoteUrlImage(
                                    url = text,
                                    contentDescription = "选项",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().height(92.dp)
                                )
                            } else {
                                Text(text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = if (state.busy) "提交中…" else if (multi) "提交答案（${selected.size}/${q.correctAnswerCnt}）" else "提交答案",
                    primary = true,
                    enabled = canSubmit,
                    onClick = { onAnswerQuiz(selected) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** 拼多多 WebView 二次验证兜底弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PickupPddVerifyWebSheet(
    verifyUrl: String,
    checkSuccess: (Map<String, String>) -> Credential?,
    onCredential: (Credential) -> Unit,
    onManualFinish: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var done by remember { mutableStateOf(false) }
    var wv by remember { mutableStateOf<WebView?>(null) }
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    DisposableEffect(Unit) { onDispose { scope.cancel() } }

    fun deliver(cred: Credential) {
        if (done) return
        done = true
        onCredential(cred)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("拼多多 · 安全验证", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row {
                    IconButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(verifyUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) {
                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = "系统浏览器打开")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭")
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassTextButton(
                    text = "外置确认",
                    onClick = {
                        wv?.evaluateJavascript(
                            "(function(){var b=document.querySelector('.btn-submit')||document.querySelector('[class*=\"submit\" i]');if(b)b.click();})()",
                            null
                        )
                    }
                )
                GlassTextButton(text = "已通过验证？点此收尾登录", onClick = onManualFinish)
            }
            Spacer(Modifier.height(6.dp))
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(480.dp).clip(RoundedCornerShape(14.dp)),
                factory = { ctx ->
                    val cm = CookieManager.getInstance()
                    cm.removeAllCookies(null)
                    cm.flush()
                    val webView = WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString =
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        setLayerType(View.LAYER_TYPE_SOFTWARE, null)

                        fun readCookies(): Map<String, String> =
                            cm.getCookie(verifyUrl)?.split("; ")?.mapNotNull { pair ->
                                val eq = pair.indexOf('=')
                                if (eq > 0) pair.substring(0, eq) to pair.substring(eq + 1) else null
                            }?.toMap().orEmpty()

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val s = request.url.scheme
                                return s != "http" && s != "https"
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                checkSuccess(readCookies())?.let(::deliver)
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(msg: ConsoleMessage): Boolean = true
                        }
                        loadUrl(verifyUrl)
                    }
                    scope.launch {
                        while (isActive && !done) {
                            delay(1_000L)
                            val cookies = withContext(Dispatchers.IO) {
                                CookieManager.getInstance().getCookie(verifyUrl)
                            }?.split("; ")?.mapNotNull { pair ->
                                val eq = pair.indexOf('=')
                                if (eq > 0) pair.substring(0, eq) to pair.substring(eq + 1) else null
                            }?.toMap().orEmpty()
                            checkSuccess(cookies)?.let(::deliver)
                        }
                    }
                    webView
                },
                update = { wv = it }
            )
        }
    }
}

/** 淘宝多账号选择器 */
@Composable
fun PickupTaobaoAccountDialog(
    accounts: List<TbAccountOption>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择淘宝账号") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "该手机号绑定了多个账号，请选择用于菜鸟取件的账号：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                accounts.forEach { acc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .clickable { onSelect(acc.uniqId) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            acc.nick.ifBlank { "淘宝账号" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (acc.mostFrequent) {
                            Text("最常用", style = MaterialTheme.typography.labelSmall, color = LiquidColors.Blue)
                        } else if (acc.lastActiveTime.isNotBlank()) {
                            Text(acc.lastActiveTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 淘宝风控核验 WebView 弹窗 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PickupTaobaoRiskDialog(
    riskUrl: String,
    presetCookies: List<Pair<String, String>>,
    onPassed: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val handler = remember { Handler(Looper.getMainLooper()) }
    DisposableEffect(Unit) {
        onDispose { handler.removeCallbacksAndMessages(null) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("淘宝安全验证") },
        text = {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(12.dp)),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        presetCookies.forEach { (u, c) -> cm.setCookie(u, c) }
                        cm.flush()

                        fun unbOf(ck: String): String? =
                            Regex("(?:^|; )unb=([^;]*)").find(ck)?.groupValues?.get(1)

                        val baselineUnb = unbOf(cm.getCookie("https://www.taobao.com/") ?: "")
                        var pageLeftRisk = false
                        var delivered = false

                        fun pass(why: String) {
                            if (delivered) return
                            delivered = true
                            handler.removeCallbacksAndMessages(null)
                            val ck = cm.getCookie("https://www.taobao.com/") ?: ""
                            AppLog.d("TB", "riskcheck passed ($why)")
                            onPassed(ck)
                        }

                        val poll = object : Runnable {
                            override fun run() {
                                if (delivered) return
                                val ck = cm.getCookie("https://www.taobao.com/") ?: ""
                                val unb = unbOf(ck)
                                val hasCookie2 = Regex("(?:^|; )cookie2=").containsMatchIn(ck)
                                if (hasCookie2 && !unb.isNullOrBlank() && unb != baselineUnb) {
                                    pass("unb changed")
                                    return
                                }
                                if (pageLeftRisk) {
                                    pass("left risk page")
                                    return
                                }
                                handler.postDelayed(this, 1500)
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                if (url.contains("login.m.taobao.com") || url.contains("/iv/")) {
                                    handler.postDelayed(poll, 1500)
                                } else {
                                    pageLeftRisk = true
                                    handler.postDelayed(poll, 500)
                                }
                            }
                        }
                        loadUrl(riskUrl)
                        handler.postDelayed(poll, 3000)
                    }
                }
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

/** 菜鸟档案激活引导弹窗 */
@Composable
fun PickupCainiaoActivateDialog(
    onDismiss: () -> Unit,
    onNeverShow: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("激活菜鸟身份码") },
        text = {
            Text(
                "检测到你的淘宝账号尚未在菜鸟驿站建立取件档案。\n\n请先打开「淘宝 App → 我的快递 → 身份码」点击一次开通，完成后回来刷新即可一秒亮码。",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        dismissButton = { TextButton(onClick = onNeverShow) { Text("不再提示") } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } }
    )
}

/** 包裹详情与物流轨迹时间线弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickupExpressDetailSheet(
    item: ExpressItem,
    detail: ExpressDetail?,
    loading: Boolean,
    error: String?,
    onMarkPicked: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.station.ifBlank { "快递包裹" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val sub = buildList {
                        add(item.platform.shortName())
                        detail?.courier?.takeIf { it.isNotBlank() }?.let { add(it) }
                        item.trackingNo?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" · ")
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "关闭") }
            }

            if (!item.pickupCode.isNullOrBlank()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(item.platform.accentColor().copy(alpha = 0.12f))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("取件码", style = MaterialTheme.typography.labelSmall, color = item.platform.accentColor())
                            Text(
                                item.pickupCode,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = item.platform.accentColor()
                            )
                        }
                        if (item.status == ExpressStatus.WAIT_PICKUP) {
                            GlassButton(
                                text = "标记已取",
                                primary = true,
                                onClick = {
                                    onMarkPicked()
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
            }

            val goodsName = detail?.goodsName?.takeIf { it.isNotBlank() } ?: item.summary
            if (!goodsName.isNullOrBlank()) {
                Text(goodsName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
            if (!detail?.fromTo.isNullOrBlank()) {
                Text("路线：${detail?.fromTo}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            GlassDivider()

            when {
                loading -> {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在加载物流轨迹…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                !error.isNullOrBlank() -> {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                }
                detail == null || detail.tracks.isEmpty() -> {
                    Text("暂无更多物流节点", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        detail.tracks.forEachIndexed { idx, pt ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    Modifier
                                        .padding(top = 5.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (idx == 0) LiquidColors.Blue else MaterialTheme.colorScheme.outline)
                                )
                                Column(Modifier.weight(1f)) {
                                    if (!pt.opName.isNullOrBlank()) {
                                        Text(
                                            pt.opName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                    if (!pt.description.isNullOrBlank()) {
                                        Text(
                                            pt.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (!pt.opTime.isNullOrBlank()) {
                                        Text(
                                            pt.opTime,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun saveQrToGallery(context: Context, bmp: Bitmap): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val name = "mju_pdd_qr_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MjuCampus")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.insertImage(context.contentResolver, bmp, name, "拼多多登录二维码") != null
            }
        }.getOrDefault(false)
    }
