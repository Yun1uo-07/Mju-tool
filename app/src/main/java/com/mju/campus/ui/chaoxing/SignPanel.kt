package com.mju.campus.ui.chaoxing

import android.Manifest
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.mju.campus.data.SecureStore
import com.mju.campus.data.SignTask
import com.mju.campus.data.chaoxing.SignClient
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun stateColor(t: SignTask): Color = when (t.state) {
    1 -> LiquidColors.Mint
    2 -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> LiquidColors.Orange
}

/**
 * 学习通签到条（紧凑版）。
 *
 * 之前是整块大卡片：图标 + 两行文案 + 状态行，没签到时也占掉半屏，
 * 夹在分段切换和通知筛选之间很突兀。现在默认只占一行：
 *
 * ```
 * [签] 签到 · 暂无待签到            [扫码] [刷新]
 * ```
 *
 * 只有存在待签到、或者用户点开时才展开成列表；操作反馈 6 秒后自动消失，
 * 不会一直挂着「已取消读取」这种一次性提示。
 */
@Composable
fun SignPanel(vm: MainViewModel, cookieEnc: String) {
    val tasks by vm.signTasks.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
    // 有待签到自动展开；签完自动收起，避免留一块空列表
    LaunchedEffect(pending) { expanded = pending > 0 }
    // 一次性提示不常驻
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
            vm.signWithLocation(task, loc.latitude, loc.longitude, "") { s, msg ->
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
                vm.doSign(task.activeId, task.courseId, task.classId, "") { s, msg ->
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
            val list = SignClient().parseSignTasks(json)
            if (list.isEmpty()) {
                ok = false
                status = "没有待签到活动（或该账号暂无签到）"
            } else {
                vm.replaceSignTasks(list)
                ok = true
                status = "共 ${list.size} 个签到，待签到 ${list.count { it.state == 0 }} 个"
            }
        } else {
            ok = false
            status = "已取消读取"
        }
    }

    // 相机扫码：签到二维码是动态的，扫到就立刻提交
    val qrScanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val text = res.data?.getStringExtra(CxQrScanActivity.EXTRA_RESULT).orEmpty()
        if (res.resultCode == Activity.RESULT_OK && text.isNotBlank()) {
            loading = true
            ok = false
            status = "已识别二维码，正在提交…"
            vm.qrSignUrl(text) { url ->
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
            // 取消 / 相机不可用：退化成手动贴码，不把路堵死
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
        shape = RoundedCornerShape(18.dp),
        tint = LiquidColors.Orange,
        refractBlobs = false
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(LiquidColors.Orange.copy(alpha = 0.18f)),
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
                accent = LiquidColors.Mint,
                onClick = {
                    qrScanLauncher.launch(Intent(context, CxQrScanActivity::class.java))
                }
            )
            Spacer(Modifier.width(6.dp))
            GlassChip(
                label = if (loading) "读取中" else "刷新",
                selected = false,
                onClick = {
                    if (loading) return@GlassChip
                    loading = true
                    ok = false
                    status = "正在拉取签到列表…"
                    vm.syncSignTasks { s, msg ->
                        loading = false
                        ok = s
                        status = msg
                        if (!s) {
                            webLauncher.launch(
                                Intent(context, SignWebActivity::class.java)
                                    .putExtra(SignWebActivity.EXTRA_COOKIE_ENC, cookieEnc)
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
                    color = if (ok) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }

        AnimatedVisibility(visible = expanded && tasks.isNotEmpty()) {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        AlertDialog(
            onDismissRequest = { codeDialogFor = null },
            title = { Text("输入签到码") },
            text = {
                Column {
                    Text(
                        task.courseName.ifBlank { task.title },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        label = { Text("签到码") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val code = codeInput.trim()
                    codeDialogFor = null
                    if (code.isBlank()) {
                        ok = false
                        status = "签到码不能为空"
                    } else {
                        loading = true; ok = false; status = "正在提交签到码…"
                        vm.doSign(task.activeId, task.courseId, task.classId, code) { s, msg ->
                            loading = false; ok = s; status = msg
                        }
                    }
                }) { Text("签到") }
            },
            dismissButton = {
                TextButton(onClick = { codeDialogFor = null }) { Text("取消") }
            }
        )
    }

    qrDialogFor?.let { task ->
        AlertDialog(
            onDismissRequest = { qrDialogFor = null },
            title = { Text("扫码签到") },
            text = {
                Column {
                    Text(
                        "把老师投屏二维码里的内容贴进来（SIGNIN:xxx 或整条链接都行），" +
                            "提交后会直接在页内完成。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = qrInput,
                        onValueChange = { qrInput = it },
                        label = { Text("二维码内容") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val scanned = qrInput.trim()
                    qrDialogFor = null
                    if (scanned.isBlank()) {
                        ok = false
                        status = "内容为空"
                    } else {
                        loading = true
                        vm.qrSignUrl(scanned) { url ->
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
                }) { Text("提交") }
            },
            dismissButton = {
                TextButton(onClick = { qrDialogFor = null }) { Text("取消") }
            }
        )
    }

    if (sheetUrl.isNotBlank()) {
        CxWebSheet(
            url = sheetUrl,
            title = sheetTask?.courseName?.ifBlank { sheetTask?.title.orEmpty() }.orEmpty(),
            cookie = runCatching { SecureStore.decrypt(cookieEnc) }.getOrDefault(""),
            onDismiss = { sheetUrl = ""; sheetTask = null },
            onFinished = {
                val task = sheetTask
                if (task != null && task.activeId.isNotBlank()) {
                    vm.replaceSignTasks(tasks.map { if (it.activeId == task.activeId) it.copy(state = 1) else it })
                }
                sheetUrl = ""
                sheetTask = null
            }
        )
    }
}

@Composable
private fun SignRow(task: SignTask, onSign: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.20f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(stateColor(task))
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                task.courseName.ifBlank { task.title },
                style = MaterialTheme.typography.bodySmall,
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
        if (task.state == 0) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(LiquidColors.Orange.copy(alpha = 0.9f))
                    .clickable(onClick = onSign)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    when (task.signType) {
                        "normal", "code" -> "签到"
                        "location" -> "定位"
                        "qr" -> "扫码"
                        else -> "网页"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        } else {
            Text(
                task.stateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = stateColor(task),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
