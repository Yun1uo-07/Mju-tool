package com.mju.campus.ui.shower

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mju.campus.data.shower.Money
import com.mju.campus.data.shower.NearbyShowerDevice
import com.mju.campus.data.shower.SavedShowerDevice
import com.mju.campus.data.shower.SavedShowerPassword
import com.mju.campus.data.shower.ShowerConstants
import com.mju.campus.data.shower.ShowerDevice
import com.mju.campus.data.shower.ShowerResult
import com.mju.campus.data.shower.ShowerUsageState
import com.mju.campus.data.shower.describe
import com.mju.campus.feature.shower.ShowerFeature
import com.mju.campus.ui.common.QrScanActivity
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassConfirmDialog
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ShowerScreen(
    bathing: ShowerFeature,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val controller = bathing.showerController

    val config by bathing.showerConfig.collectAsState()
    val usageState by controller.usageState.collectAsState()
    val nearbyDevices by controller.nearbyDevices.collectAsState()
    val isScanning by controller.isScanningNearby.collectAsState()
    val kickedNotice by controller.kickedNotice.collectAsState()

    var refreshingBalance by remember { mutableStateOf(false) }
    var resolvingDevice by remember { mutableStateOf(false) }
    var inspectedDevice by remember { mutableStateOf<ShowerDevice?>(null) }
    var lastFailedDevice by remember { mutableStateOf<ShowerDevice?>(null) }
    var showManualMacDialog by remember { mutableStateOf(false) }
    var manualMacInput by remember { mutableStateOf("") }
    var showUnbindConfirm by remember { mutableStateOf(false) }
    var showBillsSheet by remember { mutableStateOf(false) }
    var savedPasswordLogin by remember { mutableStateOf<SavedShowerPassword?>(null) }

    // 每次进入或解绑/过期返回登录态时读取本机加密保存的密码凭据（若用户曾勾选记住密码）
    LaunchedEffect(config.isBound) {
        if (!config.isBound) {
            savedPasswordLogin = controller.loadSavedPasswordLogin()
        }
    }

    // 进入页面时加载加密会话、核对僵尸订单并刷新轻量余额
    LaunchedEffect(Unit) {
        val bound = controller.ensureSessionLoaded()
        if (bound) {
            controller.reconcileOnEnter()
            refreshingBalance = true
            controller.refreshAccount()
            refreshingBalance = false
        }
    }

    // 前台 25 秒主动挤号心跳（退后台自动停止，避免耗电与无意义请求）
    LaunchedEffect(lifecycleOwner, config.isBound) {
        if (!config.isBound) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(ShowerConstants.KICK_HEARTBEAT_INTERVAL_MS)
                controller.checkKickHeartbeat()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.stopNearbyScan()
        }
    }

    // 蓝牙权限按需申请
    var pendingBleAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val blePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = grants.values.all { it }
        val action = pendingBleAction
        pendingBleAction = null
        if (allGranted) {
            action?.invoke()
        } else {
            Toast.makeText(context, "未授予蓝牙权限，无法扫描或直连蓝牙水表", Toast.LENGTH_SHORT).show()
        }
    }

    fun requireBlePermissions(onGranted: () -> Unit) {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            onGranted()
        } else {
            pendingBleAction = onGranted
            blePermLauncher.launch(missing.toTypedArray())
        }
    }

    fun resolveAndInspect(raw: String) {
        if (raw.isBlank()) return
        resolvingDevice = true
        scope.launch {
            val r = controller.resolveDevice(raw)
            resolvingDevice = false
            when (r) {
                is ShowerResult.Ok -> {
                    val dev = r.value
                    if (dev != null) {
                        inspectedDevice = dev
                    } else {
                        Toast.makeText(context, "未找到对应水表，请确认二维码属于趣智校园设备", Toast.LENGTH_SHORT).show()
                    }
                }
                else -> Toast.makeText(context, r.describe(), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val raw = res.data?.getStringExtra(QrScanActivity.EXTRA_RESULT).orEmpty()
            if (raw.isNotBlank()) resolveAndInspect(raw)
        }
    }

    val subtitle = when {
        !config.isBound -> "趣智校园热水控水（4G / 蓝牙双通道）"
        config.projectName.isNotBlank() -> "${config.projectName} · ${maskPhone(config.telephone)}"
        config.telephone.isNotBlank() -> "已绑定 ${maskPhone(config.telephone)}"
        else -> "趣智校园热水控制"
    }

    MjuPageScaffold(
        title = "宿舍洗浴",
        subtitle = subtitle,
        onBack = if (usageState is ShowerUsageState.Running) null else onBack,
        compactTopBar = true,
        trailing = if (config.isBound) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        onClick = { showBillsSheet = true },
                        tint = LiquidColors.Blue,
                        contentDescription = "充值与消费账单"
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = null,
                            tint = LiquidColors.Blue,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    GlassIconButton(
                        onClick = { showUnbindConfirm = true },
                        contentDescription = "解绑趣智账号"
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        } else null
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!config.isBound) {
                ShowerLoginCard(
                    initialPhone = config.telephone,
                    savedPasswordLogin = savedPasswordLogin,
                    onSendSms = { controller.sendSmsCode(it) },
                    onLoginBySms = { p, c -> controller.bindBySms(p, c) },
                    onLoginByPassword = { p, pwd, rememberPwd ->
                        controller.bindByPassword(p, pwd, rememberPwd)
                    },
                    onClearSavedPassword = {
                        savedPasswordLogin = null
                        scope.launch { controller.clearSavedPasswordLogin() }
                    },
                    onLoginSuccess = {
                        Toast.makeText(context, "趣智校园账号已绑定", Toast.LENGTH_SHORT).show()
                        scope.launch { controller.reconcileOnEnter() }
                    }
                )
            } else {
                // 1. 顶部轻量余额卡（优先展示一卡通余额，其次趣智钱包）
                ShowerBalanceCard(
                    config = config,
                    refreshing = refreshingBalance,
                    onRefresh = {
                        if (refreshingBalance) return@ShowerBalanceCard
                        refreshingBalance = true
                        scope.launch {
                            val r = controller.refreshAccount()
                            refreshingBalance = false
                            if (r !is ShowerResult.Ok) {
                                Toast.makeText(context, r.describe(), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onOpenBills = { showBillsSheet = true }
                )

                // 2. 当前控水状态区（洗浴中 / 开启中 / 关阀复核 / 待核对 / 失败）
                when (val st = usageState) {
                    is ShowerUsageState.Idle -> Unit
                    is ShowerUsageState.Opening -> ShowerBusyProgressPanel(
                        title = "正在开启 ${st.deviceName}",
                        detail = st.stepText
                    )
                    is ShowerUsageState.Running -> ShowerRunningPanel(
                        state = st,
                        keepScreenOn = config.keepScreenOn,
                        onToggleKeepScreenOn = { enabled ->
                            scope.launch { controller.setKeepScreenOn(enabled) }
                        },
                        onStop = {
                            if (st.isBle) {
                                requireBlePermissions { controller.stopShower() }
                            } else {
                                controller.stopShower()
                            }
                        },
                        onBackConfirmed = onBack
                    )
                    is ShowerUsageState.Closing -> ShowerBusyProgressPanel(
                        title = "正在关闭 ${st.deviceName}",
                        detail = st.stepText
                    )
                    is ShowerUsageState.Settling -> ShowerBusyProgressPanel(
                        title = "正在查询消费结算",
                        detail = "已确认关阀，正在等待服务端返回本次金额…"
                    )
                    is ShowerUsageState.Uncertain -> ShowerUncertainPanel(
                        state = st,
                        onVerify = {
                            if (st.isBle) {
                                requireBlePermissions { controller.verifyUncertainOrder() }
                            } else {
                                controller.verifyUncertainOrder()
                            }
                        },
                        onRetryClose = {
                            if (st.isBle) {
                                requireBlePermissions { controller.stopShower() }
                            } else {
                                controller.stopShower()
                            }
                        }
                    )
                    is ShowerUsageState.Failed -> {
                        GlassCard(tint = LiquidColors.Red, contentPadding = PaddingValues(18.dp)) {
                            Text(
                                "开启未成功（${st.deviceName}）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = LiquidColors.Red
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(st.reason, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (st.canOfferBleFallback) {
                                    GlassButton(
                                        text = "改用蓝牙直连开启",
                                        primary = true,
                                        icon = Icons.Outlined.Bluetooth,
                                        onClick = {
                                            requireBlePermissions {
                                                val dev = lastFailedDevice?.takeIf { it.snCode == st.snCode }
                                                controller.dismissTerminalState()
                                                if (dev != null) {
                                                    controller.startShower(dev, forceBle = true)
                                                } else {
                                                    val saved = config.lastDevice?.takeIf { it.snCode == st.snCode }
                                                        ?: config.favorites.firstOrNull { it.snCode == st.snCode }
                                                    if (saved != null) {
                                                        controller.startSavedDevice(saved, forceBle = true)
                                                    } else {
                                                        Toast.makeText(context, "请重新扫码或从附近列表选择设备", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                                GlassButton(
                                    text = "知道了",
                                    onClick = { controller.dismissTerminalState() }
                                )
                            }
                        }
                    }
                    is ShowerUsageState.Settled -> Unit // 用下方结算弹窗展示
                }

                // 3. 闲置时展示选设备操作区（扫码 / 蓝牙扫附近 / 手动 MAC / 上次使用 / 常用 / 附近列表）
                if (usageState is ShowerUsageState.Idle || usageState is ShowerUsageState.Failed || usageState is ShowerUsageState.Settled) {
                    GlassCard(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            "发现水表设备",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassButton(
                                text = if (resolvingDevice) "识别中…" else "扫设备二维码",
                                primary = true,
                                enabled = !resolvingDevice,
                                icon = Icons.Outlined.QrCodeScanner,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    qrLauncher.launch(
                                        QrScanActivity.createIntent(
                                            context,
                                            "对准水表二维码（暗光可开手电筒或从相册选图）"
                                        )
                                    )
                                }
                            )
                            GlassButton(
                                text = if (isScanning) "停止扫描" else "扫附近蓝牙",
                                icon = Icons.AutoMirrored.Outlined.BluetoothSearching,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (isScanning) {
                                        controller.stopNearbyScan()
                                    } else {
                                        requireBlePermissions {
                                            val ok = controller.startNearbyScan()
                                            if (!ok) {
                                                Toast.makeText(context, "请先开启手机蓝牙", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            GlassTextButton(
                                text = "手动输入 MAC 地址",
                                icon = Icons.Outlined.Edit,
                                onClick = { showManualMacDialog = true }
                            )
                        }
                    }

                    // 上次使用设备
                    config.lastDevice?.let { last ->
                        GlassSectionLabel("上次使用")
                        SavedDeviceRowCard(
                            device = last,
                            isFavorite = config.favorites.any { it.snCode == last.snCode },
                            isManualBle = last.isBle || last.snCode in config.manualBleSnCodes,
                            leadingIcon = Icons.Outlined.History,
                            onStart = {
                                val useBle = last.isBle || last.snCode in config.manualBleSnCodes
                                if (useBle) {
                                    requireBlePermissions { controller.startSavedDevice(last) }
                                } else {
                                    controller.startSavedDevice(last)
                                }
                            },
                            onToggleFav = { scope.launch { controller.toggleFavorite(last) } }
                        )
                    }

                    // 常用设备收藏
                    if (config.favorites.isNotEmpty()) {
                        GlassSectionLabel("常用设备")
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            config.favorites.forEach { fav ->
                                SavedDeviceRowCard(
                                    device = fav,
                                    isFavorite = true,
                                    isManualBle = fav.isBle || fav.snCode in config.manualBleSnCodes,
                                    leadingIcon = Icons.Outlined.Shower,
                                    onStart = {
                                        val useBle = fav.isBle || fav.snCode in config.manualBleSnCodes
                                        if (useBle) {
                                            requireBlePermissions { controller.startSavedDevice(fav) }
                                        } else {
                                            controller.startSavedDevice(fav)
                                        }
                                    },
                                    onToggleFav = { scope.launch { controller.toggleFavorite(fav) } }
                                )
                            }
                        }
                    }

                    // 附近蓝牙水表列表
                    if (isScanning || nearbyDevices.isNotEmpty()) {
                        GlassSectionLabel(
                            if (isScanning) "附近水表（正在扫描蓝牙…）" else "附近水表（共 ${nearbyDevices.size} 台）"
                        )
                        GlassCard(contentPadding = PaddingValues(vertical = 6.dp)) {
                            if (nearbyDevices.isEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = LiquidColors.Blue
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "正在搜索附近 KLCXKJ-Water 设备…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                nearbyDevices.forEachIndexed { idx, item ->
                                    NearbyDeviceItem(
                                        item = item,
                                        onClick = {
                                            val dev = item.device
                                            if (dev != null) {
                                                inspectedDevice = dev
                                            } else {
                                                resolveAndInspect(item.mac)
                                            }
                                        }
                                    )
                                    if (idx < nearbyDevices.lastIndex) GlassDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 设备详情确认弹窗（保留双通道确认与计费提示）
    inspectedDevice?.let { dev ->
        val isFav = config.favorites.any { it.snCode == dev.snCode }
        val preferBle = dev.shouldUseBle(config.manualBleSnCodes)
        val semantic = LocalMjuSemanticColors.current
        GlassDialog(
            onDismissRequest = { inspectedDevice = null },
            title = dev.displayName,
            subtitle = "确认设备与计费后开启供水",
            actions = {
                GlassButton(
                    text = "取消",
                    onClick = { inspectedDevice = null },
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(0.9f)
                )
                GlassButton(
                    text = if (preferBle) "蓝牙直连开启" else "开始洗浴",
                    onClick = {
                        val target = dev
                        lastFailedDevice = target
                        inspectedDevice = null
                        if (preferBle) {
                            requireBlePermissions { controller.startShower(target, forceBle = true) }
                        } else {
                            controller.startShower(target, forceBle = false)
                        }
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1.2f)
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("设备 SN：${dev.snCode}", style = MaterialTheme.typography.bodySmall.tabular())
                    GlassIconButton(
                        onClick = { scope.launch { controller.toggleFavorite(dev.toSaved(preferBle)) } },
                        tint = if (isFav) LiquidColors.Orange else Color.Unspecified,
                        contentDescription = "收藏设备"
                    ) {
                        Icon(
                            if (isFav) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                            contentDescription = null,
                            tint = if (isFav) LiquidColors.Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text("MAC 地址：${dev.macAddress}", style = MaterialTheme.typography.bodySmall.tabular())
                if (dev.withhold.isPositive()) {
                    Text("预扣金额：${dev.withhold.withSymbol()}", style = MaterialTheme.typography.bodySmall.tabular())
                }
                if (!dev.feeDescription.isNullOrBlank()) {
                    Text("计费标准：${dev.feeDescription}", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = when {
                        preferBle -> "推荐通道：蓝牙直连水表"
                        dev.online -> "状态：云端在线"
                        else -> "状态：云端离线（若是蓝牙表可点下方蓝牙直连）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dev.online || preferBle) semantic.success else semantic.warning
                )
                if (!dev.disableTip.isNullOrBlank()) {
                    Text(dev.disableTip, style = MaterialTheme.typography.bodySmall, color = semantic.danger)
                }
                if (!preferBle) {
                    Spacer(Modifier.height(4.dp))
                    GlassButton(
                        text = "改用蓝牙直连开启",
                        variant = GlassButtonVariant.TONAL,
                        size = GlassButtonSize.COMPACT,
                        icon = Icons.Outlined.Bluetooth,
                        onClick = {
                            val target = dev
                            lastFailedDevice = target
                            inspectedDevice = null
                            requireBlePermissions { controller.startShower(target, forceBle = true) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // 结算完成汇总弹窗
    val settled = usageState as? ShowerUsageState.Settled
    if (settled != null) {
        GlassDialog(
            onDismissRequest = { controller.dismissTerminalState() },
            title = "洗浴已结束",
            subtitle = settled.deviceName,
            actions = {
                GlassButton(
                    text = "知道了",
                    onClick = { controller.dismissTerminalState() },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (settled.durationSeconds > 0L) {
                    Text("本次时长：${formatDuration(settled.durationSeconds)}", style = MaterialTheme.typography.bodyMedium.tabular())
                }
                Text(
                    text = "本次消费：${settled.cost?.withSymbol() ?: "待服务端出账"}",
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = LiquidColors.Blue
                )
                if (!settled.note.isNullOrBlank()) {
                    Text(
                        settled.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // 手动输入 MAC 弹窗
    if (showManualMacDialog) {
        GlassDialog(
            onDismissRequest = { showManualMacDialog = false },
            title = "手动输入设备 MAC",
            subtitle = "支持 12 位 MAC（如 C47F0A048E3A）或二维码原文",
            actions = {
                GlassButton(
                    text = "取消",
                    onClick = { showManualMacDialog = false },
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "查询设备",
                    enabled = manualMacInput.isNotBlank(),
                    onClick = {
                        val raw = manualMacInput.trim()
                        showManualMacDialog = false
                        manualMacInput = ""
                        resolveAndInspect(raw)
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            GlassTextField(
                value = manualMacInput,
                onValueChange = { manualMacInput = it },
                label = "MAC / 二维码内容",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // 解绑确认弹窗（洗浴中强警示）
    if (showUnbindConfirm) {
        val isRunning = usageState is ShowerUsageState.Running
        GlassConfirmDialog(
            onDismissRequest = { showUnbindConfirm = false },
            title = if (isRunning) "当前正在洗浴中！" else "解绑趣智校园账号",
            message = if (isRunning) {
                "水表尚未关闭，现在解绑将无法在本页直接关水！建议先结束洗浴后再解绑。"
            } else {
                "解绑仅清除本机保存的会话与常用设备，不会退出你在趣智校园官方小程序中的登录。"
            },
            confirmText = if (isRunning) "仍要解绑" else "确认解绑",
            destructive = true,
            onConfirm = {
                showUnbindConfirm = false
                scope.launch {
                    controller.unbind()
                    Toast.makeText(context, "已解绑趣智校园账号", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // 账单流水弹窗（消费 / 充值 / 退款 / 月卡 / 洗衣）
    if (showBillsSheet && config.isBound) {
        ShowerBillsSheet(
            controller = controller,
            onDismiss = { showBillsSheet = false }
        )
    }

    // loginCode 过期 / 挤号弹窗
    if (!kickedNotice.isNullOrBlank()) {
        GlassDialog(
            onDismissRequest = { controller.dismissKickedNotice() },
            title = "登录态已失效",
            actions = {
                GlassButton(
                    text = "去重新登录",
                    onClick = { controller.dismissKickedNotice() },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        ) {
            Text(
                kickedNotice!!,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ShowerBalanceCard(
    config: com.mju.campus.data.shower.ShowerConfig,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenBills: () -> Unit
) {
    val primaryLabel = when (config.lastBalanceSource) {
        "campus" -> "一卡通余额"
        "wallet" -> "趣智钱包余额"
        else -> "当前可用余额"
    }
    val primaryText = config.lastBalanceLi?.let { Money.fromLi(it).withSymbol() } ?: "¥ —"
    val secondaryText = when {
        config.lastBalanceSource == "campus" && config.lastWalletLi != null ->
            "趣智钱包 ${Money.fromLi(config.lastWalletLi).withSymbol()}"
        config.userName.isNotBlank() || config.studentNo.isNotBlank() ->
            listOf(config.userName, config.studentNo).filter { it.isNotBlank() }.joinToString(" · ")
        else -> "点击右侧刷新最新余额"
    }
    val syncTimeText = if (config.lastBalanceUpdateMs > 0L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(config.lastBalanceUpdateMs))
    } else ""

    GlassCard(
        level = GlassSurfaceLevel.HERO,
        shape = MjuRadius.lgShape,
        tint = LiquidColors.Teal,
        contentPadding = PaddingValues(MjuSpacing.cardDefault)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (syncTimeText.isNotBlank()) "$primaryLabel · 更新于 $syncTimeText" else primaryLabel,
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    primaryText,
                    style = MaterialTheme.typography.headlineMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    secondaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassIconButton(
                onClick = onRefresh,
                enabled = !refreshing,
                tint = LiquidColors.Blue,
                contentDescription = "刷新余额"
            ) {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LiquidColors.Blue
                    )
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = LiquidColors.Blue, modifier = Modifier.size(19.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassDivider()
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenBills)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = null,
                    tint = LiquidColors.Blue,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    "充值与消费订单流水",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = LiquidColors.Blue
                )
            }
            Text(
                "按月查看 ›",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SavedDeviceRowCard(
    device: SavedShowerDevice,
    isFavorite: Boolean,
    isManualBle: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onStart: () -> Unit,
    onToggleFav: () -> Unit
) {
    GlassCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background((if (isManualBle) LiquidColors.Indigo else LiquidColors.Blue).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = if (isManualBle) LiquidColors.Indigo else LiquidColors.Blue,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    device.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        append(if (isManualBle) "蓝牙直连" else "4G 云端")
                        if (device.feeDescription.isNotBlank()) {
                            append(" · ")
                            append(device.feeDescription)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassIconButton(
                onClick = onToggleFav,
                tint = if (isFavorite) LiquidColors.Orange else Color.Unspecified,
                contentDescription = if (isFavorite) "取消收藏" else "收藏设备"
            ) {
                Icon(
                    if (isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    contentDescription = null,
                    tint = if (isFavorite) LiquidColors.Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            GlassButton(
                text = "开水",
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                onClick = onStart
            )
        }
    }
}

@Composable
private fun NearbyDeviceItem(
    item: NearbyShowerDevice,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (item.device?.isBleHint == true) Icons.Outlined.Bluetooth else Icons.Outlined.Cloud,
            contentDescription = null,
            tint = LiquidColors.Blue,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.device?.displayName ?: item.broadcastName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                when {
                    item.resolving -> "${item.mac} · 正在解析房间…"
                    item.device != null -> "${item.device.snCode} · 预扣 ${item.device.withhold.withSymbol()}"
                    else -> "${item.mac} · 点击识别设备"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "信号 ${item.signalLabel}",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = when (item.signalLabel) {
                "强" -> LiquidColors.Mint
                "中" -> LiquidColors.Blue
                else -> LiquidColors.Orange
            }
        )
    }
}

private fun maskPhone(phone: String): String =
    if (phone.length == 11) "${phone.take(3)}****${phone.takeLast(4)}" else phone
