package com.mju.campus.ui.reserve

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.reserve.ReserveRecord
import com.mju.campus.data.reserve.ReserveController
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 独立全屏「预约记录」页（1:1 复刻官方 `/pages/seat/recordAppointment` 并增强体验）：
 * - 默认加载近 7 天，支持顺序选择开始日期 -> 结束日期（自动交换倒序）
 * - 提供「近 7 天 / 近 30 天 / 含未来 7 天」快捷区间与「全部 / 座位 / 空间申请」筛选
 * - 完整展示场馆-房间、使用时间、其他组员、审核状态与拒绝理由，并支持一键添加手机日历提醒
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReserveRecordsScreen(
    reserveController: ReserveController,
    onBack: () -> Unit
) {
    val controller = reserveController
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    val fmt = remember { DateTimeFormatter.ISO_LOCAL_DATE }
    val today = remember { LocalDate.now() }

    val beginText = state.historyBeginDate.ifBlank { today.minusDays(7).format(fmt) }
    val endText = state.historyEndDate.ifBlank { today.format(fmt) }

    // 0=全部，1=座位预约，2=研讨/特色空间
    var typeFilter by rememberSaveable { mutableIntStateOf(0) }
    // 日期选择弹窗：null 关闭 / "begin_seq" 顺序选开始后自动弹结束 / "begin" / "end"
    var pickerMode by remember { mutableStateOf<String?>(null) }
    var pendingSeqBegin by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        controller.loadHistoryRecords(beginText, endText)
    }

    val filteredRecords = remember(state.historyRecords, typeFilter) {
        when (typeFilter) {
            1 -> state.historyRecords.filter { !it.isMeetingType }
            2 -> state.historyRecords.filter { it.isMeetingType }
            else -> state.historyRecords
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = "预约记录",
            subtitle = "$beginText ~ $endText",
            onBack = onBack,
            trailing = {
                GlassIconButton(onClick = { controller.loadHistoryRecords(beginText, endText) }) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = "刷新",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 日期范围选择卡（与 H5 顺序点选开始 -> 结束一致，同时支持单点修改）
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Outlined.DateRange,
                                contentDescription = null,
                                tint = LiquidColors.Blue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "按日期范围查询",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        GlassTextButton(
                            text = "自选起止日期 ›",
                            color = LiquidColors.Blue,
                            onClick = {
                                pendingSeqBegin = null
                                pickerMode = "begin_seq"
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DateRangeBox(
                            label = "开始日期",
                            value = beginText,
                            onClick = { pickerMode = "begin" },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "~",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        DateRangeBox(
                            label = "结束日期",
                            value = endText,
                            onClick = { pickerMode = "end" },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // 快捷范围胶囊
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val range7Begin = today.minusDays(7).format(fmt)
                        val range30Begin = today.minusDays(30).format(fmt)
                        val todayStr = today.format(fmt)
                        val future7End = today.plusDays(7).format(fmt)

                        GlassChip(
                            label = "近 7 天",
                            selected = beginText == range7Begin && endText == todayStr,
                            accent = LiquidColors.Blue,
                            onClick = { controller.loadHistoryRecords(range7Begin, todayStr) }
                        )
                        GlassChip(
                            label = "近 30 天",
                            selected = beginText == range30Begin && endText == todayStr,
                            accent = LiquidColors.Teal,
                            onClick = { controller.loadHistoryRecords(range30Begin, todayStr) }
                        )
                        GlassChip(
                            label = "近 7 天 + 未来 7 天",
                            selected = beginText == range7Begin && endText == future7End,
                            accent = LiquidColors.Indigo,
                            onClick = { controller.loadHistoryRecords(range7Begin, future7End) }
                        )
                    }
                }
            }

            // 类型筛选胶囊
            val seatCount = remember(state.historyRecords) { state.historyRecords.count { !it.isMeetingType } }
            val roomCount = remember(state.historyRecords) { state.historyRecords.count { it.isMeetingType } }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(
                    label = "全部 (${state.historyRecords.size})",
                    selected = typeFilter == 0,
                    onClick = { typeFilter = 0 },
                    modifier = Modifier.weight(1f)
                )
                GlassChip(
                    label = "座位 ($seatCount)",
                    selected = typeFilter == 1,
                    accent = LiquidColors.Teal,
                    onClick = { typeFilter = 1 },
                    modifier = Modifier.weight(1f)
                )
                GlassChip(
                    label = "研讨/特色 ($roomCount)",
                    selected = typeFilter == 2,
                    accent = LiquidColors.Indigo,
                    onClick = { typeFilter = 2 },
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.historyLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            "正在查询预约记录…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (!state.historyError.isNullOrBlank()) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    tint = LiquidColors.Red,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.WarningAmber, null, tint = LiquidColors.Red, modifier = Modifier.size(20.dp))
                            Text(
                                state.historyError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = LiquidColors.Red
                            )
                        }
                        GlassButton(
                            text = "重新查询",
                            primary = true,
                            onClick = { controller.loadHistoryRecords(beginText, endText) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else if (filteredRecords.isEmpty()) {
                GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(22.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Outlined.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            "暂无预约记录",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "当前查询范围：$beginText ~ $endText，可扩大范围或包含未来 7 天查看已提交的研讨间申请。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassTextButton(
                                text = "查近 30 天",
                                color = LiquidColors.Blue,
                                onClick = {
                                    controller.loadHistoryRecords(
                                        today.minusDays(30).format(fmt),
                                        today.format(fmt)
                                    )
                                }
                            )
                            GlassTextButton(
                                text = "含未来 7 天",
                                color = LiquidColors.Indigo,
                                onClick = {
                                    controller.loadHistoryRecords(
                                        today.minusDays(7).format(fmt),
                                        today.plusDays(7).format(fmt)
                                    )
                                }
                            )
                        }
                    }
                }
            } else {
                GlassSectionLabel("共 ${filteredRecords.size} 条预约记录")
                filteredRecords.forEach { rec ->
                    ReserveRecordItemCard(
                        record = rec,
                        onAddCalendar = { launchReserveCalendarReminder(context, rec) },
                        onCancel = if (rec.canCancel) {
                            { controller.cancelRecord(rec) }
                        } else null
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    // Material3 DatePickerDialog（支持顺序选开始->结束，或单项修改）
    pickerMode?.let { mode ->
        val isPickingEnd = mode == "end" || mode == "end_seq"
        val initialIso = when (mode) {
            "end", "end_seq" -> endText
            else -> beginText
        }
        val initialMillis = remember(initialIso) {
            runCatching {
                LocalDate.parse(initialIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrElse { System.currentTimeMillis() }
        }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = {
                pickerMode = null
                pendingSeqBegin = null
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ms = pickerState.selectedDateMillis
                        if (ms != null) {
                            val chosen = Instant.ofEpochMilli(ms)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .format(fmt)
                            when (mode) {
                                "begin_seq" -> {
                                    pendingSeqBegin = chosen
                                    pickerMode = "end_seq"
                                }
                                "end_seq" -> {
                                    val b = pendingSeqBegin ?: beginText
                                    pickerMode = null
                                    pendingSeqBegin = null
                                    controller.loadHistoryRecords(b, chosen)
                                }
                                "begin" -> {
                                    pickerMode = null
                                    controller.loadHistoryRecords(chosen, endText)
                                }
                                "end" -> {
                                    pickerMode = null
                                    controller.loadHistoryRecords(beginText, chosen)
                                }
                            }
                        } else {
                            pickerMode = null
                        }
                    }
                ) {
                    Text(if (mode == "begin_seq") "下一步：选结束日期" else "确定")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pickerMode = null
                        pendingSeqBegin = null
                    }
                ) {
                    Text("取消")
                }
            }
        ) {
            DatePicker(
                state = pickerState,
                title = {
                    Text(
                        text = if (isPickingEnd) "选择结束日期" else "选择开始日期",
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        }
    }
}

@Composable
private fun DateRangeBox(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ReserveRecordItemCard(
    record: ReserveRecord,
    onAddCalendar: () -> Unit,
    onCancel: (() -> Unit)?
) {
    val statusColor = when {
        record.reviewStatus == "2" -> LiquidColors.Red
        record.reviewStatus == "0" -> LiquidColors.Orange
        record.reviewStatus == "1" -> LiquidColors.Mint
        record.usingStatus == 0 -> LiquidColors.Blue
        record.usingStatus == 1 -> LiquidColors.Mint
        record.usingStatus == 3 -> LiquidColors.Orange
        record.usingStatus == 4 -> LiquidColors.Red
        else -> LiquidColors.Indigo
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        tint = if (record.reviewStatus == "2") LiquidColors.Red else statusColor,
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = record.statusLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                }
            }

            val datePart = record.firstReserveTime.take(10).takeIf { it.length == 10 && it[4] == '-' }.orEmpty()
            val timeDesc = buildString {
                if (datePart.isNotBlank()) append("$datePart  ")
                append(
                    record.reservePeriod.ifBlank {
                        listOf(record.firstReserveTime, record.endReserveTime)
                            .filter { it.isNotBlank() }
                            .joinToString(" ~ ")
                    }
                )
            }.ifBlank { "未返回时间" }
            Text(
                text = "使用时间：$timeDesc",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (record.otherAttendNames.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Outlined.Groups,
                        contentDescription = null,
                        tint = LiquidColors.Indigo,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "其他组员：${record.otherAttendNames}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (record.reviewStatus == "2" && record.failureReason.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LiquidColors.Red.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "拒绝理由：${record.failureReason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LiquidColors.Red,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (record.reviewStatus != "2") {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onAddCalendar)
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.CalendarMonth,
                            contentDescription = null,
                            tint = LiquidColors.Blue,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            "加日历提醒",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = LiquidColors.Blue
                        )
                    }
                }
                if (onCancel != null) {
                    GlassTextButton(
                        text = if (record.isMeetingType) "取消申请" else "取消预约",
                        color = LiquidColors.Red,
                        onClick = onCancel
                    )
                }
            }
        }
    }
}

/**
 * 一键拉起系统日历写入预约签到提醒（零额外日历权限、适配全机型/MIUI 12.5 零后台耗电）。
 */
fun launchReserveCalendarReminder(context: Context, record: ReserveRecord) {
    val dateStr = record.firstReserveTime.take(10).takeIf { it.length == 10 && it[4] == '-' }
        ?: LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
    val periodStr = record.reservePeriod.ifBlank {
        val s = record.firstReserveTime.substringAfter(' ', "").take(5)
        val e = record.endReserveTime.substringAfter(' ', "").take(5)
        if (s.isNotBlank() && e.isNotBlank()) "$s~$e" else ""
    }
    val desc = buildString {
        append("图书馆预约 · ${record.statusLabel}")
        if (record.requireSignInTime.isNotBlank()) append("\n最迟签到：${record.requireSignInTime}")
        if (record.otherAttendNames.isNotBlank()) append("\n其他组员：${record.otherAttendNames}")
    }
    launchReserveCalendarReminder(
        context = context,
        title = "图书馆：${record.displayTitle}",
        location = record.displayTitle,
        dateStr = dateStr,
        periodStr = periodStr,
        description = desc
    )
}

fun launchReserveCalendarReminder(
    context: Context,
    title: String,
    location: String,
    dateStr: String,
    periodStr: String,
    description: String
) {
    val zone = ZoneId.systemDefault()
    val date = runCatching { LocalDate.parse(dateStr) }.getOrElse { LocalDate.now() }
    val segments = periodStr.split(",").map { it.trim() }.filter { it.contains("~") }
    val startText = segments.firstOrNull()?.substringBefore("~")?.trim().orEmpty()
    val endText = segments.lastOrNull()?.substringAfter("~")?.trim().orEmpty()

    val startTime = runCatching { LocalTime.parse(startText) }.getOrElse { LocalTime.of(9, 0) }
    val endTime = runCatching { LocalTime.parse(endText) }.getOrElse { startTime.plusHours(2) }
    val beginMs = LocalDateTime.of(date, startTime).atZone(zone).toInstant().toEpochMilli()
    val endMs = LocalDateTime.of(date, endTime).atZone(zone).toInstant().toEpochMilli().coerceAtLeast(beginMs + 30 * 60_000L)

    val intent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
        putExtra(CalendarContract.Events.TITLE, title)
        putExtra(CalendarContract.Events.EVENT_LOCATION, location)
        putExtra(CalendarContract.Events.DESCRIPTION, description)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "未找到可用的系统日历应用", Toast.LENGTH_SHORT).show()
    }
}
