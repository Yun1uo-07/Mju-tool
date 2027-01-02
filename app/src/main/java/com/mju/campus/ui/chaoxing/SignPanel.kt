package com.mju.campus.ui.chaoxing

import android.Manifest
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.SignTask
import com.mju.campus.feature.study.StudyFeature
import com.mju.campus.platform.location.CxLocation
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun stateColor(t: SignTask): Color {
    val semantic = LocalMjuSemanticColors.current
    return when (t.state) {
        1 -> semantic.success
        2 -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> LiquidColors.Orange
    }
}

/**
 * 学习通紧凑签到条：默认仅占一行，有待签到时自动展开，扫码与手输均采用统一液态玻璃弹窗。
 */
@Composable
fun SignPanel(learning: StudyFeature) {
    val tasks by learning.signTasks.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val semantic = LocalMjuSemanticColors.current

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var codeDialogFor by remember { mutableStateOf<SignTask?>(null) }
    var codeInput by remember { mutableStateOf("") }
    var qrDialogFor by remember { mutableStateOf<SignTask?>(null) }
    var qrInput by remember { mutableStateOf("") }
    var sheetTask by remember { mutableStateOf<SignTask?>(null) }
    var sheetUrl by remember { mutableStateOf("") }
    var pendingLocationTask by remember { mutableStateOf<SignTask?>(null) }

    val pending = tasks.count { it.state == 0 }
    LaunchedEffect(pending) { expanded = pending > 0 }
    LaunchedEffect(status) {
        if (status.isNotBlank()) {
            delay(6000)
            status = ""
        }
    }

    fun openWeb(task: SignTask) {
        val url = task.url.ifBlank { "https://mobilelearn.chaoxing.com/page/active/list" }
        sheetTask = task
        sheetUrl = url
    }

    fun doLocationSign(task: SignTask) {
        scope.launch {
            loading = true
            ok = false
            status = "正在获取定位…"
            val loc = CxLocation.current(context)
            if (loc == null) {
                loading = false
                status = "取不到定位，已为你打开网页版签到"
                openWeb(task)
                return@launch
            }
            status = "定位 %.5f, %.5f，提交中…".format(loc.latitude, loc.longitude)
            learning.signWithLocation(task, loc.latitude, loc.longitude, "") { s, msg ->
                loading = false
                ok = s
                status = msg
                if (!s) openWeb(task)
            }
        }
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val task = pendingLocationTask
        pendingLocationTask = null
        if (task == null) return@rememberLauncherForActivityResult
        val granted = grants.values.any { it } || CxLocation.granted(context)
        if (granted) {
            doLocationSign(task)
        } else {
            ok = false
            status = "没有定位权限，已为你打开网页版签到"
            openWeb(task)
        }
    }

    fun startSign(task: SignTask) {
        when (task.signType) {
            "normal" -> {
                loading = true; ok = false; status = "正在签到…"
                learning.doSign(task.activeId, task.courseId, task.classId, "") { s, msg ->
                    loading = false; ok = s; status = msg
                }
            }
            "code" -> {
                codeDialogFor = task
                codeInput = ""
            }
            "location" -> {
                if (CxLocation.granted(context)) {
                    doLocationSign(task)
                } else {
                    pendingLocationTask = task
                    locationPermLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }
            "qr" -> {
                qrDialogFor = task
                qrInput = ""
            }
            else -> openWeb(task)
        }
    }

    val webLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        loading = false
        if (res.resultCode == Activity.RESULT_OK) {
            val json = res.data?.getStringExtra(SignWebActivity.EXTRA_RESULT_JSON).orEmpty()
            loading = true
            learning.importSignTasks(json) { success, message ->
                loading = false
                ok = success
                status = message
            }
        } else {
            ok = false
            status = "已取消读取"
        }
    }

    val qrScanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val text = res.data?.getStringExtra(CxQrScanActivity.EXTRA_RESULT).orEmpty()
        if (res.resultCode == Activity.RESULT_OK && text.isNotBlank()) {
            loading = true
            ok = false
            status = "已识别二维码，正在提交…"
            learning.qrSignUrl(text) { url ->
                loading = false
                if (url.isNullOrBlank()) {
                    ok = false
                    status = "会话失效，请重新登录学习通"
                } else {
                    ok = true
                    status = "正在提交签到…"
                    sheetTask = SignTask(
                        id = "scan",
                        title = "扫码签到",
                        signType = "qr",
                        signTypeLabel = "扫码签到"
                    )
                    sheetUrl = url
                }
            }
        } else {
            qrDialogFor = SignTask(
                id = "manual-qr",
                title = "扫码签到",
                signType = "qr",
                signTypeLabel = "扫码签到"
            )
            qrInput = ""
        }
    }

    GlassCard(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        shape = MjuRadius.mdShape,
        tint = LiquidColors.Orange
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(MjuRadius.xsShape)
                    .background(LiquidColors.Orange.copy(alpha = 0.18f))
                    .border(0.65.dp, LiquidColors.Orange.copy(alpha = 0.30f), MjuRadius.xsShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "签",
                    style = MaterialTheme.typography.labelMedium,
                    color = LiquidColors.Orange,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(
                Modifier
                    .weight(1f)
                    .clickable(enabled = pending > 0) { expanded = !expanded }
            ) {
                Text(
                    "签到",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    when {
                        loading -> "处理中…"
                        pending > 0 -> "$pending 个待签到 · 点开"
                        else -> "暂无待签到"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pending > 0) LiquidColors.Orange
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            GlassChip(
                label = "扫一扫",
                selected = false,
                accent = semantic.success,
                onClick = {
                    qrScanLauncher.launch(Intent(context, CxQrScanActivity::class.java))
                }
            )
            Spacer(Modifier.width(6.dp))
            GlassChip(
                label = if (loading) "读取中" else "刷新",
                selected = false,
                enabled = !loading,
                onClick = {
                    loading = true
                    ok = false
                    status = "正在拉取签到列表…"
                    learning.syncSignTasks { s, msg ->
                        loading = false
                        ok = s
                        status = msg
                        if (!s) {
                            webLauncher.launch(
                                Intent(context, SignWebActivity::class.java)
                            )
                        }
                    }
                }
            )
        }

        AnimatedVisibility(visible = status.isNotBlank()) {
            Row(
                Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        Modifier.size(11.dp),
                        strokeWidth = 2.dp,
                        color = LiquidColors.Orange
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ok) semantic.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }

        AnimatedVisibility(visible = expanded && tasks.isNotEmpty()) {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tasks.sortedBy { it.state }.take(6).forEach { t ->
                    SignRow(task = t, onSign = { startSign(t) })
                }
                if (tasks.size > 6) {
                    Text(
                        "还有 ${tasks.size - 6} 个，点刷新查看全部",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    codeDialogFor?.let { task ->
        GlassDialog(
            onDismissRequest = { codeDialogFor = null },
            title = "输入签到码",
            subtitle = task.courseName.ifBlank { task.title },
            icon = Icons.Outlined.Pin,
            actions = {
                GlassButton(
                    text = "取消",
                    onClick = { codeDialogFor = null },
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "提交签到",
                    onClick = {
                        val code = codeInput.trim()
                        codeDialogFor = null
                        if (code.isBlank()) {
                            ok = false
                            status = "签到码不能为空"
                        } else {
                            loading = true; ok = false; status = "正在提交签到码…"
                            learning.doSign(task.activeId, task.courseId, task.classId, code) { s, msg ->
                                loading = false; ok = s; status = msg
                            }
                        }
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            GlassTextField(
                value = codeInput,
                onValueChange = { codeInput = it },
                label = "签到码",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    qrDialogFor?.let { task ->
        GlassDialog(
            onDismissRequest = { qrDialogFor = null },
            title = "扫码签到",
            subtitle = "贴入老师投屏二维码内容（SIGNIN:xxx 或完整链接）",
            icon = Icons.Outlined.QrCodeScanner,
            actions = {
                GlassButton(
                    text = "取消",
                    onClick = { qrDialogFor = null },
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "提交签到",
                    onClick = {
                        val scanned = qrInput.trim()
                        qrDialogFor = null
                        if (scanned.isBlank()) {
                            ok = false
                            status = "内容为空"
                        } else {
                            loading = true
                            learning.qrSignUrl(scanned) { url ->
                                loading = false
                                if (url.isNullOrBlank()) {
                                    ok = false
                                    status = "会话失效，请重新登录学习通"
                                } else {
                                    ok = true
                                    status = "已生成签到链接，正在提交…"
                                    sheetTask = task
                                    sheetUrl = url
                                }
                            }
                        }
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            GlassTextField(
                value = qrInput,
                onValueChange = { qrInput = it },
                label = "二维码内容",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (sheetUrl.isNotBlank()) {
        CxWebSheet(
            url = sheetUrl,
            title = sheetTask?.courseName?.ifBlank { sheetTask?.title.orEmpty() }.orEmpty(),
            onDismiss = { sheetUrl = ""; sheetTask = null },
            onFinished = {
                loading = true
                status = "正在核对签到状态…"
                learning.syncSignTasks { success, message ->
                    loading = false
                    ok = success
                    status = message
                }
                sheetUrl = ""
                sheetTask = null
            }
        )
    }
}

@Composable
private fun SignRow(task: SignTask, onSign: () -> Unit) {
    GlassCard(
        level = GlassSurfaceLevel.SUBTLE,
        shape = MjuRadius.smShape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(stateColor(task))
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    task.courseName.ifBlank { task.title },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOf(task.signTypeLabel, task.stateLabel)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(8.dp))
            if (task.state == 0) {
                GlassButton(
                    text = when (task.signType) {
                        "normal", "code" -> "签到"
                        "location" -> "定位"
                        "qr" -> "扫码"
                        else -> "网页"
                    },
                    onClick = onSign,
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT
                )
            } else {
                GlassBadge(
                    text = task.stateLabel.ifBlank { "已结束" },
                    tone = if (task.state == 1) GlassBadgeTone.SUCCESS else GlassBadgeTone.NEUTRAL
                )
            }
        }
    }
}
