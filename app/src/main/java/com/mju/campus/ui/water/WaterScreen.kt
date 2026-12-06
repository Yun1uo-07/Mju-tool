package com.mju.campus.ui.water

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.water.WaterClient
import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterSource
import com.mju.campus.data.water.WaterUser
import com.mju.campus.data.water.WaterWalletLog
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val LOG_FILTERS = listOf(
    null to "全部",
    2 to "消费",
    1 to "充值",
    3 to "转账",
    4 to "退款"
)

/**
 * 亚都直饮水个人账号查询页。
 *
 * 功能：
 *  1. 绑定本人直饮水账号（手机号 / 用户 ID / 姓名检索，多候选时可点选确认），下次打开自动刷新；
 *  2. 展示总余额、本金、赠送金额、实体水卡类型与脱机水卡钱包/待圈存状态；
 *  3. 展示近期消费、充值、洗浴、洗衣与退款流水，支持分类筛选与分页加载；
 *  4. 个人资料缺失时提供一键点选补齐；充值跳转到官方微信页完成，不经手资金。
 */
@Composable
fun WaterScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val waterConfig by vm.waterConfig.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<WaterUser>>(emptyList()) }
    var result by remember { mutableStateOf<WaterUser?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var diagnostics by remember { mutableStateOf<List<String>>(emptyList()) }

    // 流水状态
    var logFilter by remember { mutableStateOf<Int?>(null) }
    var logs by remember { mutableStateOf<List<WaterWalletLog>>(emptyList()) }
    var logPage by remember { mutableIntStateOf(1) }
    var logTotalPage by remember { mutableIntStateOf(0) }
    var logTotal by remember { mutableIntStateOf(0) }
    var logsLoading by remember { mutableStateOf(false) }

    var showProfileEdit by remember { mutableStateOf(false) }

    fun loadLogs(uid: Int, filter: Int?, page: Int, append: Boolean) {
        if (uid <= 0) {
            logs = emptyList()
            logTotal = 0
            logTotalPage = 0
            return
        }
        scope.launch {
            logsLoading = true
            try {
                val res = withContext(Dispatchers.IO) {
                    WaterClient.queryWalletLogs(uid = uid, page = page, pageSize = 15, typeFilter = filter)
                }
                logs = if (append) (logs + res.logs).distinctBy { it.id } else res.logs
                logPage = res.page
                logTotal = res.total
                logTotalPage = res.totalPage
            } catch (_: Exception) {
                if (!append) logs = emptyList()
            } finally {
                logsLoading = false
            }
        }
    }

    fun selectUser(user: WaterUser, autoSaveIfBound: Boolean) {
        result = user
        candidates = emptyList()
        error = null
        if (autoSaveIfBound && (waterConfig.userId == user.id || (waterConfig.uid > 0 && waterConfig.uid == user.lookupUid))) {
            vm.saveBoundWaterAccount(user)
        }
        val uid = user.lookupUid
        if (uid > 0) {
            loadLogs(uid = uid, filter = logFilter, page = 1, append = false)
        } else {
            logs = emptyList()
            logTotal = 0
            logTotalPage = 0
        }
    }

    fun refreshBoundAccount(config: WaterConfig) {
        if (!config.isBound) return
        scope.launch {
            loading = true
            error = null
            try {
                val user = withContext(Dispatchers.IO) { WaterClient.refreshBound(config) }
                if (user == null) {
                    error = "暂未获取到 UID #${config.displayUid} 的最新余额，请稍后重试"
                } else {
                    selectUser(user, autoSaveIfBound = true)
                }
            } catch (e: Exception) {
                error = e.message ?: "查询失败"
            } finally {
                loading = false
            }
        }
    }

    fun refreshCurrent() {
        val cur = result
        if (cur != null) {
            val tempConfig = WaterConfig(
                userId = cur.id,
                uid = cur.lookupUid,
                name = cur.name.orEmpty(),
                mobile = cur.mobile.orEmpty(),
                school = cur.school.orEmpty(),
                membersOnly = cur.source == WaterSource.MEMBERS
            )
            refreshBoundAccount(tempConfig)
        } else if (waterConfig.isBound) {
            refreshBoundAccount(waterConfig)
        }
    }

    fun doSearch() {
        val text = query.trim()
        if (text.isBlank()) return
        scope.launch {
            loading = true
            error = null
            progress = null
            diagnostics = emptyList()
            candidates = emptyList()
            try {
                val outcome = withContext(Dispatchers.IO) {
                    WaterClient.search(text) { msg -> scope.launch { progress = msg } }
                }
                diagnostics = outcome.diagnostics
                val matched = outcome.users
                when {
                    matched.isEmpty() -> error = "没有找到匹配「$text」的直饮水账号"
                    matched.size == 1 -> {
                        val picked = matched.first()
                        if (!waterConfig.isBound) vm.saveBoundWaterAccount(picked)
                        selectUser(picked, autoSaveIfBound = true)
                        searchExpanded = false
                    }
                    else -> {
                        candidates = matched
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "查询失败"
            } finally {
                loading = false
                progress = null
            }
        }
    }

    // 已绑定账号时进入页面自动刷新最新余额与流水
    LaunchedEffect(waterConfig.userId, waterConfig.membersOnly) {
        if (waterConfig.isBound) {
            refreshBoundAccount(waterConfig)
        } else {
            searchExpanded = true
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "直饮水余额",
                subtitle = if (waterConfig.isBound) "已绑定 ${waterConfig.displayTitle} · 余额与消费流水"
                else "绑定本人直饮水账号，随时查余额与用水明细",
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
            // ---------------- 1. 余额与水卡主卡片 ----------------
            val current = result
            if (current != null || waterConfig.isBound) {
                GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidColors.Teal.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.WaterDrop,
                                contentDescription = null,
                                tint = LiquidColors.Teal,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                current?.displayName ?: waterConfig.displayTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                buildString {
                                    append(current?.displayMobile ?: waterConfig.mobile.ifBlank { "UID ${waterConfig.displayUid}" })
                                    val sch = current?.school ?: waterConfig.school
                                    if (!sch.isNullOrBlank()) append(" · $sch")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        GlassChip(
                            label = if (searchExpanded) "收起" else "切换账号",
                            selected = searchExpanded,
                            onClick = { searchExpanded = !searchExpanded }
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    val displayBalance = current?.balance ?: waterConfig.lastBalance
                    if (loading && current == null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.4.dp, color = LiquidColors.Teal)
                            Spacer(Modifier.width(10.dp))
                            Text("正在获取直饮水余额…", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (displayBalance != null) {
                        val isLow = displayBalance < 5.0
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                            Text(
                                formatMoney(displayBalance),
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 44.sp),
                                color = if (isLow) LiquidColors.Red else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "元",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            WaterPill(
                                text = if (isLow) "余额偏低" else "余额充足",
                                color = if (isLow) LiquidColors.Red else LiquidColors.Mint
                            )
                        }
                        if (waterConfig.lastCheck > 0L) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "更新于 ${formatTime(waterConfig.lastCheck)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (current != null) {
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Metric("本金", "${formatMoney(current.money)} 元", LiquidColors.Blue, Modifier.weight(1f))
                            Metric("赠送", "${formatMoney(current.give)} 元", LiquidColors.Orange, Modifier.weight(1f))
                            Metric(
                                "UID",
                                current.lookupUid.takeIf { it > 0 }?.toString() ?: "—",
                                LiquidColors.Purple,
                                Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            buildString {
                                append(current.sourceLabel)
                                append(" · ")
                                append(current.balanceNote)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        current.note?.let {
                            Spacer(Modifier.height(2.dp))
                            Text(it, style = MaterialTheme.typography.labelSmall, color = LiquidColors.Blue)
                        }

                        // 水卡类型 & 脱机水卡钱包状态（来自 XcxApiController::userInfo，仅洗衣档案有）
                        if (current.editable) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Outlined.CreditCard,
                                        contentDescription = null,
                                        tint = LiquidColors.Teal,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        current.cardTypeLabel + (current.klCardStatus?.let { " · $it" } ?: ""),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        "${current.sexLabel} · ${current.identifyLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val cardNo = current.klCard ?: current.cardId
                                if (!cardNo.isNullOrBlank()) {
                                    Text(
                                        "卡号：$cardNo",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (current.cardType == 2 && (current.klBigWallet != null || current.klNotGet != null)) {
                                    Text(
                                        "脱机卡大钱包：${formatMoney(current.klBigWallet)} 元" +
                                            (current.klNotGet?.let { " · 待圈存 ${formatMoney(it)} 元" } ?: ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiquidColors.Blue
                                    )
                                }
                                if (!current.clazz.isNullOrBlank()) {
                                    Text(
                                        "班级：${current.clazz}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val canRefresh = current != null || waterConfig.isBound
                        GlassButton(
                            text = if (loading) "刷新中…" else "立即刷新",
                            icon = Icons.Outlined.Refresh,
                            enabled = !loading && canRefresh,
                            primary = true,
                            onClick = { refreshCurrent() },
                            modifier = Modifier.weight(1.2f)
                        )
                        if (current != null &&
                            waterConfig.userId != current.id &&
                            (waterConfig.uid <= 0 || waterConfig.uid != current.lookupUid)
                        ) {
                            GlassButton(
                                text = "绑定为我的",
                                icon = Icons.Outlined.BookmarkAdded,
                                onClick = {
                                    vm.saveBoundWaterAccount(current)
                                    Toast.makeText(context, "已绑定「${current.displayName}」", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else if (waterConfig.isBound) {
                            GlassButton(
                                text = "解除绑定",
                                onClick = {
                                    vm.clearBoundWaterAccount()
                                    result = null
                                    logs = emptyList()
                                    searchExpanded = true
                                    Toast.makeText(context, "已解除绑定", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                    }
                }
            }

            // ---------------- 2. 查找 / 绑定本人账号 ----------------
            AnimatedVisibility(visible = searchExpanded || !waterConfig.isBound) {
                GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(18.dp)) {
                    Text(
                        if (waterConfig.isBound) "查找或切换本人账号" else "绑定我的直饮水账号",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "支持输入手机号、直饮水 UID 或姓名。会自动联合水卡档案与历史充值记录匹配本人真实 UID；若从未充值或未绑手机号，请输入微信「亚都直饮水」个人中心顶部的纯数字 ID。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = "手机号 / 直饮水 UID / 姓名",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = if (loading) "查找中…" else "查找账号",
                        icon = Icons.Outlined.Search,
                        onClick = { doSearch() },
                        enabled = !loading && query.isNotBlank(),
                        primary = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    progress?.let {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = LiquidColors.Blue
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(it, style = MaterialTheme.typography.labelSmall, color = LiquidColors.Blue)
                        }
                    }
                    error?.let {
                        Spacer(Modifier.height(10.dp))
                        Text(it, color = LiquidColors.Red, style = MaterialTheme.typography.bodySmall)
                    }
                    if (diagnostics.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        diagnostics.forEach { line ->
                            Text(
                                "· $line",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (candidates.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        GlassDivider(alpha = 0.25f)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "找到 ${candidates.size} 个匹配账号，请选择你自己的账号：",
                            style = MaterialTheme.typography.labelSmall,
                            color = LiquidColors.Blue,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        candidates.forEach { item ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        vm.saveBoundWaterAccount(item)
                                        selectUser(item, autoSaveIfBound = true)
                                        searchExpanded = false
                                        Toast.makeText(context, "已绑定「${item.displayName}」", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        buildString {
                                            append(item.displayName)
                                            if (item.lookupUid > 0) {
                                                append("（UID ${item.lookupUid}）")
                                            }
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "${item.displayMobile} · ${item.displaySchool} · ${item.sourceLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    item.note?.let { note ->
                                        Text(
                                            note,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LiquidColors.Blue,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    "${formatMoney(item.balance)} 元",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LiquidColors.Mint,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            GlassDivider(alpha = 0.16f)
                        }
                    }
                }
            }

            // ---------------- 3. 近期消费与充值流水 ----------------
            val activeUid = current?.lookupUid ?: waterConfig.uid
            if (activeUid > 0) {
                GlassCard(tint = LiquidColors.Indigo, contentPadding = PaddingValues(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = null,
                            tint = LiquidColors.Indigo,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("消费与充值明细", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (logTotal > 0) {
                            Text(
                                "共 $logTotal 条",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LOG_FILTERS.forEach { (filterVal, label) ->
                            GlassChip(
                                label = label,
                                selected = logFilter == filterVal,
                                accent = LiquidColors.Indigo,
                                onClick = {
                                    logFilter = filterVal
                                    loadLogs(uid = activeUid, filter = filterVal, page = 1, append = false)
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    when {
                        logsLoading && logs.isEmpty() -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LiquidColors.Indigo)
                            Spacer(Modifier.width(8.dp))
                            Text("正在加载明细流水…", style = MaterialTheme.typography.bodySmall)
                        }

                        logs.isEmpty() -> Text(
                            "暂无该分类的账单记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )

                        else -> {
                            logs.forEachIndexed { idx, log ->
                                WalletLogRow(log)
                                if (idx < logs.lastIndex) GlassDivider(alpha = 0.16f)
                            }
                            if (logPage < logTotalPage) {
                                Spacer(Modifier.height(10.dp))
                                GlassButton(
                                    text = if (logsLoading) "加载中…" else "加载更多（$logPage/$logTotalPage 页）",
                                    enabled = !logsLoading,
                                    onClick = { loadLogs(uid = activeUid, filter = logFilter, page = logPage + 1, append = true) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // ---------------- 4. 补齐 / 修改个人资料 ----------------
            if (current != null && current.editable) {
                val missing = current.missingFields
                GlassCard(tint = LiquidColors.Orange, contentPadding = PaddingValues(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("个人水卡资料", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                if (missing.isEmpty()) "资料已完整（${current.sexLabel} · ${current.identifyLabel}）"
                                else "待补齐：${missing.joinToString(" / ") { fieldLabel(it) }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (missing.isEmpty()) LiquidColors.Mint else LiquidColors.Orange
                            )
                        }
                        GlassTextButton(
                            text = if (showProfileEdit || missing.isNotEmpty()) "收起" else "编辑",
                            onClick = { showProfileEdit = !showProfileEdit }
                        )
                    }
                    AnimatedVisibility(visible = showProfileEdit || missing.isNotEmpty()) {
                        ProfileCompleteForm(user = current) { updated ->
                            selectUser(updated, autoSaveIfBound = true)
                            showProfileEdit = false
                        }
                    }
                }
            }

            // ---------------- 5. 微信充值 ----------------
            GlassCard(contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Wallet,
                        contentDescription = null,
                        tint = LiquidColors.Mint,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("微信充值", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "充值下单需在微信内置浏览器中调起微信支付，App 不经手资金。可一键发到微信完成充值。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "分享到微信",
                        icon = Icons.Outlined.Share,
                        onClick = { shareRechargeUrl(context, WaterClient.officialRechargeUrl) },
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "复制链接",
                        onClick = { copyRechargeUrl(context, WaterClient.officialRechargeUrl) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                "数据来自亚都直饮水校园平台，仅用于个人余额与账单查询。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun WalletLogRow(log: WaterWalletLog) {
    val amountColor = if (log.isIncome) LiquidColors.Mint else LiquidColors.Blue
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                log.typeTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                buildString {
                    append(log.addTime.ifBlank { "—" })
                    if (log.balance != null) append(" · 余额 ${formatMoney(log.balance)} 元")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "${log.sign}${formatMoney(log.money)} 元",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = amountColor
        )
    }
}

@Composable
private fun ProfileCompleteForm(
    user: WaterUser,
    onSaved: (WaterUser) -> Unit
) {
    val scope = rememberCoroutineScope()
    var mobile by remember(user.id) { mutableStateOf(user.mobile.orEmpty()) }
    var schoolId by remember(user.id) { mutableStateOf(user.schoolId?.toString().orEmpty()) }
    var clazz by remember(user.id) { mutableStateOf(user.clazz.orEmpty()) }
    var sex by remember(user.id) { mutableStateOf(user.sex) }
    var identify by remember(user.id) { mutableStateOf(user.identify) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTextField(
                value = mobile,
                onValueChange = { mobile = it },
                label = "手机号",
                keyboardType = KeyboardType.Phone,
                modifier = Modifier.weight(1.2f)
            )
            GlassTextField(
                value = schoolId,
                onValueChange = { schoolId = it.filter(Char::isDigit) },
                label = "学校 ID",
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(0.8f)
            )
        }
        GlassTextField(
            value = clazz,
            onValueChange = { clazz = it },
            label = "班级（如 2024级计科1班）",
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("性别", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GlassChip("男", sex == 1, { sex = 1 })
            GlassChip("女", sex == 2, { sex = 2 })
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("身份", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GlassChip("学生", identify == 1, { identify = 1 }, accent = LiquidColors.Teal)
            GlassChip("老师", identify == 2, { identify = 2 }, accent = LiquidColors.Teal)
            GlassChip("工作人员", identify == 3, { identify = 3 }, accent = LiquidColors.Teal)
        }
        GlassButton(
            text = if (saving) "保存中…" else "保存个人资料",
            onClick = {
                scope.launch {
                    saving = true
                    message = null
                    try {
                        val ok = withContext(Dispatchers.IO) {
                            WaterClient.updateProfile(
                                id = user.id,
                                mobile = mobile.takeIf { it.isNotBlank() },
                                schoolId = schoolId.toIntOrNull(),
                                clazz = clazz.takeIf { it.isNotBlank() },
                                sex = sex,
                                identify = identify
                            )
                        }
                        if (ok) {
                            val updated = withContext(Dispatchers.IO) {
                                WaterClient.refreshBound(
                                    WaterConfig(
                                        userId = user.id,
                                        uid = user.lookupUid,
                                        name = user.name.orEmpty(),
                                        mobile = mobile.ifBlank { user.mobile.orEmpty() },
                                        school = user.school.orEmpty(),
                                        membersOnly = false
                                    )
                                )
                            }
                            if (updated != null) onSaved(updated)
                            message = "个人资料已保存"
                        } else {
                            message = "保存失败，请检查填写字段"
                        }
                    } catch (e: Exception) {
                        message = e.message ?: "保存失败"
                    } finally {
                        saving = false
                    }
                }
            },
            enabled = !saving,
            primary = true,
            modifier = Modifier.fillMaxWidth()
        )
        message?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = LiquidColors.Mint)
        }
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.11f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

@Composable
private fun WaterPill(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.32f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
    }
}

private fun formatMoney(value: Double?): String {
    if (value == null) return "—"
    return String.format(Locale.CHINA, "%.2f", value)
}

private fun formatTime(millis: Long): String {
    if (millis <= 0L) return "刚刚"
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

private fun fieldLabel(field: String): String = when (field) {
    "mobile" -> "手机号"
    "school" -> "学校"
    "class" -> "班级"
    "sex" -> "性别"
    "identify" -> "身份"
    else -> field
}

private fun shareRechargeUrl(context: android.content.Context, url: String) {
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

private fun copyRechargeUrl(context: android.content.Context, url: String) {
    val manager = context.getSystemService(ClipboardManager::class.java)
    manager?.setPrimaryClip(ClipData.newPlainText("直饮水充值链接", url))
    Toast.makeText(context, "链接已复制，请粘贴到微信打开", Toast.LENGTH_SHORT).show()
}
