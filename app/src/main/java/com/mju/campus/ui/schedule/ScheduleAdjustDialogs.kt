package com.mju.campus.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Course
import com.mju.campus.data.DayOverride
import com.mju.campus.data.LessonOverride
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleOccurrences
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.LiquidColors
import java.time.LocalDate

@Composable
fun LessonOverrideDialog(
    course: Course,
    date: LocalDate,
    maxPeriod: Int,
    existing: LessonOverride?,
    onSave: (LessonOverride) -> Unit,
    onReset: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val originDateStr = existing?.date ?: date.toString()
    var cancelled by remember { mutableStateOf(existing?.cancelled ?: false) }
    var targetDate by remember { mutableStateOf(existing?.targetDate ?: originDateStr) }
    var startPeriod by remember { mutableIntStateOf(existing?.startPeriod ?: course.startPeriod) }
    var endPeriod by remember { mutableIntStateOf(existing?.endPeriod ?: course.endPeriod) }
    var location by remember { mutableStateOf(existing?.location ?: course.location) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("单节停课 / 调课") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "${course.name} · 原日期 $originDateStr",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        label = "临时调课",
                        selected = !cancelled,
                        onClick = { cancelled = false }
                    )
                    GlassChip(
                        label = "本次停课",
                        selected = cancelled,
                        onClick = { cancelled = true }
                    )
                }
                if (!cancelled) {
                    OutlinedTextField(
                        value = targetDate,
                        onValueChange = { targetDate = it; err = "" },
                        label = { Text("新日期 (yyyy-MM-dd)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        label = { Text("新教室") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("开始节次：$startPeriod", style = MaterialTheme.typography.labelMedium)
                            Row {
                                TextButton(onClick = { if (startPeriod > 1) startPeriod-- }) { Text("-") }
                                TextButton(onClick = { if (startPeriod < maxPeriod) startPeriod++ }) { Text("+") }
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("结束节次：$endPeriod", style = MaterialTheme.typography.labelMedium)
                            Row {
                                TextButton(onClick = { if (endPeriod > 1) endPeriod-- }) { Text("-") }
                                TextButton(onClick = { if (endPeriod < maxPeriod) endPeriod++ }) { Text("+") }
                            }
                        }
                    }
                }
                if (err.isNotBlank()) {
                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (!cancelled && ScheduleOccurrences.parseDate(targetDate) == null) {
                    err = "日期格式应为 yyyy-MM-dd"
                    return@TextButton
                }
                val s = minOf(startPeriod, endPeriod)
                val e = maxOf(startPeriod, endPeriod)
                onSave(
                    LessonOverride(
                        courseId = course.id,
                        date = originDateStr,
                        cancelled = cancelled,
                        targetDate = if (cancelled) originDateStr else targetDate.trim(),
                        startPeriod = if (cancelled) null else s,
                        endPeriod = if (cancelled) null else e,
                        location = if (cancelled) null else location.trim()
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = { onReset(originDateStr) }) {
                        Text("恢复原安排", color = LiquidColors.Blue)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
fun DayAdjustmentsDialog(
    adjustments: ScheduleAdjustments,
    onAdd: (DayOverride) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var dateText by remember { mutableStateOf(LocalDate.now().toString()) }
    var isMakeup by remember { mutableStateOf(false) }
    var teachingDateText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("整天停课 / 调休补课") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        label = "整天停课",
                        selected = !isMakeup,
                        onClick = { isMakeup = false }
                    )
                    GlassChip(
                        label = "调休补课",
                        selected = isMakeup,
                        onClick = { isMakeup = true }
                    )
                }
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it; err = "" },
                    label = { Text("目标日期 (yyyy-MM-dd)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isMakeup) {
                    OutlinedTextField(
                        value = teachingDateText,
                        onValueChange = { teachingDateText = it; err = "" },
                        label = { Text("改上哪天的课 (yyyy-MM-dd)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("备注（如 国庆放假 / 周六补周三）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (err.isNotBlank()) {
                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                GlassButton(
                    text = "添加规则",
                    onClick = {
                        val d = ScheduleOccurrences.parseDate(dateText)
                        if (d == null) {
                            err = "目标日期格式应为 yyyy-MM-dd"
                            return@GlassButton
                        }
                        if (isMakeup && ScheduleOccurrences.parseDate(teachingDateText) == null) {
                            err = "补课来源日期格式应为 yyyy-MM-dd"
                            return@GlassButton
                        }
                        onAdd(
                            DayOverride(
                                date = d.toString(),
                                teachingDate = if (isMakeup) teachingDateText.trim() else "",
                                note = noteText.trim()
                            )
                        )
                        noteText = ""
                    },
                    primary = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (adjustments.days.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("已生效规则", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    adjustments.days.forEach { rule ->
                        GlassCard(contentPadding = PaddingValues(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (rule.teachingDate.isBlank()) "${rule.date} · 停课"
                                        else "${rule.date} → 上 ${rule.teachingDate} 课表",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (rule.note.isNotBlank()) {
                                        Text(
                                            rule.note,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                TextButton(onClick = { onDelete(rule.date) }) {
                                    Text("移除", color = LiquidColors.Red)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}
