package com.mju.campus.ui.notes

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Note
import com.mju.campus.data.NoteType
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSegmentItem
import com.mju.design.theme.GlassSegmentedControl
import com.mju.design.theme.GlassStateCard
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing

private fun typeLabel(t: NoteType): String = when (t) {
    NoteType.HOMEWORK -> "作业"
    NoteType.NOTE -> "笔记"
    NoteType.EXAM -> "考点"
}

@Composable
fun NotesScreen(
    schedule: ScheduleFeature,
    onBack: (() -> Unit)? = null
) {
    val notes by schedule.notes.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Note?>(null) }

    MjuPageScaffold(
        title = "笔记",
        subtitle = if (notes.isEmpty()) "作业 · 课堂笔记 · 考点" else "共 ${notes.size} 条",
        onBack = onBack,
        trailing = {
            GlassIconButton(onClick = { showAdd = true }, contentDescription = "新建笔记") {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    ) { pad ->
        if (notes.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(horizontal = MjuSpacing.screenHorizontal),
                contentAlignment = Alignment.Center
            ) {
                GlassStateCard(
                    title = "还没有笔记",
                    message = "点右上角 + 记录作业、课堂笔记或考点，并可绑定定时提醒",
                    icon = Icons.Outlined.EditNote,
                    tone = GlassBadgeTone.ACCENT,
                    actionText = "新建笔记",
                    onAction = { showAdd = true }
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(
                    start = MjuSpacing.screenHorizontal,
                    end = MjuSpacing.screenHorizontal,
                    top = MjuSpacing.xs,
                    bottom = MjuSpacing.bottomSafe
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(notes.sortedWith(compareBy<Note> { it.done }.thenByDescending { it.createdAt }), key = { it.id }) { n ->
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MjuRadius.mdShape,
                        contentPadding = PaddingValues(16.dp),
                        onClick = { editing = n }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = n.done,
                                onCheckedChange = { schedule.saveNote(n.copy(done = it)) },
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            GlassBadge(
                                text = typeLabel(n.type),
                                tone = when (n.type) {
                                    NoteType.EXAM -> GlassBadgeTone.DANGER
                                    NoteType.HOMEWORK -> GlassBadgeTone.WARNING
                                    NoteType.NOTE -> GlassBadgeTone.ACCENT
                                }
                            )
                            if (n.courseName.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    n.courseName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            n.remindAt?.let { at ->
                                Spacer(Modifier.width(8.dp))
                                val fmt = SimpleDateFormat("M/d HH:mm", Locale.CHINA).format(Date(at))
                                Text(
                                    fmt,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LiquidColors.Purple,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        if (n.title.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                n.title,
                                style = MaterialTheme.typography.titleMedium,
                                textDecoration = if (n.done) TextDecoration.LineThrough else null,
                                color = if (n.done) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (n.content.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                n.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        NoteEditDialog(initial = null, onDismiss = { showAdd = false }, onSave = { schedule.saveNote(it); showAdd = false })
    }
    editing?.let { n ->
        NoteEditDialog(
            initial = n,
            onDismiss = { editing = null },
            onSave = { schedule.saveNote(it); editing = null },
            onDelete = { schedule.deleteNote(n.id); editing = null }
        )
    }
}

@Composable
fun NoteEditDialog(
    initial: Note?,
    defaultCourseName: String = "",
    onDismiss: () -> Unit,
    onSave: (Note) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var content by remember { mutableStateOf(initial?.content ?: "") }
    var courseName by remember { mutableStateOf(initial?.courseName ?: defaultCourseName) }
    var type by remember { mutableStateOf(initial?.type ?: NoteType.NOTE) }
    var remindAt by remember { mutableStateOf(initial?.remindAt) }
    var done by remember { mutableStateOf(initial?.done ?: false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun pickRemindTime() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val cal = Calendar.getInstance().apply {
            timeInMillis = remindAt ?: (System.currentTimeMillis() + 3600_000L)
        }
        DatePickerDialog(
            context,
            { _, y, m, d ->
                TimePickerDialog(
                    context,
                    { _, hh, mm ->
                        val chosen = Calendar.getInstance().apply {
                            set(y, m, d, hh, mm, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        remindAt = chosen.timeInMillis
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    true
                ).show()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    val typeEntries = NoteType.entries
    val canSave = title.isNotBlank() || content.isNotBlank()

    GlassDialog(
        onDismissRequest = onDismiss,
        title = if (initial != null) "编辑笔记" else "新建笔记",
        icon = Icons.Outlined.EditNote,
        actions = {
            if (onDelete != null) {
                GlassButton(
                    text = "删除",
                    variant = GlassButtonVariant.DESTRUCTIVE,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(0.85f),
                    onClick = onDelete
                )
            }
            GlassButton(
                text = "取消",
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(0.85f),
                onClick = onDismiss
            )
            GlassButton(
                text = "保存",
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                enabled = canSave,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (canSave) {
                        onSave(
                            Note(
                                id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                                title = title.trim(),
                                content = content.trim(),
                                type = type,
                                courseName = courseName.trim(),
                                createdAt = initial?.createdAt ?: System.currentTimeMillis(),
                                remindAt = remindAt,
                                done = done
                            )
                        )
                    }
                }
            )
        }
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassSegmentedControl(
                items = typeEntries.map { GlassSegmentItem(typeLabel(it)) },
                selectedIndex = typeEntries.indexOf(type).coerceAtLeast(0),
                onSelect = { idx -> type = typeEntries[idx] }
            )
            GlassTextField(
                value = title,
                onValueChange = { title = it },
                label = "标题",
                modifier = Modifier.fillMaxWidth()
            )
            GlassTextField(
                value = courseName,
                onValueChange = { courseName = it },
                label = "关联课程（可选）",
                modifier = Modifier.fillMaxWidth()
            )
            GlassTextField(
                value = content,
                onValueChange = { content = it },
                label = "内容",
                singleLine = false,
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val label = remindAt?.let {
                    "提醒：" + SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(it))
                } ?: "未设置提醒时间"
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (remindAt != null) LiquidColors.Purple else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (remindAt != null) {
                        GlassTextButton(text = "清除", color = LiquidColors.Red, onClick = { remindAt = null })
                    }
                    GlassTextButton(text = "设提醒", onClick = { pickRemindTime() })
                }
            }
            if (initial != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = done, onCheckedChange = { done = it })
                    Text("已完成", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
