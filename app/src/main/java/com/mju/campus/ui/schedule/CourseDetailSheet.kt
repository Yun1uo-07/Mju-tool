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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Course
import com.mju.campus.data.Note
import com.mju.campus.data.NoteType
import com.mju.campus.data.Semester
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun noteTypeLabel(t: NoteType): String = when (t) {
    NoteType.HOMEWORK -> "作业"
    NoteType.NOTE -> "笔记"
    NoteType.EXAM -> "考点"
}

private fun noteTypeTone(t: NoteType): GlassBadgeTone = when (t) {
    NoteType.HOMEWORK -> GlassBadgeTone.WARNING
    NoteType.NOTE -> GlassBadgeTone.ACCENT
    NoteType.EXAM -> GlassBadgeTone.DANGER
}

/**
 * 课程详情强液态玻璃底部抽屉：展示课程信息、语义化操作按钮（编辑 / 停调课 / 加笔记 / 导航）
 * 以及按课程名聚合的关联笔记列表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailSheet(
    course: Course,
    notes: List<Note>,
    periodTimes: List<Pair<String, String>> = Semester.periodTimes,
    isLessonAdjusted: Boolean = false,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onAddNote: () -> Unit,
    onAdjustLesson: (() -> Unit)? = null,
    onToggleNoteDone: (Note) -> Unit,
    onNavigateToRoom: ((String) -> Unit)? = null
) {
    val theme = LocalAppAppearance.current
    val startClock = periodTimes.getOrNull(course.startPeriod - 1)?.first.orEmpty()
    val endClock = periodTimes.getOrNull(course.endPeriod - 1)?.second.orEmpty()
    val periodText = if (course.startPeriod == course.endPeriod) {
        "第 ${course.startPeriod} 节"
    } else {
        "第 ${course.startPeriod}-${course.endPeriod} 节"
    }
    val timeText = buildString {
        append(dayLabels.getOrElse(course.dayOfWeek - 1) { "周${course.dayOfWeek}" })
        append(" · ")
        append(periodText)
        if (startClock.isNotBlank() && endClock.isNotBlank()) {
            append(" ($startClock-$endClock)")
        } else if (startClock.isNotBlank()) {
            append(" ($startClock 起)")
        }
    }

    val courseNotes = notes.filter {
        it.courseName.trim().equals(course.name.trim(), ignoreCase = true)
    }.sortedByDescending { it.createdAt }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = course.name,
        subtitle = timeText
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassCard(
                level = GlassSurfaceLevel.HERO,
                shape = MjuRadius.mdShape,
                tint = theme.accent,
                contentPadding = PaddingValues(MjuSpacing.lg)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow("时间", timeText, tabularValue = true)
                    DetailRow("周次", course.weekText.ifBlank { course.weeks }, tabularValue = true)
                    if (course.location.isNotBlank()) DetailRow("地点", course.location)
                    if (course.teacher.isNotBlank()) DetailRow("教师", course.teacher)
                    if (course.campus.isNotBlank()) DetailRow("校区", course.campus)
                    if (course.className.isNotBlank()) DetailRow("教学班", course.className)
                    if (course.credit.isNotBlank()) DetailRow("学分", course.credit, tabularValue = true)
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassButton(
                    text = "编辑",
                    onClick = onEdit,
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    icon = Icons.Outlined.Edit,
                    modifier = Modifier.weight(1f)
                )
                if (onAdjustLesson != null) {
                    GlassButton(
                        text = if (isLessonAdjusted) "已调课" else "停/调课",
                        onClick = onAdjustLesson,
                        variant = GlassButtonVariant.TONAL,
                        size = GlassButtonSize.COMPACT,
                        icon = Icons.Outlined.EventRepeat,
                        modifier = Modifier.weight(1f)
                    )
                }
                GlassButton(
                    text = "加笔记",
                    onClick = onAddNote,
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    icon = Icons.Outlined.Add,
                    modifier = Modifier.weight(1f)
                )
            }

            if (onNavigateToRoom != null && course.location.isNotBlank()) {
                GlassButton(
                    text = "地图导航到「${course.location}」",
                    onClick = { onNavigateToRoom(course.location) },
                    variant = GlassButtonVariant.TONAL,
                    size = GlassButtonSize.COMPACT,
                    icon = Icons.Outlined.NearMe,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            GlassDivider(alpha = 0.24f)

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "课程笔记 (${courseNotes.size})",
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.SemiBold
                )
                GlassTextButton(
                    text = "记一条",
                    icon = Icons.Outlined.Add,
                    onClick = onAddNote
                )
            }

            if (courseNotes.isEmpty()) {
                Text(
                    "还没有关联到这门课的笔记、作业或考点，点上方「加笔记」记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    courseNotes.forEach { note ->
                        GlassCard(
                            level = GlassSurfaceLevel.SUBTLE,
                            shape = MjuRadius.smShape,
                            contentPadding = PaddingValues(12.dp),
                            haptic = true,
                            onClick = { onToggleNoteDone(note) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = note.done,
                                    onCheckedChange = { onToggleNoteDone(note) }
                                )
                                GlassBadge(
                                    text = noteTypeLabel(note.type),
                                    tone = noteTypeTone(note.type)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val heading = note.title.ifBlank { note.content.lineSequence().firstOrNull().orEmpty() }
                                    Text(
                                        heading,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = if (note.done) TextDecoration.LineThrough else null,
                                        color = if (note.done) MaterialTheme.colorScheme.onSurfaceVariant
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (note.content.isNotBlank() && note.title.isNotBlank()) {
                                        Text(
                                            note.content,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    note.remindAt?.let { at ->
                                        val fmt = SimpleDateFormat("M/d HH:mm", Locale.CHINA).format(Date(at))
                                        Text(
                                            "提醒：$fmt",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = LiquidColors.Purple
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, tabularValue: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp)
        )
        Text(
            value,
            style = if (tabularValue) MaterialTheme.typography.bodyMedium.tabular() else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun ConflictCoursePickerDialog(
    courses: List<Course>,
    onPick: (Course) -> Unit,
    onDismiss: () -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "该时段有 ${courses.size} 门课程",
        subtitle = "点选对应课程查看详情或单独调课",
        icon = Icons.Outlined.Layers,
        actions = {
            GlassButton(
                text = "关闭",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            courses.forEach { c ->
                GlassCard(
                    level = GlassSurfaceLevel.SUBTLE,
                    shape = MjuRadius.smShape,
                    contentPadding = PaddingValues(12.dp),
                    haptic = true,
                    onClick = { onPick(c) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            c.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = listOf(
                            c.weekText.ifBlank { c.weeks },
                            c.location,
                            c.teacher
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
