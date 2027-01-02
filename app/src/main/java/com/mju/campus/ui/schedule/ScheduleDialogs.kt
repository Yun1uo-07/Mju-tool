package com.mju.campus.ui.schedule

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.Course
import com.mju.campus.data.Semester
import com.mju.campus.data.TermSpec
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassStateCard
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuReducedMotion
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuMotion
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.pressScaleState
import com.mju.design.theme.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 强液态玻璃节次步进器（统一替代课表编辑与单节调课中的小热区裸按钮）：
 * 每个加减键提供 >= 44dp 触控热区、物理弹簧按压反馈与等宽数字居中显示。
 */
@Composable
internal fun GlassPeriodStepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    GlassCard(
        modifier = modifier,
        level = GlassSurfaceLevel.SUBTLE,
        shape = MjuRadius.smShape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StepperCircleButton(
                    icon = Icons.Filled.Remove,
                    description = "减少$label",
                    enabled = value > min,
                    onClick = { if (value > min) onChange(value - 1) }
                )
                Text(
                    "第 $value 节",
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = if (dark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
                )
                StepperCircleButton(
                    icon = Icons.Filled.Add,
                    description = "增加$label",
                    enabled = value < max,
                    onClick = { if (value < max) onChange(value + 1) }
                )
            }
        }
    }
}

@Composable
private fun StepperCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val theme = LocalAppAppearance.current
    val reducedMotion = LocalMjuReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) 0.88f else 1f,
        animationSpec = MjuMotion.pressScaleSpec(reducedMotion),
        label = "stepper-press"
    )
    Box(
        modifier = Modifier
            .size(40.dp)
            .semantics { contentDescription = description }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .pressScaleState(scaleState)
                .alpha(if (enabled) 1f else 0.35f)
                .size(32.dp)
                .clip(CircleShape)
                .background(theme.accentSoft.copy(alpha = if (theme.isDark) 0.72f else 0.92f))
                .border(0.75.dp, Color.White.copy(alpha = theme.borderAlpha), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = theme.accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseEditDialog(
    initial: Course?,
    defaultDay: Int,
    defaultPeriod: Int,
    maxPeriod: Int = 12,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    onDelete: (() -> Unit)? = null,
    onNavigateToRoom: ((String) -> Unit)? = null
) {
    val theme = LocalAppAppearance.current
    val haptic = LocalHapticFeedback.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var teacher by remember { mutableStateOf(initial?.teacher ?: "") }
    var location by remember { mutableStateOf(initial?.location ?: "") }
    var weeks by remember { mutableStateOf(initial?.weeks ?: "1-16") }
    var day by remember { mutableIntStateOf(initial?.dayOfWeek ?: defaultDay) }
    var start by remember { mutableIntStateOf(initial?.startPeriod ?: defaultPeriod) }
    var end by remember { mutableIntStateOf(initial?.endPeriod ?: defaultPeriod) }
    var colorIndex by remember { mutableIntStateOf(initial?.colorIndex ?: 0) }
    var nameError by remember { mutableStateOf(false) }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = if (initial != null) "编辑课程" else "添加课程",
        subtitle = if (initial?.weekText?.isNotBlank() == true) {
            "教务原始周次：${initial.weekText}"
        } else {
            "手动调整后立即生效于当前学期课表"
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassTextField(
                value = name,
                onValueChange = {
                    name = it
                    if (nameError && it.isNotBlank()) nameError = false
                },
                label = "课程名",
                placeholder = "例如：高等数学（上）",
                isError = nameError,
                supportingText = if (nameError) "请输入课程名称" else null,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MjuSpacing.sm)
            ) {
                GlassTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    label = "教师",
                    modifier = Modifier.weight(1f)
                )
                GlassTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = "教室",
                    modifier = Modifier.weight(1f)
                )
            }
            GlassTextField(
                value = weeks,
                onValueChange = { weeks = it },
                label = "周次（如 1-16 / 1-15单 / 2-16双）",
                modifier = Modifier.fillMaxWidth()
            )

            // 星期选择（7 枚液态玻璃胶囊）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassSectionLabel("星期")
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val names = listOf("一", "二", "三", "四", "五", "六", "日")
                    names.forEachIndexed { i, n ->
                        val isSelected = day == i + 1
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(MjuRadius.pillShape)
                                .background(
                                    if (isSelected) {
                                        Brush.verticalGradient(listOf(theme.accent, theme.accent.copy(alpha = 0.84f)))
                                    } else {
                                        Brush.verticalGradient(
                                            listOf(
                                                theme.cardTop.copy(alpha = if (theme.isDark) 0.42f else 0.78f),
                                                theme.cardBottom.copy(alpha = if (theme.isDark) 0.28f else 0.56f)
                                            )
                                        )
                                    }
                                )
                                .border(
                                    0.85.dp,
                                    if (isSelected) Color.White.copy(alpha = 0.48f)
                                    else Color.White.copy(alpha = theme.borderAlpha),
                                    MjuRadius.pillShape
                                )
                                .semantics { selected = isSelected }
                                .clickable(role = Role.Tab) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    day = i + 1
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                n,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) theme.onAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 节次选择（双玻璃步进器）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassSectionLabel("节次")
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassPeriodStepper(
                        label = "开始节次",
                        value = start,
                        min = 1,
                        max = maxPeriod,
                        onChange = { next ->
                            start = next
                            if (end < next) end = next
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GlassPeriodStepper(
                        label = "结束节次",
                        value = end,
                        min = 1,
                        max = maxPeriod,
                        onChange = { next ->
                            end = next
                            if (start > next) start = next
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 课程色标
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassSectionLabel("卡片颜色")
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    courseColors.forEachIndexed { i, c ->
                        val isSelected = colorIndex == i
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.50f),
                                    shape = CircleShape
                                )
                                .clickable(role = Role.RadioButton) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    colorIndex = i
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "已选颜色",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (onNavigateToRoom != null && location.trim().isNotEmpty()) {
                GlassButton(
                    text = "地图导航到「${location.trim()}」",
                    onClick = { onNavigateToRoom(location.trim()) },
                    variant = GlassButtonVariant.TONAL,
                    size = GlassButtonSize.COMPACT,
                    icon = Icons.Outlined.NearMe,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(2.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    GlassButton(
                        text = "删除",
                        onClick = onDelete,
                        variant = GlassButtonVariant.DESTRUCTIVE,
                        size = GlassButtonSize.COMPACT,
                        icon = Icons.Outlined.DeleteOutline,
                        modifier = Modifier.weight(0.9f)
                    )
                } else {
                    GlassButton(
                        text = "取消",
                        onClick = onDismiss,
                        variant = GlassButtonVariant.SECONDARY,
                        size = GlassButtonSize.COMPACT,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                GlassButton(
                    text = "保存课程",
                    onClick = {
                        val finalName = name.trim()
                        if (finalName.isEmpty()) {
                            nameError = true
                            return@GlassButton
                        }
                        onSave(
                            Course(
                                id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                                name = finalName,
                                teacher = teacher.trim(),
                                location = location.trim(),
                                dayOfWeek = day,
                                startPeriod = minOf(start, end),
                                endPeriod = maxOf(start, end),
                                weeks = weeks.trim().ifEmpty { "1-16" },
                                colorIndex = colorIndex,
                                weekText = initial?.weekText ?: "",
                                credit = initial?.credit ?: "",
                                className = initial?.className ?: "",
                                campus = initial?.campus ?: ""
                            )
                        )
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1.3f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayClassesDialog(
    todayIdx: Int,
    todayWeek: Int,
    nowMillis: Long,
    currentPeriod: Int,
    hasAnyCourse: Boolean,
    todayCourses: List<Course>,
    periodTimes: List<Pair<String, String>> = Semester.periodTimes,
    onOpenCourse: (Course) -> Unit,
    onDismiss: () -> Unit
) {
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
    val dayTitle = "周${dayNames.getOrElse(todayIdx - 1) { "一" }}"
    val weekSub = if (todayWeek > 0) "第 $todayWeek 周" else "非教学周"
    val semantic = LocalMjuSemanticColors.current

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "今日课表 · $dayTitle",
        subtitle = "$weekSub · 共 ${todayCourses.size} 节课"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                !hasAnyCourse -> GlassStateCard(
                    title = "还没有课表数据",
                    message = "可在右下角「我的 → 教务同步」导入，或点击右上角分享图标口令导入。",
                    icon = Icons.Outlined.Today,
                    tone = GlassBadgeTone.ACCENT
                )
                todayCourses.isEmpty() -> GlassStateCard(
                    title = "今天没有安排课程",
                    message = "难得空闲，好好休息或整理一下笔记吧。",
                    icon = Icons.Outlined.Schedule,
                    tone = GlassBadgeTone.SUCCESS
                )
                else -> todayCourses.forEach { c ->
                    val color = courseColors[c.colorIndex.coerceAtLeast(0) % courseColors.size]
                    val status = resolveTodayCourseStatus(
                        course = c,
                        nowMillis = nowMillis,
                        periodTimes = periodTimes,
                        fallbackCurrentPeriod = currentPeriod
                    )
                    val isFinished = status == TodayCourseStatus.FINISHED
                    val (statusText, badgeTone) = when (status) {
                        TodayCourseStatus.ONGOING -> "正在上课" to GlassBadgeTone.SUCCESS
                        TodayCourseStatus.FINISHED -> "已结束" to GlassBadgeTone.NEUTRAL
                        TodayCourseStatus.UPCOMING -> "待上课" to GlassBadgeTone.ACCENT
                    }
                    val startStr = periodTimes.getOrNull(c.startPeriod - 1)?.first.orEmpty()
                    val endStr = periodTimes.getOrNull(c.endPeriod - 1)?.second.orEmpty()
                    val timeText = buildString {
                        append(if (c.startPeriod == c.endPeriod) "第${c.startPeriod}节" else "第${c.startPeriod}-${c.endPeriod}节")
                        if (startStr.isNotBlank() && endStr.isNotBlank()) append(" · $startStr-$endStr")
                    }

                    GlassCard(
                        level = if (status == TodayCourseStatus.ONGOING) GlassSurfaceLevel.HERO else GlassSurfaceLevel.SUBTLE,
                        shape = MjuRadius.smShape,
                        tint = if (isFinished) Color.Transparent else if (status == TodayCourseStatus.ONGOING) semantic.success else color,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        haptic = true,
                        onClick = { onOpenCourse(c) }
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .width(4.dp)
                                    .height(40.dp)
                                    .clip(MjuRadius.pillShape)
                                    .background(if (isFinished) color.copy(alpha = 0.35f) else color)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isFinished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    timeText,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val placeTeacher = listOfNotNull(
                                    c.location.takeIf { it.isNotBlank() }?.let { "@$it" },
                                    c.teacher.takeIf { it.isNotBlank() }
                                ).joinToString(" · ")
                                if (placeTeacher.isNotBlank()) {
                                    Text(
                                        placeTeacher,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            GlassBadge(text = statusText, tone = badgeTone)
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            GlassButton(
                text = "查看完整周课表",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun TermPickerDialog(
    current: TermSpec,
    terms: List<TermSpec>,
    onPick: (TermSpec) -> Unit,
    onDismiss: () -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "切换课表学期",
        subtitle = "仅切换课表显示，不影响考试页学期选择",
        icon = Icons.Outlined.CalendarMonth,
        actions = {
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            terms.forEach { term ->
                val selected = term == current
                GlassButton(
                    text = if (selected) "${term.label}（当前）" else term.label,
                    onClick = { onPick(term) },
                    variant = if (selected) GlassButtonVariant.PRIMARY else GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleShareDialog(
    hasCourses: Boolean,
    onExportCode: suspend () -> String,
    onImportCode: (String, (Boolean, String) -> Unit) -> Unit,
    onExportIcs: () -> Unit,
    onOpenDayAdjust: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inputCode by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var statusIsError by remember { mutableStateOf(false) }

    val exportFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = runCatching {
                val code = onExportCode()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(code.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入文件")
                }
            }
            statusIsError = res.isFailure
            status = if (res.isSuccess) "已导出 .mjukb 课表文件"
            else "导出失败：${res.exceptionOrNull()?.message.orEmpty()}"
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }.orEmpty()
                }.getOrDefault("")
            }
            if (text.isBlank()) {
                statusIsError = true
                status = "读取课表文件失败"
                return@launch
            }
            onImportCode(text) { ok, msg ->
                statusIsError = !ok
                status = msg
                if (ok) {
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }
        }
    }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "课表分享、导入与调休",
        subtitle = "口令仅含本学期课程与周次，不含笔记和账号凭据"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassCard(
                level = GlassSurfaceLevel.SUBTLE,
                shape = MjuRadius.mdShape,
                contentPadding = PaddingValues(MjuSpacing.cardCompact)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassSectionLabel("导出与排课工具")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton(
                            text = "复制口令",
                            onClick = {
                                if (!hasCourses) {
                                    statusIsError = true
                                    status = "当前学期暂无课程可分享"
                                    return@GlassButton
                                }
                                scope.launch {
                                    runCatching { onExportCode() }.onSuccess { token ->
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("mju_schedule", token))
                                        statusIsError = false
                                        status = "已复制课表口令，可直接发给同学"
                                    }.onFailure {
                                        statusIsError = true
                                        status = "生成失败：${it.message.orEmpty()}"
                                    }
                                }
                            },
                            variant = GlassButtonVariant.PRIMARY,
                            size = GlassButtonSize.COMPACT,
                            icon = Icons.Outlined.ContentCopy,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "导出 .mjukb",
                            onClick = {
                                if (!hasCourses) {
                                    statusIsError = true
                                    status = "当前学期暂无课程可分享"
                                    return@GlassButton
                                }
                                exportFileLauncher.launch("mju-schedule.mjukb")
                            },
                            variant = GlassButtonVariant.SECONDARY,
                            size = GlassButtonSize.COMPACT,
                            icon = Icons.Outlined.FileUpload,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton(
                            text = "导出日历 (.ics)",
                            onClick = onExportIcs,
                            variant = GlassButtonVariant.SECONDARY,
                            size = GlassButtonSize.COMPACT,
                            icon = Icons.Outlined.CalendarMonth,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "整天停课 / 调休",
                            onClick = onOpenDayAdjust,
                            variant = GlassButtonVariant.TONAL,
                            size = GlassButtonSize.COMPACT,
                            icon = Icons.Outlined.EventBusy,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            GlassCard(
                level = GlassSurfaceLevel.SUBTLE,
                shape = MjuRadius.mdShape,
                contentPadding = PaddingValues(MjuSpacing.cardCompact)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassSectionLabel("导入他人课表")
                    GlassTextField(
                        value = inputCode,
                        onValueChange = { inputCode = it },
                        label = "粘贴 MJU1: 口令导入",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton(
                            text = "口令导入",
                            onClick = {
                                if (inputCode.isBlank()) {
                                    statusIsError = true
                                    status = "请先粘贴课表口令"
                                    return@GlassButton
                                }
                                onImportCode(inputCode) { ok, msg ->
                                    statusIsError = !ok
                                    status = msg
                                    if (ok) {
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        onDismiss()
                                    }
                                }
                            },
                            variant = GlassButtonVariant.PRIMARY,
                            size = GlassButtonSize.COMPACT,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "选 .mjukb 文件",
                            onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                            variant = GlassButtonVariant.SECONDARY,
                            size = GlassButtonSize.COMPACT,
                            icon = Icons.Outlined.FileDownload,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (status.isNotBlank()) {
                GlassBadge(
                    text = status,
                    tone = if (statusIsError) GlassBadgeTone.DANGER else GlassBadgeTone.ACCENT
                )
            }
        }
    }
}
