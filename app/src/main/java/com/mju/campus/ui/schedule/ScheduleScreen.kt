package com.mju.campus.ui.schedule

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.DayOverride
import com.mju.campus.data.ICalExporter
import com.mju.campus.data.LessonOverride
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleBlocks
import com.mju.campus.data.ScheduleOccurrences
import com.mju.campus.data.Semester
import com.mju.campus.data.TermSpec
import com.mju.campus.data.Weeks
import java.time.LocalDate
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.notes.NoteEditDialog
import com.mju.campus.ui.rememberForegroundClock
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val courseColors = listOf(
    Color(0xFF4A6FE3), Color(0xFF2E9E8F), Color(0xFFE07A3F),
    Color(0xFFB65FCF), Color(0xFFD94D6A), Color(0xFF5AA02C)
)

/** 冲突块专用色：橙红，与正常课的颜色区分开 */
private val conflictColor = Color(0xFFD9534F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    vm: MainViewModel,
    openTodayTrigger: Int = 0,
    onNavigateToRoom: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val courses by vm.courses.collectAsState()
    val practiceCourses by vm.practiceCourses.collectAsState()
    val selectedTerm by vm.selectedTerm.collectAsState()
    val availableTerms by vm.availableTerms.collectAsState()
    val notes by vm.notes.collectAsState()
    val settings by vm.settings.collectAsState()
    val scheduleTiming by vm.scheduleTiming.collectAsState()
    val scheduleAdjustments by vm.scheduleAdjustments.collectAsState()
    val jwgl by vm.jwglConfig.collectAsState()
    var detailCourse by remember { mutableStateOf<Course?>(null) }
    var detailCourseDate by remember { mutableStateOf<LocalDate?>(null) }
    var adjustTarget by remember { mutableStateOf<Pair<Course, LocalDate>?>(null) }
    var showDayAdjustDialog by remember { mutableStateOf(false) }
    var conflictCourses by remember { mutableStateOf<List<Course>?>(null) }
    var conflictDate by remember { mutableStateOf<LocalDate?>(null) }
    var dialogCourse by remember { mutableStateOf<Course?>(null) }
    var newSlot by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var addNoteForCourse by remember { mutableStateOf<String?>(null) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showTermPicker by remember { mutableStateOf(false) }
    var showTodayDialog by remember { mutableStateOf(false) }
    var lastTodayTrigger by remember { mutableIntStateOf(0) }

    val periodTimes = remember(scheduleTiming) { scheduleTiming.toPairs() }
    val days = if (settings.showWeekend) (1..7).toList() else (1..5).toList()
    val periodCount = scheduleTiming.count.coerceIn(8, 16)
    val cellHeight = 52.dp
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
    val scroll = rememberScrollState()

    // 前台秒级心跳：让"现在几点"参与重组，于是倒计时/当前节次高亮/跨天切周都自动跟上。
    // 只在本页可见时走（repeatOnLifecycle），进后台立刻停，不耗电。
    val nowMillis = rememberForegroundClock()
    val today = Weeks.todayKey(nowMillis)
    val todayWeek = remember(settings.weekStartMillis, settings.totalWeeks, today) {
        Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks, nowMillis)
    }
    // 当前查看的周：默认跟随今天所在周；首帧 DataStore 未就绪时 todayWeek=0，加载完成后自动对齐
    var userPickedWeek by remember { mutableStateOf(false) }
    var viewWeek by remember { mutableIntStateOf(if (todayWeek > 0) todayWeek else 1) }
    var alignedOn by remember { mutableStateOf(if (todayWeek > 0) today else "") }
    LaunchedEffect(today, todayWeek) {
        if (todayWeek > 0 && (!userPickedWeek || alignedOn != today)) {
            alignedOn = today
            userPickedWeek = false
            viewWeek = todayWeek
        }
    }
    LaunchedEffect(openTodayTrigger) {
        if (openTodayTrigger > lastTodayTrigger) {
            lastTodayTrigger = openTodayTrigger
            userPickedWeek = false
            if (todayWeek > 0) viewWeek = todayWeek
            showTodayDialog = true
        }
    }

    // 按周筛选后的课程（若设置开学日且有调课规则，则按真实日期展开应用）
    val shownCourses = remember(courses, viewWeek, settings.filterByWeek) {
        if (settings.filterByWeek) courses.filter { Weeks.isActive(it, viewWeek) }
        else courses
    }
    val blocksByDay = remember(courses, shownCourses, days, viewWeek, settings.weekStartMillis, settings.totalWeeks, settings.filterByWeek, scheduleAdjustments, periodCount) {
        days.associateWith { d ->
            val dayCourses = if (settings.weekStartMillis > 0L && !scheduleAdjustments.isEmpty) {
                val date = ScheduleOccurrences.dateOfWeekDay(settings.weekStartMillis, viewWeek, d)
                if (date != null) {
                    ScheduleOccurrences.coursesOnDate(
                        courses = courses,
                        weekStartMillis = settings.weekStartMillis,
                        totalWeeks = settings.totalWeeks,
                        targetDate = date,
                        adjustments = scheduleAdjustments,
                        filterByWeek = settings.filterByWeek
                    )
                } else shownCourses
            } else {
                shownCourses
            }
            ScheduleBlocks.ofDay(dayCourses, d, periodCount)
        }
    }
    val conflictDays = remember(blocksByDay) {
        blocksByDay.values.count { list -> list.any { it.isConflict } }
    }
    val todayIdx = remember(today) { Weeks.todayIndex() }

    // 现在上到第几节（0 = 不在任何一节课里）。跟着分钟节拍重算，
    // 所以到点会自动跳，不需要用户手动刷新。
    val currentPeriod = remember(nowMillis, periodTimes) { currentPeriodOf(nowMillis, periodTimes) }

    val rangeFmt = remember { java.text.SimpleDateFormat("M/d", java.util.Locale.CHINA) }
    val syncFmt = remember { java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.CHINA) }

    val weekRangeText = remember(viewWeek, settings.weekStartMillis) {
        if (settings.weekStartMillis <= 0L) ""
        else {
            val start = Weeks.mondayOf(viewWeek, settings.weekStartMillis)
            val end = start + 6L * 24 * 3600 * 1000
            rangeFmt.format(java.util.Date(start)) + " - " + rangeFmt.format(java.util.Date(end))
        }
    }
    val syncText = remember(jwgl.lastSync) {
        if (jwgl.lastSync > 0L) syncFmt.format(java.util.Date(jwgl.lastSync)) + " 更新" else ""
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "课表",
                subtitle = buildString {
                    append("第 $viewWeek 周 / 共 ${settings.totalWeeks} 周")
                    if (weekRangeText.isNotBlank()) append(" · $weekRangeText")
                    if (todayWeek > 0 && todayWeek != viewWeek) append(" · 本周第 $todayWeek 周")
                    if (conflictDays > 0) append(" · $conflictDays 天有冲突")
                    if (syncText.isNotBlank()) append(" · $syncText")
                },
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassIconButton(onClick = { showShareDialog = true }) {
                            Icon(
                                Icons.Filled.Share,
                                contentDescription = "分享或导入课表",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        GlassIconButton(onClick = { newSlot = 1 to 1 }) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "添加课程",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // 实时状态条：正在上什么 / 下一节还有多久（每秒自刷，只重绘这一条）
            LiveClassStrip(
                courses = courses,
                settings = settings,
                periodTimes = periodTimes,
                adjustments = scheduleAdjustments
            )

            // 周次选择条
            WeekSelector(
                current = viewWeek,
                total = settings.totalWeeks,
                todayWeek = todayWeek,
                filterOn = settings.filterByWeek,
                courseCount = shownCourses.size,
                termLabel = selectedTerm.label,
                showTermPicker = availableTerms.size > 1,
                onOpenTermPicker = { showTermPicker = true },
                onSelect = { w ->
                    userPickedWeek = w != todayWeek
                    viewWeek = w
                },
                onToggleFilter = {
                    vm.saveSettings(settings.copy(filterByWeek = !settings.filterByWeek))
                }
            )

            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(26.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Spacer(Modifier.width(34.dp))
                    days.forEach { d ->
                        val isToday = d == todayIdx && viewWeek == todayWeek
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "周" + dayNames[d - 1],
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isToday) LiquidColors.Blue
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isToday) {
                                    Spacer(Modifier.height(2.dp))
                                    Box(
                                        Modifier
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(LiquidColors.Blue)
                                    )
                                }
                            }
                        }
                    }
                }
                GlassDivider(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), alpha = 0.5f)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(scroll)
                        .padding(horizontal = 4.dp)
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.width(34.dp)) {
                            for (p in 1..periodCount) {
                                // 当前正在上的节次（只在「看本周 + 今天」时高亮）
                                val isNow = p == currentPeriod &&
                                    viewWeek == todayWeek && todayWeek > 0
                                Box(
                                    Modifier.height(cellHeight).fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            "$p",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isNow) LiquidColors.Blue
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        val t = periodTimes.getOrNull(p - 1)?.first.orEmpty()
                                        if (t.isNotBlank()) {
                                            Text(
                                                t,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isNow) LiquidColors.Blue.copy(alpha = 0.9f)
                                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        days.forEach { d ->
                            // 复用预计算的逐节切段结果
                            val blocks = blocksByDay[d].orEmpty()
                            Box(Modifier.weight(1f).height(cellHeight * periodCount.toFloat())) {
                                Column {
                                    for (p in 1..periodCount) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(cellHeight)
                                                .padding(1.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.White.copy(alpha = 0.16f))
                                                .clickable { newSlot = d to p }
                                        )
                                    }
                                }
                                blocks.forEach { block ->
                                    val c = block.courses.first()
                                    val color = if (block.isConflict) {
                                        conflictColor
                                    } else {
                                        courseColors[c.colorIndex % courseColors.size]
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(cellHeight * block.periodCount.toFloat())
                                            .offset(y = cellHeight * (block.startPeriod - 1).toFloat())
                                            .padding(2.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(color, color.copy(alpha = 0.78f))
                                                )
                                            )
                                            .border(
                                                if (block.isConflict) 1.5.dp else 1.dp,
                                                if (block.isConflict) Color.White.copy(alpha = 0.9f)
                                                else Color.White.copy(alpha = 0.45f),
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable {
                                                val clickedDate = if (settings.weekStartMillis > 0L) {
                                                    ScheduleOccurrences.dateOfWeekDay(settings.weekStartMillis, viewWeek, d)
                                                } else null
                                                if (block.courses.size > 1) {
                                                    conflictCourses = block.courses
                                                    conflictDate = clickedDate
                                                } else {
                                                    detailCourse = c
                                                    detailCourseDate = clickedDate
                                                }
                                            }
                                            .padding(5.dp)
                                    ) {
                                        Column {
                                            if (block.isConflict) {
                                                Text(
                                                    "冲突 ${block.courses.size} 门",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                            }
                                            block.courses.forEach { each ->
                                                Text(
                                                    each.name,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = if (block.isConflict) 1 else 3,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (!block.isConflict && c.location.isNotBlank()) {
                                                Text(
                                                    "@${c.location}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White.copy(alpha = 0.85f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (practiceCourses.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        PracticeCoursesSection(practiceCourses)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    conflictCourses?.let { list ->
        ConflictCoursePickerDialog(
            courses = list,
            onPick = { picked ->
                conflictCourses = null
                detailCourse = picked
                detailCourseDate = conflictDate
            },
            onDismiss = {
                conflictCourses = null
                conflictDate = null
            }
        )
    }

    detailCourse?.let { currentCourse ->
        val cDate = detailCourseDate
        val hasRule = cDate != null && scheduleAdjustments.lessons.any {
            it.courseId == currentCourse.id && (it.date == cDate.toString() || it.targetDate == cDate.toString())
        }
        CourseDetailSheet(
            course = currentCourse,
            notes = notes,
            periodTimes = periodTimes,
            isLessonAdjusted = hasRule,
            onDismiss = {
                detailCourse = null
                detailCourseDate = null
            },
            onEdit = {
                detailCourse = null
                detailCourseDate = null
                dialogCourse = currentCourse
            },
            onAddNote = {
                detailCourse = null
                detailCourseDate = null
                addNoteForCourse = currentCourse.name
            },
            onAdjustLesson = cDate?.let { d ->
                {
                    detailCourse = null
                    detailCourseDate = null
                    adjustTarget = currentCourse to d
                }
            },
            onToggleNoteDone = { note ->
                vm.saveNote(note.copy(done = !note.done))
            },
            onNavigateToRoom = onNavigateToRoom?.let { nav ->
                { room ->
                    detailCourse = null
                    detailCourseDate = null
                    nav(room)
                }
            }
        )
    }

    adjustTarget?.let { (course, date) ->
        LessonOverrideDialog(
            course = course,
            date = date,
            maxPeriod = periodCount,
            existing = scheduleAdjustments.lessons.firstOrNull {
                it.courseId == course.id && (it.date == date.toString() || it.targetDate == date.toString())
            },
            onSave = { override ->
                vm.saveLessonOverride(override)
                adjustTarget = null
            },
            onReset = { originDate ->
                vm.removeLessonOverride(course.id, originDate)
                adjustTarget = null
            },
            onDismiss = { adjustTarget = null }
        )
    }

    if (showDayAdjustDialog) {
        DayAdjustmentsDialog(
            adjustments = scheduleAdjustments,
            onAdd = { vm.saveDayOverride(it) },
            onDelete = { vm.removeDayOverride(it) },
            onDismiss = { showDayAdjustDialog = false }
        )
    }

    addNoteForCourse?.let { courseName ->
        NoteEditDialog(
            initial = null,
            defaultCourseName = courseName,
            onDismiss = { addNoteForCourse = null },
            onSave = {
                vm.saveNote(it)
                addNoteForCourse = null
            }
        )
    }

    if (showTermPicker) {
        TermPickerDialog(
            current = selectedTerm,
            terms = availableTerms,
            onPick = { term ->
                showTermPicker = false
                vm.switchTerm(term)
            },
            onDismiss = { showTermPicker = false }
        )
    }

    if (showShareDialog) {
        ScheduleShareDialog(
            hasCourses = courses.isNotEmpty(),
            onExportCode = { vm.exportShareCode(withBanner = true) },
            onImportCode = { code, cb -> vm.importShareCode(code, cb) },
            onExportIcs = {
                if (courses.isEmpty()) {
                    Toast.makeText(context, "当前学期暂无课程可导出", Toast.LENGTH_SHORT).show()
                } else if (settings.weekStartMillis <= 0L) {
                    Toast.makeText(context, "请先在「我的 → 课表与学期设置」设置开学日期", Toast.LENGTH_SHORT).show()
                } else {
                    runCatching {
                        val ics = ICalExporter.generateIcs(
                            courses = courses,
                            weekStartMillis = settings.weekStartMillis,
                            totalWeeks = settings.totalWeeks,
                            timing = scheduleTiming,
                            adjustments = scheduleAdjustments,
                            calendarName = "闽江校园通 · ${selectedTerm.label}"
                        )
                        ICalExporter.shareIcs(context, ics, selectedTerm.label)
                    }.onFailure {
                        Toast.makeText(context, "导出失败：${it.message.orEmpty()}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onOpenDayAdjust = {
                showShareDialog = false
                showDayAdjustDialog = true
            },
            onDismiss = { showShareDialog = false }
        )
    }

    if (showTodayDialog) {
        val todayCourses = remember(courses, todayWeek, todayIdx, settings.weekStartMillis, settings.totalWeeks, settings.filterByWeek, scheduleAdjustments) {
            if (settings.weekStartMillis > 0L && !scheduleAdjustments.isEmpty) {
                ScheduleOccurrences.coursesOnDate(
                    courses = courses,
                    weekStartMillis = settings.weekStartMillis,
                    totalWeeks = settings.totalWeeks,
                    targetDate = LocalDate.now(),
                    adjustments = scheduleAdjustments,
                    filterByWeek = settings.filterByWeek
                )
            } else {
                val active = if (todayWeek > 0 && settings.filterByWeek) {
                    courses.filter { Weeks.isActiveOn(it, todayWeek, todayIdx) }
                } else {
                    courses.filter { it.dayOfWeek == todayIdx }
                }
                active.sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod })
            }
        }
        TodayClassesDialog(
            todayIdx = todayIdx,
            todayWeek = todayWeek,
            currentPeriod = currentPeriod,
            hasAnyCourse = courses.isNotEmpty(),
            todayCourses = todayCourses,
            periodTimes = periodTimes,
            onOpenCourse = { picked ->
                showTodayDialog = false
                detailCourse = picked
                detailCourseDate = LocalDate.now()
            },
            onDismiss = { showTodayDialog = false }
        )
    }

    val showDialog = dialogCourse != null || newSlot != null
    if (showDialog) {
        val init = dialogCourse
        CourseEditDialog(
            initial = init,
            defaultDay = init?.dayOfWeek ?: newSlot!!.first,
            defaultPeriod = init?.startPeriod ?: newSlot!!.second,
            maxPeriod = periodCount,
            onDismiss = { dialogCourse = null; newSlot = null },
            onSave = { vm.saveCourse(it); dialogCourse = null; newSlot = null },
            onDelete = init?.let { c -> { vm.deleteCourse(c.id); dialogCourse = null; newSlot = null } },
            onNavigateToRoom = onNavigateToRoom?.let { nav ->
                { room ->
                    dialogCourse = null
                    newSlot = null
                    nav(room)
                }
            }
        )
    }
}

@Composable
private fun WeekSelector(
    current: Int,
    total: Int,
    todayWeek: Int,
    filterOn: Boolean,
    courseCount: Int,
    termLabel: String,
    showTermPicker: Boolean,
    onOpenTermPicker: () -> Unit,
    onSelect: (Int) -> Unit,
    onToggleFilter: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            (1..total.coerceAtLeast(1)).forEach { w ->
                val selected = w == current
                val isToday = w == todayWeek
                Box(
                    Modifier
                        .size(width = 38.dp, height = 34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            when {
                                selected -> Brush.linearGradient(
                                    listOf(LiquidColors.Blue, LiquidColors.Indigo)
                                )
                                isToday -> Brush.linearGradient(
                                    listOf(
                                        LiquidColors.Blue.copy(alpha = 0.22f),
                                        LiquidColors.Blue.copy(alpha = 0.10f)
                                    )
                                )
                                else -> Brush.linearGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.52f),
                                        Color.White.copy(alpha = 0.26f)
                                    )
                                )
                            }
                        )
                        .border(
                            1.dp,
                            if (selected) Color.White.copy(alpha = 0.55f)
                            else Color.White.copy(alpha = 0.72f),
                            RoundedCornerShape(11.dp)
                        )
                        .clickable { onSelect(w) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "$w",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White
                        else if (isToday) LiquidColors.Blue
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassChip(
                label = if (filterOn) "按周筛选 · $courseCount 门" else "显示全部课程 · $courseCount 门",
                selected = filterOn,
                onClick = onToggleFilter
            )
            if (showTermPicker) {
                Spacer(Modifier.width(8.dp))
                GlassChip(
                    label = termLabel,
                    selected = false,
                    onClick = onOpenTermPicker
                )
            }
            if (todayWeek > 0 && todayWeek != current) {
                Spacer(Modifier.width(8.dp))
                GlassChip(
                    label = "回到本周",
                    selected = false,
                    onClick = { onSelect(todayWeek) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseEditDialog(
    initial: Course?,
    defaultDay: Int,
    defaultPeriod: Int,
    maxPeriod: Int = 12,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    onDelete: (() -> Unit)? = null,
    onNavigateToRoom: ((String) -> Unit)? = null
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var teacher by remember { mutableStateOf(initial?.teacher ?: "") }
    var location by remember { mutableStateOf(initial?.location ?: "") }
    var weeks by remember { mutableStateOf(initial?.weeks ?: "1-16") }
    var day by remember { mutableIntStateOf(initial?.dayOfWeek ?: defaultDay) }
    var start by remember { mutableIntStateOf(initial?.startPeriod ?: defaultPeriod) }
    var end by remember { mutableIntStateOf(initial?.endPeriod ?: defaultPeriod) }
    var colorIndex by remember { mutableIntStateOf(initial?.colorIndex ?: 0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null) "编辑课程" else "添加课程") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("课程名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("教师") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("教室") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = weeks, onValueChange = { weeks = it }, label = { Text("周次（如 1-16 / 1-15单 / 2-16双）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (initial?.weekText?.isNotBlank() == true) {
                    Text(
                        "教务原始周次：${initial.weekText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("星期", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val names = listOf("一", "二", "三", "四", "五", "六", "日")
                    names.forEachIndexed { i, n ->
                        FilterChip(selected = day == i + 1, onClick = { day = i + 1 }, label = { Text(n) })
                    }
                }
                Text("节次", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PeriodStepper("开始", start, 1, maxPeriod) { start = it }
                    PeriodStepper("结束", end, 1, maxPeriod) { end = it }
                }
                Text("颜色", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    courseColors.forEachIndexed { i, c ->
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(if (colorIndex == i) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { colorIndex = i }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val finalName = name.trim()
                if (finalName.isNotEmpty()) {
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
                }
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除") }
                }
                if (onNavigateToRoom != null && location.trim().isNotEmpty()) {
                    TextButton(onClick = { onNavigateToRoom(location.trim()) }) { Text("地图导航") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
private fun PeriodStepper(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (value > min) onChange(value - 1) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Remove, contentDescription = "减少")
            }
            Text(
                "$value",
                modifier = Modifier.width(24.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
            IconButton(onClick = { if (value < max) onChange(value + 1) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Add, contentDescription = "增加")
            }
        }
    }
}

/**
 * 顶部实时状态条：「正在上 · 高等数学 · 还剩 12:34」或「下一节 · 10:30 · 还有 01:02:03」。
 *
 * 为什么单独一条、单独一个每秒心跳：
 *  - 整张课表每秒重组一次太浪费（12×7 个格子），但这条只到"秒"才有意义；
 *  - 所以让它**自己**持有一个每秒 state，重组范围被 Compose 限制在这一条里。
 *
 * 这也是"轮询"的正确形态：**轮询的是本地时钟，不是服务器**。
 * 课表数据一天变不了几次，服务器只按 [com.mju.campus.ui.SyncPolicy] 的 TTL 拉；
 * 每秒变的只是"现在还剩多久"，这个用本地时间算就行，零网络开销。
 */
@Composable
private fun LiveClassStrip(
    courses: List<Course>,
    settings: AppSettings,
    periodTimes: List<Pair<String, String>> = Semester.periodTimes,
    adjustments: ScheduleAdjustments = ScheduleAdjustments()
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val t = System.currentTimeMillis()
                now = t
                kotlinx.coroutines.delay(1_000L - (t % 1_000L))
            }
        }
    }

    val minuteBucket = now / 60_000L
    val info = remember(courses, settings.weekStartMillis, settings.totalWeeks, periodTimes, adjustments, minuteBucket) {
        com.mju.campus.data.NextClassCalculator.compute(
            courses = courses,
            weekStartMillis = settings.weekStartMillis,
            totalWeeks = settings.totalWeeks,
            now = java.util.Calendar.getInstance().apply { timeInMillis = now },
            periodTimes = periodTimes,
            adjustments = adjustments
        )
    } ?: return

    val remain = info.countdownTargetMillis - now
    if (remain <= 0) return

    val h = remain / 3_600_000
    val m = (remain % 3_600_000) / 60_000
    val s = (remain % 60_000) / 1_000
    val clock = if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(java.util.Locale.US, "%02d:%02d", m, s)

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (info.ongoing) LiquidColors.Blue.copy(alpha = 0.14f)
                else Color.White.copy(alpha = 0.45f)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (info.ongoing) Color(0xFF30D158) else LiquidColors.Blue)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (info.ongoing) "正在上" else "下一节",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (info.ongoing) Color(0xFF1B8F3A) else LiquidColors.Blue
        )
        Spacer(Modifier.width(6.dp))
        Text(
            info.courseName,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(Modifier.weight(1f))
        Text(
            (if (info.ongoing) "还剩 " else "还有 ") + clock,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (info.ongoing) Color(0xFF1B8F3A) else Color(0xFF5E5CE6)
        )
    }
}

/**
 * 当前时刻落在第几节课（0 = 不在任何一节课内）。
 * 作息表来自 [Semester.periodTimes]；第 11-12 节没有时间，自然不会被命中。
 */
private fun currentPeriodOf(nowMillis: Long, periodTimes: List<Pair<String, String>> = Semester.periodTimes): Int {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
    val minutes = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    periodTimes.forEachIndexed { index, (start, end) ->
        val s = clockToMinutes(start)
        val e = clockToMinutes(end)
        if (s >= 0 && e > s && minutes in s until e) return index + 1
    }
    return 0
}

private fun clockToMinutes(text: String): Int {
    val parts = text.trim().split(":")
    if (parts.size != 2) return -1
    val h = parts[0].toIntOrNull() ?: return -1
    val m = parts[1].toIntOrNull() ?: return -1
    return h * 60 + m
}

@Composable
private fun PracticeCoursesSection(list: List<PracticeCourse>) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GlassDivider(alpha = 0.4f)
        Text(
            "实践教学 (${list.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        list.forEach { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiquidColors.Blue.copy(alpha = 0.10f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val meta = listOf(
                        item.teacher,
                        item.weeksText,
                        if (item.credit.isNotBlank()) "${item.credit}学分" else "",
                        item.category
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

@Composable
private fun TodayClassesDialog(
    todayIdx: Int,
    todayWeek: Int,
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("今日课表 · $dayTitle")
                Text(
                    "$weekSub · 共 ${todayCourses.size} 节课",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    !hasAnyCourse -> Text(
                        "还没有课表数据，可在右下角「我的 → 教务同步」或点击右上角口令导入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    todayCourses.isEmpty() -> Text(
                        "今天没有安排课程，好好休息一下吧。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> todayCourses.forEach { c ->
                        val color = courseColors[c.colorIndex.coerceAtLeast(0) % courseColors.size]
                        val statusText = when {
                            currentPeriod in c.startPeriod..c.endPeriod -> "正在上课"
                            currentPeriod > c.endPeriod -> "已结束"
                            else -> "待上课"
                        }
                        val statusColor = when {
                            currentPeriod in c.startPeriod..c.endPeriod -> Color(0xFF1B8F3A)
                            currentPeriod > c.endPeriod -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> LiquidColors.Blue
                        }
                        val startStr = periodTimes.getOrNull(c.startPeriod - 1)?.first.orEmpty()
                        val endStr = periodTimes.getOrNull(c.endPeriod - 1)?.second.orEmpty()
                        val timeText = buildString {
                            append(if (c.startPeriod == c.endPeriod) "第${c.startPeriod}节" else "第${c.startPeriod}-${c.endPeriod}节")
                            if (startStr.isNotBlank() && endStr.isNotBlank()) append("  $startStr-$endStr")
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(color.copy(alpha = 0.12f))
                                .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .clickable { onOpenCourse(c) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .width(4.dp)
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(color)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    timeText,
                                    style = MaterialTheme.typography.labelSmall,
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
                            Text(
                                statusText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("查看周课表") }
        }
    )
}

@Composable
private fun TermPickerDialog(
    current: TermSpec,
    terms: List<TermSpec>,
    onPick: (TermSpec) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切换学期") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                terms.forEach { term ->
                    val selected = term == current
                    GlassButton(
                        text = if (selected) "${term.label}（当前）" else term.label,
                        onClick = { onPick(term) },
                        primary = selected,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ScheduleShareDialog(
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
                status = "读取课表文件失败"
                return@launch
            }
            onImportCode(text) { ok, msg ->
                status = msg
                if (ok) {
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("课表分享 / 导入") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "口令只含本学期课程、教师、教室与周次，不含笔记和账号凭据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "复制口令",
                        onClick = {
                            if (!hasCourses) {
                                status = "当前学期暂无课程可分享"
                                return@GlassButton
                            }
                            scope.launch {
                                runCatching { onExportCode() }.onSuccess { token ->
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("mju_schedule", token))
                                    status = "已复制课表口令，可直接发给同学"
                                }.onFailure {
                                    status = "生成失败：${it.message.orEmpty()}"
                                }
                            }
                        },
                        primary = true,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "导出 .mjukb",
                        onClick = {
                            if (!hasCourses) {
                                status = "当前学期暂无课程可分享"
                                return@GlassButton
                            }
                            exportFileLauncher.launch("mju-schedule.mjukb")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "导出日历 (.ics)",
                        onClick = onExportIcs,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "调休 / 停课",
                        onClick = onOpenDayAdjust,
                        modifier = Modifier.weight(1f)
                    )
                }
                GlassDivider(alpha = 0.4f)
                OutlinedTextField(
                    value = inputCode,
                    onValueChange = { inputCode = it },
                    label = { Text("粘贴 MJU1: 口令导入") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "口令导入",
                        onClick = {
                            if (inputCode.isBlank()) {
                                status = "请先粘贴课表口令"
                                return@GlassButton
                            }
                            onImportCode(inputCode) { ok, msg ->
                                status = msg
                                if (ok) {
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                            }
                        },
                        primary = true,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "选 .mjukb 文件",
                        onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (status.isNotBlank()) {
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidColors.Blue
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}