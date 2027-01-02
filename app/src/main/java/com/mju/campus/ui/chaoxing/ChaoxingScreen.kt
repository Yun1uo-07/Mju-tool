package com.mju.campus.ui.chaoxing

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.ChaoxingNotice
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxWork
import com.mju.campus.feature.study.AnswerFeature
import com.mju.campus.feature.study.QuestionBank
import com.mju.campus.feature.study.StudyFeature
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassSegmentItem
import com.mju.design.theme.GlassSegmentedControl
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuBottomBarInset
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import kotlinx.coroutines.delay

private fun kindAccent(kind: String): Color = when (kind) {
    "work" -> LiquidColors.Blue
    "exam" -> LiquidColors.Purple
    "sign" -> LiquidColors.Mint
    else -> LiquidColors.Orange
}

/** 仅挂载当前分段。打开网页时由平台层按需恢复会话。 */
@Composable
fun ChaoxingScreen(
    solver: AnswerFeature,
    learning: StudyFeature,
    questionBank: QuestionBank
) {
    val loggedIn by learning.hasSession.collectAsState()
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var segment by rememberSaveable { mutableIntStateOf(0) }
    var sheetUrl by remember { mutableStateOf("") }
    var sheetTitle by remember { mutableStateOf("") }
    var showLoginSheet by remember { mutableStateOf(false) }

    fun syncStudy() {
        loading = true; ok = false; status = "正在拉课程与作业…"
        learning.syncChaoxingStudy { s, msg ->
            loading = false; ok = s; status = msg
        }
    }

    fun syncWrong() {
        loading = true; ok = false; status = "正在收错题…"
        questionBank.syncWrongBook { s, msg ->
            loading = false; ok = s; status = msg
        }
    }

    fun reviewWork(w: CxWork) {
        loading = true; ok = false; status = "正在收《${w.title}》的错题…"
        questionBank.syncPaperQuestions(w) { s, msg ->
            loading = false; ok = s; status = msg
            if (s) segment = 3
        }
    }

    fun reviewExam(e: CxExam) {
        loading = true; ok = false; status = "正在收《${e.title}》的错题…"
        questionBank.syncPaperForExam(e) { s, msg ->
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

    fun afterLogin() {
        loading = true
        ok = false
        status = "已登录学习通，正在同步通知和课程…"
        learning.syncChaoxing { noticesOk, message ->
            learning.syncChaoxingStudy { studyOk, studyMessage ->
                loading = false
                ok = noticesOk && studyOk
                status = if (noticesOk) studyMessage else "$message。$studyMessage"
            }
        }
    }

    val segmentItems = remember {
        listOf(
            GlassSegmentItem("待办"),
            GlassSegmentItem("作业"),
            GlassSegmentItem("考试"),
            GlassSegmentItem("错题")
        )
    }

    MjuPageScaffold(
        title = "通知",
        subtitle = if (loggedIn) "学习通已连接" else "学习通未登录"
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = MjuSpacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            // 1. 紧凑账号状态条
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MjuRadius.mdShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (loggedIn) semantic.success
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            )
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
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
                    GlassButton(
                        text = if (loading) "同步中" else "同步",
                        onClick = { if (!loading) syncStudy() },
                        variant = GlassButtonVariant.TONAL,
                        size = GlassButtonSize.COMPACT,
                        loading = loading,
                        icon = if (loading) null else Icons.Outlined.Refresh
                    )
                    GlassButton(
                        text = if (!loggedIn) "登录" else "重登",
                        onClick = { showLoginSheet = true },
                        variant = if (!loggedIn) GlassButtonVariant.PRIMARY else GlassButtonVariant.SECONDARY,
                        size = GlassButtonSize.COMPACT
                    )
                }
                AnimatedVisibility(
                    visible = loading || status.isNotBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Row(
                        Modifier.padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = theme.accent
                            )
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(
                            if (loading) "同步中…" else status,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (loading) MaterialTheme.colorScheme.onSurfaceVariant
                            else if (ok) semantic.success else semantic.warning,
                            maxLines = 2
                        )
                    }
                }
            }

            // 2. 签到条（独立隔离，仅订阅 signTasks）
            SignPanel(learning)

            // 3. 四分段液态玻璃滑块切换（按需加载）
            GlassSegmentedControl(
                items = segmentItems,
                selectedIndex = segment,
                onSelect = { segment = it }
            )

            // 4. 按需挂载当前选中分段的虚拟化列表
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (segment) {
                    0 -> NoticesTabContent(learning)
                    1 -> WorksTabContent(
                        learning = learning,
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
                        learning = learning,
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
                        questionBank = questionBank,
                        solver = solver,
                        loadingSync = loading,
                        onSyncWrong = { syncWrong() }
                    )
                }
            }
        }
    }

    if (showLoginSheet) {
        ChaoxingLoginSheet(
            learning = learning,
            onDismiss = { showLoginSheet = false },
            onLoggedIn = ::afterLogin
        )
    }

    if (sheetUrl.isNotBlank()) {
        CxWebSheet(
            url = sheetUrl,
            title = sheetTitle,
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
    learning: StudyFeature
) {
    val notices by learning.cxNotices.collectAsState()
    val context = LocalContext.current
    val theme = LocalAppAppearance.current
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
        learning.markNoticeRead(n.id)
        val intent = Intent(context, ChaoxingDetailActivity::class.java)
            .putExtra(ChaoxingDetailActivity.EXTRA_URL, n.url)
            .putExtra(ChaoxingDetailActivity.EXTRA_TITLE, n.title)
            .putExtra(ChaoxingDetailActivity.EXTRA_CONTENT, n.content)
            .putExtra(ChaoxingDetailActivity.EXTRA_KIND, n.kindLabel)
            .putExtra(ChaoxingDetailActivity.EXTRA_SENDER, n.sender)
            .putExtra(ChaoxingDetailActivity.EXTRA_TIME, n.time)
            .putExtra(ChaoxingDetailActivity.EXTRA_NOTICE_ID, n.id)
            .putExtra(ChaoxingDetailActivity.EXTRA_DONE, n.done)
        context.startActivity(intent)
    }

    val bottomBarInset = LocalMjuBottomBarInset.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MjuSpacing.bottomSafe + bottomBarInset),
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
                            accent = if (k == "all") theme.accent else kindAccent(k)
                        )
                    }
                }
                if (unreadTotal > 0) {
                    Spacer(Modifier.width(8.dp))
                    GlassTextButton(
                        text = "全标已读",
                        onClick = { learning.markAllNoticesRead() }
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
                    onToggleDone = { learning.markNoticeDone(n.id, !n.done) }
                )
            }
        }
    }
}

/** 分段 1：课程作业（仅切到本分段才订阅 cxWorks）。 */
@Composable
private fun WorksTabContent(
    learning: StudyFeature,
    onOpen: (CxWork) -> Unit,
    onReview: (CxWork) -> Unit
) {
    val works by learning.cxWorks.collectAsState()
    val bottomBarInset = LocalMjuBottomBarInset.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MjuSpacing.bottomSafe + bottomBarInset),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cxWorksItems(works = works, onOpen = onOpen, onReview = onReview)
    }
}

/** 分段 2：考试列表（仅切到本分段才订阅 cxExams 并合并通知考试）。 */
@Composable
private fun ExamsTabContent(
    learning: StudyFeature,
    onOpen: (CxExam) -> Unit,
    onReview: (CxExam) -> Unit
) {
    val examItems by learning.examItems.collectAsState()
    val bottomBarInset = LocalMjuBottomBarInset.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MjuSpacing.bottomSafe + bottomBarInset),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cxExamsItems(exams = examItems, onOpen = onOpen, onReview = onReview)
    }
}

/** 分段 3：错题本（切到本分段后才订阅 cxQuestions 与 aiConfig）。 */
@Composable
private fun WrongBookTabContent(
    questionBank: QuestionBank,
    solver: AnswerFeature,
    loadingSync: Boolean,
    onSyncWrong: () -> Unit
) {
    val questions by questionBank.cxQuestions.collectAsState()
    val aiConfig by solver.aiConfig.collectAsState()
    val controller = rememberWrongBookController(
        questions = questions,
        aiConfig = aiConfig,
        onToggleMastered = { q, mastered -> questionBank.setQuestionMastered(q.id, mastered) },
        onSaveNote = { q, note -> questionBank.saveQuestionNote(q.id, note) },
        onSaveAiConfig = { cfg, newKey, clearKey -> solver.saveAiConfig(cfg, newKey, clearKey) },
        onTestAi = { cfg, newKey, cb -> solver.testAiConnection(cfg, newKey, cb) },
        onSolveSingle = { q, cb -> solver.solveQuestionWithAi(q, cb) },
        onStartBatchSolve = { targets, onProgress, onDone ->
            solver.batchSolveQuestionsWithAi(targets, onProgress, onDone)
        }
    )
    val bottomBarInset = LocalMjuBottomBarInset.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MjuSpacing.bottomSafe + bottomBarInset),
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
    val semantic = LocalMjuSemanticColors.current
    val accent = kindAccent(n.kind)
    val dim = n.read || n.done
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MjuRadius.mdShape,
        contentPadding = PaddingValues(MjuSpacing.lg),
        tint = accent,
        haptic = true,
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
                GlassBadge(text = "已完成", tone = GlassBadgeTone.SUCCESS)
            } else if (n.read) {
                Spacer(Modifier.width(6.dp))
                GlassBadge(text = "已读", tone = GlassBadgeTone.NEUTRAL)
            }
            Spacer(Modifier.weight(1f))
            Text(
                listOf(n.sender, n.time).filter { it.isNotBlank() }.joinToString("  "),
                style = MaterialTheme.typography.labelSmall.tabular(),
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
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "查看详情 ›",
                style = MaterialTheme.typography.labelSmall,
                color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            if (n.kind == "work" || n.kind == "exam") {
                GlassTextButton(
                    text = if (n.done) "撤销完成" else "标记完成",
                    icon = if (n.done) null else Icons.Outlined.CheckCircle,
                    color = if (n.done) MaterialTheme.colorScheme.onSurfaceVariant else semantic.success,
                    onClick = onToggleDone
                )
            }
        }
    }
}
