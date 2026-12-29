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
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Note
import com.mju.campus.data.NoteType
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar

private fun typeLabel(t: NoteType): String = when (t) {
    NoteType.HOMEWORK -> "作业"
    NoteType.NOTE -> "笔记"
    NoteType.EXAM -> "考点"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    schedule: ScheduleFeature,
    onBack: (() -> Unit)? = null
) {
    val notes by schedule.notes.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Note?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = "笔记",
                subtitle = if (notes.isEmpty()) "作业 · 课堂笔记 · 考点" else "共 ${notes.size} 条",
                onBack = onBack,
                trailing = {
                    GlassIconButton(onClick = { showAdd = true }) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = "新建笔记",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        }
    ) { pad ->
        if (notes.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有笔记", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点右上角 + 记录作业、课堂笔记或考点",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(notes.sortedWith(compareBy<Note> { it.done }.thenByDescending { it.createdAt }), key = { it.id }) { n ->
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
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
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(LiquidColors.Blue.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    typeLabel(n.type),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LiquidColors.Blue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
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
                                    "⏰ $fmt",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LiquidColors.Purple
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

@OptIn(ExperimentalMaterial3Api::class)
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null) "编辑笔记" else "新建笔记") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NoteType.entries.forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(typeLabel(t)) })
                    }
                }
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = courseName, onValueChange = { courseName = it }, label = { Text("关联课程（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("内容") }, minLines = 4, modifier = Modifier.fillMaxWidth())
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
                    Row {
                        if (remindAt != null) {
                            TextButton(onClick = { remindAt = null }) { Text("清除") }
                        }
                        TextButton(onClick = { pickRemindTime() }) { Text("设提醒") }
                    }
                }
                if (initial != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = done, onCheckedChange = { done = it })
                        Text("已完成", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.isNotBlank() || content.isNotBlank()) {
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
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
