package com.mju.campus.ui.chaoxing

import android.content.Intent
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

private fun kindAccent(kind: String): Color = when (kind) {
    "work" -> LiquidColors.Blue
    "exam" -> LiquidColors.Purple
    "sign" -> LiquidColors.Mint
    else -> LiquidColors.Orange
}

/**
 * 学习通聚合页（按需零预渲染版）：
 *
 * 四个分段：待办通知 / 课程作业 / 考试 / 错题本。
 * 顶层绝不提前订阅或渲染另外三个分段的数据（错题本/作业/考试/AI 配置均在点到对应分段时才挂载加载），
 * 也绝不在进页首帧调用 Keystore 同步解密，保证点击底部「通知」Tab 秒开不卡顿。
 */
@Composable
fun ChaoxingScreen(vm: MainViewModel) {
    val cookieEnc by vm.cxCookie.collectAsState()
    val loggedIn = cookieEnc.isNotBlank()

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var segment by rememberSaveable { mutableIntStateOf(0) }
    var sheetUrl by remember { mutableStateOf("") }
    var sheetTitle by remember { mutableStateOf("") }
    var sheetCookie by remember { mutableStateOf("") }
    var showLoginSheet by remember { mutableStateOf(false) }

    // 仅在真正要打开页内网页时才去 IO 线程解一次 Cookie，进页首帧 0 次 Keystore IPC
    LaunchedEffect(sheetUrl, cookieEnc) {
        if (sheetUrl.isBlank() || cookieEnc.isBlank()) {
            sheetCookie = ""
        } else {
            sheetCookie = withContext(Dispatchers.IO) {
                runCatching { SecureStore.decrypt(cookieEnc) }.getOrDefault("")
            }
        }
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

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = "通知",
                subtitle = if (loggedIn) "学习通已连接" else "学习通未登录"
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. 紧凑账号状态条
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                refractBlobs = false
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (loggedIn) LiquidColors.Mint
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            )
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (loggedIn) "学习通" else "学习通 · 未登录",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (loggedIn) "已连接 · 数据留在本机"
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
                        label = if (!loggedIn) "登录" else "重登",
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

            // 2. 签到条（独立隔离，仅订阅 signTasks，不触发下方列表重组）
            SignPanel(vm, cookieEnc)

            // 3. 四分段切换（不提前拉取另外 3 个分段的列表统计，做到真正的按需加载）
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(label = "待办", selected = segment == 0, onClick = { segment = 0 })
                GlassChip(label = "作业", selected = segment == 1, onClick = { segment = 1 })
                GlassChip(label = "考试", selected = segment == 2, onClick = { segment = 2 })
                GlassChip(label = "错题", selected = segment == 3, onClick = { segment = 3 })
            }

            // 4. 按需挂载当前选中分段的独立虚拟化列表（其余 3 个分段完全不订阅、不计算、不渲染）
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (segment) {
                    0 -> NoticesTabContent(vm = vm, cookieEnc = cookieEnc)
                    1 -> WorksTabContent(
                        vm = vm,
                        onOpen = { w ->
                            sheetTitle = w.courseName.ifBlank { w.title }
                            sheetUrl = w.url.ifBlank {
                                "https://mooc1.chaoxing.com/mooc2/work/list?courseId=${w.courseId}" +
                                    "&classId=${w.classId}&cpi=${w.cpi}&ut=s"
                            }
                        },
                        onReview = { w -> reviewWork(w) }
                    )
                    2 -> ExamsTabContent(
                        vm = vm,
                        onOpen = { e ->
                            sheetTitle = e.courseName.ifBlank { e.title }
                            sheetUrl = e.url.ifBlank {
                                "https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list" +
                                    "?courseId=${e.courseId}&classId=${e.classId}&cpi=${e.cpi}&ut=s"
                            }
                        },
                        onReview = { e -> reviewExam(e) }
                    )
                    3 -> WrongBookTabContent(
                        vm = vm,
                        loadingSync = loading,
                        onSyncWrong = { syncWrong() }
                    )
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

    if (sheetUrl.isNotBlank() && (cookieEnc.isBlank() || sheetCookie.isNotBlank())) {
        CxWebSheet(
            url = sheetUrl,
            title = sheetTitle,
            cookie = sheetCookie,
            onDismiss = { sheetUrl = "" },
            onFinished = {
                sheetUrl = ""
                syncStudy()
            }
        )
    }
}

/** 分段 0：待办通知（仅订阅 cxNotices）。 */
@Composable
private fun NoticesTabContent(
    vm: MainViewModel,
    cookieEnc: String
) {
    val notices by vm.cxNotices.collectAsState()
    val context = LocalContext.current
    var filter by remember { mutableStateOf("all") }

    val kinds = remember {
        listOf("all" to "全部", "work" to "作业", "exam" to "考试", "sign" to "签到", "notice" to "通知")
    }
    val unreadTotal = remember(notices) { notices.count { it.pending } }
    val shownSorted = remember(notices, filter) {
        val base = if (filter == "all") notices else notices.filter { it.kind == filter }
        base.sortedByDescending { it.time }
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

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "notice_filters") {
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
        if (shownSorted.isEmpty()) {
            item(key = "notice_empty") {
                EmptyHint(
                    title = if (notices.isEmpty()) "还没有通知" else "该分类暂无内容",
                    body = if (notices.isEmpty()) "登录学习通后，作业 / 考试 / 签到 / 课程通知都会汇总到这里"
                    else "换个分类看看"
                )
            }
        } else {
            items(shownSorted, key = { it.id }, contentType = { "cx_notice" }) { n ->
                NoticeCard(
                    n = n,
                    onClick = { openDetail(n) },
                    onToggleDone = { vm.markNoticeDone(n.id, !n.done) }
                )
            }
        }
    }
}

/** 分段 1：课程作业（仅切到本分段才订阅 cxWorks）。 */
@Composable
private fun WorksTabContent(
    vm: MainViewModel,
    onOpen: (CxWork) -> Unit,
    onReview: (CxWork) -> Unit
) {
    val works by vm.cxWorks.collectAsState()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cxWorksItems(works = works, onOpen = onOpen, onReview = onReview)
    }
}

/** 分段 2：考试列表（仅切到本分段才订阅 cxExams 并合并通知考试）。 */
@Composable
private fun ExamsTabContent(
    vm: MainViewModel,
    onOpen: (CxExam) -> Unit,
    onReview: (CxExam) -> Unit
) {
    val exams by vm.cxExams.collectAsState()
    val notices by vm.cxNotices.collectAsState()
    val examItems = remember(exams, notices) { CxExamMerge.merge(exams, notices) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cxExamsItems(exams = examItems, onOpen = onOpen, onReview = onReview)
    }
}

/** 分段 3：错题本（仅切到本分段才订阅 cxQuestions 与 aiConfig，绝不拖慢通知首页）。 */
@Composable
private fun WrongBookTabContent(
    vm: MainViewModel,
    loadingSync: Boolean,
    onSyncWrong: () -> Unit
) {
    val questions by vm.cxQuestions.collectAsState()
    val aiConfig by vm.aiConfig.collectAsState()
    val controller = rememberWrongBookController(
        questions = questions,
        aiConfig = aiConfig,
        onToggleMastered = { q, mastered -> vm.setQuestionMastered(q.id, mastered) },
        onSaveNote = { q, note -> vm.saveQuestionNote(q.id, note) },
        onSaveAiConfig = { cfg, newKey, clearKey -> vm.saveAiConfig(cfg, newKey, clearKey) },
        onTestAi = { cfg, newKey, cb -> vm.testAiConnection(cfg, newKey, cb) },
        onSolveSingle = { q, cb -> vm.solveQuestionWithAi(q, cb) },
        onStartBatchSolve = { targets, onProgress, onDone ->
            vm.batchSolveQuestionsWithAi(targets, onProgress, onDone)
        }
    )
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        wrongBookItems(
            c = controller,
            loadingSync = loadingSync,
            onSyncWrong = onSyncWrong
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
        refractBlobs = false,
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
