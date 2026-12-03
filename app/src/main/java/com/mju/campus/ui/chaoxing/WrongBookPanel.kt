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
 * 错题本：纯原生，默认折叠答案，点开自测。
 *
 * 数据来自 `wrong-collection/question`（官方错题集）和
 * `reVersionPaperMarkContentNew`（已批答卷补收），两条都落在同一个列表里，
 * 用「已掌握」做本地复习状态，服务端不参与。
 */
@Composable
fun WrongBookSection(
    questions: List<CxQuestion>,
    onToggleMastered: (CxQuestion, Boolean) -> Unit
) {
    if (questions.isEmpty()) {
        EmptyHint(
            title = "错题本还是空的",
            body = "点上方「收错题」按课程拉一次；已批作业也可以在作业列表里补收"
        )
        return
    }
    var course by remember { mutableStateOf("") }
    var sourceKind by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    val courses = questions.map { it.courseName.ifBlank { "未命名课程" } }.distinct()
    val shown = questions.filter { q ->
        (course.isBlank() || q.courseName == course) &&
            when (sourceKind) {
                "work" -> q.sourceKind == "work"
                "exam" -> q.sourceKind == "exam"
                "official" -> q.sourceKind.isBlank()
                else -> true
            }
    }
    val masteredCount = shown.count { it.mastered }
    val workCount = questions.count { it.sourceKind == "work" }
    val examCount = questions.count { it.sourceKind == "exam" }
    val officialCount = questions.count { it.sourceKind.isBlank() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassChip(
                label = "全部 ${questions.size}",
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
                selected = sourceKind.isBlank(),
                onClick = { sourceKind = "" },
                accent = LiquidColors.Blue
            )
            GlassChip(
                label = "作业 $workCount",
                selected = sourceKind == "work",
                onClick = { sourceKind = "work" },
                accent = LiquidColors.Blue
            )
            GlassChip(
                label = "考试 $examCount",
                selected = sourceKind == "exam",
                onClick = { sourceKind = "exam" },
                accent = LiquidColors.Indigo
            )
            GlassChip(
                label = "官方错题 $officialCount",
                selected = sourceKind == "official",
                onClick = { sourceKind = "official" },
                accent = LiquidColors.Orange
            )
        }

        Text(
            "共 ${shown.size} 道 · 已掌握 $masteredCount · 仍需复习 ${shown.size - masteredCount}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        shown.take(120).forEach { q ->
            val open = q.id in expanded
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(14.dp),
                tint = if (q.mastered) LiquidColors.Mint else LiquidColors.Purple,
                onClick = {
                    expanded = if (open) expanded - q.id else expanded + q.id
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        q.typeLabel.ifBlank { if (q.source == "paper") "答卷" else "错题" },
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidColors.Purple,
                        fontWeight = FontWeight.Bold
                    )
                    if (q.correct == false) {
                        Spacer(Modifier.width(6.dp))
                        Pill("答错", LiquidColors.Red)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        q.courseName.ifBlank { "" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    q.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (open) 12 else 3,
                    overflow = TextOverflow.Ellipsis
                )

                // 出处：哪次作业 / 哪场考试，方便按来源复习
                if (q.sourceTitle.isNotBlank() || q.source == "paper") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        buildString {
                            append("来自 ")
                            append(q.sourceLabel)
                            if (q.sourceTime.isNotBlank()) append(" · ").append(q.sourceTime)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidColors.Purple,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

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
                    if (q.myAnswer.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        LabeledLine("我的答案", q.myAnswer, LiquidColors.Orange)
                    }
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
                            .clickable { onToggleMastered(q, !q.mastered) }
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
