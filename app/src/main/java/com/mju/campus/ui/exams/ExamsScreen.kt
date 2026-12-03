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
import androidx.compose.runtime.collectAsState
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
import com.mju.campus.data.Exam
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private fun daysUntilExam(exam: Exam, today: LocalDate): Long? {
    val d = runCatching { LocalDate.parse(exam.date) }.getOrNull() ?: return null
    return ChronoUnit.DAYS.between(today, d)
}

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

@Composable
fun ExamsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val exams by vm.exams.collectAsState()
    val config by vm.jwglConfig.collectAsState()
    val lastSync by vm.examsLastSync.collectAsState()

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    val today = remember { LocalDate.now() }
    val upcoming = remember(exams, today) {
        exams.filter { (daysUntilExam(it, today) ?: 0L) >= 0L }
    }
    val nextExam = remember(upcoming) { upcoming.firstOrNull() }
    val grouped = remember(exams) {
        exams.groupBy { it.date.ifBlank { "待定日期" } }
    }

    val doSync = {
        if (!loading) {
            loading = true
            isError = false
            status = ""
            vm.syncExams(config.xnm, config.xqm) { ok, msg ->
                loading = false
                isError = !ok
                status = msg
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "考试安排",
                subtitle = when {
                    exams.isNotEmpty() -> "共 ${exams.size} 场 · 即将到来 ${upcoming.size} 场"
                    lastSync > 0L -> "本学期暂无考试安排"
                    else -> "同步教务考试时间与座位"
                },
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
            if (status.isNotBlank()) {
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isError) MaterialTheme.colorScheme.error else LiquidColors.Blue,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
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
                    Text("暂无考试安排", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "复用教务登录会话，点击下方按钮即可拉取本学期考场与座位信息。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        text = if (loading) "同步中…" else "同步考试安排",
                        onClick = doSync,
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
