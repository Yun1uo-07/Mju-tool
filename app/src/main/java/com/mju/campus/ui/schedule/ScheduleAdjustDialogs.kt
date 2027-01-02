package com.mju.campus.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSegmentItem
import com.mju.design.theme.GlassSegmentedControl
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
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
    val semantic = LocalMjuSemanticColors.current

    GlassDialog(
        onDismissRequest = onDismiss,
        title = "单节停课 / 调课",
        subtitle = "${course.name} · 原日期 $originDateStr",
        icon = Icons.Outlined.EventRepeat,
        actions = {
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = "保存",
                onClick = {
                    if (!cancelled && ScheduleOccurrences.parseDate(targetDate) == null) {
                        err = "日期格式应为 yyyy-MM-dd"
                        return@GlassButton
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
                },
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassSegmentedControl(
                items = listOf(
                    GlassSegmentItem("临时调课"),
                    GlassSegmentItem("本次停课")
                ),
                selectedIndex = if (cancelled) 1 else 0,
                onSelect = {
                    cancelled = it == 1
                    err = ""
                }
            )
            if (!cancelled) {
                GlassTextField(
                    value = targetDate,
                    onValueChange = { targetDate = it; err = "" },
                    label = "新日期 (yyyy-MM-dd)",
                    isError = err.isNotBlank(),
                    supportingText = err.takeIf { it.isNotBlank() },
                    modifier = Modifier.fillMaxWidth()
                )
                GlassTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = "新教室",
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPeriodStepper(
                        label = "开始节次",
                        value = startPeriod,
                        min = 1,
                        max = maxPeriod,
                        onChange = { next ->
                            startPeriod = next
                            if (endPeriod < next) endPeriod = next
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GlassPeriodStepper(
                        label = "结束节次",
                        value = endPeriod,
                        min = 1,
                        max = maxPeriod,
                        onChange = { next ->
                            endPeriod = next
                            if (startPeriod > next) startPeriod = next
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (err.isNotBlank()) {
                Text(err, style = MaterialTheme.typography.labelSmall, color = semantic.danger)
            }
            if (existing != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GlassTextButton(
                        text = "恢复原安排",
                        onClick = { onReset(originDateStr) }
                    )
                }
            }
        }
    }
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
    val semantic = LocalMjuSemanticColors.current

    GlassDialog(
        onDismissRequest = onDismiss,
        title = "整天停课 / 调休补课",
        subtitle = "按真实日期覆盖周课表，支持节假日停课与调休补课",
        icon = Icons.Outlined.EventBusy,
        actions = {
            GlassButton(
                text = "完成",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassSegmentedControl(
                items = listOf(
                    GlassSegmentItem("整天停课"),
                    GlassSegmentItem("调休补课")
                ),
                selectedIndex = if (isMakeup) 1 else 0,
                onSelect = {
                    isMakeup = it == 1
                    err = ""
                }
            )
            GlassTextField(
                value = dateText,
                onValueChange = { dateText = it; err = "" },
                label = "目标日期 (yyyy-MM-dd)",
                modifier = Modifier.fillMaxWidth()
            )
            if (isMakeup) {
                GlassTextField(
                    value = teachingDateText,
                    onValueChange = { teachingDateText = it; err = "" },
                    label = "改上哪天的课 (yyyy-MM-dd)",
                    modifier = Modifier.fillMaxWidth()
                )
            }
            GlassTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = "备注（如 国庆放假 / 周六补周三）",
                modifier = Modifier.fillMaxWidth()
            )
            if (err.isNotBlank()) {
                Text(err, style = MaterialTheme.typography.labelSmall, color = semantic.danger)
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
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )

            if (adjustments.days.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                GlassSectionLabel("已生效规则 (${adjustments.days.size})")
                adjustments.days.forEach { rule ->
                    GlassCard(
                        level = GlassSurfaceLevel.SUBTLE,
                        shape = MjuRadius.smShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    if (rule.teachingDate.isBlank()) "${rule.date} · 停课"
                                    else "${rule.date} → 上 ${rule.teachingDate} 课表",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    fontWeight = FontWeight.SemiBold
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
                            GlassTextButton(
                                text = "移除",
                                destructive = true,
                                onClick = { onDelete(rule.date) }
                            )
                        }
                    }
                }
            }
        }
    }
}
