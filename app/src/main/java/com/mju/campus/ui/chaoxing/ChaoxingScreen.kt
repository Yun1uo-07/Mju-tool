package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.LaunchedEffect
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
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxWork
import com.mju.campus.data.SecureStore
import com.mju.campus.data.chaoxing.CxExamMerge
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.delay
import java.util.Calendar

private fun kindAccent(kind: String): Color = when (kind) {
    "work" -> LiquidColors.Blue
    "exam" -> LiquidColors.Purple
    "sign" -> LiquidColors.Mint
    else -> LiquidColors.Orange
}

/**
 * 学习通聚合页。
 *
 * 四个分段：待办通知 / 课程作业 / 考试 / 错题本。
 * 不新增底部 Tab、不堆统计大卡片 —— 顶部只留一行账号状态 + 动作，
 * 下面直接是内容列表；签到条有待签到时才展开。
 */
@Composable
fun ChaoxingScreen(vm: MainViewModel) {
    val notices by vm.cxNotices.collectAsState()
    val cookieEnc by vm.cxCookie.collectAsState()
    val works by vm.cxWorks.collectAsState()
    val exams by vm.cxExams.collectAsState()
    val questions by vm.cxQuestions.collectAsState()
    val aiConfig by vm.aiConfig.collectAsState()
    val context = LocalContext.current

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("all") }
    var segment by remember { mutableStateOf(0) }
    var sheetUrl by remember { mutableStateOf("") }
    var sheetTitle by remember { mutableStateOf("") }
    var showLoginSheet by remember { mutableStateOf(false) }

    val cookie = remember(cookieEnc) {
        runCatching { SecureStore.decrypt(cookieEnc) }.getOrDefault("")
    }

    fun syncStudy() {
        loading = true; ok = false; status = "正在拉课程与作业…"
        vm.syncChaoxingStudy { s, msg ->
            loading = false; ok = s; status = msg
        }
    }

    fun syncWrong() {
        loading = true; ok = false; status = "正在收错题…"
        vm.syncWrongBook { s, msg ->
            loading = false; ok = s; status = msg
        }
    }

    // 作业/考试「复盘」：把这份答卷的逐题对错收进错题本，并带上出处
    fun reviewWork(w: CxWork) {
        loading = true; ok = false; status = "正在收《${w.title}》的错题…"
        vm.syncPaperQuestions(w) { s, msg ->
            loading = false; ok = s; status = msg
            if (s) segment = 3
        }
    }

    fun reviewExam(e: CxExam) {
        loading = true; ok = false; status = "正在收《${e.title}》的错题…"
        vm.syncPaperForExam(e) { s, msg ->
            loading = false; ok = s; status = msg
            if (s) segment = 3
        }
    }

    // 一次性提示不常驻
    LaunchedEffect(status) {
        if (status.isNotBlank()) {
            delay(6000)
            status = ""
        }
    }

    fun handleCookieReady(ck: String) {
        if (ck.isNotBlank()) {
            loading = true; ok = false; status = "已获取学习通会话，正在同步通知…"
            val year = Calendar.getInstance().get(Calendar.YEAR).toString()
            vm.syncChaoxing(ck, year) { s, msg ->
                loading = false; ok = s; status = msg
                if (s) syncStudy()
            }
        } else {
            ok = false
            status = "没有拿到学习通会话，请重新登录"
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
    val unreadTotal = notices.count { it.pending }
    val pendingWork = works.count { !it.done }
    // 接口拉不到 / 已结束的考试，用通知里的「考试通知」补齐；过期的也留在列表里
    val examItems = remember(exams, notices) { CxExamMerge.merge(exams, notices) }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = "通知",
                subtitle = when {
                    cookie.isBlank() -> "学习通未登录"
                    notices.isEmpty() && works.isEmpty() -> "学习通已连接"
                    else -> "作业 $pendingWork · 待办 $unreadTotal · 错题 ${questions.size}"
                }
            )
        }
    ) { pad ->
        LazyColumn(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                // 一行账号状态：不占大块空白
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (cookie.isNotBlank()) LiquidColors.Mint
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                )
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (cookie.isNotBlank()) "学习通" else "学习通 · 未登录",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (cookie.isNotBlank()) "已连接 · 数据留在本机"
                                else "登录后可同步签到 / 作业 / 错题",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        GlassChip(
                            label = if (loading) "同步中" else "同步",
                            selected = false,
                            onClick = { if (!loading) syncStudy() }
                        )
                        Spacer(Modifier.width(6.dp))
                        GlassChip(
                            label = if (cookie.isBlank()) "登录" else "重登",
                            selected = false,
                            onClick = { showLoginSheet = true }
                        )
                    }
                    AnimatedVisibility(
                        visible = loading || status.isNotBlank(),
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Row(
                            Modifier.padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (loading) {
                                CircularProgressIndicator(
                                    Modifier.size(12.dp),
                                    strokeWidth = 2.dp,
                                    color = LiquidColors.Blue
                                )
                                Spacer(Modifier.width(7.dp))
                            }
                            Text(
                                if (loading) "同步中…" else status,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (loading) MaterialTheme.colorScheme.onSurfaceVariant
                                else if (ok) LiquidColors.Mint else LiquidColors.Orange,
                                maxLines = 2
                            )
                        }
                    }
                }
            }

            item {
                // 签到是跨分段的紧急事项，放在分段切换之上当状态条；
                // 没有待签到时只有一行，不占版面
                SignPanel(vm, cookieEnc)
            }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CxCountChip("待办", unreadTotal, segment == 0) { segment = 0 }
                    CxCountChip("作业", pendingWork, segment == 1) { segment = 1 }
                    CxCountChip("考试", examItems.size, segment == 2) { segment = 2 }
                    CxCountChip("错题", questions.size, segment == 3) { segment = 3 }
                }
            }

            when (segment) {
                0 -> {
                    item {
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
                                kinds.filter { k ->
                                    k.first == "all" || notices.any { it.kind == k.first }
                                }.forEach { (k, label) ->
                                    val n = when (k) {
                                        "all" -> unreadTotal
                                        "work" -> notices.count { it.kind == "work" && it.pending }
                                        "exam" -> notices.count { it.kind == "exam" && it.pending }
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
                            EmptyHint(
                                title = if (notices.isEmpty()) "还没有通知" else "该分类暂无内容",
                                body = if (notices.isEmpty()) "登录学习通后，作业 / 考试 / 签到 / 课程通知都会汇总到这里"
                                else "换个分类看看"
                            )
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

                1 -> item {
                    CxWorksSection(
                        works = works,
                        onOpen = { w ->
                            sheetTitle = w.courseName.ifBlank { w.title }
                            sheetUrl = w.url.ifBlank {
                                "https://mooc1.chaoxing.com/mooc2/work/list?courseId=${w.courseId}" +
                                    "&classId=${w.classId}&cpi=${w.cpi}&ut=s"
                            }
                        },
                        onReview = { w -> reviewWork(w) }
                    )
                }

                2 -> item {
                    CxExamsSection(
                        exams = examItems,
                        onOpen = { e ->
                            sheetTitle = e.courseName.ifBlank { e.title }
                            sheetUrl = e.url.ifBlank {
                                "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list" +
                                    "?courseId=${e.courseId}&classId=${e.classId}&cpi=${e.cpi}&ut=s"
                            }
                        },
                        onReview = { e -> reviewExam(e) }
                    )
                }

                3 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "官方错题集 + 已批答卷",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            GlassChip(
                                label = if (loading) "收取中" else "收错题",
                                selected = false,
                                accent = LiquidColors.Purple,
                                onClick = { if (!loading) syncWrong() }
                            )
                        }
                        WrongBookSection(
                            questions = questions,
                            aiConfig = aiConfig,
                            onToggleMastered = { q, mastered ->
                                vm.setQuestionMastered(q.id, mastered)
                            },
                            onSaveNote = { q, note ->
                                vm.saveQuestionNote(q.id, note)
                            },
                            onSaveAiConfig = { cfg, newKey, clearKey ->
                                vm.saveAiConfig(cfg, newKey, clearKey)
                            },
                            onTestAi = { cfg, newKey, cb ->
                                vm.testAiConnection(cfg, newKey, cb)
                            },
                            onSolveSingle = { q, cb ->
                                vm.solveQuestionWithAi(q, cb)
                            },
                            onStartBatchSolve = { targets, onProgress, onDone ->
                                vm.batchSolveQuestionsWithAi(targets, onProgress, onDone)
                            }
                        )
                    }
                }
            }
        }
    }

    if (showLoginSheet) {
        ChaoxingLoginSheet(
            vm = vm,
            onDismiss = { showLoginSheet = false },
            onLoggedIn = { ck -> handleCookieReady(ck) }
        )
    }

    if (sheetUrl.isNotBlank()) {
        CxWebSheet(
            url = sheetUrl,
            title = sheetTitle,
            cookie = cookie,
            onDismiss = { sheetUrl = "" },
            onFinished = {
                sheetUrl = ""
                syncStudy()
            }
        )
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
                maxLines = if (dim) 2 else 3,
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

@Suppress("unused")
private val UnusedGradient = Brush.linearGradient(listOf(LiquidColors.Blue, LiquidColors.Indigo))
