package com.mju.campus.ui.chaoxing

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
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
import androidx.core.content.FileProvider
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.campus.data.chaoxing.WrongBookPdfExporter
import com.mju.campus.data.chaoxing.WrongBookPdfOptions
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LocalAppAppearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 错题本懒加载扁平条目：让每组标题与每张错题卡片独立参与 `LazyColumn` 虚拟化回收。 */
sealed interface WrongBookRow {
    val key: String
    val contentType: String

    data class Header(
        override val key: String,
        val courseName: String,
        val paperLabel: String,
        val kind: String,
        val time: String,
        val count: Int
    ) : WrongBookRow {
        override val contentType: String get() = "wb_header"
    }

    data class Question(
        val q: CxQuestion
    ) : WrongBookRow {
        override val key: String get() = "wb_q_${q.id}"
        override val contentType: String get() = "wb_question"
    }
}

@Stable
class WrongBookController(
    val questions: List<CxQuestion>,
    val aiConfig: AiSolverConfig,
    val courses: List<String>,
    val shown: List<CxQuestion>,
    val flatRows: List<WrongBookRow>,
    val batchCandidates: List<CxQuestion>,
    val workCount: Int,
    val examCount: Int,
    val officialCount: Int,
    val unmasteredByKindCount: Int,
    val noStdCount: Int,
    val partialCount: Int,
    val aiDoneCount: Int,
    val masteredShownCount: Int,
    val noStdShownCount: Int,
    val aiDoneShownCount: Int,
    val course: String,
    val onCourseChange: (String) -> Unit,
    val kind: String,
    val onKindChange: (String) -> Unit,
    val statusFilter: String,
    val onStatusFilterChange: (String) -> Unit,
    val query: String,
    val onQueryChange: (String) -> Unit,
    val quizMaskMode: Boolean,
    val onToggleQuizMask: () -> Unit,
    val expanded: Set<String>,
    val revealedInQuiz: Set<String>,
    val solvingIds: Set<String>,
    val runningBatch: Boolean,
    val batchProgress: String,
    val exportingPdf: Boolean,
    val actionNotice: String,
    val actionNoticeOk: Boolean,
    val onOpenAiConfig: () -> Unit,
    val onClickBatchSolve: () -> Unit,
    val onOpenPdfDialog: () -> Unit,
    val onToggleOpen: (CxQuestion) -> Unit,
    val onRevealAnswer: (CxQuestion) -> Unit,
    val onToggleMastered: (CxQuestion) -> Unit,
    val onEditNote: (CxQuestion) -> Unit,
    val onSolveAi: (CxQuestion) -> Unit
)

/**
 * 错题本状态与弹窗控制器：
 * - 所有筛选、排序、分组结果均走 `remember` 缓存，避免单卡片展开或滚动时重跑全量过滤；
 * - 列表主体通过 [LazyListScope.wrongBookItems] 直接挂载到父级 `LazyColumn`，130+ 道题也能按需虚拟化渲染。
 */
@Composable
fun rememberWrongBookController(
    questions: List<CxQuestion>,
    aiConfig: AiSolverConfig,
    onToggleMastered: (CxQuestion, Boolean) -> Unit,
    onSaveNote: (CxQuestion, String) -> Unit,
    onSaveAiConfig: (AiSolverConfig, String?, Boolean) -> Unit,
    onTestAi: (AiSolverConfig, String?, (Boolean, String) -> Unit) -> Unit,
    onSolveSingle: (CxQuestion, (Boolean, String) -> Unit) -> Unit,
    onStartBatchSolve: (
        targets: List<CxQuestion>,
        onProgress: (done: Int, total: Int, okCount: Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) -> Job
): WrongBookController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var course by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    var quizMaskMode by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var revealedInQuiz by remember { mutableStateOf(setOf<String>()) }

    var showAiDialog by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }
    var noteEditing by remember { mutableStateOf<CxQuestion?>(null) }

    var solvingIds by remember { mutableStateOf(setOf<String>()) }
    var batchJob by remember { mutableStateOf<Job?>(null) }
    var batchProgress by remember { mutableStateOf("") }
    var actionNotice by remember { mutableStateOf("") }
    var actionNoticeOk by remember { mutableStateOf(true) }

    var exportingPdf by remember { mutableStateOf(false) }
    var pendingSaveRequest by remember { mutableStateOf<Pair<List<CxQuestion>, WrongBookPdfOptions>?>(null) }

    DisposableEffect(Unit) {
        onDispose { batchJob?.cancel() }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val req = pendingSaveRequest
        pendingSaveRequest = null
        if (uri == null || req == null) return@rememberLauncherForActivityResult
        exportingPdf = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        WrongBookPdfExporter.exportToStream(req.first, req.second, out)
                    } ?: error("无法写入所选 PDF 路径")
                }
            }
            exportingPdf = false
            showPdfDialog = false
            if (result.isSuccess) {
                actionNoticeOk = true
                actionNotice = "PDF 已保存（共 ${req.first.size} 题）"
                Toast.makeText(context, "错题 PDF 已保存", Toast.LENGTH_SHORT).show()
            } else {
                actionNoticeOk = false
                actionNotice = result.exceptionOrNull()?.message ?: "PDF 导出失败"
            }
        }
    }

    fun triggerSharePdf(list: List<CxQuestion>, options: WrongBookPdfOptions) {
        exportingPdf = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WrongBookPdfExporter.exportToCacheFile(context, list, options) }
            }
            exportingPdf = false
            showPdfDialog = false
            val file = result.getOrNull()
            if (file == null) {
                actionNoticeOk = false
                actionNotice = result.exceptionOrNull()?.message ?: "PDF 生成失败"
                return@launch
            }
            actionNoticeOk = true
            actionNotice = "已生成 PDF（${list.size} 题），正在调起分享"
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, options.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                context.startActivity(Intent.createChooser(intent, "分享或用阅读器打开错题 PDF"))
            }.onFailure {
                Toast.makeText(context, "未找到可用的分享或 PDF 应用", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val courses = remember(questions) {
        questions.map { it.courseName.ifBlank { "未命名课程" } }.distinct()
    }
    val base = remember(questions, course) {
        if (course.isBlank()) questions
        else questions.filter { it.courseName.ifBlank { "未命名课程" } == course }
    }
    val byKind = remember(base, kind) {
        when (kind) {
            "work" -> base.filter { it.sourceKind == "work" }
            "exam" -> base.filter { it.sourceKind == "exam" }
            "official" -> base.filter { it.sourceKind.isBlank() }
            else -> base
        }
    }
    val shown = remember(byKind, statusFilter, query) {
        val byStatus = when (statusFilter) {
            "unmastered" -> byKind.filter { !it.mastered }
            "no_std" -> byKind.filter { !it.hasStandardAnswer }
            "partial" -> byKind.filter { it.partialCorrect }
            "ai_done" -> byKind.filter { it.aiAnswer.isNotBlank() }
            else -> byKind
        }
        val kw = query.trim().lowercase()
        if (kw.isBlank()) byStatus else byStatus.filter { q ->
            q.title.lowercase().contains(kw) ||
                q.courseName.lowercase().contains(kw) ||
                q.sourceTitle.lowercase().contains(kw) ||
                q.options.any { it.lowercase().contains(kw) } ||
                q.userNote.lowercase().contains(kw) ||
                q.aiAnswer.lowercase().contains(kw)
        }
    }
    val flatRows = remember(shown) {
        val groups = shown
            .groupBy { it.courseName.ifBlank { "未命名课程" } to paperLabel(it) }
            .toList()
            .sortedBy { it.first.first }
        buildList(shown.size + groups.size) {
            groups.forEachIndexed { idx, (key, list) ->
                val first = list.first()
                add(
                    WrongBookRow.Header(
                        key = "wb_hdr_${idx}_${key.first}_${key.second}",
                        courseName = key.first,
                        paperLabel = key.second,
                        kind = first.sourceKind,
                        time = first.sourceTime,
                        count = list.size
                    )
                )
                list.sortedBy { it.num }.forEach { q ->
                    add(WrongBookRow.Question(q))
                }
            }
        }
    }
    val batchCandidates = remember(shown) {
        val priority = shown.filter { !it.hasStandardAnswer && it.aiAnswer.isBlank() }
        if (priority.isNotEmpty()) priority else shown.filter { it.aiAnswer.isBlank() }
    }

    val workCount = remember(base) { base.count { it.sourceKind == "work" } }
    val examCount = remember(base) { base.count { it.sourceKind == "exam" } }
    val officialCount = remember(base) { base.count { it.sourceKind.isBlank() } }
    val unmasteredByKindCount = remember(byKind) { byKind.count { !it.mastered } }
    val noStdCount = remember(byKind) { byKind.count { !it.hasStandardAnswer } }
    val partialCount = remember(byKind) { byKind.count { it.partialCorrect } }
    val aiDoneCount = remember(byKind) { byKind.count { it.aiAnswer.isNotBlank() } }
    val masteredShownCount = remember(shown) { shown.count { it.mastered } }
    val noStdShownCount = remember(shown) { shown.count { !it.hasStandardAnswer } }
    val aiDoneShownCount = remember(shown) { shown.count { it.aiAnswer.isNotBlank() } }

    if (showAiDialog) {
        AiConfigDialog(
            initial = aiConfig,
            onDismiss = { showAiDialog = false },
            onTest = onTestAi,
            onSave = { cfg, newKey, clearKey ->
                onSaveAiConfig(cfg, newKey, clearKey)
                showAiDialog = false
                Toast.makeText(context, "AI 配置已加密保存", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showPdfDialog) {
        val filterSummary = buildList {
            if (course.isNotBlank()) add(course)
            if (kind == "work") add("作业")
            else if (kind == "exam") add("考试")
            else if (kind == "official") add("官方错题")
            when (statusFilter) {
                "unmastered" -> add("仅未掌握")
                "no_std" -> add("仅无标答")
                "partial" -> add("仅半对扣分")
                "ai_done" -> add("仅 AI 已解")
            }
            if (query.isNotBlank()) add("关键词「$query」")
        }.joinToString(" · ")

        PdfExportDialog(
            filteredQuestions = shown,
            allQuestions = questions,
            filterSummary = filterSummary,
            exporting = exportingPdf,
            onDismiss = { showPdfDialog = false },
            onSaveToUri = { list, options ->
                pendingSaveRequest = list to options
                savePdfLauncher.launch(WrongBookPdfExporter.suggestedFileName(options))
            },
            onSharePdf = { list, options -> triggerSharePdf(list, options) }
        )
    }

    noteEditing?.let { editing ->
        QuestionNoteDialog(
            question = editing,
            onDismiss = { noteEditing = null },
            onSave = { text ->
                onSaveNote(editing, text)
                noteEditing = null
                Toast.makeText(context, "笔记已保存", Toast.LENGTH_SHORT).show()
            }
        )
    }

    return WrongBookController(
        questions = questions,
        aiConfig = aiConfig,
        courses = courses,
        shown = shown,
        flatRows = flatRows,
        batchCandidates = batchCandidates,
        workCount = workCount,
        examCount = examCount,
        officialCount = officialCount,
        unmasteredByKindCount = unmasteredByKindCount,
        noStdCount = noStdCount,
        partialCount = partialCount,
        aiDoneCount = aiDoneCount,
        masteredShownCount = masteredShownCount,
        noStdShownCount = noStdShownCount,
        aiDoneShownCount = aiDoneShownCount,
        course = course,
        onCourseChange = { course = it },
        kind = kind,
        onKindChange = { kind = it },
        statusFilter = statusFilter,
        onStatusFilterChange = { statusFilter = it },
        query = query,
        onQueryChange = { query = it },
        quizMaskMode = quizMaskMode,
        onToggleQuizMask = {
            quizMaskMode = !quizMaskMode
            revealedInQuiz = emptySet()
        },
        expanded = expanded,
        revealedInQuiz = revealedInQuiz,
        solvingIds = solvingIds,
        runningBatch = batchJob?.isActive == true,
        batchProgress = batchProgress,
        exportingPdf = exportingPdf,
        actionNotice = actionNotice,
        actionNoticeOk = actionNoticeOk,
        onOpenAiConfig = { showAiDialog = true },
        onClickBatchSolve = {
            if (batchJob?.isActive == true) {
                batchJob?.cancel()
                batchJob = null
            } else if (!aiConfig.isReady) {
                showAiDialog = true
                Toast.makeText(context, "请先配置 AI 接口地址与 API Key", Toast.LENGTH_SHORT).show()
            } else if (batchCandidates.isEmpty()) {
                Toast.makeText(context, "当前列表中的错题都已有 AI 解答", Toast.LENGTH_SHORT).show()
            } else {
                actionNotice = ""
                batchProgress = "0/${batchCandidates.size}"
                batchJob = onStartBatchSolve(
                    batchCandidates,
                    { done, total, _ -> batchProgress = "$done/$total" },
                    { ok, msg ->
                        batchJob = null
                        batchProgress = ""
                        actionNoticeOk = ok
                        actionNotice = msg
                    }
                )
            }
        },
        onOpenPdfDialog = { if (!exportingPdf) showPdfDialog = true },
        onToggleOpen = { q ->
            val isOpen = q.id in expanded
            val visible = !quizMaskMode || q.id in revealedInQuiz
            if (quizMaskMode && !isOpen) {
                expanded = expanded + q.id
            } else if (quizMaskMode && isOpen && !visible) {
                revealedInQuiz = revealedInQuiz + q.id
            } else {
                expanded = if (isOpen) expanded - q.id else expanded + q.id
            }
        },
        onRevealAnswer = { q ->
            expanded = expanded + q.id
            revealedInQuiz = revealedInQuiz + q.id
        },
        onToggleMastered = { q -> onToggleMastered(q, !q.mastered) },
        onEditNote = { q -> noteEditing = q },
        onSolveAi = { q ->
            if (q.id !in solvingIds) {
                if (!aiConfig.isReady) {
                    showAiDialog = true
                    Toast.makeText(context, "请先配置 AI 接口地址与 API Key", Toast.LENGTH_SHORT).show()
                } else {
                    solvingIds = solvingIds + q.id
                    expanded = expanded + q.id
                    if (quizMaskMode) revealedInQuiz = revealedInQuiz + q.id
                    onSolveSingle(q) { ok, msg ->
                        solvingIds = solvingIds - q.id
                        actionNoticeOk = ok
                        actionNotice = msg
                    }
                }
            }
        }
    )
}

/**
 * 错题本真正 `LazyColumn` 虚拟化条目：
 * 顶部操作栏、筛选条作为独立 header item，每条分节头与错题卡片都是懒加载 item，彻底解决大题库卡顿。
 */
fun LazyListScope.wrongBookItems(
    c: WrongBookController,
    loadingSync: Boolean,
    onSyncWrong: () -> Unit
) {
    item(key = "wb_top_bar", contentType = "wb_controls") {
        val theme = LocalAppAppearance.current
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "官方错题集 + 已批答卷",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                GlassChip(
                    label = if (loadingSync) "收取中" else "收错题",
                    selected = false,
                    accent = LiquidColors.Purple,
                    onClick = { if (!loadingSync) onSyncWrong() }
                )
            }

            // 顶部功能条：AI 配置 / 批量 AI 补答 / 导出 PDF / 刷题遮挡
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionPillChip(
                    label = if (c.aiConfig.isReady) "AI 已配置" else "AI 配置",
                    icon = Icons.Outlined.Settings,
                    accent = if (c.aiConfig.isReady) LiquidColors.Mint else theme.accent,
                    highlighted = c.aiConfig.isReady,
                    onClick = c.onOpenAiConfig
                )
                if (c.questions.isNotEmpty()) {
                    ActionPillChip(
                        label = when {
                            c.runningBatch -> "停止 ${c.batchProgress}"
                            c.batchCandidates.isNotEmpty() -> "批量 AI 补答 (${c.batchCandidates.size})"
                            else -> "AI 已全覆盖"
                        },
                        icon = Icons.Outlined.AutoAwesome,
                        accent = if (c.runningBatch) LiquidColors.Orange else LiquidColors.Indigo,
                        highlighted = c.runningBatch,
                        onClick = c.onClickBatchSolve
                    )
                    ActionPillChip(
                        label = if (c.exportingPdf) "导出中..." else "导出 PDF",
                        icon = Icons.Outlined.PictureAsPdf,
                        accent = LiquidColors.Blue,
                        highlighted = false,
                        onClick = c.onOpenPdfDialog
                    )
                    ActionPillChip(
                        label = if (c.quizMaskMode) "刷题遮挡：开" else "刷题遮挡",
                        icon = Icons.Outlined.VisibilityOff,
                        accent = LiquidColors.Purple,
                        highlighted = c.quizMaskMode,
                        onClick = c.onToggleQuizMask
                    )
                }
            }

            if (c.actionNotice.isNotBlank()) {
                Text(
                    c.actionNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (c.actionNoticeOk) LiquidColors.Mint else LiquidColors.Orange
                )
            }
        }
    }

    if (c.questions.isEmpty()) {
        item(key = "wb_empty") {
            EmptyHint(
                title = "错题本还是空的",
                body = "先点上方「同步」拉取课程、作业与考试，再点「收错题」。已支持抓取官方错题集、答卷错题、半对扣分题以及老师未公开标准答案的错题；无标答题目可一键调用 AI 生成解析。"
            )
        }
        return
    }

    item(key = "wb_filters", contentType = "wb_filters") {
        val theme = LocalAppAppearance.current
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = c.query,
                onValueChange = c.onQueryChange,
                placeholder = { Text("搜索题干、选项、课程、笔记...", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = if (c.query.isNotBlank()) {
                    {
                        IconButton(onClick = { c.onQueryChange("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                textStyle = MaterialTheme.typography.bodySmall,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = theme.cardTop.copy(alpha = if (theme.isDark) 0.30f else 0.72f),
                    unfocusedContainerColor = theme.cardTop.copy(alpha = if (theme.isDark) 0.20f else 0.52f),
                    focusedBorderColor = theme.accent,
                    unfocusedBorderColor = Color.White.copy(alpha = theme.borderAlpha)
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(
                    label = "全部课程 ${c.questions.size}",
                    selected = c.course.isBlank(),
                    onClick = { c.onCourseChange("") },
                    accent = LiquidColors.Purple
                )
                c.courses.forEach { courseName ->
                    GlassChip(
                        label = courseName,
                        selected = c.course == courseName,
                        onClick = { c.onCourseChange(courseName) },
                        accent = LiquidColors.Purple
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(
                    label = "全部来源",
                    selected = c.kind.isBlank(),
                    onClick = { c.onKindChange("") },
                    accent = LiquidColors.Blue
                )
                GlassChip(
                    label = "作业 ${c.workCount}",
                    selected = c.kind == "work",
                    onClick = { c.onKindChange("work") },
                    accent = LiquidColors.Blue
                )
                GlassChip(
                    label = "考试 ${c.examCount}",
                    selected = c.kind == "exam",
                    onClick = { c.onKindChange("exam") },
                    accent = LiquidColors.Indigo
                )
                if (c.officialCount > 0) {
                    GlassChip(
                        label = "官方错题 ${c.officialCount}",
                        selected = c.kind == "official",
                        onClick = { c.onKindChange("official") },
                        accent = LiquidColors.Orange
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(
                    label = "全部状态",
                    selected = c.statusFilter == "all",
                    onClick = { c.onStatusFilterChange("all") }
                )
                GlassChip(
                    label = "未掌握 ${c.unmasteredByKindCount}",
                    selected = c.statusFilter == "unmastered",
                    onClick = { c.onStatusFilterChange("unmastered") },
                    accent = LiquidColors.Mint
                )
                if (c.noStdCount > 0) {
                    GlassChip(
                        label = "无标答 ${c.noStdCount}",
                        selected = c.statusFilter == "no_std",
                        onClick = { c.onStatusFilterChange("no_std") },
                        accent = LiquidColors.Orange
                    )
                }
                if (c.partialCount > 0) {
                    GlassChip(
                        label = "半对扣分 ${c.partialCount}",
                        selected = c.statusFilter == "partial",
                        onClick = { c.onStatusFilterChange("partial") },
                        accent = LiquidColors.Orange
                    )
                }
                if (c.aiDoneCount > 0) {
                    GlassChip(
                        label = "AI 已解 ${c.aiDoneCount}",
                        selected = c.statusFilter == "ai_done",
                        onClick = { c.onStatusFilterChange("ai_done") },
                        accent = LiquidColors.Indigo
                    )
                }
            }

            Text(
                "共 ${c.shown.size} 道 · 已掌握 ${c.masteredShownCount} · 无标答 ${c.noStdShownCount} · AI 已解 ${c.aiDoneShownCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (c.flatRows.isEmpty()) {
        item(key = "wb_no_match") {
            EmptyHint(
                title = "当前筛选下没有错题",
                body = "换个关键词或状态筛选条件试试"
            )
        }
    } else {
        items(
            items = c.flatRows,
            key = { it.key },
            contentType = { it.contentType }
        ) { row ->
            when (row) {
                is WrongBookRow.Header -> PaperHeader(
                    courseName = row.courseName,
                    paperLabel = row.paperLabel,
                    kind = row.kind,
                    time = row.time,
                    count = row.count
                )
                is WrongBookRow.Question -> {
                    val q = row.q
                    val open = q.id in c.expanded
                    val answerVisible = !c.quizMaskMode || q.id in c.revealedInQuiz
                    val solving = q.id in c.solvingIds
                    QuestionCard(
                        q = q,
                        open = open,
                        quizMaskMode = c.quizMaskMode,
                        answerVisible = answerVisible,
                        solving = solving,
                        onToggleOpen = { c.onToggleOpen(q) },
                        onRevealAnswer = { c.onRevealAnswer(q) },
                        onToggleMastered = { c.onToggleMastered(q) },
                        onEditNote = { c.onEditNote(q) },
                        onSolveAi = { c.onSolveAi(q) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionPillChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val theme = LocalAppAppearance.current
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .height(34.dp)
            .clip(shape)
            .background(
                if (highlighted) accent.copy(alpha = if (theme.isDark) 0.28f else 0.16f)
                else theme.cardTop.copy(alpha = if (theme.isDark) 0.34f else 0.72f)
            )
            .border(
                0.8.dp,
                if (highlighted) accent.copy(alpha = 0.65f)
                else Color.White.copy(alpha = theme.borderAlpha),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (highlighted) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp)
        )
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) accent else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private fun paperLabel(q: CxQuestion): String = when {
    q.sourceTitle.isNotBlank() -> q.sourceTitle
    q.sourceKind == "exam" -> "考试答卷"
    q.sourceKind == "work" -> "作业答卷"
    else -> "官方错题集"
}

@Composable
private fun PaperHeader(
    courseName: String,
    paperLabel: String,
    kind: String,
    time: String,
    count: Int
) {
    val accent = when (kind) {
        "exam" -> LiquidColors.Indigo
        "work" -> LiquidColors.Blue
        else -> LiquidColors.Orange
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "$courseName · $paperLabel",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (time.isNotBlank()) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Text(
            "$count 题",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun QuestionCard(
    q: CxQuestion,
    open: Boolean,
    quizMaskMode: Boolean,
    answerVisible: Boolean,
    solving: Boolean,
    onToggleOpen: () -> Unit,
    onRevealAnswer: () -> Unit,
    onToggleMastered: () -> Unit,
    onEditNote: () -> Unit,
    onSolveAi: () -> Unit
) {
    val theme = LocalAppAppearance.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(14.dp),
        tint = when {
            q.mastered -> LiquidColors.Mint
            !q.hasStandardAnswer -> LiquidColors.Orange
            else -> LiquidColors.Purple
        },
        refractBlobs = false,
        onClick = onToggleOpen
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                buildString {
                    if (q.num > 0) append("第 ${q.num} 题 · ")
                    append(q.typeLabel.ifBlank { "题目" })
                    if (q.score.isNotBlank()) {
                        if (q.earnedScore.isNotBlank()) append(" · 得 ${q.earnedScore}/${q.score} 分")
                        else append(" · ${q.score} 分")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (q.partialCorrect) Pill("半对", LiquidColors.Orange)
            if (!q.hasStandardAnswer) Pill("无标答", LiquidColors.Orange)
            if (q.aiAnswer.isNotBlank()) Pill("AI", LiquidColors.Indigo)
            if (q.mastered) Pill("已掌握", LiquidColors.Mint)
        }

        Spacer(Modifier.height(6.dp))
        Text(
            q.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (open) 24 else 3,
            overflow = TextOverflow.Ellipsis
        )

        if (open) {
            if (q.options.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    q.options.forEach { o ->
                        Text(
                            o,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (quizMaskMode && !answerVisible) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .clickable(onClick = onRevealAnswer)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "刷题遮挡中 · 点击翻开核对答案与解析",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Spacer(Modifier.height(8.dp))
                LabeledLine("我的答案", q.myAnswer.ifBlank { "（未作答）" }, LiquidColors.Orange)
                Spacer(Modifier.height(4.dp))
                if (q.hasStandardAnswer) {
                    LabeledLine("正确答案", q.rightAnswer, LiquidColors.Mint)
                } else {
                    LabeledLine(
                        "正确答案",
                        "老师未公开标准答案（可点击下方「AI 解答」生成参考答案）",
                        MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (q.analysis.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    LabeledLine("官方解析", q.analysis, MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (q.aiAnswer.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.Indigo.copy(alpha = if (theme.isDark) 0.16f else 0.08f))
                            .border(
                                0.75.dp,
                                LiquidColors.Indigo.copy(alpha = 0.25f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                buildString {
                                    append("AI 参考解答")
                                    if (q.aiModel.isNotBlank()) append(" · ").append(q.aiModel)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = LiquidColors.Indigo,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                if (solving) "重解中..." else "重新解答",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = !solving, onClick = onSolveAi)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            q.aiAnswer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (q.userNote.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    LabeledLine("个人笔记", q.userNote, LiquidColors.Purple)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                when {
                    !open -> if (quizMaskMode) "点开做题" else "点开看答案"
                    quizMaskMode && !answerVisible -> "点此核对"
                    else -> "收起"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))

            Row(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(LiquidColors.Indigo.copy(alpha = if (theme.isDark) 0.22f else 0.12f))
                    .clickable(enabled = !solving, onClick = onSolveAi)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (solving) {
                    CircularProgressIndicator(
                        Modifier.size(11.dp),
                        strokeWidth = 1.6.dp,
                        color = LiquidColors.Indigo
                    )
                } else {
                    Icon(
                        Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = LiquidColors.Indigo,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    when {
                        solving -> "解答中"
                        q.aiAnswer.isNotBlank() -> "重解"
                        else -> "AI 解答"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = LiquidColors.Indigo,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color.White.copy(alpha = if (theme.isDark) 0.12f else 0.36f))
                    .clickable(onClick = onEditNote)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    Icons.Outlined.EditNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    if (q.userNote.isNotBlank()) "改笔记" else "笔记",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }

            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        if (q.mastered) LiquidColors.Mint.copy(alpha = 0.16f)
                        else Color.White.copy(alpha = if (theme.isDark) 0.12f else 0.36f)
                    )
                    .clickable(onClick = onToggleMastered)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    if (q.mastered) "已掌握" else "标记掌握",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (q.mastered) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun LabeledLine(label: String, value: String, color: Color) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
        Text(value, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
