package com.mju.campus.ui.classroom

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mju.campus.data.AppSettings
import com.mju.campus.data.Classroom
import com.mju.campus.data.JwglConfig
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.campus.data.Weeks
import com.mju.campus.feature.classroom.ClassroomFeature
import com.mju.campus.feature.classroom.ClassroomQuery
import com.mju.campus.feature.classroom.ClassroomSearch
import com.mju.campus.feature.classroom.ClassroomState
import com.mju.campus.feature.classroom.ClassroomState.Browser
import com.mju.campus.feature.classroom.ClassroomState.Failure
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.platform.web.ClassroomBrowser
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
fun ClassroomScreen(classrooms: ClassroomFeature, schedule: ScheduleFeature, onBack: () -> Unit) {
    val model = viewModel { ClassroomEntry(classrooms.newSearch()) }
    val config by schedule.jwglConfig.collectAsState()
    val settings by schedule.settings.collectAsState()
    val state by model.search.state.collectAsState()
    ClassroomContent(config, settings, state, model::submit, model::more, model.search::reset, onBack)
    ClassroomBrowser(model.search, state as? Browser, model::onBrowserResult)
}

private class ClassroomEntry(val search: ClassroomSearch) : ViewModel() {
    fun submit(query: ClassroomQuery, manual: Boolean) {
        viewModelScope.launch { search.submit(query, manual) }
    }

    fun more() { viewModelScope.launch { search.loadNext() } }

    fun onBrowserResult(request: Browser, json: String, cookie: String) {
        viewModelScope.launch { search.browserResult(request, json, cookie) }
    }
}

@Composable
internal fun ClassroomContent(
    config: JwglConfig,
    settings: AppSettings,
    state: ClassroomState,
    onQuery: (ClassroomQuery, Boolean) -> Unit,
    onMore: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    val todayWeek = remember(settings.weekStartMillis, settings.totalWeeks) {
        Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks)
    }
    var selectedWeeks by remember {
        mutableStateOf(setOf(if (todayWeek > 0) todayWeek else 1))
    }
    var selectedPeriods by remember { mutableStateOf(setOf(1, 2)) }
    var dayOfWeek by remember { mutableIntStateOf(if (Weeks.todayIndex() in 1..7) Weeks.todayIndex() else 1) }
    var keyword by remember { mutableStateOf("") }
    var minSeats by remember { mutableStateOf("") }

    val loading = state is ClassroomState.Searching || state is Browser
    val available = state as? ClassroomState.Available
    var teachingOnly by remember { mutableStateOf(false) }
    val results = if (teachingOnly) available?.teaching.orEmpty() else available?.active.orEmpty()
    val term = TermSpec.fromJwgl(config.xnm, config.xqm)
    val receivedLabel = available?.let { hit ->
        val time = DateTimeFormatter.ofPattern("HH:mm:ss")
            .format(Instant.ofEpochMilli(hit.checkedAt).atZone(TermCalculator.campusZone))
        val total = hit.total?.let { " / $it" }.orEmpty()
        "$time · 已读取 ${hit.received}$total 条场地记录"
    }
    val ok = state !is ClassroomState.Error
    val status = when (state) {
        ClassroomState.Ready, ClassroomState.Searching -> ""
        is ClassroomState.Available -> receivedLabel.orEmpty()
        is ClassroomState.Empty -> "该时段没有空闲教室，换个周次 / 节次试试"
        is Browser -> if (state.visible) "正在打开教务页面…" else "正在后台同步教务菜单状态并查询…"
        is ClassroomState.Error -> when (state.reason) {
            Failure.DENIED -> "教务系统拒绝了本次查询，请在教务网页确认权限"
            Failure.INVALID_FILTERS -> "请至少选择一个周次和一个节次"
            Failure.LOGIN_REQUIRED -> "请先到「我的 → 教务同步」登录一次"
            Failure.BAD_RESPONSE -> "教务返回的数据无法识别，请尝试网页模式"
            Failure.TIMEOUT -> "查询超时，请尝试网页模式或重新登录"
            Failure.CANCELLED -> "已取消网页查询"
            Failure.WEB_UNAVAILABLE -> "无法打开教务页面，请稍后重试"
        }
    }
    fun request(manual: Boolean) {
        val auto = TermCalculator.autoTerm()
        onQuery(
            ClassroomQuery(
                year = config.xnm.ifBlank { auto.xnm.toString() },
                term = config.xqm.ifBlank { auto.jwglXqm },
                weeks = selectedWeeks, periods = selectedPeriods, dayOfWeek = dayOfWeek,
                keyword = keyword, minSeats = minSeats.toIntOrNull() ?: 0
            ),
            manual
        )
    }

    val periodNames = listOf(
        "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12"
    )
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "空闲教室",
                subtitle = term.label,
                onBack = onBack
            )
        }
    ) { pad ->
        LazyColumn(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(18.dp)) {
                    Text("查询条件", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))

                    // 周次
                    Text("周次（可多选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (1..settings.totalWeeks.coerceAtLeast(1)).forEach { w ->
                            val sel = w in selectedWeeks
                            SmallToggle(
                                label = "$w",
                                selected = sel,
                                isToday = w == todayWeek,
                                onClick = {
                                    selectedWeeks = if (sel) selectedWeeks - w else selectedWeeks + w
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("星期", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        (1..7).forEach { d ->
                            SmallToggle(
                                label = dayNames[d - 1],
                                selected = dayOfWeek == d,
                                isToday = d == Weeks.todayIndex(),
                                compact = true,
                                onClick = { dayOfWeek = d }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("节次（可多选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        periodNames.forEachIndexed { idx, label ->
                            val p = idx + 1
                            val sel = p in selectedPeriods
                            SmallToggle(
                                label = label,
                                selected = sel,
                                isToday = false,
                                onClick = {
                                    selectedPeriods = if (sel) selectedPeriods - p else selectedPeriods + p
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassTextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            label = "场地名称 / 编号",
                            modifier = Modifier.weight(1f)
                        )
                        GlassTextField(
                            value = minSeats,
                            onValueChange = { minSeats = it.filter { c -> c.isDigit() } },
                            label = "最少座位",
                            modifier = Modifier.width(110.dp),
                            keyboardType = KeyboardType.Number
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(
                            text = if (loading) "查询中…" else "直接查询",
                            onClick = { request(false) },
                            primary = true,
                            enabled = !loading,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "网页模式",
                            onClick = { request(true) },
                            enabled = !loading,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(
                            text = "重置条件",
                            onClick = {
                                selectedWeeks = setOf(if (todayWeek > 0) todayWeek else 1)
                                selectedPeriods = setOf(1, 2)
                                dayOfWeek = if (Weeks.todayIndex() in 1..7) Weeks.todayIndex() else 1
                                keyword = ""
                                minSeats = ""
                                onReset()
                            },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "课表空闲不代表场地开放，使用前请确认现场安排。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (loading) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = LiquidColors.Teal
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("查询中…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (status.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) LiquidColors.Mint else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (available != null) {
                item {
                    val query = available.query
                    Text(
                        "第 ${query.weeks.sorted().joinToString(",")} 周 · 周${dayNames[query.dayOfWeek - 1]} · 第 ${query.periods.sorted().joinToString(",")} 节",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("全部场地 ${available.active.size}", !teachingOnly, { teachingOnly = false })
                        GlassChip("教室类 ${available.teaching.size}", teachingOnly, { teachingOnly = true })
                    }
                    if (available.retiredCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "已隐藏 ${available.retiredCount} 条标记为「废除」的记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (results.isEmpty()) {
                        Text("已加载的场地中暂无匹配结果", style = MaterialTheme.typography.bodySmall)
                    }
                    if (available.more) {
                        Spacer(Modifier.height(10.dp))
                        MoreRooms(available, onMore)
                    }
                }
                items(results, key = { it.id }) { room -> ClassroomCard(room) }
                if (available.more && results.isNotEmpty()) item { MoreRooms(available, onMore) }
            } else if (state == ClassroomState.Ready) {
                item {
                    GlassCard(contentPadding = PaddingValues(18.dp)) {
                        Text("还没有结果", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "选好周次、星期、节次后点「直接查询」。若教务菜单状态未激活，系统会自动在后台完成加载，无需手动切换页面。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallToggle(
    label: String,
    selected: Boolean,
    isToday: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(
                when {
                    selected -> Brush.linearGradient(listOf(LiquidColors.Blue, LiquidColors.Indigo))
                    isToday -> Brush.linearGradient(
                        listOf(
                            LiquidColors.Blue.copy(alpha = 0.22f),
                            LiquidColors.Blue.copy(alpha = 0.10f)
                        )
                    )
                    else -> Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.52f), Color.White.copy(alpha = 0.26f))
                    )
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White
            else if (isToday) LiquidColors.Blue
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MoreRooms(result: ClassroomState.Available, onMore: () -> Unit) {
    if (result.nextFailed) {
        Text(
            "后续结果未能加载，已保留前面的场地。如有变动请重新查询。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    GlassButton(
        text = when {
            result.loadingNext -> "正在加载…"
            result.nextFailed -> "重试下一页"
            else -> "加载下一页"
        },
        modifier = Modifier.fillMaxWidth(),
        onClick = onMore,
        enabled = !result.loadingNext
    )
}

@Composable
private fun ClassroomCard(room: Classroom) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                LiquidColors.Teal.copy(alpha = 0.9f),
                                LiquidColors.Blue.copy(alpha = 0.7f)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    room.name.takeLast(2),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    room.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOf(
                        room.building,
                        room.category,
                        room.campus,
                        if (room.code.isNotBlank()) "编号 ${room.code}" else ""
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (room.seats > 0) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${room.seats}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text("座位", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
