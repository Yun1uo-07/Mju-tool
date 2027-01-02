package com.mju.campus.ui.grades

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mju.campus.data.AcademicProgress
import com.mju.campus.data.GpaFormula
import com.mju.campus.data.Grade
import com.mju.campus.data.GradeCalculator
import com.mju.campus.data.GradeDetail
import com.mju.campus.data.TermSpec
import com.mju.campus.data.name
import com.mju.campus.feature.academic.AcademicRecords
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.ui.academic.AcademicTermPicker
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSegmentItem
import com.mju.design.theme.GlassSegmentedControl
import com.mju.design.theme.GlassStat
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalMjuReducedMotion
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import java.util.Calendar
import java.util.Locale

private fun fmtTime(ms: Long): String {
    if (ms <= 0L) return "尚未同步"
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    return String.format(
        Locale.CHINA, "%04d-%02d-%02d %02d:%02d",
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
        c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradesScreen(
    results: AcademicRecords,
    schedule: ScheduleFeature,
    onBack: () -> Unit,
    initialTab: Int = 0
) {
    val grades by results.grades.collectAsState()
    val gradeDetails by results.gradeDetails.collectAsState()
    val academicProgress by results.academicProgress.collectAsState()
    val config by schedule.jwglConfig.collectAsState()
    val settings by schedule.settings.collectAsState()
    val lastSync by results.gradesLastSync.collectAsState()

    var activeTab by remember { mutableIntStateOf(initialTab) }
    var term by remember(config.xnm, config.xqm) {
        mutableStateOf(TermSpec.fromJwgl(config.xnm, config.xqm))
    }
    var showSyncParams by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }
    var showFormula by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    var selectedGrade by remember { mutableStateOf<Grade?>(null) }

    val formula = settings.gpaFormula
    val summary = remember(grades, formula) { GradeCalculator.summarize(grades, formula) }
    val grouped = remember(grades) {
        grades.groupBy { it.termLabel }.entries.sortedWith(
            compareByDescending<Map.Entry<String, List<Grade>>> {
                it.value.maxOfOrNull { g -> g.xnm.toIntOrNull() ?: 0 } ?: 0
            }.thenByDescending {
                it.value.maxOfOrNull { g -> g.xqm.toIntOrNull() ?: 0 } ?: 0
            }
        )
    }
    val detailMap = remember(gradeDetails) {
        gradeDetails.associateBy { "${it.xnm}|${it.xqm}|${it.courseNo}|${it.courseName}" }
    }

    val syncCurrent: (Boolean) -> Unit = { allTerms ->
        if (!loading) {
            loading = true
            success = false
            status = if (allTerms) "正在同步所选学年及前三学年成绩…" else "正在同步${term.label}成绩…"
            results.syncGrades(term, allTerms) { ok, msg ->
                loading = false
                success = ok
                status = msg
            }
        }
    }

    val syncProgress: () -> Unit = {
        if (!loading) {
            loading = true
            success = false
            status = "正在同步学业完成情况…"
            results.syncAcademicProgress { ok, msg ->
                loading = false
                success = ok
                status = msg
            }
        }
    }

    MjuPageScaffold(
        title = "成绩与学业",
        subtitle = if (activeTab == 0) formula.displayName else "课程类别学分完成进度",
        onBack = onBack,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (activeTab == 0) {
                    GlassIconButton(
                        onClick = { showSyncParams = !showSyncParams },
                        contentDescription = "调整查询参数"
                    ) {
                        Icon(
                            Icons.Filled.Tune,
                            contentDescription = null,
                            tint = if (showSyncParams) LiquidColors.Blue else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                GlassIconButton(
                    onClick = { if (activeTab == 0) syncCurrent(true) else syncProgress() },
                    contentDescription = "刷新"
                ) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            // GPU 滑块分段切换：课程成绩 | 学业进度
            GlassSegmentedControl(
                items = listOf(
                    GlassSegmentItem(
                        label = "课程成绩",
                        badge = grades.size.takeIf { it > 0 }?.toString()
                    ),
                    GlassSegmentItem(label = "学业进度")
                ),
                selectedIndex = activeTab,
                onSelect = { activeTab = it }
            )

            if (status.isNotBlank()) {
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (success) LiquidColors.Blue else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (activeTab == 0) {
                // 紧凑参数面板：默认折叠，避免占半屏空间
                AnimatedVisibility(visible = showSyncParams) {
                    GlassCard(contentPadding = PaddingValues(14.dp)) {
                        AcademicTermPicker(term, enabled = !loading) { term = it }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton(
                                text = "查所选学期",
                                onClick = { syncCurrent(false) },
                                variant = GlassButtonVariant.PRIMARY,
                                size = GlassButtonSize.COMPACT,
                                enabled = !loading,
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "查四学年",
                                onClick = { syncCurrent(true) },
                                variant = GlassButtonVariant.SECONDARY,
                                size = GlassButtonSize.COMPACT,
                                enabled = !loading,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 绩点总览 HERO 卡
                GlassCard(
                    level = GlassSurfaceLevel.HERO,
                    tint = LiquidColors.Blue,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "平均学分绩点",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    String.format(Locale.CHINA, "%.2f", summary.weightedGpa),
                                    style = MaterialTheme.typography.displayLarge.tabular(),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    " / ${String.format(Locale.CHINA, "%.1f", formula.maxPoint)}",
                                    style = MaterialTheme.typography.titleMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                            }
                            Text(
                                if (summary.courseCount > 0) "共 ${summary.courseCount} 门 · 最近同步 ${fmtTime(lastSync)}"
                                else "点击右上角刷新或下方按钮同步",
                                style = MaterialTheme.typography.labelSmall,
                                color = LiquidColors.Blue,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        GpaRing(
                            progress = (summary.weightedGpa / formula.maxPoint.coerceAtLeast(0.1)).toFloat(),
                            maxPoint = formula.maxPoint,
                            modifier = Modifier.size(96.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        GlassStat("加权均分", String.format(Locale.CHINA, "%.2f", summary.weightedScore))
                        GlassStat("总学分", String.format(Locale.CHINA, "%.1f", summary.totalCredits))
                        GlassStat("已获学分", String.format(Locale.CHINA, "%.1f", summary.earnedCredits))
                        GlassStat("不及格", "${summary.failedCount}")
                    }
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassButton(
                            text = if (loading) "正在同步成绩…" else "同步四学年成绩",
                            icon = Icons.Filled.Refresh,
                            variant = if (grades.isEmpty()) GlassButtonVariant.PRIMARY else GlassButtonVariant.TONAL,
                            size = GlassButtonSize.COMPACT,
                            loading = loading,
                            enabled = !loading,
                            onClick = { syncCurrent(true) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassButton(
                                text = "绩点公式",
                                variant = GlassButtonVariant.SECONDARY,
                                size = GlassButtonSize.COMPACT,
                                onClick = { showFormula = true },
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "手动录入",
                                variant = GlassButtonVariant.SECONDARY,
                                size = GlassButtonSize.COMPACT,
                                onClick = { showManual = true },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 成绩列表（点单行看平时/期中/期末分项）
                if (grades.isEmpty()) {
                    GlassCard(contentPadding = PaddingValues(16.dp)) {
                        Text("还没有成绩数据", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "先完成教务登录，再点「同步四学年」拉取历年成绩；点击任意成绩行可查看分项明细。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    grouped.forEach { (term, list) ->
                        Text(
                            term,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                        GlassCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                            list.forEachIndexed { index, grade ->
                                val detail = detailMap["${grade.xnm}|${grade.xqm}|${grade.courseNo}|${grade.courseName}"]
                                    ?: gradeDetails.firstOrNull {
                                        it.courseName == grade.courseName &&
                                            (it.xnm.isBlank() || it.xnm == grade.xnm)
                                    }
                                GradeRow(
                                    g = grade,
                                    hasDetail = detail != null,
                                    onClick = { selectedGrade = grade }
                                )
                                if (index != list.lastIndex) {
                                    GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.28f)
                                }
                            }
                        }
                    }
                }
            } else {
                // 学业完成情况 Tab
                AcademicProgressSection(
                    progress = academicProgress,
                    loading = loading,
                    onSync = syncProgress
                )
            }
        }
    }

    selectedGrade?.let { g ->
        val detail = detailMap["${g.xnm}|${g.xqm}|${g.courseNo}|${g.courseName}"]
            ?: gradeDetails.firstOrNull {
                it.courseName == g.courseName && (it.xnm.isBlank() || it.xnm == g.xnm)
            }
        GradeDetailSheet(
            grade = g,
            detail = detail,
            onDismiss = { selectedGrade = null }
        )
    }

    if (showFormula) {
        GpaFormulaDialog(
            current = formula,
            onDismiss = { showFormula = false },
            onPick = { f ->
                schedule.saveSettings(
                    settings.copy(
                        gpaFormulaId = f.id,
                        gpaOffset = f.offset,
                        gpaDivisor = f.divisor,
                        gpaMaxPoint = f.maxPoint
                    )
                )
                showFormula = false
            }
        )
    }

    if (showManual) {
        ManualGradeDialog(
            onDismiss = { showManual = false },
            onSave = { g ->
                results.addManualGrade(g)
                showManual = false
            }
        )
    }
}

@Composable
private fun AcademicProgressSection(
    progress: AcademicProgress?,
    loading: Boolean,
    onSync: () -> Unit
) {
    if (progress == null) {
        GlassCard(contentPadding = PaddingValues(18.dp)) {
            Text("暂无学业完成情况", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "同步培养方案要求的各类别学分与已修学分；若学校暂未开放该接口，将提示未返回。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            GlassButton(
                text = if (loading) "同步中…" else "同步学业进度",
                onClick = onSync,
                primary = true,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }

    GlassCard(
        level = GlassSurfaceLevel.HERO,
        tint = LiquidColors.Mint,
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("总学分完成度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                val req = progress.totalRequiredCredits
                val earned = progress.totalEarnedCredits
                Text(
                    if (req > 0) "${fmtNum(earned)} / ${fmtNum(req)} 学分" else "已修 ${fmtNum(earned)} 学分",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            if (progress.averageGpa.isNotBlank()) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("教务总绩点", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(progress.averageGpa, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LiquidColors.Blue)
                }
            }
        }
        if (progress.totalRequiredCredits > 0) {
            Spacer(Modifier.height(10.dp))
            val ratio = (progress.totalEarnedCredits / progress.totalRequiredCredits).toFloat().coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                color = LiquidColors.Mint,
                trackColor = Color.White.copy(alpha = 0.35f)
            )
        }
        if (progress.warningText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "学业提示：${progress.warningText}",
                style = MaterialTheme.typography.labelMedium,
                color = LiquidColors.Orange
            )
        }
    }

    if (progress.categories.isNotEmpty()) {
        GlassCard(contentPadding = PaddingValues(vertical = 4.dp)) {
            progress.categories.forEachIndexed { idx, cat ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(cat.category, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            if (cat.requiredCredits > 0) "${fmtNum(cat.earnedCredits)} / ${fmtNum(cat.requiredCredits)} 学分"
                            else "已修 ${fmtNum(cat.earnedCredits)} 学分",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (cat.requiredCredits > 0) {
                        Spacer(Modifier.height(6.dp))
                        val pct = (cat.earnedCredits / cat.requiredCredits).toFloat().coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = if (pct >= 1f) LiquidColors.Mint else LiquidColors.Blue,
                            trackColor = Color.White.copy(alpha = 0.3f)
                        )
                    }
                }
                if (idx != progress.categories.lastIndex) {
                    GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.25f)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GradeDetailSheet(
    grade: Grade,
    detail: GradeDetail?,
    onDismiss: () -> Unit
) {
    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = grade.courseName,
        subtitle = grade.termLabel.takeIf { it.isNotBlank() }
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    GradeMetaRow("总评成绩", detail?.total?.ifBlank { grade.scoreText } ?: grade.scoreText.ifBlank { "—" })
                    GradeMetaRow("课程绩点", grade.gradePoint?.let { String.format(Locale.CHINA, "%.2f", it) } ?: "—")
                    GradeMetaRow("学分", if (grade.credit > 0) fmtNum(grade.credit) else "—")
                    if (grade.termLabel.isNotBlank()) GradeMetaRow("学期", grade.termLabel)
                    if (grade.courseType.isNotBlank()) GradeMetaRow("课程性质", grade.courseType)
                    if (grade.examType.isNotBlank()) GradeMetaRow("考核方式", grade.examType)
                }
            }

            val parts = listOfNotNull(
                detail?.regular?.takeIf { it.isNotBlank() }?.let { "平时成绩" to it },
                detail?.midterm?.takeIf { it.isNotBlank() }?.let { "期中成绩" to it },
                detail?.finalExam?.takeIf { it.isNotBlank() }?.let { "期末成绩" to it },
                detail?.experiment?.takeIf { it.isNotBlank() }?.let { "实验成绩" to it },
                detail?.practice?.takeIf { it.isNotBlank() }?.let { "实践成绩" to it }
            )
            if (parts.isNotEmpty()) {
                GlassCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("成绩分项", style = MaterialTheme.typography.labelMedium, color = LiquidColors.Blue, fontWeight = FontWeight.SemiBold)
                        parts.forEach { (k, v) -> GradeMetaRow(k, v) }
                    }
                }
            } else {
                Text(
                    "学校暂未返回该课程的平时/期末分项，已展示总评与绩点。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GradeMetaRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium.tabular(), fontWeight = FontWeight.SemiBold)
    }
}

private fun fmtNum(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else String.format(Locale.CHINA, "%.1f", v)

@Composable
private fun GpaFormulaDialog(
    current: GpaFormula,
    onDismiss: () -> Unit,
    onPick: (GpaFormula) -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "绩点换算公式",
        subtitle = "选择和本校/学院一致的公式，GPA 将立刻重算",
        actions = {
            GlassButton(
                text = "关闭",
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        }
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GpaFormula.PRESETS.forEach { f ->
                val selected = f.id == current.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) LiquidColors.Blue.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.40f)
                        )
                        .clickable { onPick(f) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) LiquidColors.Blue
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Text("✓", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            f.formulaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualGradeDialog(
    onDismiss: () -> Unit,
    onSave: (Grade) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var credit by remember { mutableStateOf("") }
    var score by remember { mutableStateOf("") }
    var term by remember { mutableStateOf("") }
    val canSave = name.trim().isNotBlank() && score.toDoubleOrNull() != null

    GlassDialog(
        onDismissRequest = onDismiss,
        title = "手动录入成绩",
        actions = {
            GlassButton(
                text = "取消",
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f),
                onClick = onDismiss
            )
            GlassButton(
                text = "保存",
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                enabled = canSave,
                modifier = Modifier.weight(1f),
                onClick = {
                    val n = name.trim()
                    val c = credit.toDoubleOrNull() ?: 0.0
                    val s = score.toDoubleOrNull()
                    if (n.isNotBlank() && s != null) {
                        onSave(
                            Grade(
                                courseName = n,
                                credit = c,
                                scoreText = score.trim(),
                                scoreValue = s,
                                passed = s >= 60.0,
                                includeInGpa = true,
                                courseType = "手动录入",
                                xnm = "",
                                xqm = "",
                                source = "manual"
                            )
                        )
                    }
                }
            )
        }
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassTextField(
                value = name,
                onValueChange = { name = it },
                label = "课程名",
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = credit,
                    onValueChange = { credit = it.filter { c -> c.isDigit() || c == '.' } },
                    label = "学分",
                    modifier = Modifier.weight(1f)
                )
                GlassTextField(
                    value = score,
                    onValueChange = { score = it.filter { c -> c.isDigit() || c == '.' } },
                    label = "成绩",
                    modifier = Modifier.weight(1f)
                )
            }
            GlassTextField(
                value = term,
                onValueChange = { term = it },
                label = "学期（如 2026-2027 第一学期）",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun GpaRing(progress: Float, maxPoint: Double, modifier: Modifier = Modifier) {
    val reducedMotion = LocalMjuReducedMotion.current
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(if (reducedMotion) 1 else 900, easing = FastOutSlowInEasing),
        label = "gpa-ring"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 9.dp.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.28f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(LiquidColors.Teal, LiquidColors.Blue, LiquidColors.Indigo, LiquidColors.Purple, LiquidColors.Teal)
                ),
                startAngle = -90f,
                sweepAngle = 360f * animated,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                String.format(Locale.CHINA, "%.2f", animated * maxPoint),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text("GPA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GradeRow(g: Grade, hasDetail: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (g.passed) LiquidColors.Mint else LiquidColors.Red)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(g.courseName, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOf(
                    if (g.credit > 0) "${g.credit} 学分" else "",
                    g.courseType,
                    if (hasDetail) "含分项" else g.examType
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                g.scoreText.ifBlank { "—" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (g.passed) MaterialTheme.colorScheme.onSurface else LiquidColors.Red
            )
            Text(
                g.gradePoint?.let { String.format(Locale.CHINA, "绩点 %.2f", it) } ?: "绩点 —",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
