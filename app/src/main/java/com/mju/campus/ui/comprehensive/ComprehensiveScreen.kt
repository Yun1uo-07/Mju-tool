package com.mju.campus.ui.comprehensive

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mju.campus.data.ComprehensiveCalculator
import com.mju.campus.data.ComprehensiveRecord
import com.mju.campus.data.GradeCalculator
import com.mju.campus.feature.academic.AcademicRecords
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ScoreField(val key: String, val label: String)

private data class DimensionSpec(
    val key: String,
    val name: String,
    val weightLabel: String,
    val formula: String,
    val accent: Color,
    val fields: List<ScoreField>,
    val scoreKey: String
)

private val dimensions = listOf(
    DimensionSpec(
        key = "moral",
        name = "德育",
        weightLabel = "20%",
        formula = "F1 =（基本分 50 + 日常表现 20 + 奖励分 − 扣罚分）× 20%",
        accent = LiquidColors.Blue,
        fields = listOf(
            ScoreField("moralBase", "基本分 A1"),
            ScoreField("moralDaily", "日常表现 A2"),
            ScoreField("moralBonus", "奖励分 A3"),
            ScoreField("moralPenalty", "扣罚分 A4")
        ),
        scoreKey = "moral"
    ),
    DimensionSpec(
        key = "academic",
        name = "智育",
        weightLabel = "65%",
        formula = "F2 =（学习成绩 B1 × 80% + 奖励分 − 扣罚分）× 65%",
        accent = LiquidColors.Indigo,
        fields = listOf(
            ScoreField("academicScore", "B1 加权平均分"),
            ScoreField("academicBonus", "奖励分 B2"),
            ScoreField("academicPenalty", "扣罚分 B3")
        ),
        scoreKey = "academic"
    ),
    DimensionSpec(
        key = "physical",
        name = "体育",
        weightLabel = "5%",
        formula = "F3 =（基本分 + 奖励分 − 扣罚分）× 5%",
        accent = LiquidColors.Mint,
        fields = listOf(
            ScoreField("physicalBase", "基本分 C1"),
            ScoreField("physicalBonus", "奖励分 C2"),
            ScoreField("physicalPenalty", "扣罚分 C3")
        ),
        scoreKey = "physical"
    ),
    DimensionSpec(
        key = "aesthetic",
        name = "美育",
        weightLabel = "5%",
        formula = "F4 =（基本分 + 奖励分 − 扣罚分）× 5%",
        accent = LiquidColors.Purple,
        fields = listOf(
            ScoreField("aestheticBase", "基本分 D1"),
            ScoreField("aestheticBonus", "奖励分 D2"),
            ScoreField("aestheticPenalty", "扣罚分 D3")
        ),
        scoreKey = "aesthetic"
    ),
    DimensionSpec(
        key = "labor",
        name = "劳育",
        weightLabel = "5%",
        formula = "F5 =（基本分 + 奖励分）× 5%",
        accent = LiquidColors.Orange,
        fields = listOf(
            ScoreField("laborBase", "基本分 E1"),
            ScoreField("laborBonus", "奖励分 E2")
        ),
        scoreKey = "labor"
    )
)

private fun numText(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.CHINA, "%.2f", v)

private fun recordToValues(r: ComprehensiveRecord): Map<String, String> = mapOf(
    "moralBase" to numText(r.moralBase),
    "moralDaily" to numText(r.moralDaily),
    "moralBonus" to numText(r.moralBonus),
    "moralPenalty" to numText(r.moralPenalty),
    "academicScore" to numText(r.academicScore),
    "academicBonus" to numText(r.academicBonus),
    "academicPenalty" to numText(r.academicPenalty),
    "physicalBase" to numText(r.physicalBase),
    "physicalBonus" to numText(r.physicalBonus),
    "physicalPenalty" to numText(r.physicalPenalty),
    "aestheticBase" to numText(r.aestheticBase),
    "aestheticBonus" to numText(r.aestheticBonus),
    "aestheticPenalty" to numText(r.aestheticPenalty),
    "laborBase" to numText(r.laborBase),
    "laborBonus" to numText(r.laborBonus)
)

private fun levelOf(total: Double): String = when {
    total >= 90 -> "优秀"
    total >= 80 -> "良好"
    total >= 70 -> "中等"
    total >= 60 -> "及格"
    else -> "待提升"
}

@Composable
fun ComprehensiveScreen(results: AcademicRecords, onBack: () -> Unit) {
    val saved by results.comprehensive.collectAsState()
    val grades by results.grades.collectAsState()
    val gradeSummary = remember(grades) { GradeCalculator.summarize(grades) }
    val uriHandler = LocalUriHandler.current

    var values by remember { mutableStateOf(recordToValues(saved)) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(saved.updatedAt) {
        values = recordToValues(saved)
    }

    fun number(key: String): Double = values[key]?.toDoubleOrNull() ?: 0.0

    fun buildRecord(): ComprehensiveRecord = saved.copy(
        moralBase = number("moralBase"),
        moralDaily = number("moralDaily"),
        moralBonus = number("moralBonus"),
        moralPenalty = number("moralPenalty"),
        academicScore = number("academicScore"),
        academicBonus = number("academicBonus"),
        academicPenalty = number("academicPenalty"),
        physicalBase = number("physicalBase"),
        physicalBonus = number("physicalBonus"),
        physicalPenalty = number("physicalPenalty"),
        aestheticBase = number("aestheticBase"),
        aestheticBonus = number("aestheticBonus"),
        aestheticPenalty = number("aestheticPenalty"),
        laborBase = number("laborBase"),
        laborBonus = number("laborBonus")
    )

    val result = ComprehensiveCalculator.calculate(buildRecord())
    val dimensionScores = mapOf(
        "moral" to result.moralScore,
        "academic" to result.academicScore,
        "physical" to result.physicalScore,
        "aesthetic" to result.aestheticScore,
        "labor" to result.laborScore
    )

    MjuPageScaffold(
        title = "综测计算",
        subtitle = "闽江大学 · 五育测评（2025 细则口径）",
        onBack = onBack
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 总览 HERO 折射卡
            GlassCard(
                level = GlassSurfaceLevel.HERO,
                tint = LiquidColors.Blue
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "综合测评总分",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                String.format(Locale.CHINA, "%.2f", result.total),
                                style = MaterialTheme.typography.displayLarge.tabular(),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                " 分",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        Text(
                            "${levelOf(result.total)} · 满分 100",
                            style = MaterialTheme.typography.labelMedium,
                            color = LiquidColors.Blue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    ScoreRing(
                        progress = (result.total / 100.0).toFloat(),
                        modifier = Modifier.size(116.dp)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dimensions.forEach { dim ->
                        val score = dimensionScores[dim.scoreKey] ?: 0.0
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(dim.accent.copy(alpha = 0.10f))
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("F${dimensions.indexOf(dim) + 1}", style = MaterialTheme.typography.labelSmall, color = dim.accent, fontWeight = FontWeight.Bold)
                            Text(String.format(Locale.CHINA, "%.1f", score), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "权重：德育 20% · 智育 65% · 体育 5% · 美育 5% · 劳育 5%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                "录入各育原始分，自动折算",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )

            dimensions.forEach { dim ->
                DimensionCard(
                    spec = dim,
                    values = values,
                    score = dimensionScores[dim.scoreKey] ?: 0.0,
                    onChange = { key, v -> values = values + (key to v) },
                    onImportAcademic = if (dim.key == "academic") {
                        {
                            if (gradeSummary.weightedScore > 0.0) {
                                values = values + ("academicScore" to String.format(Locale.CHINA, "%.2f", gradeSummary.weightedScore))
                                status = "已从成绩页导入 B1：${String.format(Locale.CHINA, "%.2f", gradeSummary.weightedScore)} 分（学分加权平均分）"
                            } else {
                                status = "暂无成绩数据，请先到「成绩与绩点」同步"
                            }
                        }
                    } else null
                )
            }

            // 口径说明
            GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                Text("计算口径", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "德育 20%：基本分 50 + 日常表现 20 + 奖励分（≤30）− 扣罚分。\n" +
                        "智育 65%：学习成绩（学分加权平均分）×80% + 奖励分（≤20）− 扣罚分。\n" +
                        "体育 / 美育 / 劳育各 5%：基本分 + 奖励分 − 扣罚分。\n" +
                        "总分 = F1 + F2 + F3 + F4 + F5。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "依据：闽江大学本科学生综合素质测评实施办法（修订）及新闻传播学院 2025 版细则。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    GlassTextButton(
                        text = "查看原文",
                        onClick = { uriHandler.openUri("https://sjc.mju.edu.cn/2025/1208/c6249a213153/page.htm") }
                    )
                }
            }

            if (status.isNotBlank()) {
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = LiquidColors.Blue,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            GlassButton(
                text = "保存本次计算",
                onClick = {
                    results.saveComprehensive(buildRecord())
                    status = "已保存 · " + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date())
                },
                primary = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "计算结果只保存在本机。各学院奖励分上限、扣分标准可能不同，以本学院最新文件为准。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ScoreRing(progress: Float, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "score-ring"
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
                String.format(Locale.CHINA, "%.0f", animated * 100),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text("%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DimensionCard(
    spec: DimensionSpec,
    values: Map<String, String>,
    score: Double,
    onChange: (String, String) -> Unit,
    onImportAcademic: (() -> Unit)? = null
) {
    GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(spec.accent)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(spec.name, style = MaterialTheme.typography.titleLarge)
                Text(spec.formula, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "F${dimensions.indexOfFirst { it.key == spec.key } + 1} · ${spec.weightLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = spec.accent,
                    fontWeight = FontWeight.SemiBold
                )
                Text(String.format(Locale.CHINA, "%.2f", score), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        if (onImportAcademic != null) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassTextButton(text = "从成绩页导入 B1", onClick = onImportAcademic, color = spec.accent)
            }
        }
        Spacer(Modifier.height(12.dp))
        spec.fields.chunked(2).forEach { rowFields ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowFields.forEach { field ->
                    GlassTextField(
                        value = values[field.key].orEmpty(),
                        onValueChange = { onChange(field.key, it) },
                        label = field.label,
                        modifier = Modifier.weight(1f),
                        keyboardType = KeyboardType.Decimal
                    )
                }
                if (rowFields.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
