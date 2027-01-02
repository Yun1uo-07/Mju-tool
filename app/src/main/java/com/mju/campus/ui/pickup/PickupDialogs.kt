package com.mju.campus.ui.pickup

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.data.pickup.PickupLoginUiState
import com.mju.campus.data.pickup.model.CodeType
import com.mju.campus.data.pickup.model.ExpressDetail
import com.mju.campus.data.pickup.model.ExpressItem
import com.mju.campus.data.pickup.model.ExpressStatus
import com.mju.campus.data.pickup.model.IdentityCode
import com.mju.campus.data.pickup.taobao.TbAccountOption
import com.mju.campus.platform.web.PickupVerification
import com.mju.campus.platform.web.PickupVerificationBrowser
import com.mju.campus.platform.web.TaobaoVerificationBrowser
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全屏高亮亮码弹窗（纯白高对比保证驿站高拍仪/扫码枪一秒识别） */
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
                .padding(horizontal = MjuSpacing.screenHorizontal, vertical = 32.dp),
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
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF16181D)
                    )
                    if (remainingSec != null) {
                        Text(
                            "${remainingSec}s 后自动刷新",
                            style = MaterialTheme.typography.labelMedium.tabular(),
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

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    GlassTextButton(
                        text = "立即刷新",
                        color = LiquidColors.Blue,
                        onClick = onRefresh
                    )
                    GlassTextButton(
                        text = "轻触任意处退出",
                        color = Color(0xFF60646C),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

/** 拼多多扫码登录 + 二次验证（短信 / 原生知识题）强液态玻璃抽屉 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickupPddQrSheet(
    state: PickupLoginUiState,
    onVerifySms: (String) -> Unit,
    onAnswerQuiz: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    var smsCode by remember { mutableStateOf("") }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "拼多多 · 扫码登录",
        subtitle = state.pddQrHint?.takeIf { it.isNotBlank() } ?: "保存二维码后打开拼多多 App 扫一扫确认"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            if (!state.pddSmsVerifySent && state.pddQuiz == null) {
                val qrContent = state.pddQrContent
                if (qrContent != null) {
                    Box(
                        Modifier
                            .clip(MjuRadius.smShape)
                            .background(Color.White)
                            .padding(12.dp)
                    ) {
                        PickupQrImage(content = qrContent, size = 560, modifier = Modifier.size(220.dp))
                    }
                    GlassButton(
                        text = "保存二维码到相册",
                        icon = Icons.Outlined.Download,
                        variant = GlassButtonVariant.PRIMARY,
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
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 2.5.dp, color = theme.accent)
                    Text("正在生成登录二维码…", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (state.pddSmsVerifySent) {
                GlassTextField(
                    value = smsCode,
                    onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                    label = "短信验证码",
                    keyboardType = KeyboardType.NumberPassword,
                    modifier = Modifier.fillMaxWidth()
                )
                GlassButton(
                    text = if (state.busy) "验证中…" else "验证并登录",
                    variant = GlassButtonVariant.PRIMARY,
                    loading = state.busy,
                    enabled = smsCode.isNotBlank(),
                    onClick = { onVerifySms(smsCode) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            state.pddQuiz?.let { q ->
                val multi = q.correctAnswerCnt > 1
                var single by remember(q.questionId) { mutableStateOf<String?>(null) }
                var multiSet by remember(q.questionId) { mutableStateOf(setOf<String>()) }
                Text(
                    q.desc.ifBlank { "请选择正确答案" } + if (multi) "（需选 ${q.correctAnswerCnt} 项）" else "（单选）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!state.pddQuizMsg.isNullOrBlank()) {
                    Text(
                        state.pddQuizMsg,
                        color = semantic.danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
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
                                        .clip(MjuRadius.xsShape)
                                        .border(
                                            width = if (checked) 2.dp else 1.dp,
                                            color = if (checked) theme.accent else MaterialTheme.colorScheme.outlineVariant,
                                            shape = MjuRadius.xsShape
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
                                                .background(theme.accent),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else {
                    q.options.forEach { (key, text) ->
                        val checked = if (multi) key in multiSet else single == key
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MjuRadius.xsShape)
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
                GlassButton(
                    text = if (state.busy) "提交中…" else if (multi) "提交答案（${selected.size}/${q.correctAnswerCnt}）" else "提交答案",
                    variant = GlassButtonVariant.PRIMARY,
                    loading = state.busy,
                    enabled = canSubmit,
                    onClick = { onAnswerQuiz(selected) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** 拼多多 WebView 二次验证兜底强液态玻璃抽屉 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickupPddVerifyWebSheet(
    verifyUrl: String,
    controller: PickupController,
    onManualFinish: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val browser = remember(verifyUrl, controller) { PickupVerification(verifyUrl, controller) }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "拼多多 · 安全验证",
        subtitle = "完成页面验证后点击下方收尾登录",
        trailing = {
            GlassIconButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(verifyUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                contentDescription = "在系统浏览器打开"
            ) {
                Icon(
                    Icons.Outlined.OpenInBrowser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassTextButton(
                    text = "外置确认",
                    onClick = browser::confirm
                )
                GlassTextButton(text = "已通过验证？点此收尾登录", onClick = onManualFinish)
            }
            PickupVerificationBrowser(
                browser, Modifier.fillMaxWidth().height(480.dp).clip(MjuRadius.smShape)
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
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "选择淘宝账号",
        subtitle = "该手机号绑定了多个账号，请选择用于菜鸟取件的账号",
        icon = Icons.Outlined.PersonOutline,
        actions = {
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { acc ->
                GlassCard(
                    level = GlassSurfaceLevel.SUBTLE,
                    shape = MjuRadius.smShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    haptic = true,
                    onClick = { onSelect(acc.uniqId) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            acc.nick.ifBlank { "淘宝账号" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (acc.mostFrequent) {
                            GlassBadge(text = "最常用", tone = GlassBadgeTone.ACCENT)
                        } else if (acc.lastActiveTime.isNotBlank()) {
                            Text(
                                acc.lastActiveTime,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 淘宝风控核验 WebView 弹窗 */
@Composable
fun PickupTaobaoRiskDialog(
    riskUrl: String,
    controller: PickupController,
    onDismiss: () -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "淘宝安全验证",
        subtitle = "完成验证后将自动继续登录",
        icon = Icons.Outlined.VerifiedUser,
        actions = {
            GlassButton(
                text = "关闭",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        TaobaoVerificationBrowser(
            controller, riskUrl, Modifier.fillMaxWidth().height(420.dp).clip(MjuRadius.smShape)
        )
    }
}

/** 菜鸟档案激活引导弹窗 */
@Composable
fun PickupCainiaoActivateDialog(
    onDismiss: () -> Unit,
    onNeverShow: () -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "激活菜鸟身份码",
        icon = Icons.Outlined.QrCode2,
        actions = {
            GlassButton(
                text = "不再提示",
                onClick = onNeverShow,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = "知道了",
                onClick = onDismiss,
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Text(
            "检测到你的淘宝账号尚未在菜鸟驿站建立取件档案。\n\n请先打开「淘宝 App → 我的快递 → 身份码」点击一次开通，完成后回来刷新即可一秒亮码。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 包裹详情与物流轨迹时间线强液态玻璃抽屉 */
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
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val sub = buildList {
        add(item.platform.shortName())
        detail?.courier?.takeIf { it.isNotBlank() }?.let { add(it) }
        item.trackingNo?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(" · ")

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = item.station.ifBlank { "快递包裹" },
        subtitle = sub
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            if (!item.pickupCode.isNullOrBlank()) {
                GlassCard(
                    level = GlassSurfaceLevel.HERO,
                    shape = MjuRadius.mdShape,
                    tint = item.platform.accentColor(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                                variant = GlassButtonVariant.PRIMARY,
                                size = GlassButtonSize.COMPACT,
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
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = theme.accent)
                        Spacer(Modifier.width(10.dp))
                        Text("正在加载物流轨迹…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                !error.isNullOrBlank() -> {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = semantic.danger)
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
                                        .background(if (idx == 0) theme.accent else MaterialTheme.colorScheme.outline)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                                            style = MaterialTheme.typography.labelSmall.tabular(),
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
