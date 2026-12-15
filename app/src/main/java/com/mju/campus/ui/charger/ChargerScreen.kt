package com.mju.campus.ui.charger

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.charger.ChargerBillVia
import com.mju.campus.data.charger.ChargerCatalog
import com.mju.campus.data.charger.ChargerController
import com.mju.campus.data.charger.ChargerCredentialParser
import com.mju.campus.data.charger.ChargerDataSourceMode
import com.mju.campus.data.charger.ChargerDeviceMeta
import com.mju.campus.data.charger.ChargerLiveStatus
import com.mju.campus.data.charger.ChargerPort
import com.mju.campus.data.charger.ChargerUiState
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.common.QrScanActivity
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassIconButton
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar

private const val ZONE_FAVORITES = "__favorites__"

/**
 * 校园充电桩（壹米快联）液态玻璃查询页：
 * - 默认 0 登录即可按片区浏览校内 23 台桩（4 大片区），点击任意桩一键跳转支付宝官方小程序实时页；
 * - 支持在「数据源设置」中一键接入项目组只读缓存 API（0 Cookie 秒出全校 23 台 5×2 插座实时空闲图）；
 * - 高级模式保留个人 Cookie / JWT / cURL 智能导入（仅加密存本机），可顺带查看只读个人余额与账单。
 */
@Composable
fun ChargerScreen(
    vm: MainViewModel,
    onBack: () -> Unit
) {
    val controller = vm.chargerController
    val state by controller.state.collectAsState()
    val context = LocalContext.current

    var mainTab by rememberSaveable { mutableIntStateOf(0) } // 0=校内充电桩 1=个人余额账单
    var showDataSourceSheet by remember { mutableStateOf(false) }
    var dataSourceInitialTab by remember { mutableIntStateOf(0) } // 0=项目组缓存API 1=个人Cookie
    var viewFavoritesOnly by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.ensureLoadedAndRefresh(autoRefreshZone = true)
    }

    LaunchedEffect(mainTab, state.credential.isConfigured) {
        if (mainTab == 1 && state.credential.isConfigured && state.bills.isEmpty() && state.orders.isEmpty() && !state.recordsLoading) {
            controller.loadBalanceAndRecords()
        }
    }

    LaunchedEffect(state.notice) {
        val msg = state.notice
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            controller.consumeNotice()
        }
    }

    val qrScanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val scanned = res.data?.getStringExtra(QrScanActivity.EXTRA_RESULT).orEmpty()
            if (scanned.isNotBlank()) controller.lookupByQrOrCode(scanned)
        }
    }

    val remDays = remember(state.credential) { state.credential.remainingDays() }
    val subtitle = when (state.sourceMode) {
        ChargerDataSourceMode.RELAY_API -> if (state.relayUrl == ChargerCatalog.BUILTIN_SNAPSHOT_KEY) {
            "校园免登快照 · 国内多镜像加速"
        } else {
            "项目组只读缓存 API · 免登实时空闲"
        }
        ChargerDataSourceMode.PERSONAL_COOKIE -> when {
            state.credential.isExpired() -> "个人 Cookie 已过期 · 点右上角更新"
            remDays != null -> "个人直连模式 · 剩余约 $remDays 天"
            else -> "个人直连模式 · 本机加密保存"
        }
        ChargerDataSourceMode.DIRECTORY_ONLY -> "免登直达 · 点任意桩一键跳支付宝查空闲"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = "校园充电桩",
            subtitle = subtitle,
            onBack = onBack,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassIconButton(onClick = {
                        qrScanLauncher.launch(
                            QrScanActivity.createIntent(context, "对准充电桩二维码查询或跳转支付宝")
                        )
                    }) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "扫桩码", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    GlassIconButton(onClick = {
                        dataSourceInitialTab = if (state.sourceMode == ChargerDataSourceMode.PERSONAL_COOKIE) 1 else 0
                        showDataSourceSheet = true
                    }) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = "数据源设置",
                            tint = if (state.canQueryLiveStatus) LiquidColors.Mint else LiquidColors.Blue
                        )
                    }
                    if (state.canQueryLiveStatus) {
                        GlassIconButton(onClick = {
                            if (mainTab == 0) {
                                if (viewFavoritesOnly) controller.refreshFavorites() else controller.refreshSelectedZone()
                            } else {
                                controller.loadBalanceAndRecords()
                            }
                        }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        )

        // 若绑定了个人凭证，显示「校内充电桩 / 个人账单」双切换；否则单页干净直出 23 台校内桩目录
        if (state.credential.isConfigured) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(
                    label = "校内充电桩",
                    selected = mainTab == 0,
                    accent = LiquidColors.Mint,
                    onClick = { mainTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                GlassChip(
                    label = state.balance?.overallBalance?.let { "余额 ¥$it · 账单" } ?: "余额与账单",
                    selected = mainTab == 1,
                    accent = LiquidColors.Blue,
                    onClick = { mainTab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        if (mainTab == 1 && state.credential.isConfigured) {
            ChargerBillsTab(
                controller = controller,
                state = state
            )
        } else {
            ChargerDevicesTab(
                controller = controller,
                state = state,
                viewFavoritesOnly = viewFavoritesOnly,
                onSelectZoneOrFav = { z ->
                    if (z == ZONE_FAVORITES) {
                        viewFavoritesOnly = true
                    } else {
                        viewFavoritesOnly = false
                        controller.selectZone(z)
                    }
                },
                onOpenDataSource = { tabIdx ->
                    dataSourceInitialTab = tabIdx
                    showDataSourceSheet = true
                },
                onOpenAlipay = { code -> openAlipayPile(context, code) },
                onScanQr = {
                    qrScanLauncher.launch(
                        QrScanActivity.createIntent(context, "对准充电桩二维码查询或跳转支付宝")
                    )
                }
            )
        }
    }

    if (showDataSourceSheet) {
        ChargerDataSourceSheet(
            state = state,
            initialTab = dataSourceInitialTab,
            onEnableBuiltinSnapshot = { controller.enableBuiltinSnapshot { showDataSourceSheet = false } },
            onSaveRelay = { url -> controller.saveRelayUrl(url) { showDataSourceSheet = false } },
            onClearRelay = { controller.clearRelayUrl() },
            onPushAdminToken = { url, secret, token, onDone ->
                controller.pushRelayAdminToken(url, secret, token) { onDone() }
            },
            onImportCookie = { raw -> controller.importCredential(raw) { showDataSourceSheet = false } },
            onClearCookie = {
                controller.clearCredential()
                mainTab = 0
            },
            onCopyWechatLink = { copyWechatLoginLink(context) },
            onDismiss = {
                controller.clearError()
                showDataSourceSheet = false
            }
        )
    }

    state.lookupResult?.let { (meta, live) ->
        ChargerLookupResultSheet(
            meta = meta,
            live = live,
            hasLiveData = live.ports.isNotEmpty(),
            isFavorite = meta.logicalCode in state.favoriteCodes,
            onToggleFavorite = { controller.toggleFavorite(meta.logicalCode) },
            onOpenAlipay = { openAlipayPile(context, meta.logicalCode) },
            onRefresh = if (state.canQueryLiveStatus) {
                { controller.lookupByQrOrCode(meta.logicalCode) }
            } else null,
            onDismiss = controller::dismissLookupResult
        )
    }
}

@Composable
private fun ChargerDevicesTab(
    controller: ChargerController,
    state: ChargerUiState,
    viewFavoritesOnly: Boolean,
    onSelectZoneOrFav: (String) -> Unit,
    onOpenDataSource: (Int) -> Unit,
    onOpenAlipay: (String) -> Unit,
    onScanQr: () -> Unit
) {
    var codeInput by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 免登引导横幅（不挡页面！普通同学可直接往下点任意桩跳支付宝）
        if (!state.canQueryLiveStatus) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                tint = LiquidColors.Blue,
                contentPadding = PaddingValues(13.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(LiquidColors.Blue.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.CloudSync, null, tint = LiquidColors.Blue, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "无需登录 · 点任意桩直达支付宝",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "想在 App 内直接看 5×2 实时空闲口？点右侧接入项目组缓存接口（0 Cookie）或高级 Cookie。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    GlassTextButton(
                        text = "实时模式 ›",
                        color = LiquidColors.Blue,
                        onClick = { onOpenDataSource(0) }
                    )
                }
            }
        }

        // 错误或限流温和提示
        if (!state.error.isNullOrBlank()) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                tint = LiquidColors.Red,
                contentPadding = PaddingValues(13.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = LiquidColors.Red,
                        modifier = Modifier.weight(1f)
                    )
                    GlassTextButton(text = "数据源", color = LiquidColors.Red, onClick = { onOpenDataSource(0) })
                }
            }
        }

        if (!state.rateLimitedHint.isNullOrBlank()) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                tint = LiquidColors.Orange,
                contentPadding = PaddingValues(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = LiquidColors.Orange, modifier = Modifier.size(18.dp))
                    Text(
                        state.rateLimitedHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = LiquidColors.Orange
                    )
                }
            }
        }

        // 单台快捷定位 + 扫桩码条（免登也能用！）
        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    label = "输入桩号如 G581405 或 581405",
                    modifier = Modifier.weight(1f)
                )
                GlassIconButton(onClick = { controller.lookupByQrOrCode(codeInput) }) {
                    if (state.lookupBusy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Search, contentDescription = "查询单台")
                    }
                }
                GlassIconButton(onClick = onScanQr) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = "扫桩身码", tint = LiquidColors.Mint)
                }
            }
        }

        // 片区切换胶囊 + 收藏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.favoriteCodes.isNotEmpty()) {
                GlassChip(
                    label = "★ 收藏 (${state.favoriteCodes.size})",
                    selected = viewFavoritesOnly,
                    accent = LiquidColors.Orange,
                    onClick = { onSelectZoneOrFav(ZONE_FAVORITES) }
                )
            }
            state.zones.forEach { zone ->
                GlassChip(
                    label = zone.removePrefix("闽江"),
                    selected = !viewFavoritesOnly && state.selectedZone == zone,
                    accent = LiquidColors.Mint,
                    onClick = { onSelectZoneOrFav(zone) }
                )
            }
        }

        // 刷新进度条
        if (state.refreshing) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                tint = LiquidColors.Blue,
                contentPadding = PaddingValues(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (state.hasRelay) "正在同步项目组实时缓存…" else "正在刷新 ${state.refreshZoneLabel}（${state.refreshDone}/${state.refreshTotal}）…",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = LiquidColors.Blue
                        )
                        GlassTextButton(text = "停止", color = LiquidColors.Red, onClick = controller::cancelRefresh)
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (state.refreshTotal > 0) state.refreshDone.toFloat() / state.refreshTotal else 0f
                        },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                        color = LiquidColors.Mint
                    )
                }
            }
        }

        // 片区概览卡
        val baseDevices = remember(state.devices, state.selectedZone, viewFavoritesOnly, state.favoriteCodes) {
            if (viewFavoritesOnly) {
                state.devices.filter { it.logicalCode in state.favoriteCodes }
            } else {
                state.devices.filter { it.groupName == state.selectedZone }
            }
        }
        val knownLives = baseDevices.mapNotNull { state.liveMap[it.logicalCode] }.filter { it.error == null && it.totalCount > 0 }
        val totalIdle = knownLives.sumOf { it.idleCount }
        val totalPorts = knownLives.sumOf { it.totalCount }

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            tint = LiquidColors.Mint,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (viewFavoritesOnly) "我收藏的常用桩" else state.selectedZone,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when {
                                knownLives.isNotEmpty() -> "已同步 ${knownLives.size}/${baseDevices.size} 台 · 共空闲 $totalIdle / $totalPorts 口"
                                state.canQueryLiveStatus -> "共 ${baseDevices.size} 台桩（每台 10 口）· 点击下方刷新"
                                else -> "共 ${baseDevices.size} 台桩（每台 10 口）· 点桩卡直接跳支付宝"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (knownLives.isNotEmpty()) {
                        GlassChip(
                            label = "仅看有空闲",
                            selected = state.onlyIdle,
                            accent = LiquidColors.Teal,
                            onClick = controller::toggleOnlyIdle
                        )
                    }
                }

                if (state.canQueryLiveStatus) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassButton(
                            text = if (state.hasRelay) "一键刷新全校 23 台" else if (viewFavoritesOnly) "刷新收藏桩" else "刷新本片区",
                            icon = Icons.Outlined.Refresh,
                            primary = true,
                            enabled = !state.refreshing,
                            onClick = {
                                if (viewFavoritesOnly) controller.refreshFavorites() else controller.refreshSelectedZone()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (!state.hasRelay) {
                            GlassButton(
                                text = "温和刷全校",
                                icon = Icons.Outlined.Bolt,
                                enabled = !state.refreshing,
                                onClick = controller::refreshAllZones,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Text(
                    text = "计费：1元/4h · 2元/8h ｜ 提醒：每晚 23:00 自动断电清零，先插稳充电器再扫码",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val visibleDevices = remember(baseDevices, state.liveMap, state.onlyIdle) {
            val filtered = if (!state.onlyIdle) baseDevices else baseDevices.filter { d ->
                val live = state.liveMap[d.logicalCode]
                live != null && live.online && live.idleCount > 0
            }
            filtered.sortedByDescending { d -> state.liveMap[d.logicalCode]?.idleCount ?: -1 }
        }

        if (visibleDevices.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        if (state.onlyIdle) "当前片区暂无已知空闲桩" else "暂无充电桩数据",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (state.onlyIdle) {
                        GlassTextButton(text = "取消「仅看有空闲」筛选", color = LiquidColors.Blue, onClick = controller::toggleOnlyIdle)
                    }
                }
            }
        } else {
            visibleDevices.forEach { device ->
                ChargerDeviceCard(
                    meta = device,
                    live = state.liveMap[device.logicalCode],
                    canRefreshLive = state.canQueryLiveStatus,
                    isFavorite = device.logicalCode in state.favoriteCodes,
                    onToggleFavorite = { controller.toggleFavorite(device.logicalCode) },
                    onRefreshSingle = { controller.refreshSingleDevice(device.logicalCode) },
                    onOpenAlipay = { onOpenAlipay(device.logicalCode) }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ChargerDeviceCard(
    meta: ChargerDeviceMeta,
    live: ChargerLiveStatus?,
    canRefreshLive: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onRefreshSingle: () -> Unit,
    onOpenAlipay: () -> Unit
) {
    val hasPorts = live != null && live.ports.isNotEmpty()
    val accent = when {
        !hasPorts -> LiquidColors.Blue
        !live!!.online || live.error != null -> MaterialTheme.colorScheme.onSurfaceVariant
        live.idleCount > 0 -> LiquidColors.Mint
        else -> LiquidColors.Orange
    }
    val statusBadge = when {
        live?.error != null -> "查询失败"
        live != null && !live.online -> "设备离线"
        hasPorts && live!!.idleCount > 0 -> "空 ${live.idleCount}/${live.totalCount} 口"
        hasPorts -> "已满 0/${live!!.totalCount}"
        else -> "10 口 · 智能C型"
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        tint = if (hasPorts && live!!.online && live.idleCount > 0) LiquidColors.Mint else Color.Transparent,
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = meta.logicalCode,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 9.dp, vertical = 2.dp)
                    ) {
                        Text(statusBadge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                    }
                    if (meta.isCustom) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(LiquidColors.Indigo.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("新录", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = LiquidColors.Indigo)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = "收藏",
                            tint = if (isFavorite) LiquidColors.Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    if (canRefreshLive) {
                        IconButton(onClick = onRefreshSingle, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "刷新单台",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (live?.error != null) {
                Text(live.error, style = MaterialTheme.typography.labelSmall, color = LiquidColors.Red)
            } else if (live != null && !live.online) {
                Text(
                    "${meta.groupName} · 该设备当前离线（online=0）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (hasPorts) {
                PortMatrixGrid(ports = live!!.ports)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val leftHint = when {
                    hasPorts && live!!.idlePortNames.isNotEmpty() ->
                        "空闲口：${live.idlePortNames.joinToString("、")} 号"
                    hasPorts -> "当前 10 个口均占用中"
                    else -> "${meta.groupName} · 免登直达官方桩页"
                }
                Text(
                    text = leftHint,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (hasPorts && live!!.idleCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        hasPorts && live!!.idleCount > 0 -> LiquidColors.Mint
                        hasPorts -> LiquidColors.Orange
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                GlassTextButton(
                    text = if (hasPorts) "去支付宝充电 ›" else "支付宝查空闲 ›",
                    color = LiquidColors.Blue,
                    onClick = onOpenAlipay
                )
            }
        }
    }
}

/** 5×2 可视化 10 口充电插座矩阵 */
@Composable
private fun PortMatrixGrid(ports: List<ChargerPort>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ports.chunked(5).forEach { rowPorts ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowPorts.forEach { port ->
                    val bg = if (port.isIdle) {
                        LiquidColors.Mint.copy(alpha = 0.17f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    }
                    val borderColor = if (port.isIdle) {
                        LiquidColors.Mint.copy(alpha = 0.45f)
                    } else {
                        Color.Transparent
                    }
                    val fg = if (port.isIdle) {
                        LiquidColors.Mint
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(bg)
                            .border(0.8.dp, borderColor, RoundedCornerShape(10.dp))
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = port.portName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = fg
                        )
                        Text(
                            text = if (port.isIdle) "空闲" else "占用",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium,
                            color = fg
                        )
                    }
                }
                repeat(5 - rowPorts.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ChargerBillsTab(
    controller: ChargerController,
    state: ChargerUiState
) {
    var recordTab by rememberSaveable { mutableIntStateOf(0) } // 0=余额账单 1=充电订单

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            tint = LiquidColors.Blue,
            contentPadding = PaddingValues(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.Blue.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.AccountBalanceWallet, null, tint = LiquidColors.Blue, modifier = Modifier.size(22.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("壹米快联账户余额（只读）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "¥ ${state.balance?.overallBalance ?: "--"}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = LiquidColors.Blue
                        )
                        val uid = state.balance?.userId.orEmpty()
                        if (uid.isNotBlank()) {
                            Text("用户 ID：$uid", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                GlassTextButton(
                    text = if (state.recordsLoading) "同步中…" else "刷新",
                    color = LiquidColors.Blue,
                    onClick = { controller.loadBalanceAndRecords() }
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassChip(
                label = "余额账单 (${state.bills.size})",
                selected = recordTab == 0,
                accent = LiquidColors.Blue,
                onClick = { recordTab = 0 },
                modifier = Modifier.weight(1f)
            )
            GlassChip(
                label = "充电订单 (${state.orders.size})",
                selected = recordTab == 1,
                accent = LiquidColors.Mint,
                onClick = { recordTab = 1 },
                modifier = Modifier.weight(1f)
            )
        }

        if (recordTab == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChargerBillVia.entries.forEach { via ->
                    GlassChip(
                        label = via.label,
                        selected = state.billVia == via,
                        accent = LiquidColors.Indigo,
                        onClick = { controller.selectBillVia(via) }
                    )
                }
            }
        }

        if (state.recordsLoading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
            }
        } else if (!state.recordsError.isNullOrBlank()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), tint = LiquidColors.Red, contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.recordsError, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                    GlassButton(text = "重新加载", primary = true, onClick = { controller.loadBalanceAndRecords() }, modifier = Modifier.fillMaxWidth())
                }
            }
        } else if (recordTab == 0) {
            if (state.bills.isEmpty()) {
                EmptyRecordsCard("暂无余额账单流水", "若你通常使用微信/支付宝单次扫码直付而非余额充值，余额账单可能为空，可切换「充电订单」查看。")
            } else {
                GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                    state.bills.forEachIndexed { idx, bill ->
                        if (idx > 0) {
                            Spacer(Modifier.height(8.dp))
                            GlassDivider()
                            Spacer(Modifier.height(8.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(bill.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                val sub = listOf(bill.remark, bill.timeText).filter { it.isNotBlank() }.joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(
                                text = bill.amountText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (bill.amountText.startsWith("-")) LiquidColors.Orange else LiquidColors.Mint
                            )
                        }
                    }
                }
            }
        } else {
            if (state.orders.isEmpty()) {
                EmptyRecordsCard("暂无充电订单记录", "你最近的充电订单会在此以纯只读方式展示。")
            } else {
                state.orders.forEach { order ->
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = listOf(order.groupName, order.logicalCode, order.portName.takeIf { it.isNotBlank() }?.let { "${it}号口" })
                                        .filterNotNull()
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (order.amountText.isNotBlank()) {
                                    Text("¥${order.amountText}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = LiquidColors.Orange)
                                }
                            }
                            val metaLine = listOf(
                                order.statusText,
                                order.durationText.takeIf { it.isNotBlank() }?.let { "时长 $it" },
                                order.startTime
                            ).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                            if (metaLine.isNotBlank()) {
                                Text(metaLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun EmptyRecordsCard(title: String, desc: String) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.AutoMirrored.Outlined.ReceiptLong, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/**
 * 统一「实时数据源设置」弹窗：
 * - Tab 0（推荐）：接入项目组只读缓存 API（如 Cloudflare Worker，全校 0 Cookie 秒查 23 台实时空闲）
 * - Tab 1（高级）：导入个人 Cookie / JWT / cURL（仅加密存本机，可看个人余额与账单）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChargerDataSourceSheet(
    state: ChargerUiState,
    initialTab: Int,
    onEnableBuiltinSnapshot: () -> Unit,
    onSaveRelay: (String) -> Unit,
    onClearRelay: () -> Unit,
    onPushAdminToken: (url: String, secret: String, token: String, onDone: () -> Unit) -> Unit,
    onImportCookie: (String) -> Unit,
    onClearCookie: () -> Unit,
    onCopyWechatLink: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current

    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val initialCustomUrl = if (state.relayUrl == ChargerCatalog.BUILTIN_SNAPSHOT_KEY) "" else state.relayUrl
    var relayInput by remember(initialCustomUrl) { mutableStateOf(initialCustomUrl) }
    var showAdminHotUpdate by remember { mutableStateOf(false) }
    var adminSecretInput by remember { mutableStateOf("") }
    var adminTokenInput by remember { mutableStateOf("") }
    var cookieInput by remember { mutableStateOf("") }
    val previewResult = remember(cookieInput) {
        if (cookieInput.isBlank()) null else ChargerCredentialParser.parse(cookieInput)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (dark) Color(0xFF141824) else Color(0xFFF7F9FE)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("实时空闲数据源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "普通同学无需配置，直接免登点桩跳支付宝即可",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "关闭") }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(
                    label = "项目组缓存 API（推荐）",
                    selected = tab == 0,
                    accent = LiquidColors.Mint,
                    onClick = { tab = 0 },
                    modifier = Modifier.weight(1f)
                )
                GlassChip(
                    label = "高级：个人 Cookie",
                    selected = tab == 1,
                    accent = LiquidColors.Indigo,
                    onClick = { tab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }

            if (tab == 0) {
                val isBuiltin = state.relayUrl == ChargerCatalog.BUILTIN_SNAPSHOT_KEY
                if (state.hasRelay) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Mint,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    if (isBuiltin) "已启用：官方零成本校园快照（国内多镜像）" else "已接入自定义只读中转服务",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (isBuiltin) "jsDelivr / Fastly / GHFast 自动容灾" else state.relayUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            GlassTextButton(text = "断开", color = LiquidColors.Red, onClick = onClearRelay)
                        }
                    }
                }

                GlassButton(
                    text = if (state.refreshing) "正在同步校园快照…" else "一键启用官方免费快照（国内多镜像加速）",
                    icon = Icons.Outlined.CloudSync,
                    primary = true,
                    enabled = !state.refreshing,
                    onClick = onEnableBuiltinSnapshot,
                    modifier = Modifier.fillMaxWidth()
                )

                GlassDivider()
                GlassSectionLabel("或接入自定义中转 API（可选）")

                GlassTextField(
                    value = relayInput,
                    onValueChange = { relayInput = it },
                    label = "自建服务器 / Cloudflare Worker 地址（https://...）",
                    modifier = Modifier.fillMaxWidth()
                )

                if (!state.error.isNullOrBlank()) {
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                }

                GlassButton(
                    text = if (state.refreshing) "正在连接验证…" else "验证并接入自定义中转",
                    enabled = !state.refreshing && relayInput.trim().startsWith("http"),
                    onClick = { onSaveRelay(relayInput) },
                    modifier = Modifier.fillMaxWidth()
                )

                // 管理员热更新中转 Token 入口（适用于自建/CF Worker `/api/admin/token`）
                if (relayInput.trim().startsWith("http") && !relayInput.trim().endsWith(".json", ignoreCase = true)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        GlassTextButton(
                            text = if (showAdminHotUpdate) "收起管理员热更新 ▲" else "管理员：热更新中转 Token ▼",
                            color = LiquidColors.Indigo,
                            onClick = { showAdminHotUpdate = !showAdminHotUpdate }
                        )
                    }
                    if (showAdminHotUpdate) {
                        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("免部署热更新中转 Token", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                GlassTextField(
                                    value = adminSecretInput,
                                    onValueChange = { adminSecretInput = it },
                                    label = "管理口令（ADMIN_SECRET）",
                                    modifier = Modifier.fillMaxWidth()
                                )
                                GlassTextField(
                                    value = adminTokenInput,
                                    onValueChange = { adminTokenInput = it },
                                    label = "粘贴最新 Cookie 或 JWT",
                                    singleLine = false,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                GlassButton(
                                    text = if (state.refreshing) "正在推送并校验…" else "推送热更新并刷新缓存",
                                    primary = true,
                                    enabled = !state.refreshing && adminSecretInput.isNotBlank() && adminTokenInput.isNotBlank(),
                                    onClick = {
                                        onPushAdminToken(relayInput, adminSecretInput, adminTokenInput) {
                                            adminTokenInput = ""
                                            showAdminHotUpdate = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("零成本校园快照说明", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "• 无需服务器和域名：仓库自带 GitHub Actions 每 5 分钟采集只读空口快照，推送后自动刷新 jsDelivr 国内边缘缓存；\n" +
                                "• 全校同学 0 登录免抓包，打开即看 23 台桩 5×2 空口，点桩一键跳支付宝充电；\n" +
                                "• Token 过期时管理员运行 `tools/charger-snapshot/update_token.ps1` 粘贴一次即可 3 秒热更新。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                if (state.credential.isConfigured) {
                    val rem = state.credential.remainingDays()
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = if (state.credential.isExpired()) LiquidColors.Red else LiquidColors.Mint,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("已绑定：${state.credential.modeLabel}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = when {
                                        state.credential.isExpired() -> "状态：已过期，请粘贴最新凭证覆盖"
                                        rem != null -> "有效期：剩余约 $rem 天 · 尾号 ${state.credential.jwtToken.takeLast(6)}"
                                        else -> "尾号 ${state.credential.jwtToken.takeLast(6)}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            GlassTextButton(text = "清除凭证", color = LiquidColors.Red, onClick = onClearCookie)
                        }
                    }
                }

                GlassTextField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    label = "粘贴 Cookie、eyJ... JWT 或 cURL 请求头",
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )

                previewResult?.let { res ->
                    val cred = res.getOrNull()
                    if (cred != null) {
                        val days = cred.remainingDays()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(LiquidColors.Mint.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.CheckCircle, null, tint = LiquidColors.Mint, modifier = Modifier.size(16.dp))
                            Text(
                                text = buildString {
                                    append("格式识别成功：${cred.modeLabel}")
                                    if (days != null) append(" · 约剩 $days 天")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = LiquidColors.Mint
                            )
                        }
                    } else {
                        Text(
                            text = res.exceptionOrNull()?.message.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = LiquidColors.Red
                        )
                    }
                }

                if (!state.error.isNullOrBlank()) {
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "从剪贴板粘贴",
                        icon = Icons.Outlined.ContentPaste,
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clip.isBlank()) {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            } else {
                                cookieInput = clip
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = if (state.refreshing) "验证中…" else "验证并保存",
                        primary = true,
                        enabled = !state.refreshing && previewResult?.isSuccess == true,
                        onClick = { onImportCookie(cookieInput) },
                        modifier = Modifier.weight(1f)
                    )
                }

                GlassDivider()
                GlassSectionLabel("最简免抓包获取方式（电脑微信 30 秒）")
                Text(
                    "1. 点下方复制入口链接，发到微信「文件传输助手」，用电脑端微信内置浏览器点开；\n" +
                        "2. 按 F12 打开控制台，输入 `copy(document.cookie)` 回车，再发回手机；\n" +
                        "3. 粘贴到上方输入框即可使用约 30 天（仅 AES-256 加密保存在你的手机本机，纯只读不扣费）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                GlassButton(
                    text = "复制微信授权入口链接",
                    icon = Icons.Outlined.ContentCopy,
                    onClick = onCopyWechatLink,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChargerLookupResultSheet(
    meta: ChargerDeviceMeta,
    live: ChargerLiveStatus,
    hasLiveData: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenAlipay: () -> Unit,
    onRefresh: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dark = isSystemInDarkTheme()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (dark) Color(0xFF141824) else Color(0xFFF7F9FE)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${meta.logicalCode} · ${meta.groupName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${meta.address.ifBlank { "闽江学院" }} · ${live.devName.ifBlank { meta.devName }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "关闭") }
            }

            if (hasLiveData && live.online) {
                PortMatrixGrid(ports = live.ports)
                Text(
                    text = if (live.idleCount > 0) {
                        "当前空闲 ${live.idleCount}/${live.totalCount} 口：${live.idlePortNames.joinToString("、")} 号"
                    } else {
                        "当前 10 个端口全部占用中"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (live.idleCount > 0) LiquidColors.Mint else LiquidColors.Orange
                )
            } else if (hasLiveData && !live.online) {
                Text("该设备当前离线", style = MaterialTheme.typography.bodySmall, color = LiquidColors.Orange)
            } else {
                Text(
                    "免登模式：点下方按钮直接跳支付宝查看 ${meta.logicalCode} 实时空闲端口并扫码充电。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        live.priceDescription.ifBlank { ChargerCatalog.DEFAULT_PRICE_DESC },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        live.instructions.ifBlank { ChargerCatalog.DEFAULT_POWER_OFF_TIP },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            GlassButton(
                text = "在支付宝打开 ${meta.logicalCode} 实时页",
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                primary = true,
                onClick = onOpenAlipay,
                modifier = Modifier.fillMaxWidth()
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    text = if (isFavorite) "已收藏" else "收藏常用",
                    icon = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    onClick = onToggleFavorite,
                    modifier = Modifier.weight(1f)
                )
                if (onRefresh != null) {
                    GlassButton(
                        text = "刷新实时状态",
                        icon = Icons.Outlined.Refresh,
                        onClick = onRefresh,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun openAlipayPile(context: Context, logicalCode: String) {
    val schemeUri = Uri.parse(ChargerCatalog.buildAlipaySchemeUrl(logicalCode))
    val direct = Intent(Intent.ACTION_VIEW, schemeUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val launched = runCatching {
        context.startActivity(direct)
        true
    }.getOrDefault(false)
    if (!launched) {
        val fallbackUri = Uri.parse(ChargerCatalog.buildAlipayWebFallbackUrl(logicalCode))
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, fallbackUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(context, "未检测到支付宝客户端，请先安装支付宝", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun copyWechatLoginLink(context: Context) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("壹米快联入口", ChargerCatalog.WECHAT_LOGIN_URL))
    Toast.makeText(context, "已复制链接，可发到微信「文件传输助手」用电脑微信打开", Toast.LENGTH_LONG).show()
}
