package com.mju.campus.ui.exams

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mju.campus.data.Exam
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.feature.academic.AcademicRecords
import com.mju.campus.feature.academic.ExamState
import com.mju.campus.feature.academic.daysUntilExam
import com.mju.campus.ui.academic.AcademicTermPicker
import com.mju.campus.ui.rememberForegroundClock
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.awaitCancellation

private fun countdownBadge(days: Long?): Pair<String, Color>? {
    if (days == null) return null
    return when {
        days < 0L -> "已结束" to Color(0xFF8E8E93)
        days == 0L -> "今天" to LiquidColors.Red
        days == 1L -> "明天" to LiquidColors.Orange
        days <= 3L -> "$days 天后" to LiquidColors.Orange
        days <= 7L -> "$days 天后" to LiquidColors.Blue
        days <= 14L -> "$days 天后" to LiquidColors.Indigo
        else -> "$days 天后" to Color(0xFF60646C)
    }
}

private class ExamEntry(results: AcademicRecords) : ViewModel() {
    val schedule = results.newExamSchedule(viewModelScope)
}

@Composable
fun ExamsScreen(results: AcademicRecords, onLogin: () -> Unit, onBack: () -> Unit) {
    val entry = viewModel { ExamEntry(results) }
    val controller = entry.schedule
    val state by controller.state.collectAsState()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, controller) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            controller.onVisible()
            awaitCancellation()
        }
    }
    ExamsContent(state, controller::select, { controller.refresh() }, onLogin, onBack)
}

@Composable
internal fun ExamsContent(
    state: ExamState,
    onSelect: (TermSpec) -> Unit,
    doSync: () -> Unit,
    onLogin: () -> Unit,
    onBack: () -> Unit
) {
    val exams = state.exams
    val loading = state.loading
    val now = rememberForegroundClock()
    val today = Instant.ofEpochMilli(now).atZone(TermCalculator.campusZone).toLocalDate()
    val updated = state.record?.checkedAt?.takeIf { it > 0L }?.let {
        DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").format(Instant.ofEpochMilli(it).atZone(TermCalculator.campusZone))
    }
    val nextExam = remember(exams, now) { state.nextExam(now) }
    val grouped = remember(exams) {
        exams.groupBy { it.date.ifBlank { "待定日期" } }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            LiquidTopBar(
                title = "考试安排",
                subtitle = state.term.label,
                onBack = onBack,
                trailing = {
                    GlassIconButton(onClick = doSync) {
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "同步考试安排",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AcademicTermPicker(state.term, onSelect = onSelect)
            val summary = when {
                loading -> "正在从教务系统查询…"
                state.error != null && updated != null -> "更新失败 · 显示 $updated 的结果"
                state.error != null -> null
                updated != null -> "共 ${exams.size} 场 · 上次成功更新 $updated"
                else -> null
            }
            if (summary != null) {
                Text(
                    summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            if (state.error != null && exams.isNotEmpty()) {
                Text(state.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (state.loginRequired) GlassButton(text = "登录教务系统", onClick = onLogin)
            }

            if (nextExam != null) {
                val days = daysUntilExam(nextExam, today)
                val badge = countdownBadge(days)
                GlassCard(tint = LiquidColors.Orange, contentPadding = PaddingValues(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "下一场考试",
                            style = MaterialTheme.typography.labelMedium,
                            color = LiquidColors.Orange,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (badge != null) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(badge.second.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    badge.first,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badge.second,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        nextExam.courseName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOf(
                            nextExam.examTimeText,
                            nextExam.location,
                            nextExam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }
                        ).filter { !it.isNullOrBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (exams.isEmpty()) {
                GlassCard(contentPadding = PaddingValues(18.dp)) {
                    Text(
                        when {
                            loading -> "正在同步考试安排"
                            state.loginRequired -> "需要登录教务系统"
                            state.error != null -> "未能更新考试安排"
                            state.confirmedEmpty -> "所选学期暂未查到考试"
                            else -> "尚未查询"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        state.error ?: if (state.confirmedEmpty) {
                            "教务系统返回了空列表。请核对上方学期，或稍后重新查询。"
                        } else {
                            "考试学期可以单独选择，不会改变课表。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        text = when {
                            loading -> "同步中…"
                            state.loginRequired -> "登录教务系统"
                            else -> "同步考试安排"
                        },
                        onClick = if (state.loginRequired) onLogin else doSync,
                        primary = true,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                grouped.forEach { (dateLabel, items) ->
                    val days = daysUntilExam(items.first(), today)
                    val badge = countdownBadge(days)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            dateLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (badge != null) {
                            Text(
                                badge.first,
                                style = MaterialTheme.typography.labelSmall,
                                color = badge.second,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    GlassCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                        items.forEachIndexed { idx, exam ->
                            ExamRow(exam)
                            if (idx != items.lastIndex) {
                                GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.28f)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamRow(exam: Exam) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                exam.courseName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val timeStr = when {
                exam.startTime.isNotBlank() && exam.endTime.isNotBlank() -> "${exam.startTime}-${exam.endTime}"
                else -> exam.examTimeText
            }
            val sub = listOf(
                timeStr,
                exam.location,
                exam.campus,
                exam.examName
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (exam.seat.isNotBlank()) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiquidColors.Blue.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    "${exam.seat} 座",
                    style = MaterialTheme.typography.labelMedium,
                    color = LiquidColors.Blue,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
