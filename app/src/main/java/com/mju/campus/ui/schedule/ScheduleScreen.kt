package com.mju.campus.ui.schedule

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Course
import com.mju.campus.data.ICalExporter
import com.mju.campus.data.PracticeCourse
import com.mju.campus.data.ScheduleAdjustments
import com.mju.campus.data.ScheduleBlocks
import com.mju.campus.data.ScheduleOccurrences
import com.mju.campus.data.Semester
import com.mju.campus.data.Weeks
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.ui.notes.NoteEditDialog
import com.mju.campus.ui.rememberForegroundClock
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuBottomBarInset
import com.mju.design.theme.LocalMjuReducedMotion
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuMotion
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.pressScaleState
import com.mju.design.theme.tabular
import java.time.LocalDate
import kotlinx.coroutines.launch

internal val courseColors = listOf(
    Color(0xFF4A6FE3), Color(0xFF2E9E8F), Color(0xFFE07A3F),
    Color(0xFFB65FCF), Color(0xFFD94D6A), Color(0xFF5AA02C)
)

/** 冲突块专用色：橙红，与正常课的颜色区分开 */
internal val conflictColor = Color(0xFFD9534F)

@Composable
fun ScheduleScreen(
    schedule: ScheduleFeature,
    openTodayTrigger: Int = 0,
    onNavigateToRoom: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val reducedMotion = LocalMjuReducedMotion.current
    val bottomBarInset = LocalMjuBottomBarInset.current
    val dark = theme.isDark
    val accent = theme.accent

    val courses by schedule.courses.collectAsState()
    val practiceCourses by schedule.practiceCourses.collectAsState()
    val selectedTerm by schedule.selectedTerm.collectAsState()
    val availableTerms by schedule.availableTerms.collectAsState()
    val notes by schedule.notes.collectAsState()
    val settings by schedule.settings.collectAsState()
    val scheduleTiming by schedule.scheduleTiming.collectAsState()
    val scheduleAdjustments by schedule.scheduleAdjustments.collectAsState()
    val jwgl by schedule.jwglConfig.collectAsState()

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
    val cellHeight = 56.dp
    val timeColWidth = 38.dp
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
    val scroll = rememberScrollState()
    var weekBarExpanded by remember { mutableStateOf(false) }

    // 前台秒级心跳：让"现在几点"参与重组，倒计时/当前节次高亮/跨天切周自动跟上。
    val nowMillis = rememberForegroundClock()
    val today = Weeks.todayKey(nowMillis)
    val todayWeek = remember(settings.weekStartMillis, settings.totalWeeks, today) {
        Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks, nowMillis)
    }
    val totalWeeks = settings.totalWeeks.coerceAtLeast(1)
    var userPickedWeek by remember { mutableStateOf(false) }
    var alignedOn by remember { mutableStateOf(if (todayWeek > 0) today else "") }
    val initialPage = ((if (todayWeek > 0) todayWeek else 1) - 1).coerceIn(0, totalWeeks - 1)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { totalWeeks })
    val viewWeek = (pagerState.currentPage + 1).coerceIn(1, totalWeeks)

    fun jumpToWeek(targetWeek: Int, animate: Boolean = !reducedMotion) {
        val clamped = targetWeek.coerceIn(1, totalWeeks)
        userPickedWeek = todayWeek > 0 && clamped != todayWeek
        scope.launch {
            if (animate) pagerState.animateScrollToPage(clamped - 1)
            else pagerState.scrollToPage(clamped - 1)
        }
    }

    LaunchedEffect(today, todayWeek, totalWeeks) {
        if (todayWeek > 0 && (!userPickedWeek || alignedOn != today)) {
            alignedOn = today
            userPickedWeek = false
            val targetPage = (todayWeek - 1).coerceIn(0, totalWeeks - 1)
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        }
    }
    LaunchedEffect(pagerState.settledPage, todayWeek) {
        if (todayWeek > 0 && alignedOn == today) {
            userPickedWeek = (pagerState.settledPage + 1) != todayWeek
        }
    }
    LaunchedEffect(openTodayTrigger) {
        if (openTodayTrigger > lastTodayTrigger) {
            lastTodayTrigger = openTodayTrigger
            userPickedWeek = false
            if (todayWeek > 0) {
                val targetPage = (todayWeek - 1).coerceIn(0, totalWeeks - 1)
                if (pagerState.currentPage != targetPage) {
                    pagerState.scrollToPage(targetPage)
                }
            }
            showTodayDialog = true
        }
    }

    val shownCourses = remember(courses, viewWeek, settings.filterByWeek) {
        if (settings.filterByWeek) courses.filter { Weeks.isActive(it, viewWeek) }
        else courses
    }
    val blocksByDay = remember(
        courses, shownCourses, days, viewWeek, settings.weekStartMillis,
        settings.totalWeeks, settings.filterByWeek, scheduleAdjustments, periodCount
    ) {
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
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 14.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧：周次主入口（保持 >= 48dp 舒适点击热区）
                Column(
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(MjuRadius.smShape)
                        .clickable(role = Role.Button) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            weekBarExpanded = !weekBarExpanded
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "第 $viewWeek 周",
                            style = MaterialTheme.typography.headlineMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            if (weekBarExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = "展开或收起周次选择栏",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        if (todayWeek > 0 && todayWeek != viewWeek) {
                            Spacer(Modifier.width(6.dp))
                            GlassBadge(
                                text = "回本周",
                                tone = GlassBadgeTone.ACCENT,
                                modifier = Modifier.clickable(role = Role.Button) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    jumpToWeek(todayWeek)
                                }
                            )
                        }
                    }
                    Text(
                        buildString {
                            append(selectedTerm.label)
                            if (weekRangeText.isNotBlank()) append(" · $weekRangeText")
                            if (conflictDays > 0) append(" · $conflictDays 天冲突")
                            else if (syncText.isNotBlank()) append(" · $syncText")
                        },
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = if (conflictDays > 0) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 右侧：今日 / 分享导入 / 添加课程（完整保留 48dp 无障碍触控热区）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        onClick = { showTodayDialog = true },
                        contentDescription = "今日课表",
                        tint = accent
                    ) {
                        Icon(
                            Icons.Outlined.Today,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    GlassIconButton(
                        onClick = { showShareDialog = true },
                        contentDescription = "分享或导入课表"
                    ) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    GlassIconButton(
                        onClick = { newSlot = 1 to 1 },
                        contentDescription = "添加课程"
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            AnimatedVisibility(visible = weekBarExpanded) {
                WeekSelector(
                    current = viewWeek,
                    total = settings.totalWeeks,
                    todayWeek = todayWeek,
                    filterOn = settings.filterByWeek,
                    showWeekend = settings.showWeekend,
                    courseCount = shownCourses.size,
                    termLabel = selectedTerm.label,
                    showTermPicker = availableTerms.size > 1,
                    onOpenTermPicker = { showTermPicker = true },
                    onSelect = { w -> jumpToWeek(w) },
                    onToggleFilter = {
                        schedule.saveSettings(settings.copy(filterByWeek = !settings.filterByWeek))
                    },
                    onToggleWeekend = {
                        schedule.saveSettings(settings.copy(showWeekend = !settings.showWeekend))
                    }
                )
            }

            LiveClassStrip(
                courses = courses,
                settings = settings,
                periodTimes = periodTimes,
                adjustments = scheduleAdjustments,
                onClick = { showTodayDialog = true }
            )

            // 主课表网格卡片：支持 HorizontalPager 左右跟手滑切上下周
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                val pageWeek = page + 1
                val pageShownCourses = remember(courses, pageWeek, settings.filterByWeek) {
                    if (settings.filterByWeek) courses.filter { Weeks.isActive(it, pageWeek) }
                    else courses
                }
                val pageBlocksByDay = remember(
                    courses, pageShownCourses, days, pageWeek,
                    settings.weekStartMillis, settings.totalWeeks, settings.filterByWeek,
                    scheduleAdjustments, periodCount
                ) {
                    days.associateWith { d ->
                        val dayCourses = if (settings.weekStartMillis > 0L && !scheduleAdjustments.isEmpty) {
                            val date = ScheduleOccurrences.dateOfWeekDay(settings.weekStartMillis, pageWeek, d)
                            if (date != null) {
                                ScheduleOccurrences.coursesOnDate(
                                    courses = courses,
                                    weekStartMillis = settings.weekStartMillis,
                                    totalWeeks = settings.totalWeeks,
                                    targetDate = date,
                                    adjustments = scheduleAdjustments,
                                    filterByWeek = settings.filterByWeek
                                )
                            } else pageShownCourses
                        } else {
                            pageShownCourses
                        }
                        ScheduleBlocks.ofDay(dayCourses, d, periodCount)
                    }
                }
                val pageWeekDates = remember(pageWeek, settings.weekStartMillis, days) {
                    if (settings.weekStartMillis <= 0L) emptyMap()
                    else days.associateWith { d -> ScheduleOccurrences.dateOfWeekDay(settings.weekStartMillis, pageWeek, d) }
                }
                val pageHeaderMonthText = remember(pageWeekDates) {
                    pageWeekDates.values.firstOrNull()?.let { "${it.monthValue}月" } ?: "节次"
                }

                GlassCard(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = MjuSpacing.sm, vertical = MjuSpacing.xs),
                    shape = MjuRadius.mdShape,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 6.dp)
                ) {
                    // 星期 + 真实日期表头
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .width(timeColWidth)
                                .clip(MjuRadius.xsShape)
                                .clickable(role = Role.Button) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    schedule.saveSettings(settings.copy(showWeekend = !settings.showWeekend))
                                }
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    pageHeaderMonthText,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                    fontSize = 10.5.sp
                                )
                                Text(
                                    if (settings.showWeekend) "7天" else "5天",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 8.5.sp
                                )
                            }
                        }
                        days.forEach { d ->
                            val isToday = d == todayIdx && pageWeek == todayWeek
                            val date = pageWeekDates[d]
                            Box(
                                Modifier
                                    .weight(1f)
                                    .padding(horizontal = 1.dp)
                                    .clip(MjuRadius.xsShape)
                                    .background(
                                        if (isToday) accent.copy(alpha = if (dark) 0.24f else 0.14f)
                                        else Color.Transparent
                                    )
                                    .then(
                                        if (isToday) Modifier.border(
                                            0.65.dp,
                                            accent.copy(alpha = if (dark) 0.36f else 0.26f),
                                            MjuRadius.xsShape
                                        ) else Modifier
                                    )
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        dayNames[d - 1],
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isToday) accent
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (date != null) {
                                        Text(
                                            if (date.dayOfMonth == 1) "${date.monthValue}/1" else "${date.dayOfMonth}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            fontSize = 9.5.sp,
                                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isToday) accent
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    GlassDivider(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), alpha = 0.14f)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(scroll)
                            .padding(horizontal = 3.dp)
                    ) {
                        val isSevenDay = days.size > 5
                        Row(Modifier.fillMaxWidth()) {
                            // 左侧节次与时间轴
                            Column(Modifier.width(timeColWidth)) {
                                for (p in 1..periodCount) {
                                    val isNow = p == currentPeriod && pageWeek == todayWeek && todayWeek > 0
                                    Box(
                                        Modifier
                                            .height(cellHeight)
                                            .fillMaxWidth()
                                            .padding(vertical = 1.dp)
                                            .clip(MjuRadius.xsShape)
                                            .background(
                                                if (isNow) accent.copy(alpha = if (dark) 0.24f else 0.14f)
                                                else Color.Transparent
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "$p",
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                fontWeight = if (isNow) FontWeight.Bold else FontWeight.SemiBold,
                                                color = if (isNow) accent else MaterialTheme.colorScheme.onSurface
                                            )
                                            val t = periodTimes.getOrNull(p - 1)?.first.orEmpty()
                                            if (t.isNotBlank()) {
                                                Text(
                                                    t,
                                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                                    fontSize = 8.5.sp,
                                                    color = if (isNow) accent.copy(alpha = 0.92f)
                                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            days.forEach { d ->
                                val isToday = d == todayIdx && pageWeek == todayWeek
                                val blocks = pageBlocksByDay[d].orEmpty()
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(cellHeight * periodCount.toFloat())
                                        .clip(MjuRadius.xsShape)
                                        .background(
                                            if (isToday) accent.copy(alpha = if (dark) 0.08f else 0.05f)
                                            else Color.Transparent
                                        )
                                ) {
                                    Column {
                                        for (p in 1..periodCount) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(cellHeight)
                                                    .padding(horizontal = 1.dp, vertical = 1.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(
                                                        if (dark) Color.White.copy(alpha = 0.045f)
                                                        else Color.White.copy(alpha = 0.24f)
                                                    )
                                                    .clickable { newSlot = d to p }
                                            )
                                        }
                                    }
                                    blocks.forEach { block ->
                                        val c = block.courses.first()
                                        val color = if (block.isConflict) {
                                            semantic.danger
                                        } else {
                                            courseColors[c.colorIndex.coerceAtLeast(0) % courseColors.size]
                                        }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(cellHeight * block.periodCount.toFloat())
                                                .offset(y = cellHeight * (block.startPeriod - 1).toFloat())
                                                .padding(horizontal = 1.5.dp, vertical = 1.5.dp)
                                                .clip(MjuRadius.xsShape)
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(color.copy(alpha = 0.94f), color.copy(alpha = 0.78f))
                                                    )
                                                )
                                                .drawBehind {
                                                    drawRect(
                                                        brush = Brush.verticalGradient(
                                                            colors = listOf(Color.White.copy(alpha = 0.18f), Color.Transparent),
                                                            endY = size.height * 0.35f
                                                        )
                                                    )
                                                }
                                                .border(
                                                    if (block.isConflict) 1.5.dp else 0.85.dp,
                                                    if (block.isConflict) Color.White.copy(alpha = 0.92f)
                                                    else Color.White.copy(alpha = 0.44f),
                                                    MjuRadius.xsShape
                                                )
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    val clickedDate = if (settings.weekStartMillis > 0L) {
                                                        ScheduleOccurrences.dateOfWeekDay(settings.weekStartMillis, pageWeek, d)
                                                    } else null
                                                    if (block.courses.size > 1) {
                                                        conflictCourses = block.courses
                                                        conflictDate = clickedDate
                                                    } else {
                                                        detailCourse = c
                                                        detailCourseDate = clickedDate
                                                    }
                                                }
                                                .padding(horizontal = if (isSevenDay) 3.dp else 5.dp, vertical = 4.dp)
                                        ) {
                                            Column(
                                                Modifier.fillMaxSize(),
                                                verticalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column {
                                                    if (block.isConflict) {
                                                        Text(
                                                            "冲突${block.courses.size}",
                                                            fontSize = 8.5.sp,
                                                            lineHeight = 10.sp,
                                                            color = Color.White,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1
                                                        )
                                                    }
                                                    block.courses.forEach { each ->
                                                        Text(
                                                            each.name,
                                                            fontSize = if (isSevenDay) 10.sp else 11.sp,
                                                            lineHeight = if (isSevenDay) 12.sp else 13.5.sp,
                                                            color = Color.White,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = if (block.isConflict) 1 else (block.periodCount * 2).coerceIn(2, 5),
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                                if (!block.isConflict && c.location.isNotBlank()) {
                                                    Text(
                                                        "@${c.location}",
                                                        fontSize = if (isSevenDay) 8.5.sp else 9.5.sp,
                                                        lineHeight = 10.5.sp,
                                                        color = Color.White.copy(alpha = 0.90f),
                                                        maxLines = if (block.periodCount >= 2) 2 else 1,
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
                            Spacer(Modifier.height(MjuSpacing.md))
                            PracticeCoursesSection(practiceCourses)
                        }
                        Spacer(Modifier.height(MjuSpacing.lg + bottomBarInset))
                    }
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
                schedule.saveNote(note.copy(done = !note.done))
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
                schedule.saveLessonOverride(override)
                adjustTarget = null
            },
            onReset = { originDate ->
                schedule.removeLessonOverride(course.id, originDate)
                adjustTarget = null
            },
            onDismiss = { adjustTarget = null }
        )
    }

    if (showDayAdjustDialog) {
        DayAdjustmentsDialog(
            adjustments = scheduleAdjustments,
            onAdd = { schedule.saveDayOverride(it) },
            onDelete = { schedule.removeDayOverride(it) },
            onDismiss = { showDayAdjustDialog = false }
        )
    }

    addNoteForCourse?.let { courseName ->
        NoteEditDialog(
            initial = null,
            defaultCourseName = courseName,
            onDismiss = { addNoteForCourse = null },
            onSave = {
                schedule.saveNote(it)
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
                schedule.switchTerm(term)
            },
            onDismiss = { showTermPicker = false }
        )
    }

    if (showShareDialog) {
        ScheduleShareDialog(
            hasCourses = courses.isNotEmpty(),
            onExportCode = { schedule.exportShareCode(withBanner = true) },
            onImportCode = { code, cb -> schedule.importShareCode(code, cb) },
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
        val todayCourses = remember(
            courses, todayWeek, todayIdx, settings.weekStartMillis,
            settings.totalWeeks, settings.filterByWeek, scheduleAdjustments
        ) {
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
            nowMillis = nowMillis,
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
            onSave = { schedule.saveCourse(it); dialogCourse = null; newSlot = null },
            onDelete = init?.let { c -> { schedule.deleteCourse(c.id); dialogCourse = null; newSlot = null } },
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
    showWeekend: Boolean,
    courseCount: Int,
    termLabel: String,
    showTermPicker: Boolean,
    onOpenTermPicker: () -> Unit,
    onSelect: (Int) -> Unit,
    onToggleFilter: () -> Unit,
    onToggleWeekend: () -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val reducedMotion = LocalMjuReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val weekList = remember(total) { (1..total.coerceAtLeast(1)).toList() }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val itemWidthPx = remember(density) { with(density) { 40.dp.roundToPx() } }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = MjuSpacing.md, vertical = MjuSpacing.xs)
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val containerWidthPx = with(density) { maxWidth.roundToPx() }
            val centerOffsetPx = -((containerWidthPx - itemWidthPx) / 2).coerceAtLeast(0)
            var hasInitialCentered by remember { mutableStateOf(false) }

            LaunchedEffect(current, total, containerWidthPx) {
                val targetIdx = (current - 1).coerceIn(0, (weekList.size - 1).coerceAtLeast(0))
                if (!hasInitialCentered || reducedMotion) {
                    listState.scrollToItem(index = targetIdx, scrollOffset = centerOffsetPx)
                    hasInitialCentered = true
                } else {
                    listState.animateScrollToItem(index = targetIdx, scrollOffset = centerOffsetPx)
                }
            }

            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(weekList, key = { it }) { w ->
                    val isSelected = w == current
                    val isToday = w == todayWeek
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scaleState = animateFloatAsState(
                        targetValue = if (pressed) 0.92f else 1f,
                        animationSpec = MjuMotion.pressScaleSpec(reducedMotion),
                        label = "week-pill-$w"
                    )
                    Box(
                        Modifier
                            .pressScaleState(scaleState)
                            .size(width = 40.dp, height = 36.dp)
                            .clip(MjuRadius.xsShape)
                            .background(
                                when {
                                    isSelected -> Brush.verticalGradient(
                                        listOf(theme.accent, theme.accent.copy(alpha = 0.84f))
                                    )
                                    isToday -> Brush.verticalGradient(
                                        listOf(
                                            theme.accentSoft.copy(alpha = if (dark) 0.82f else 0.96f),
                                            theme.accent.copy(alpha = if (dark) 0.22f else 0.14f)
                                        )
                                    )
                                    else -> Brush.verticalGradient(
                                        listOf(
                                            theme.cardTop.copy(alpha = if (dark) 0.44f else 0.80f),
                                            theme.cardBottom.copy(alpha = if (dark) 0.28f else 0.58f)
                                        )
                                    )
                                }
                            )
                            .border(
                                0.85.dp,
                                when {
                                    isSelected -> Color.White.copy(alpha = 0.48f)
                                    isToday -> theme.accent.copy(alpha = 0.42f)
                                    else -> Color.White.copy(alpha = theme.borderAlpha)
                                },
                                MjuRadius.xsShape
                            )
                            .semantics { selected = isSelected }
                            .clickable(
                                role = Role.Tab,
                                interactionSource = interaction,
                                indication = null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(w)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "$w",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    isSelected -> theme.onAccent
                                    isToday -> theme.accent
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (isToday) {
                                Box(
                                    Modifier
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) theme.onAccent.copy(alpha = 0.92f) else theme.accent)
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassChip(
                label = if (filterOn) "按周筛选 · $courseCount 门" else "全部课程 · $courseCount 门",
                selected = filterOn,
                onClick = onToggleFilter
            )
            GlassChip(
                label = if (showWeekend) "7天视图（含周末）" else "5天视图（工作日）",
                selected = showWeekend,
                accent = LiquidColors.Teal,
                onClick = onToggleWeekend
            )
            if (showTermPicker) {
                GlassChip(
                    label = termLabel,
                    selected = false,
                    onClick = onOpenTermPicker
                )
            }
            if (todayWeek > 0 && todayWeek != current) {
                GlassChip(
                    label = "回到本周",
                    selected = false,
                    onClick = { onSelect(todayWeek) }
                )
            }
        }
    }
}

/**
 * 顶部实时状态条：「正在上 · 高等数学 · 还剩 12:34」或「下一节 · 10:30 · 还有 01:02:03」。
 * 独立持秒级本地心跳，且倒计时使用 `.tabular()` 等宽数字，零抖动、零网络开销。
 */
@Composable
private fun LiveClassStrip(
    courses: List<Course>,
    settings: AppSettings,
    periodTimes: List<Pair<String, String>> = Semester.periodTimes,
    adjustments: ScheduleAdjustments = ScheduleAdjustments(),
    onClick: () -> Unit = {}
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

    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val stripColor = if (info.ongoing) semantic.success else theme.accent

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MjuSpacing.sm, vertical = 3.dp),
        level = GlassSurfaceLevel.SUBTLE,
        shape = MjuRadius.smShape,
        tint = stripColor,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        haptic = true,
        onClick = onClick
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(stripColor)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (info.ongoing) "正在上" else "下一节",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = stripColor
            )
            Spacer(Modifier.width(6.dp))
            Text(
                info.courseName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                (if (info.ongoing) "还剩 " else "还有 ") + clock,
                style = MaterialTheme.typography.labelMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = stripColor,
                maxLines = 1
            )
        }
    }
}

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
    val theme = LocalAppAppearance.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = MjuSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GlassDivider(alpha = 0.28f)
        GlassSectionLabel("实践教学 (${list.size})")
        list.forEach { item ->
            GlassCard(
                level = GlassSurfaceLevel.SUBTLE,
                shape = MjuRadius.smShape,
                tint = theme.accent,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyMedium,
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

internal enum class TodayCourseStatus { UPCOMING, ONGOING, FINISHED }

/**
 * 精确判定今日某节课的实时状态（待上课 / 正在上课 / 已结束）：
 * 直接拿当前分钟数与该课「首节开始时间」「末节结束时间」比对，
 * 避免课间、午休或放学后 `currentPeriod == 0` 导致已上完的课被误显示为「待上课」。
 */
internal fun resolveTodayCourseStatus(
    course: Course,
    nowMillis: Long,
    periodTimes: List<Pair<String, String>> = Semester.periodTimes,
    fallbackCurrentPeriod: Int = 0
): TodayCourseStatus {
    val startMin = clockToMinutes(periodTimes.getOrNull(course.startPeriod - 1)?.first.orEmpty())
    val endMin = clockToMinutes(periodTimes.getOrNull(course.endPeriod - 1)?.second.orEmpty())
    if (startMin >= 0 && endMin > startMin) {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        return when {
            nowMin >= endMin -> TodayCourseStatus.FINISHED
            nowMin in startMin until endMin -> TodayCourseStatus.ONGOING
            else -> TodayCourseStatus.UPCOMING
        }
    }
    return when {
        fallbackCurrentPeriod in course.startPeriod..course.endPeriod -> TodayCourseStatus.ONGOING
        fallbackCurrentPeriod > course.endPeriod -> TodayCourseStatus.FINISHED
        else -> TodayCourseStatus.UPCOMING
    }
}
