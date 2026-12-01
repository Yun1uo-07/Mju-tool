package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.ChaoxingNotice
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import java.util.Calendar

private fun kindAccent(kind: String): Color = when (kind) {
    "work" -> LiquidColors.Blue
    "exam" -> LiquidColors.Purple
    "sign" -> LiquidColors.Mint
    else -> LiquidColors.Orange
}

@Composable
fun ChaoxingScreen(vm: MainViewModel) {
    val notices by vm.cxNotices.collectAsState()
    val cookieEnc by vm.cxCookie.collectAsState()
    val context = LocalContext.current
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("all") }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val cookie = res.data?.getStringExtra(ChaoxingLoginActivity.EXTRA_COOKIE).orEmpty()
            if (cookie.isNotBlank()) {
                loading = true; ok = false; status = "已获取学习通会话，正在同步通知…"
                val year = Calendar.getInstance().get(Calendar.YEAR).toString()
                vm.syncChaoxing(cookie, year) { s, msg -> loading = false; ok = s; status = msg }
            } else {
                ok = false
                status = "没有拿到学习通会话，请重新登录"
            }
        }
    }

    fun openDetail(n: ChaoxingNotice) {
        vm.markNoticeRead(n.id)
        val intent = Intent(context, ChaoxingDetailActivity::class.java)
            .putExtra(ChaoxingDetailActivity.EXTRA_URL, n.url)
            .putExtra(ChaoxingDetailActivity.EXTRA_TITLE, n.title)
            .putExtra(ChaoxingDetailActivity.EXTRA_CONTENT, n.content)
            .putExtra(ChaoxingDetailActivity.EXTRA_KIND, n.kindLabel)
            .putExtra(ChaoxingDetailActivity.EXTRA_SENDER, n.sender)
            .putExtra(ChaoxingDetailActivity.EXTRA_TIME, n.time)
            .putExtra(ChaoxingDetailActivity.EXTRA_NOTICE_ID, n.id)
            .putExtra(ChaoxingDetailActivity.EXTRA_DONE, n.done)
            .putExtra(ChaoxingDetailActivity.EXTRA_COOKIE_ENC, cookieEnc)
        context.startActivity(intent)
    }

    val kinds = listOf("all" to "全部", "work" to "作业", "exam" to "考试", "sign" to "签到", "notice" to "通知")
    val shown = if (filter == "all") notices else notices.filter { it.kind == filter }
    // 角标只统计「未读且未完成」，做完/看过的就不再显示数字
    val unreadTotal = notices.count { it.pending }
    val pendingWork = notices.count { it.kind == "work" && it.pending }
    val pendingExam = notices.count { it.kind == "exam" && it.pending }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "通知",
                subtitle = when {
                    notices.isEmpty() -> "学习通作业 / 考试 / 签到"
                    unreadTotal == 0 -> "全部已读 · 共 ${notices.size} 条"
                    else -> "$unreadTotal 条待处理 · 共 ${notices.size} 条"
                }
            )
        }
    ) { pad ->
        // 整页用一个 LazyColumn，登录卡 / 签到面板 / 筛选 / 通知列表全部可滚动，
        // 避免「上面两块占满后下面没空间」。
        LazyColumn(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                // 登录 / 同步卡片
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            LiquidColors.Blue.copy(alpha = 0.9f),
                                            LiquidColors.Indigo.copy(alpha = 0.75f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "超",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("学习通", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (notices.isEmpty()) "尚未登录" else "会话已保存 · ${notices.size} 条通知",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (notices.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                                else LiquidColors.Mint
                            )
                        }
                        GlassChip(
                            label = if (notices.isEmpty()) "登录" else "重新登录",
                            selected = false,
                            onClick = {
                                launcher.launch(Intent(context, ChaoxingLoginActivity::class.java))
                            }
                        )
                    }
                    AnimatedVisibility(visible = loading, enter = fadeIn(), exit = fadeOut()) {
                        Row(
                            Modifier.padding(top = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = LiquidColors.Blue
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "同步中…",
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
                            color = if (ok) LiquidColors.Mint else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            item {
                // 签到面板
                SignPanel(vm, cookieEnc)
            }

            item {
                // 筛选 + 全部已读
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        kinds.forEach { (k, label) ->
                            val n = when (k) {
                                "all" -> unreadTotal
                                "work" -> pendingWork
                                "exam" -> pendingExam
                                else -> notices.count { it.kind == k && it.pending }
                            }
                            GlassChip(
                                label = if (n > 0) "$label $n" else label,
                                selected = filter == k,
                                onClick = { filter = k },
                                accent = if (k == "all") LiquidColors.Blue else kindAccent(k)
                            )
                        }
                    }
                    if (unreadTotal > 0) {
                        Spacer(Modifier.width(8.dp))
                        GlassChip(
                            label = "全标已读",
                            selected = false,
                            onClick = { vm.markAllNoticesRead() }
                        )
                    }
                }
            }

            if (shown.isEmpty()) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (notices.isEmpty()) "还没有通知" else "该分类暂无内容",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (notices.isEmpty()) "登录学习通后，作业 / 考试 / 签到 / 课程通知都会汇总到这里"
                            else "换个分类看看",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(shown.sortedByDescending { it.time }, key = { it.id }) { n ->
                    NoticeCard(
                        n = n,
                        onClick = { openDetail(n) },
                        onToggleDone = { vm.markNoticeDone(n.id, !n.done) }
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(n: ChaoxingNotice, onClick: () -> Unit, onToggleDone: () -> Unit) {
    val accent = kindAccent(n.kind)
    val dim = n.read || n.done
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(16.dp),
        tint = accent,
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 未读才显示彩色圆点，已读变灰
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (n.pending) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                n.kindLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                fontWeight = FontWeight.Bold
            )
            if (n.done) {
                Spacer(Modifier.width(6.dp))
                StatusPill("已完成", LiquidColors.Mint)
            } else if (n.read) {
                Spacer(Modifier.width(6.dp))
                StatusPill("已读", MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
            }
            Spacer(Modifier.weight(1f))
            Text(
                listOf(n.sender, n.time).filter { it.isNotBlank() }.joinToString("  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (n.title.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                n.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (n.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (n.content.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                n.content,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (dim) 2 else 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "查看详情 ›",
                style = MaterialTheme.typography.labelSmall,
                color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            // 作业/考试可标记完成；签到/公告只做已读
            if (n.kind == "work" || n.kind == "exam") {
                StatusPill(
                    text = if (n.done) "撤销完成" else "标记完成",
                    color = if (n.done) MaterialTheme.colorScheme.onSurfaceVariant else LiquidColors.Mint,
                    onClick = onToggleDone
                )
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color, onClick: (() -> Unit)? = null) {
    val base = Modifier
        .clip(RoundedCornerShape(8.dp))
        .background(color.copy(alpha = 0.14f))
        .padding(horizontal = 8.dp, vertical = 3.dp)
    Box(if (onClick != null) base.then(Modifier.clickable(onClick = onClick)) else base) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold
        )
    }
}
