package com.mju.campus.ui.grades

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Grade
import com.mju.campus.data.GpaFormula
import com.mju.campus.data.name
import com.mju.campus.data.GradeCalculator
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassStat
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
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

@Composable
fun GradesScreen(vm: MainViewModel, onBack: () -> Unit) {
    val grades by vm.grades.collectAsState()
    val config by vm.jwglConfig.collectAsState()
    val settings by vm.settings.collectAsState()
    val savedStudentId by vm.gradeStudentId.collectAsState()
    val lastSync by vm.gradesLastSync.collectAsState()

    var xnm by remember { mutableStateOf(config.xnm) }
    var xqm by remember { mutableStateOf(config.xqm) }
    var studentId by remember { mutableStateOf(savedStudentId) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }
    var showFormula by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }

    LaunchedEffect(config, savedStudentId) {
        xnm = config.xnm
        xqm = config.xqm
        studentId = savedStudentId.ifBlank { config.username }
    }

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

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "成绩与绩点",
                subtitle = formula.displayName,
                onBack = onBack
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 绩点总览
            GlassCard(tint = LiquidColors.Blue) {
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
                                style = MaterialTheme.typography.displayLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                " / ${String.format(Locale.CHINA, "%.1f", formula.maxPoint)}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        Text(
                            if (summary.courseCount > 0) "共 ${summary.courseCount} 门课程 · 已获 ${String.format(Locale.CHINA, "%.1f", summary.earnedCredits)} 学分" else "还没有成绩数据",
                            style = MaterialTheme.typography.labelMedium,
                            color = LiquidColors.Blue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    GpaRing(
                        progress = (summary.weightedGpa / formula.maxPoint.coerceAtLeast(0.1)).toFloat(),
                        maxPoint = formula.maxPoint,
                        modifier = Modifier.size(116.dp)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    GlassStat("加权平均分", String.format(Locale.CHINA, "%.2f", summary.weightedScore))
                    GlassStat("总学分", String.format(Locale.CHINA, "%.1f", summary.totalCredits))
                    GlassStat("已获学分", String.format(Locale.CHINA, "%.1f", summary.earnedCredits))
                    GlassStat("课程数", "${summary.courseCount}")
                }
                if (summary.failedCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "不及格 ${summary.failedCount} 门（按 0 绩点计入平均）",
                        style = MaterialTheme.typography.labelMedium,
                        color = LiquidColors.Red
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "换算公式：${formula.formulaText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "最近同步：${fmtTime(lastSync)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "切换绩点公式",
                        onClick = { showFormula = true },
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "手动录入成绩",
                        onClick = { showManual = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 同步设置
            GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                Text("从教务同步", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "复用「教务同步」的登录会话；若提示未登录，请先到 我的 → 教务同步 登录一次。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassTextField(
                        value = xnm, onValueChange = { xnm = it },
                        label = "学年", modifier = Modifier.weight(1f)
                    )
                    GlassTextField(
                        value = xqm, onValueChange = { xqm = it },
                        label = "学期", modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = studentId, onValueChange = { studentId = it },
                    label = "学号（su 参数，可选）", modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "查当前学期",
                        onClick = {
                            if (loading) return@GlassButton
                            loading = true; status = "正在查询当前学期成绩…"; success = false
                            vm.syncGrades(xnm.trim(), xqm.trim(), studentId.trim(), false) { ok, msg ->
                                loading = false; success = ok; status = msg
                            }
                        },
                        primary = true,
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "查全部学期",
                        onClick = {
                            if (loading) return@GlassButton
                            loading = true; status = "正在查询近四年成绩…"; success = false
                            vm.syncGrades(xnm.trim(), xqm.trim(), studentId.trim(), true) { ok, msg ->
                                loading = false; success = ok; status = msg
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (loading) {
                    Spacer(Modifier.height(8.dp))
                    Text("查询中…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        status, style = MaterialTheme.typography.bodySmall,
                        color = if (success) LiquidColors.Blue else MaterialTheme.colorScheme.error
                    )
                }
            }

            // 成绩列表
            if (grades.isEmpty()) {
                GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                    Text(
                        "还没有成绩数据",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "先完成教务登录，再点「查全部学期」同步成绩。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                grouped.forEach { (term, list) ->
                    Text(
                        term,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                    )
                    GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
                        list.forEachIndexed { index, grade ->
                            GradeRow(grade)
                            if (index != list.lastIndex) {
                                GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.35f)
                            }
                        }
                    }
                }
            }

            Text(
                "绩点口径：平均学分绩点 = Σ(课程学分×课程绩点) ÷ Σ课程学分；加权平均分同口径按学分加权。\n" +
                    "若学校不提供绩点、只给学习通综合成绩，用「手动录入成绩」或「切换绩点公式」按本校规则换算。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (showFormula) {
        GpaFormulaDialog(
            current = formula,
            onDismiss = { showFormula = false },
            onPick = { f ->
                vm.saveSettings(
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
                vm.addManualGrade(g)
                showManual = false
            }
        )
    }
}

@Composable
private fun GpaFormulaDialog(
    current: GpaFormula,
    onDismiss: () -> Unit,
    onPick: (GpaFormula) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("绩点换算公式") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "学校不同、学院不同，公式都可能不一样。选一个和教务/学院文件一致的即可，GPA 会立刻重算。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                GpaFormula.PRESETS.forEach { f ->
                    val selected = f.id == current.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) LiquidColors.Blue.copy(alpha = 0.14f)
                                else Color.White.copy(alpha = 0.22f)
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
                                    else Color.White.copy(alpha = 0.6f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Text("✓", style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                f.formulaText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动录入成绩") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "学习通只给综合成绩时，按课程逐条录进来，App 会按当前公式算绩点。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("课程名") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = credit, onValueChange = { credit = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("学分") }, singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = score, onValueChange = { score = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("成绩") }, singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = term, onValueChange = { term = it },
                    label = { Text("学期（如 2026-2027 第一学期）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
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
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun GpaRing(progress: Float, maxPoint: Double, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "gpa-ring"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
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
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text("GPA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GradeRow(g: Grade) {
    Row(
        Modifier
            .fillMaxWidth()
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
                    g.examType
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
