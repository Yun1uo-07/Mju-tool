package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.CxQuestion
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors

/**
 * 错题本：按「答卷」分组。
 *
 * 每道错题都能看出来自哪门课、哪次作业/考试、第几题、几分，
 * 而不是像官方错题集那样一锅端。
 */
@Composable
fun WrongBookSection(
    questions: List<CxQuestion>,
    onToggleMastered: (CxQuestion, Boolean) -> Unit
) {
    if (questions.isEmpty()) {
        EmptyHint(
            title = "错题本还是空的",
            body = "先点「同步」拉一次作业和考试，再点「收错题」。只会收已批阅、且允许查看答卷的题目；" +
                "主观题（写作/朗读）没有标准答案，也不会算错题。"
        )
        return
    }
    var course by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(setOf<String>()) }

    val courses = questions.map { it.courseName.ifBlank { "未命名课程" } }.distinct()
    // 计数要跟着当前课程筛选走，否则「作业 26」会把别的课的题也算进来
    val base = questions.filter { course.isBlank() || it.courseName == course }
    val shown = base.filter { q ->
        when (kind) {
            "work" -> q.sourceKind == "work"
            "exam" -> q.sourceKind == "exam"
            "official" -> q.sourceKind.isBlank()
            else -> true
        }
    }
    val masteredCount = shown.count { it.mastered }
    val workCount = base.count { it.sourceKind == "work" }
    val examCount = base.count { it.sourceKind == "exam" }
    val officialCount = base.count { it.sourceKind.isBlank() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassChip(
                label = "全部 ${base.size}",
                selected = course.isBlank(),
                onClick = { course = "" },
                accent = LiquidColors.Purple
            )
            courses.forEach { c ->
                GlassChip(
                    label = c,
                    selected = course == c,
                    onClick = { course = c },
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
                selected = kind.isBlank(),
                onClick = { kind = "" },
                accent = LiquidColors.Blue
            )
            GlassChip(
                label = "作业 $workCount",
                selected = kind == "work",
                onClick = { kind = "work" },
                accent = LiquidColors.Blue
            )
            GlassChip(
                label = "考试 $examCount",
                selected = kind == "exam",
                onClick = { kind = "exam" },
                accent = LiquidColors.Indigo
            )
            if (officialCount > 0) {
                GlassChip(
                    label = "官方错题 $officialCount",
                    selected = kind == "official",
                    onClick = { kind = "official" },
                    accent = LiquidColors.Orange
                )
            }
        }

        Text(
            "共 ${shown.size} 道 · 已掌握 $masteredCount · 仍需复习 ${shown.size - masteredCount}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 按「课程 + 答卷」分组，组内按题号排
        val groups = shown
            .groupBy { it.courseName to paperLabel(it) }
            .toList()
            .sortedBy { it.first.first }
        groups.forEach { (key, list) ->
            PaperHeader(
                courseName = key.first,
                paperLabel = key.second,
                kind = list.first().sourceKind,
                time = list.first().sourceTime,
                count = list.size
            )
            list.sortedBy { it.num }.forEach { q ->
                val open = q.id in expanded
                QuestionCard(
                    q = q,
                    open = open,
                    onToggleOpen = {
                        expanded = if (open) expanded - q.id else expanded + q.id
                    },
                    onToggleMastered = { onToggleMastered(q, !q.mastered) }
                )
            }
        }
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
    onToggleOpen: () -> Unit,
    onToggleMastered: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(14.dp),
        tint = if (q.mastered) LiquidColors.Mint else LiquidColors.Purple,
        onClick = onToggleOpen
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    if (q.num > 0) append("第 ${q.num} 题 · ")
                    append(q.typeLabel.ifBlank { "题目" })
                    if (q.score.isNotBlank()) append(" · ").append(q.score).append(" 分")
                },
                style = MaterialTheme.typography.labelSmall,
                color = LiquidColors.Purple,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            if (q.mastered) Pill("已掌握", LiquidColors.Mint)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            q.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (open) 14 else 3,
            overflow = TextOverflow.Ellipsis
        )

        if (open) {
            if (q.options.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                q.options.forEach { o ->
                    Text(
                        o,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LabeledLine("我的答案", q.myAnswer.ifBlank { "（未作答）" }, LiquidColors.Orange)
            if (q.rightAnswer.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                LabeledLine("正确答案", q.rightAnswer, LiquidColors.Mint)
            }
            if (q.analysis.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                LabeledLine("解析", q.analysis, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (open) "收起" else "点开看答案",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        if (q.mastered) LiquidColors.Mint.copy(alpha = 0.16f)
                        else Color.White.copy(alpha = 0.20f)
                    )
                    .clickable(onClick = onToggleMastered)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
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
