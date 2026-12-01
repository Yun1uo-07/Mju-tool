package com.mju.campus.ui.chaoxing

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors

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
 */
@Composable
fun SignPanel(vm: MainViewModel, cookieEnc: String) {
    val tasks by vm.signTasks.collectAsState()
    val context = LocalContext.current
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var codeDialogFor by remember { mutableStateOf<SignTask?>(null) }
    var codeInput by remember { mutableStateOf("") }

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
                    if (tasks.isEmpty()) "还没有签到任务"
                    else "共 ${tasks.size} 个 · 待签到 ${tasks.count { it.state == 0 }} 个",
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
                    status = "正在打开学习通签到页…"
                    webLauncher.launch(
                        Intent(context, SignWebActivity::class.java)
                            .putExtra(SignWebActivity.EXTRA_COOKIE_ENC, cookieEnc)
                    )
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
                Text("加载中…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    "${tasks.count { it.state == 0 }} 个待签到",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                tasks.sortedBy { it.state }.take(8).forEach { t ->
                    SignRow(
                        task = t,
                        onSign = {
                            if (t.signType == "code") {
                                codeDialogFor = t
                                codeInput = ""
                            } else if (t.signType == "normal") {
                                loading = true
                                ok = false
                                status = "正在签到…"
                                vm.doSign(t.activeId, t.courseId, t.classId, "") { s, msg ->
                                    loading = false
                                    ok = s
                                    status = msg
                                }
                            } else {
                                context.startActivity(
                                    Intent(context, ChaoxingDetailActivity::class.java)
                                        .putExtra(
                                            ChaoxingDetailActivity.EXTRA_URL,
                                            "https://mobilelearn.chaoxing.com/page/active/list"
                                        )
                                        .putExtra(
                                            ChaoxingDetailActivity.EXTRA_TITLE,
                                            t.courseName.ifBlank { t.title }
                                        )
                                        .putExtra(
                                            ChaoxingDetailActivity.EXTRA_CONTENT,
                                            "${t.signTypeLabel}需要在网页里完成（需要定位 / 摄像头 / 扫码）"
                                        )
                                        .putExtra(ChaoxingDetailActivity.EXTRA_KIND, "签到")
                                        .putExtra(ChaoxingDetailActivity.EXTRA_SENDER, t.teacher)
                                        .putExtra(ChaoxingDetailActivity.EXTRA_TIME, t.startTime)
                                        .putExtra(ChaoxingDetailActivity.EXTRA_COOKIE_ENC, cookieEnc)
                                )
                            }
                        }
                    )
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
                        loading = true
                        ok = false
                        status = "正在提交签到码…"
                        vm.doSign(task.activeId, task.courseId, task.classId, code) { s, msg ->
                            loading = false
                            ok = s
                            status = msg
                        }
                    }
                }) { Text("签到") }
            },
            dismissButton = {
                TextButton(onClick = { codeDialogFor = null }) { Text("取消") }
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
                    if (task.signType == "normal" || task.signType == "code") "签到" else "网页",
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
