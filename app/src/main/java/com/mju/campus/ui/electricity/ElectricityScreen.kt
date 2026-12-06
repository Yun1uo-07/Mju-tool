package com.mju.campus.ui.electricity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.whq.WhqDayUsage
import com.mju.campus.data.whq.WhqQueryState
import com.mju.campus.data.whq.WhqRoom
import com.mju.campus.data.whq.WhqRoomCatalog
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassStat
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** 官方微信充值页：查询接口免登录直连，缴费仍跳转到微信官方页完成，App 不经手资金。 */
private const val RECHARGE_URL =
    "https://www.weihouqin.cn/agent/app/index.php?i=191&c=entry&eid=279&t=289&mh_skipLoading=1"

private val PRESET_THRESHOLDS = listOf(10.0, 20.0, 30.0, 50.0)

@Composable
fun ElectricityScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val config by vm.whqConfig.collectAsState()
    val query by vm.whqQuery.collectAsState()
    val days by vm.whqDays.collectAsState()

    var showRoomPicker by remember { mutableStateOf(false) }
    var showThresholdDialog by remember { mutableStateOf(false) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 拒绝也不阻塞保存；系统会静默丢弃通知 */ }

    LaunchedEffect(Unit) { vm.refreshWhqBalance() }

    val liveReading = (query as? WhqQueryState.Success)?.reading
    val displayBalance = liveReading?.balance ?: config.lastBalance
    val displayCheckedAt = liveReading?.checkedAt ?: config.lastCheck
    val isCachedOnly = liveReading == null && config.lastBalance != null

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "宿舍电费",
                subtitle = if (config.dailyCheck) "每天 08:00 自动检查 · 低于 ${formatNumber(config.threshold)} 度提醒"
                else "免登录直连查询 · 低电量提醒",
                onBack = onBack
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---------------- 1. 宿舍 + 电量主卡片 ----------------
            GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.Blue.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Home,
                            contentDescription = null,
                            tint = LiquidColors.Blue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            config.roomLabel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (config.hasRoom) config.roomPath else "内置全校 5614 间宿舍 · 选好即查",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassChip(
                        label = if (config.hasRoom) "更换" else "选宿舍",
                        selected = !config.hasRoom,
                        onClick = { showRoomPicker = true }
                    )
                }

                Spacer(Modifier.height(18.dp))

                when (query) {
                    is WhqQueryState.Loading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(
                            Modifier.size(22.dp),
                            strokeWidth = 2.4.dp,
                            color = LiquidColors.Blue
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("正在获取最新电量…", style = MaterialTheme.typography.bodyMedium)
                    }

                    else -> {
                        if (displayBalance != null) {
                            val isLow = displayBalance < config.threshold
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Text(
                                    formatBalance(displayBalance),
                                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp),
                                    color = if (isLow) LiquidColors.Red else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "度",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                Spacer(Modifier.weight(1f))
                                StatusPill(
                                    text = if (isLow) "电量偏低" else "电量充足",
                                    color = if (isLow) LiquidColors.Red else LiquidColors.Mint
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                buildString {
                                    append(if (isCachedOnly) "上次缓存" else "更新于")
                                    append(" ")
                                    append(formatTime(displayCheckedAt))
                                    append(" · 低于 ")
                                    append(formatNumber(config.threshold))
                                    append(" 度提醒")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                "— — 度",
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (!config.hasRoom) "先选定你所在的宿舍房间，选完自动查询"
                                else "点击下方按钮获取实时电量",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (query is WhqQueryState.Error) {
                    val err = (query as WhqQueryState.Error).message
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.Red.copy(alpha = 0.12f))
                            .border(0.8.dp, LiquidColors.Red.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            err,
                            style = MaterialTheme.typography.bodySmall,
                            color = LiquidColors.Red
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (!config.hasRoom) {
                    GlassButton(
                        text = "选择宿舍房间",
                        onClick = { showRoomPicker = true },
                        primary = true,
                        icon = Icons.Outlined.Home,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    GlassButton(
                        text = if (query is WhqQueryState.Loading) "查询中…" else "立即刷新电量",
                        onClick = { vm.refreshWhqBalance() },
                        primary = true,
                        enabled = query !is WhqQueryState.Loading,
                        icon = Icons.Outlined.Refresh,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ---------------- 2. 近 30 天用量趋势 ----------------
            if (days.isNotEmpty()) {
                UsageTrendCard(days = days, balance = displayBalance)
            }

            // ---------------- 3. 低电量提醒 ----------------
            GlassCard(contentPadding = PaddingValues(18.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = LiquidColors.Orange,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("每天 08:00 自动检查", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "电量低于设定阈值时发通知，平时静默不打扰",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = config.dailyCheck,
                        onCheckedChange = { on ->
                            if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            }
                            vm.saveWhqSettings(config.threshold, on)
                            Toast.makeText(
                                context,
                                if (on) "已开启每天 08:00 自动检查" else "已关闭自动检查",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                GlassDivider(alpha = 0.22f)
                Spacer(Modifier.height(12.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("低电量提醒阈值", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "低于 ${formatNumber(config.threshold)} 度",
                        style = MaterialTheme.typography.labelMedium,
                        color = LiquidColors.Blue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PRESET_THRESHOLDS.forEach { preset ->
                        GlassChip(
                            label = "${formatNumber(preset)} 度",
                            selected = config.threshold == preset,
                            onClick = {
                                vm.saveWhqSettings(preset, config.dailyCheck)
                                Toast.makeText(context, "阈值已设为 ${formatNumber(preset)} 度", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                    GlassChip(
                        label = if (config.threshold in PRESET_THRESHOLDS) "自定义"
                        else "${formatNumber(config.threshold)} 度 · 改",
                        selected = config.threshold !in PRESET_THRESHOLDS,
                        onClick = { showThresholdDialog = true }
                    )
                }
            }

            // ---------------- 4. 快捷充值 ----------------
            GlassCard(contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Wallet,
                        contentDescription = null,
                        tint = LiquidColors.Mint,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("微信充值", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "支付需在微信客户端内完成，App 不经手资金。可一键把官方页发到微信缴费。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "分享到微信",
                        onClick = { shareToWeChat(context, RECHARGE_URL) },
                        icon = Icons.Outlined.Share,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "复制链接",
                        onClick = { copyLink(context, RECHARGE_URL) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                "电费数据由闽江大学智慧后勤提供，免登录实时查询，更新频率以学校为准。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }

    if (showRoomPicker) {
        RoomPickerDialog(
            initialArea = config.areaName,
            onSelect = { room ->
                vm.saveWhqRoom(room)
                showRoomPicker = false
            },
            onDismiss = { showRoomPicker = false }
        )
    }

    if (showThresholdDialog) {
        ThresholdDialog(
            current = config.threshold,
            onSave = { value ->
                vm.saveWhqSettings(value, config.dailyCheck)
                showThresholdDialog = false
                Toast.makeText(context, "阈值已设为 ${formatNumber(value)} 度", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showThresholdDialog = false }
        )
    }
}

@Composable
private fun UsageTrendCard(days: List<WhqDayUsage>, balance: Double?) {
    val chronological = remember(days) {
        days.sortedBy { it.date }.takeLast(14)
    }
    val recent7Avg = remember(days) {
        val last7 = days.sortedBy { it.date }.takeLast(7)
        if (last7.isEmpty()) 0.0 else last7.sumOf { it.kwh } / last7.size
    }
    val total30 = remember(days) { days.sumOf { it.kwh } }
    val estimatedDays = remember(balance, recent7Avg) {
        if (balance != null && balance > 0 && recent7Avg > 0.05) (balance / recent7Avg).roundToInt() else null
    }
    val maxKwh = remember(chronological) {
        (chronological.maxOfOrNull { it.kwh } ?: 1.0).coerceAtLeast(0.5)
    }

    GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Bolt,
                contentDescription = null,
                tint = LiquidColors.Teal,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("近期用电趋势", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Text(
                "近 ${chronological.size} 天",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            GlassStat("近7天日均", "${"%.2f".format(recent7Avg)} 度")
            GlassStat(
                "预计可用",
                estimatedDays?.let { "约 $it 天" } ?: "—",
                valueColor = if (estimatedDays != null && estimatedDays <= 3) LiquidColors.Red else MaterialTheme.colorScheme.onSurface
            )
            GlassStat("近${days.size}天总计", "${"%.1f".format(total30)} 度")
        }
        Spacer(Modifier.height(14.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
        ) {
            val count = chronological.size.coerceAtLeast(1)
            val gap = 6.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(4.dp.toPx())
            val barBrush = Brush.verticalGradient(listOf(LiquidColors.Blue, LiquidColors.Teal))
            chronological.forEachIndexed { index, item ->
                val ratio = (item.kwh / maxKwh).toFloat().coerceIn(0.06f, 1f)
                val barHeight = size.height * ratio
                val x = index * (barWidth + gap)
                val y = size.height - barHeight
                drawRoundRect(
                    brush = barBrush,
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                chronological.firstOrNull()?.date.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "峰值 ${"%.2f".format(maxKwh)} 度/天",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                chronological.lastOrNull()?.date.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.32f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun RoomPickerDialog(
    initialArea: String,
    onSelect: (WhqRoom) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var keyword by remember { mutableStateOf("") }
    var selectedArea by remember { mutableStateOf(initialArea) }
    var selectedBuilding by remember { mutableStateOf("") }
    var selectedFloor by remember { mutableStateOf<Int?>(null) }
    var areas by remember { mutableStateOf<List<String>>(emptyList()) }
    var buildings by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<List<WhqRoom>>(emptyList()) }

    LaunchedEffect(Unit) {
        areas = withContext(Dispatchers.IO) { WhqRoomCatalog.areas(context) }
    }

    LaunchedEffect(selectedArea) {
        buildings = if (selectedArea.isBlank()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { WhqRoomCatalog.buildings(context, selectedArea) }
        }
        if (selectedBuilding !in buildings) selectedBuilding = ""
    }

    LaunchedEffect(keyword, selectedArea, selectedBuilding) {
        results = withContext(Dispatchers.IO) {
            WhqRoomCatalog.search(
                context = context,
                query = keyword,
                areaName = selectedArea,
                buildingName = selectedBuilding
            )
        }
        selectedFloor = null
    }

    val floors = remember(results, selectedBuilding) {
        if (selectedBuilding.isBlank()) {
            emptyList()
        } else {
            results.mapNotNull { WhqRoomCatalog.floorOf(it.roomName) }
                .filter { it > 0 }
                .distinct()
                .sorted()
        }
    }
    val shown = remember(results, selectedFloor) {
        val floor = selectedFloor
        if (floor == null) results
        else results.filter { WhqRoomCatalog.floorOf(it.roomName) == floor }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择宿舍房间") },
        text = {
            Column {
                GlassTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = "搜房号或楼栋，如 1区1 101 / 一区一 101",
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GlassChip(
                        label = "全部",
                        selected = selectedArea.isBlank(),
                        onClick = { selectedArea = ""; selectedBuilding = "" }
                    )
                    areas.forEach { area ->
                        GlassChip(
                            label = area,
                            selected = selectedArea == area,
                            onClick = {
                                selectedArea = if (selectedArea == area) "" else area
                                selectedBuilding = ""
                            }
                        )
                    }
                }
                if (buildings.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GlassChip(
                            label = "全部楼栋",
                            selected = selectedBuilding.isBlank(),
                            accent = LiquidColors.Teal,
                            onClick = { selectedBuilding = "" }
                        )
                        buildings.forEach { b ->
                            GlassChip(
                                label = b,
                                selected = selectedBuilding == b,
                                accent = LiquidColors.Teal,
                                onClick = {
                                    selectedBuilding = if (selectedBuilding == b) "" else b
                                }
                            )
                        }
                    }
                }
                if (selectedBuilding.isNotBlank() && floors.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GlassChip(
                            label = "全部楼层",
                            selected = selectedFloor == null,
                            accent = LiquidColors.Teal,
                            onClick = { selectedFloor = null }
                        )
                        floors.forEach { floor ->
                            GlassChip(
                                label = "${floor}楼",
                                selected = selectedFloor == floor,
                                accent = LiquidColors.Teal,
                                onClick = { selectedFloor = if (selectedFloor == floor) null else floor }
                            )
                        }
                    }
                    Text(
                        "共 ${results.size} 间 / ${floors.size} 层",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) {
                    Text(
                        "没有匹配的房间，试试清空筛选或直接输入房号（如 101）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(
                            items = shown,
                            key = { "${it.areaId}-${it.buildingId}-${it.roomId}" }
                        ) { room ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(room) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(room.label, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        room.areaName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    "选择",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LiquidColors.Blue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            GlassDivider(alpha = 0.18f)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun ThresholdDialog(
    current: Double,
    onSave: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf(formatNumber(current)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义提醒阈值") },
        text = {
            Column {
                Text(
                    "每天 08:00 检查电量，低于该度数时发送提醒通知。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                GlassTextField(
                    value = input,
                    onValueChange = { input = it.filter { c -> c.isDigit() || c == '.' } },
                    label = "度数（例如 15 或 25.5）",
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val v = input.toDoubleOrNull()
                    if (v != null && v >= 1.0) onSave(v)
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun formatNumber(value: Double): String =
    if (value == value.toLong().toDouble()) "%.0f".format(value) else "%.2f".format(value)

private fun formatBalance(value: Double): String =
    String.format(Locale.CHINA, "%.2f", value)

private fun formatTime(millis: Long): String {
    if (millis <= 0L) return "尚未查询"
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

private fun shareToWeChat(context: android.content.Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching {
        context.startActivity(Intent.createChooser(send, "分享到微信"))
    }.onFailure {
        Toast.makeText(context, "没有找到可分享的应用", Toast.LENGTH_SHORT).show()
    }
}

private fun copyLink(context: android.content.Context, url: String) {
    val manager = context.getSystemService(ClipboardManager::class.java)
    manager?.setPrimaryClip(ClipData.newPlainText("电费充值链接", url))
    Toast.makeText(context, "链接已复制，可在微信里打开", Toast.LENGTH_SHORT).show()
}
