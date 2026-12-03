package com.mju.campus.ui.schedule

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Course
import com.mju.campus.data.Note
import com.mju.campus.data.NoteType
import com.mju.campus.data.Semester
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.LiquidColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun noteTypeLabel(t: NoteType): String = when (t) {
    NoteType.HOMEWORK -> "作业"
    NoteType.NOTE -> "笔记"
    NoteType.EXAM -> "考点"
}

/**
 * 课程只读详情底部面板：展示课程信息、操作按钮（编辑 / 导航 / 加笔记）以及按课程名聚合的笔记列表。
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                course.name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            GlassCard(
                tint = LiquidColors.Blue,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow("时间", timeText)
                    DetailRow("周次", course.weekText.ifBlank { course.weeks })
                    if (course.location.isNotBlank()) DetailRow("地点", course.location)
                    if (course.teacher.isNotBlank()) DetailRow("教师", course.teacher)
                    if (course.campus.isNotBlank()) DetailRow("校区", course.campus)
                    if (course.className.isNotBlank()) DetailRow("教学班", course.className)
                    if (course.credit.isNotBlank()) DetailRow("学分", course.credit)
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassButton(
                    text = "编辑课程",
                    onClick = onEdit,
                    modifier = Modifier.weight(1f)
                )
                if (onAdjustLesson != null) {
                    GlassButton(
                        text = if (isLessonAdjusted) "已调课" else "停/调课",
                        onClick = onAdjustLesson,
                        modifier = Modifier.weight(1f)
                    )
                }
                GlassButton(
                    text = "加笔记",
                    onClick = onAddNote,
                    primary = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (onNavigateToRoom != null && course.location.isNotBlank()) {
                GlassButton(
                    text = "地图导航到「${course.location}」",
                    onClick = { onNavigateToRoom(course.location) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            GlassDivider(alpha = 0.5f)

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "课程笔记 (${courseNotes.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onAddNote) {
                    Text("+ 记一条")
                }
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
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(12.dp),
                            onClick = { onToggleNoteDone(note) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = note.done,
                                    onCheckedChange = { onToggleNoteDone(note) },
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(LiquidColors.Blue.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        noteTypeLabel(note.type),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiquidColors.Blue,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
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
                                            style = MaterialTheme.typography.labelSmall,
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
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("该时段有 ${courses.size} 门课程") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                courses.forEach { c ->
                    GlassCard(
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(c) }
                    ) {
                        Column {
                            Text(c.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            val meta = listOf(
                                c.weekText.ifBlank { c.weeks },
                                c.location,
                                c.teacher
                            ).filter { it.isNotBlank() }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
