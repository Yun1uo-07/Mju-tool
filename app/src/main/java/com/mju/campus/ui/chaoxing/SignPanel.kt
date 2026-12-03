package com.mju.campus.ui.chaoxing

import android.Manifest
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.mju.campus.data.SignTask
import com.mju.campus.data.chaoxing.SignClient
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors
import kotlinx.coroutines.launch

@Composable
private fun stateColor(t: SignTask): Color = when (t.state) {
    1 -> LiquidColors.Mint
    2 -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> LiquidColors.Orange
}

/**
 * 学习通签到面板（紧凑版）。
 *
 * 会话问题：`activelist` 按域名隔离 Cookie，OkHttp 直接带 i.chaoxing.com 的 Cookie
 * 请求 mobilelearn.chaoxing.com 会拿到登录页 → 显示「会话失效」。
 * 所以「刷新」默认走 [SignWebActivity]，在 WebView 同源上下文取 JSON。
 *
 * 签到分流（全部页内完成）：
 *  - 普通 / 签到码 → 接口直签；
 *  - 定位 → 取真实经纬度直签，失败退网页；
 *  - 扫码 → 贴扫码结果，拼 `studentSign` 在页内 Sheet 提交；
 *  - 手势 / 拍照 → 直接开该活动的精确 url（WebView 已有相机与定位能力）。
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
    // 有待签到就展开，没有就收成一行胶囊
    LaunchedEffect(pending) { if (pending > 0) expanded = true }

    fun openWeb(task: SignTask) {
        val url = task.url.ifBlank { "https://mobilelearn.chaoxing.com/page/active/list" }
        sheetTask = task
        sheetUrl = url
    }

    /** 定位签到：有权限就直签，取不到坐标 / 被拒就退网页版。 */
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
                expanded = true
            }
        } else {
            ok = false
            status = "已取消读取"
        }
    }

    GlassCard(contentPadding = PaddingValues(16.dp), tint = LiquidColors.Orange) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LiquidColors.Orange.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "签",
                    style = MaterialTheme.typography.titleMedium,
                    color = LiquidColors.Orange,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("签到", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (tasks.isEmpty()) "暂无待签到 · 可扫码"
                    else "共 ${tasks.size} 个 · 待签到 $pending 个",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            GlassChip(
                label = if (loading) "读取中" else "刷新",
                selected = false,
                onClick = {
                    if (loading) return@GlassChip
                    loading = true
                    ok = false
                    status = "正在拉取签到列表…"
                    // 先走接口（两路合并，带 url/enc）；失败再退回 WebView 同源读取
                    vm.syncSignTasks { s, msg ->
                        loading = false
                        ok = s
                        status = msg
                        if (!s) {
                            status = "$msg · 改用网页读取…"
                            webLauncher.launch(
                                Intent(context, SignWebActivity::class.java)
                                    .putExtra(SignWebActivity.EXTRA_COOKIE_ENC, cookieEnc)
                            )
                        }
                    }
                }
            )
            Spacer(Modifier.width(6.dp))
            GlassChip(
                label = "扫码",
                selected = false,
                accent = LiquidColors.Mint,
                onClick = {
                    qrDialogFor = SignTask(
                        id = "manual-qr",
                        title = "扫码签到",
                        signType = "qr",
                        signTypeLabel = "扫码签到"
                    )
                    qrInput = ""
                }
            )
        }

        if (loading) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    Modifier.size(13.dp),
                    strokeWidth = 2.dp,
                    color = LiquidColors.Orange
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "处理中…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (status.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                status,
                style = MaterialTheme.typography.labelSmall,
                color = if (ok) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (tasks.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (expanded) "收起列表" else "展开列表",
                    style = MaterialTheme.typography.labelMedium,
                    color = LiquidColors.Orange,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "$pending 个待签到",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                tasks.sortedBy { it.state }.take(10).forEach { t ->
                    SignRow(task = t, onSign = { startSign(t) })
                    Spacer(Modifier.height(6.dp))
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
                        "把老师投屏二维码里的内容贴进来（SIGNIN:xxx 或整条链接都行）。" +
                            "扫码后会在页内直接提交。",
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
            cookie = runCatching { com.mju.campus.data.SecureStore.decrypt(cookieEnc) }.getOrDefault(""),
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
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.20f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
                    .padding(horizontal = 12.dp, vertical = 5.dp)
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
