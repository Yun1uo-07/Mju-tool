package com.mju.campus.ui.shower

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CardMembership
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.shower.Money
import com.mju.campus.data.shower.ShowerBillKind
import com.mju.campus.data.shower.ShowerBillRecord
import com.mju.campus.data.shower.ShowerController
import com.mju.campus.data.shower.ShowerResult
import com.mju.campus.data.shower.describe
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.LiquidColors
import kotlinx.coroutines.launch
import java.time.YearMonth

private enum class BillFilter(val label: String) {
    ALL("全部"),
    CONSUME("消费"),
    RECHARGE("充值"),
    OTHER("退款/其他")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShowerBillsSheet(
    controller: ShowerController,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val currentMonth = remember { YearMonth.now() }
    val earliestMonth = remember { currentMonth.minusMonths(11) }

    var selectedMonth by remember { mutableStateOf(currentMonth) }
    var selectedFilter by remember { mutableStateOf(BillFilter.ALL) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var records by remember { mutableStateOf<List<ShowerBillRecord>>(emptyList()) }
    var expandedId by remember { mutableStateOf<String?>(null) }

    fun load(month: YearMonth) {
        loading = true
        errorMsg = null
        scope.launch {
            when (val res = controller.loadMonthlyBills(month)) {
                is ShowerResult.Ok -> {
                    records = res.value
                    loading = false
                }
                is ShowerResult.SessionExpired -> {
                    loading = false
                    onDismiss()
                }
                else -> {
                    errorMsg = res.describe()
                    loading = false
                }
            }
        }
    }

    LaunchedEffect(selectedMonth) {
        load(selectedMonth)
    }

    val filtered = remember(records, selectedFilter) {
        when (selectedFilter) {
            BillFilter.ALL -> records
            BillFilter.CONSUME -> records.filter { it.kind == ShowerBillKind.CONSUME }
            BillFilter.RECHARGE -> records.filter { it.kind == ShowerBillKind.RECHARGE }
            BillFilter.OTHER -> records.filter {
                it.kind == ShowerBillKind.REFUND ||
                    it.kind == ShowerBillKind.MONTH_CARD ||
                    it.kind == ShowerBillKind.LAUNDRY
            }
        }
    }

    val totalConsumeLi = remember(records) {
        records.filter { !it.kind.isIncome }.sumOf { it.amount.milli }
    }
    val totalRechargeLi = remember(records) {
        records.filter { it.kind == ShowerBillKind.RECHARGE }.sumOf { it.amount.milli }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ReceiptLong,
                        contentDescription = null,
                        tint = LiquidColors.Blue,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        "洗浴账单与充值记录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (!loading) load(selectedMonth) }) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = "刷新账单",
                            tint = LiquidColors.Blue
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 月份切换 + 汇总卡
            GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = { if (selectedMonth > earliestMonth) selectedMonth = selectedMonth.minusMonths(1) },
                        enabled = selectedMonth > earliestMonth
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "上个月")
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${selectedMonth.year} 年 ${selectedMonth.monthValue} 月",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "共 ${records.size} 笔流水",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { if (selectedMonth < currentMonth) selectedMonth = selectedMonth.plusMonths(1) },
                        enabled = selectedMonth < currentMonth
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "下个月")
                    }
                }

                Spacer(Modifier.height(8.dp))
                GlassDivider()
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "本月消费支出",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "-${Money.fromLi(totalConsumeLi).withSymbol()}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "本月累计充值",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "+${Money.fromLi(totalRechargeLi).withSymbol()}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = LiquidColors.Mint
                        )
                    }
                }
            }

            // 分类筛选胶囊
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(BillFilter.entries) { filter ->
                    val count = when (filter) {
                        BillFilter.ALL -> records.size
                        BillFilter.CONSUME -> records.count { it.kind == ShowerBillKind.CONSUME }
                        BillFilter.RECHARGE -> records.count { it.kind == ShowerBillKind.RECHARGE }
                        BillFilter.OTHER -> records.count {
                            it.kind == ShowerBillKind.REFUND ||
                                it.kind == ShowerBillKind.MONTH_CARD ||
                                it.kind == ShowerBillKind.LAUNDRY
                        }
                    }
                    GlassChip(
                        label = if (count > 0) "${filter.label} ($count)" else filter.label,
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter }
                    )
                }
            }

            // 列表正文
            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                                color = LiquidColors.Blue
                            )
                            Text(
                                "正在拉取 ${selectedMonth.monthValue} 月账单…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                !errorMsg.isNullOrBlank() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                errorMsg!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LiquidColors.Red
                            )
                            GlassChip(label = "点击重试", selected = true, onClick = { load(selectedMonth) })
                        }
                    }
                }
                filtered.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${selectedMonth.year}年${selectedMonth.monthValue}月暂无${if (selectedFilter == BillFilter.ALL) "" else selectedFilter.label}账单",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(filtered, key = { it.id }) { item ->
                            ShowerBillRowCard(
                                record = item,
                                expanded = expandedId == item.id,
                                onToggle = {
                                    expandedId = if (expandedId == item.id) null else item.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowerBillRowCard(
    record: ShowerBillRecord,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val accent = when (record.kind) {
        ShowerBillKind.CONSUME -> LiquidColors.Blue
        ShowerBillKind.RECHARGE -> LiquidColors.Mint
        ShowerBillKind.REFUND -> LiquidColors.Orange
        ShowerBillKind.MONTH_CARD -> LiquidColors.Indigo
        ShowerBillKind.LAUNDRY -> LiquidColors.Teal
    }
    val icon = when (record.kind) {
        ShowerBillKind.CONSUME -> Icons.Outlined.Shower
        ShowerBillKind.RECHARGE -> Icons.Outlined.AccountBalanceWallet
        ShowerBillKind.REFUND -> Icons.Outlined.Replay
        ShowerBillKind.MONTH_CARD -> Icons.Outlined.CardMembership
        ShowerBillKind.LAUNDRY -> Icons.Outlined.LocalLaundryService
    }

    GlassCard(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        record.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        record.kind.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        if (record.timeText.isNotBlank()) append(record.timeText)
                        if (record.subtitle.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(record.subtitle)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) 3 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    record.signedAmountText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (record.kind.isIncome) LiquidColors.Mint else MaterialTheme.colorScheme.onSurface
                )
                if (!record.statusText.isNullOrBlank()) {
                    Text(
                        record.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (record.statusText == "待结算") LiquidColors.Orange
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            GlassDivider()
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!record.orderNo.isNullOrBlank()) {
                    DetailLine("订单编号", record.orderNo)
                }
                if (!record.orderId.isNullOrBlank() && record.orderId != record.orderNo) {
                    DetailLine("账单序号", record.orderId)
                }
                if (record.preDeduct != null && record.preDeduct.isPositive()) {
                    DetailLine("预扣金额", record.preDeduct.withSymbol())
                }
                if (record.givenAmount.isPositive()) {
                    DetailLine("赠送金额", "+${record.givenAmount.withSymbol()}")
                }
                if (record.timeText.isNotBlank()) {
                    DetailLine("交易时间", record.timeText)
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
