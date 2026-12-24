package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxWork
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors

/**
 * 作业列表（真正 LazyColumn 虚拟化版本，仅渲染屏幕可见卡片）。
 */
fun LazyListScope.cxWorksItems(
    works: List<CxWork>,
    onOpen: (CxWork) -> Unit,
    onReview: (CxWork) -> Unit
) {
    if (works.isEmpty()) {
        item(key = "works_empty") {
            EmptyHint(
                title = "还没有作业数据",
                body = "点上方「同步」拉一次课程作业；也可以直接到学习通网页里看"
            )
        }
        return
    }
    val sorted = works.sortedWith(compareBy({ it.done }, { it.courseName }, { it.title })).take(120)
    val pending = works.count { !it.done }
    item(key = "works_summary") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "未完成 $pending · 共 ${works.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                "已完成的点「复盘」可收错题",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    items(sorted, key = { "work_${it.id}_${it.courseId}" }, contentType = { "cx_work" }) { w ->
        WorkRow(w, onOpen, onReview)
    }
}

/** 作业列表：未完成置顶，状态直接来自教务/学习通，不再靠人手点「标记完成」。 */
@Composable
fun CxWorksSection(
    works: List<CxWork>,
    onOpen: (CxWork) -> Unit,
    onReview: (CxWork) -> Unit
) {
    if (works.isEmpty()) {
        EmptyHint(
            title = "还没有作业数据",
            body = "点上方「同步」拉一次课程作业；也可以直接到学习通网页里看"
        )
        return
    }
    val sorted = works.sortedWith(compareBy({ it.done }, { it.courseName }, { it.title }))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "未完成 ${works.count { !it.done }} · 共 ${works.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                "已完成的点「复盘」可收错题",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        sorted.take(80).forEach { w ->
            WorkRow(w, onOpen, onReview)
        }
    }
}

@Composable
private fun WorkRow(w: CxWork, onOpen: (CxWork) -> Unit, onReview: (CxWork) -> Unit) {
    val accent = if (w.done) LiquidColors.Mint else LiquidColors.Blue
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(14.dp),
        tint = accent,
        refractBlobs = false,
        onClick = { onOpen(w) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent.copy(alpha = 0.85f))
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    w.courseName.ifBlank { "课程" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    w.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(w.stateLabel, w.deadline)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (w.done) LiquidColors.Mint else LiquidColors.Orange,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (w.done || w.state == 3) {
                Text(
                    "复盘",
                    style = MaterialTheme.typography.labelMedium,
                    color = LiquidColors.Purple,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(LiquidColors.Purple.copy(alpha = 0.14f))
                        .clickable { onReview(w) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            } else {
                Text(
                    "去完成",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * 考试列表（真正 LazyColumn 虚拟化版本，仅渲染屏幕可见卡片）。
 */
fun LazyListScope.cxExamsItems(
    exams: List<CxExam>,
    onOpen: (CxExam) -> Unit,
    onReview: (CxExam) -> Unit
) {
    if (exams.isEmpty()) {
        item(key = "exams_empty") {
            EmptyHint(
                title = "还没有考试数据",
                body = "同步一次课程后，学习通里的考试会汇总到这里；已结束的考试也会保留"
            )
        }
        return
    }
    val active = exams.count { it.state != 3 }
    item(key = "exams_summary") {
        Text(
            "进行中/未开始 $active · 已结束 ${exams.size - active} · 共 ${exams.size}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    items(exams.take(100), key = { "exam_${it.id}_${it.courseId}" }, contentType = { "cx_exam" }) { e ->
        ExamRowCard(e, onOpen, onReview)
    }
}

@Composable
private fun ExamRowCard(
    e: CxExam,
    onOpen: (CxExam) -> Unit,
    onReview: (CxExam) -> Unit
) {
    val ended = e.ended
    val accent = when {
        ended -> MaterialTheme.colorScheme.onSurfaceVariant
        e.state == 1 || e.state == 2 -> LiquidColors.Mint
        else -> LiquidColors.Purple
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(14.dp),
        tint = if (ended) Color.Transparent else LiquidColors.Purple,
        refractBlobs = false,
        onClick = { onOpen(e) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    e.courseName.ifBlank { "课程" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    e.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (ended) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface
                )
                val meta = listOf(
                    e.stateLabel,
                    if (e.score.isNotBlank()) "${e.score} 分" else "",
                    e.timeText
                )
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (ended || e.done) {
                Text(
                    "复盘",
                    style = MaterialTheme.typography.labelMedium,
                    color = LiquidColors.Purple,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(LiquidColors.Purple.copy(alpha = 0.14f))
                        .clickable { onReview(e) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            } else {
                Text(
                    "进入",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/** 考试列表：进行中/未开始在前，已结束的也保留（灰掉），可点「复盘」收错题。 */
@Composable
fun CxExamsSection(
    exams: List<CxExam>,
    onOpen: (CxExam) -> Unit,
    onReview: (CxExam) -> Unit
) {
    if (exams.isEmpty()) {
        EmptyHint(
            title = "还没有考试数据",
            body = "同步一次课程后，学习通里的考试会汇总到这里；已结束的考试也会保留"
        )
        return
    }
    val active = exams.count { it.state != 3 }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "进行中/未开始 $active · 已结束 ${exams.size - active} · 共 ${exams.size}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        exams.take(60).forEach { e ->
            val ended = e.ended
            val accent = when {
                ended -> MaterialTheme.colorScheme.onSurfaceVariant
                e.state == 1 || e.state == 2 -> LiquidColors.Mint
                else -> LiquidColors.Purple
            }
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(14.dp),
                tint = if (ended) Color.Transparent else LiquidColors.Purple,
                onClick = { onOpen(e) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            e.courseName.ifBlank { "课程" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            e.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = if (ended) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface
                        )
                        val meta = listOf(
                            e.stateLabel,
                            if (e.score.isNotBlank()) "${e.score} 分" else "",
                            e.timeText
                        )
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (ended || e.done) {
                        Text(
                            "复盘",
                            style = MaterialTheme.typography.labelMedium,
                            color = LiquidColors.Purple,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LiquidColors.Purple.copy(alpha = 0.14f))
                                .clickable { onReview(e) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    } else {
                        Text(
                            "进入",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyHint(title: String, body: String) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(18.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 一行状态提示（同步中 / 成功 / 失败）。 */
@Composable
fun CxStatusLine(text: String, ok: Boolean, busy: Boolean = false) {
    if (text.isBlank() && !busy) return
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (busy) "同步中…" else text,
            style = MaterialTheme.typography.labelSmall,
            color = if (busy) MaterialTheme.colorScheme.onSurfaceVariant
            else if (ok) LiquidColors.Mint else LiquidColors.Orange,
            maxLines = 2
        )
    }
}

@Composable
fun CxCountChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    GlassChip(
        label = if (count > 0) "$label $count" else label,
        selected = selected,
        onClick = onClick,
        accent = if (selected) LiquidColors.Blue else LiquidColors.Indigo
    )
}
