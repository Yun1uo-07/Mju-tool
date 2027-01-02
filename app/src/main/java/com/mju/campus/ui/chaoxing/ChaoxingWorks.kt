package com.mju.campus.ui.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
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
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassStateCard
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.tabular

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
                style = MaterialTheme.typography.labelSmall.tabular(),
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

/** 作业列表：未完成置顶，状态直接来自教务/学习通。 */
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
                style = MaterialTheme.typography.labelSmall.tabular(),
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
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val accent = if (w.done) semantic.success else theme.accent
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MjuRadius.mdShape,
        contentPadding = PaddingValues(14.dp),
        tint = accent,
        haptic = true,
        onClick = { onOpen(w) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(3.5.dp)
                    .height(30.dp)
                    .clip(MjuRadius.pillShape)
                    .background(accent.copy(alpha = 0.88f))
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = if (w.done) semantic.success else semantic.warning,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (w.done || w.state == 3) {
                GlassTextButton(
                    text = "复盘",
                    color = LiquidColors.Purple,
                    onClick = { onReview(w) }
                )
            } else {
                GlassBadge(text = "去完成", tone = GlassBadgeTone.ACCENT)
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
            style = MaterialTheme.typography.labelSmall.tabular(),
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
    val semantic = LocalMjuSemanticColors.current
    val ended = e.ended
    val accent = when {
        ended -> MaterialTheme.colorScheme.onSurfaceVariant
        e.state == 1 || e.state == 2 -> semantic.success
        else -> LiquidColors.Purple
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MjuRadius.mdShape,
        contentPadding = PaddingValues(14.dp),
        tint = if (ended) Color.Transparent else LiquidColors.Purple,
        haptic = true,
        onClick = { onOpen(e) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = accent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (ended || e.done) {
                GlassTextButton(
                    text = "复盘",
                    color = LiquidColors.Purple,
                    onClick = { onReview(e) }
                )
            } else {
                GlassBadge(text = "进入", customColor = accent)
            }
        }
    }
}

/** 考试列表：进行中/未开始在前，已结束的也保留，可点「复盘」收错题。 */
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
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        exams.take(60).forEach { e ->
            ExamRowCard(e, onOpen, onReview)
        }
    }
}

@Composable
fun EmptyHint(title: String, body: String) {
    GlassStateCard(
        title = title,
        message = body,
        icon = Icons.Outlined.Inbox,
        tone = GlassBadgeTone.NEUTRAL
    )
}

/** 一行状态提示（同步中 / 成功 / 失败）。 */
@Composable
fun CxStatusLine(text: String, ok: Boolean, busy: Boolean = false) {
    if (text.isBlank() && !busy) return
    val semantic = LocalMjuSemanticColors.current
    GlassCard(
        level = GlassSurfaceLevel.SUBTLE,
        shape = MjuRadius.smShape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            if (busy) "同步中…" else text,
            style = MaterialTheme.typography.labelSmall,
            color = if (busy) MaterialTheme.colorScheme.onSurfaceVariant
            else if (ok) semantic.success else semantic.warning,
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
        accent = if (selected) LocalAppAppearance.current.accent else LiquidColors.Indigo
    )
}
