package com.mju.campus.ui.washer

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.mju.campus.data.leshuang.LeshuangActiveOrder
import com.mju.campus.data.leshuang.LeshuangCatalog
import com.mju.campus.data.leshuang.LeshuangClient
import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangMachineState
import com.mju.campus.data.leshuang.LeshuangPriceTier
import com.mju.campus.notify.LeshuangWatchService
import com.mju.campus.notify.LeshuangWatchState
import com.mju.campus.notify.ReminderAlarms
import com.mju.campus.notify.WasherReminders
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.common.QrScanActivity
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import kotlinx.coroutines.launch
import java.util.Locale

private data class WeChatQrAction(
    val title: String,
    val subtitle: String,
    val url: String,
    val tip: String,
    val reminderLabel: String? = null,
    val reminderMinutes: Int? = null,
    val machine: LeshuangMachine? = null
)

/**
 * 乐爽洗衣机 & 烘干机控制面板（国内直连模式）：
 * - 免登录优先：经 8 路国内高速 GitHub 镜像拉取只读配置并加密保存在本机，随后直连国内 `applet.cooleasy.net` 查空闲（约 50ms）；
 * - 点击任意机器档位直接弹出该机专属微信付款二维码 + 一键唤起微信 + 一键预约取衣闹钟；
 * - 底部折叠「高级设置」：可手动同步/自定义 GitHub 配置链接，或可选本地绑定个人 userId。
 */
@Composable
fun LeshuangWasherPanel(vm: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val controller = vm.leshuangController
    val config by vm.leshuangConfig.collectAsState()
    val activeWatch by LeshuangWatchService.activeWatch.collectAsState()

    val canQuery = config.isBound || config.hasSharedQueryCred

    var refreshingProfile by remember { mutableStateOf(false) }
    var loadingPinned by remember { mutableStateOf(false) }
    var loadingDistrict by remember { mutableStateOf(false) }
    var selectedDistrict by rememberSaveable { mutableStateOf("2区") }
    var pinnedMachines by remember { mutableStateOf(controller.cachedFloor(config.pinnedFloor)) }
    var districtMachines by remember { mutableStateOf(controller.cachedDistrict(selectedDistrict)) }
    var expandedSn by remember { mutableStateOf<Int?>(null) }
    var singleMachine by remember { mutableStateOf<LeshuangMachine?>(null) }
    var customTimerMachine by remember { mutableStateOf<LeshuangMachine?>(null) }
    var customMinutesInput by remember { mutableStateOf("35") }
    var pendingOrderConfirm by remember { mutableStateOf<Pair<LeshuangMachine, LeshuangPriceTier>?>(null) }
    var ordering by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }
    var showUnbindConfirm by remember { mutableStateOf(false) }
    var showManualSnDialog by remember { mutableStateOf(false) }
    var manualSnInput by remember { mutableStateOf("") }
    var showFloorPicker by remember { mutableStateOf(false) }
    var floorPickerDistrict by remember { mutableStateOf("1区") }
    var statusError by remember { mutableStateOf<String?>(null) }
    var weChatQrDialog by remember { mutableStateOf<WeChatQrAction?>(null) }

    // 底部折叠高级设置：GitHub 配置同步 & 可选个人绑定
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var configUrlInput by remember(config.customConfigUrl) { mutableStateOf(config.customConfigUrl) }
    var syncingConfig by remember { mutableStateOf(false) }
    var bindInput by rememberSaveable { mutableStateOf("") }
    var bindBusy by remember { mutableStateOf(false) }
    var bindError by remember { mutableStateOf<String?>(null) }

    fun readClipboardText(): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).text?.toString()
    }

    fun copyAndOpenWeChat(url: String, toastHint: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("leshuang_url", url))
        Toast.makeText(context, toastHint, Toast.LENGTH_LONG).show()
        val launchWeChat = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("weixin://"))
        runCatching {
            launchWeChat.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchWeChat)
        }.onFailure {
            Toast.makeText(context, "链接已复制，请手动打开微信粘贴访问", Toast.LENGTH_LONG).show()
        }
    }

    fun loadPinnedFloor(floorName: String) {
        if (floorName.isBlank()) return
        val cached = controller.cachedFloor(floorName)
        if (cached.isNotEmpty()) pinnedMachines = cached
        scope.launch {
            loadingPinned = true
            statusError = null
            runCatching { controller.queryFloor(floorName) }
                .onSuccess { pinnedMachines = it }
                .onFailure { statusError = it.message ?: "刷新常驻楼层失败" }
            loadingPinned = false
        }
    }

    fun loadDistrict(district: String) {
        val cached = controller.cachedDistrict(district)
        if (cached.isNotEmpty()) districtMachines = cached
        scope.launch {
            loadingDistrict = true
            statusError = null
            runCatching { controller.queryDistrict(district) }
                .onSuccess { districtMachines = it }
                .onFailure { statusError = it.message ?: "查询设备列表失败" }
            loadingDistrict = false
        }
    }

    fun triggerSyncFromGitHub(force: Boolean, showToast: Boolean = true) {
        scope.launch {
            syncingConfig = true
            statusError = null
            runCatching { controller.syncSharedConfigFromGitHub(force = force) }
                .onSuccess {
                    if (showToast) {
                        Toast.makeText(context, "已从 GitHub 同步并加密保存只读配置，直连国内服务器查询！", Toast.LENGTH_SHORT).show()
                    }
                    if (config.pinnedFloor.isNotBlank()) loadPinnedFloor(config.pinnedFloor)
                }
                .onFailure { e ->
                    val msg = e.message ?: "同步 GitHub 配置失败"
                    if (showToast) {
                        statusError = msg
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            syncingConfig = false
        }
    }

    fun lookupSingle(raw: String) {
        if (raw.isBlank()) return
        scope.launch {
            statusError = null
            runCatching { controller.querySingleMachine(raw) }
                .onSuccess { singleMachine = it }
                .onFailure { Toast.makeText(context, it.message ?: "查询失败", Toast.LENGTH_SHORT).show() }
        }
    }

    fun preferredEntrySn(): Int =
        LeshuangCatalog.BY_FLOOR[config.pinnedFloor]?.firstOrNull() ?: 801699

    fun openRechargeDialog() {
        val sn = preferredEntrySn()
        val url = "https://c.cooleasy.net/$sn"
        weChatQrDialog = WeChatQrAction(
            title = "微信充值 / 打开乐爽",
            subtitle = "乐爽支付与充值需在微信官方小程序内完成",
            url = url,
            tip = "方式一：点下方「复制并打开微信」，发给「文件传输助手」点开即可进入官方乐爽小程序充值或付款；\n方式二：微信扫一扫或截屏长按识别上方二维码。"
        )
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun ensureNotifPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !ReminderAlarms.canPostNotifications(context)) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun startWatchMachine(machine: LeshuangMachine) {
        ensureNotifPermission()
        LeshuangWatchService.start(context, machine)
        val hint = if (machine.isIdle) {
            "已开始盯防 #${machine.sn}：等它启动洗完恢复空闲后立刻响铃提醒"
        } else {
            "已开始盯防 #${machine.sn}：每 60 秒自动检测，停止运行/空闲立刻提醒"
        }
        Toast.makeText(context, hint, Toast.LENGTH_LONG).show()
    }

    fun scheduleCustomTimer(label: String, minutes: Int) {
        ensureNotifPermission()
        WasherReminders.schedule(context, label, minutes)
        Toast.makeText(context, "已设置 $minutes 分钟后「$label」取衣闹钟", Toast.LENGTH_LONG).show()
    }

    fun openMachinePayDialog(machine: LeshuangMachine, tier: LeshuangPriceTier? = null) {
        val url = "https://c.cooleasy.net/${machine.sn}"
        val modeHint = tier?.let { "（${it.name} ¥${String.format(Locale.US, "%.2f", it.effectivePrice)} · 约 ${it.times} 分钟）" }.orEmpty()
        weChatQrDialog = WeChatQrAction(
            title = "微信付款 · ${machine.address} ${machine.sn}",
            subtitle = "直达该台${machine.typeName}官方微信入口$modeHint",
            url = url,
            tip = "在微信扫上方二维码，或点「复制并打开微信」发给文件传输助手点开，点「开始使用」即可直接调起官方微信付款。如果不确定洗多久，直接点下方「盯紧这台机器」自动检测结束！",
            reminderLabel = "乐爽 ${machine.address} ${machine.sn}",
            reminderMinutes = tier?.times?.takeIf { it > 0 } ?: 35,
            machine = machine
        )
    }

    fun handlePickTier(machine: LeshuangMachine, tier: LeshuangPriceTier) {
        if (config.isBound) {
            pendingOrderConfirm = machine to tier
        } else {
            // 免登录纯净模式：点击任意档位直接弹该机微信付款二维码 + 取衣提醒
            openMachinePayDialog(machine, tier)
        }
    }

    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val raw = res.data?.getStringExtra(QrScanActivity.EXTRA_RESULT).orEmpty()
            if (raw.isNotBlank()) lookupSingle(raw)
        }
    }

    // 切回页面时：若已绑定个人账号，静默刷新余额
    DisposableEffect(lifecycleOwner, config.isBound) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && config.isBound) {
                scope.launch { runCatching { controller.refreshProfile() } }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 进入页面：未绑定个人账号时自动尝试从 GitHub 镜像拉取只读配置到本地缓存，再直连国内乐爽查常驻楼层
    LaunchedEffect(config.isBound, config.hasSharedQueryCred, config.pinnedFloor) {
        if (config.isBound) {
            refreshingProfile = true
            runCatching { controller.refreshProfile() }
            refreshingProfile = false
        } else if (!config.hasSharedQueryCred) {
            runCatching { controller.syncSharedConfigFromGitHub(force = false) }
        }
        if ((config.isBound || config.hasSharedQueryCred) && config.pinnedFloor.isNotBlank()) {
            loadPinnedFloor(config.pinnedFloor)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // ==================== 1. 顶部状态 / 余额卡 ====================
        if (config.isBound) {
            GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "乐爽个人余额（已绑定）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            String.format(Locale.US, "¥%.2f", config.totalBalance),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        val detailParts = buildList {
                            add(String.format(Locale.US, "现金 ¥%.2f · 赠送 ¥%.2f", config.lastCash, config.lastGift))
                            if (config.userName.isNotBlank()) add(config.userName)
                        }
                        Text(
                            detailParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            enabled = !refreshingProfile,
                            onClick = {
                                scope.launch {
                                    refreshingProfile = true
                                    runCatching { controller.refreshProfile() }
                                        .onFailure { Toast.makeText(context, it.message ?: "刷新失败", Toast.LENGTH_SHORT).show() }
                                    refreshingProfile = false
                                }
                            }
                        ) {
                            if (refreshingProfile) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Refresh, contentDescription = "刷新余额", tint = LiquidColors.Blue)
                            }
                        }
                        IconButton(onClick = { showUnbindConfirm = true }) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = "解绑个人账号",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = "微信充值 / 打开乐爽（附二维码）",
                    primary = config.totalBalance < 1.5,
                    icon = Icons.Outlined.AccountBalanceWallet,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { openRechargeDialog() }
                )
            }
        } else if (config.hasSharedQueryCred) {
            GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Outlined.CloudDone,
                            contentDescription = null,
                            tint = LiquidColors.Mint,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "免登录直连查空闲已就绪",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "只读配置已加密保存在本机，直接连国内乐爽服务器秒查 107 台；付款点机器跳微信完成。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        enabled = !syncingConfig,
                        onClick = { triggerSyncFromGitHub(force = true, showToast = true) }
                    ) {
                        if (syncingConfig) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "重新同步 GitHub 配置", tint = LiquidColors.Blue)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = "去微信打开乐爽（充值/付款）",
                    icon = Icons.Outlined.QrCode2,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { openRechargeDialog() }
                )
            }
        } else {
            // 尚未拉取到只读配置时的引导卡
            GlassCard(tint = LiquidColors.Orange, contentPadding = PaddingValues(16.dp)) {
                Text(
                    "尚未同步乐爽只读查询配置",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = LiquidColors.Orange
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "将通过国内 8 路高速 GitHub 镜像拉取仓库 config/leshuang-query.json 并加密保存在本机，之后直连国内乐爽服务器秒查空闲；也可以在底部「高级设置」直接本地绑定个人 userId。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = if (syncingConfig) "正在同步…" else "从 GitHub 同步配置",
                        primary = true,
                        enabled = !syncingConfig,
                        modifier = Modifier.weight(1f),
                        onClick = { triggerSyncFromGitHub(force = true, showToast = true) }
                    )
                    GlassButton(
                        text = "本地填 userId",
                        modifier = Modifier.weight(0.85f),
                        onClick = { showAdvanced = true }
                    )
                }
            }
        }

        // ==================== 2. 个人进行中订单（仅个人直付时出现） ====================
        config.activeOrder?.let { active ->
            LeshuangActiveOrderCard(
                order = active,
                stopping = stopping,
                onScheduleReminder = { remainMin ->
                    WasherReminders.schedule(context, "乐爽 ${active.address} ${active.sn}", remainMin)
                    Toast.makeText(context, "已设置 $remainMin 分钟后取衣提醒", Toast.LENGTH_SHORT).show()
                },
                onStopClick = { showStopConfirm = true },
                onDismissLocal = { scope.launch { controller.clearActiveOrderLocal() } }
            )
        }

        // ==================== 3. 扫码 / 输 6 位编号单查 ====================
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = "扫机器二维码",
                    primary = true,
                    icon = Icons.Outlined.QrCodeScanner,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        qrLauncher.launch(
                            QrScanActivity.createIntent(
                                context,
                                "对准乐爽洗衣机/烘干机二维码（支持手电筒与相册选图）"
                            )
                        )
                    }
                )
                GlassButton(
                    text = "输 6 位编号",
                    icon = Icons.Outlined.Edit,
                    modifier = Modifier.weight(1f),
                    onClick = { showManualSnDialog = true }
                )
            }
        }

        if (!statusError.isNullOrBlank()) {
            GlassCard(tint = LiquidColors.Red, contentPadding = PaddingValues(14.dp)) {
                Text(statusError!!, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
            }
        }

        // ==================== 3.5 自动盯防中实时状态卡 ====================
        activeWatch?.let { watch ->
            LeshuangWatchingCard(
                watch = watch,
                onCheckNow = {
                    LeshuangWatchService.checkNow(context)
                    Toast.makeText(context, "正在立即复查 #${watch.sn} 状态…", Toast.LENGTH_SHORT).show()
                },
                onStopWatch = {
                    LeshuangWatchService.stop(context)
                    Toast.makeText(context, "已停止盯防 #${watch.sn}", Toast.LENGTH_SHORT).show()
                }
            )
        }

        // ==================== 4. 常驻楼层置顶（秒查本层 1-3 台） ====================
        GlassSectionLabel("常驻楼层（打开秒查本层）")
        if (config.pinnedFloor.isBlank()) {
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                Text(
                    "还没有设置常驻宿舍楼层",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "选定自己楼层后，每次进页面即可直接看到本层机器空闲与剩余分钟，点机器即可跳微信付款。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = "选择常驻楼层",
                    primary = true,
                    icon = Icons.Outlined.PushPin,
                    onClick = { showFloorPicker = true }
                )
            }
        } else {
            LeshuangFloorCard(
                floorName = config.pinnedFloor,
                machines = if (config.onlyIdle) pinnedMachines.filter { it.isIdle } else pinnedMachines,
                loading = loadingPinned,
                isPinned = true,
                expandedSn = expandedSn,
                watchingSn = activeWatch?.sn,
                onToggleExpand = { sn -> expandedSn = if (expandedSn == sn) null else sn },
                onRefresh = { loadPinnedFloor(config.pinnedFloor) },
                onChangePin = { showFloorPicker = true },
                onPickTier = { m, t -> handlePickTier(m, t) },
                onOpenWeChatPay = { m -> openMachinePayDialog(m) },
                onWatchMachine = { m ->
                    if (activeWatch?.sn == m.sn) {
                        LeshuangWatchService.stop(context)
                        Toast.makeText(context, "已停止盯防 #${m.sn}", Toast.LENGTH_SHORT).show()
                    } else {
                        startWatchMachine(m)
                    }
                },
                onOpenCustomTimer = { m ->
                    customMinutesInput = (m.remainingMinutes.takeIf { it > 0 } ?: 35).toString()
                    customTimerMachine = m
                }
            )
        }

        // ==================== 5. 全校 107 台分区浏览 ====================
        GlassSectionLabel("全校 107 台洗衣机与烘干机")
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LeshuangCatalog.DISTRICTS.forEach { d ->
                    GlassChip(
                        label = d,
                        selected = selectedDistrict == d,
                        accent = LiquidColors.Blue,
                        onClick = { selectedDistrict = d }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassChip(
                    label = if (config.onlyIdle) "只看空闲：开" else "只看空闲：关",
                    selected = config.onlyIdle,
                    accent = LiquidColors.Mint,
                    onClick = { scope.launch { controller.setOnlyIdle(!config.onlyIdle) } }
                )
                GlassButton(
                    text = if (loadingDistrict) "查询中…" else "刷新「$selectedDistrict」状态",
                    primary = true,
                    enabled = !loadingDistrict,
                    icon = Icons.Outlined.Refresh,
                    onClick = { loadDistrict(selectedDistrict) }
                )
            }
        }

        if (districtMachines.isNotEmpty()) {
            val filtered = if (config.onlyIdle) districtMachines.filter { it.isIdle } else districtMachines
            val grouped = filtered.groupBy { it.address }
            if (grouped.isEmpty()) {
                GlassCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        "当前筛选条件下暂无空闲机器",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                grouped.forEach { (floor, list) ->
                    LeshuangFloorCard(
                        floorName = floor,
                        machines = list,
                        loading = false,
                        isPinned = config.pinnedFloor == floor,
                        expandedSn = expandedSn,
                        watchingSn = activeWatch?.sn,
                        onToggleExpand = { sn -> expandedSn = if (expandedSn == sn) null else sn },
                        onRefresh = { loadPinnedFloor(floor) },
                        onChangePin = {
                            scope.launch {
                                controller.setPinnedFloor(floor)
                                Toast.makeText(context, "已将「$floor」设为常驻楼层", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onPickTier = { m, t -> handlePickTier(m, t) },
                        onOpenWeChatPay = { m -> openMachinePayDialog(m) },
                        onWatchMachine = { m ->
                            if (activeWatch?.sn == m.sn) {
                                LeshuangWatchService.stop(context)
                                Toast.makeText(context, "已停止盯防 #${m.sn}", Toast.LENGTH_SHORT).show()
                            } else {
                                startWatchMachine(m)
                            }
                        },
                        onOpenCustomTimer = { m ->
                            customMinutesInput = (m.remainingMinutes.takeIf { it > 0 } ?: 35).toString()
                            customTimerMachine = m
                        }
                    )
                }
            }
        }

        // ==================== 6. 底部折叠高级设置（普通同学无需理会） ====================
        GlassCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "高级设置：GitHub 配置源 / 个人 userId（可选）",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "1. GitHub 只读配置同步（自动走 8 路国内高速镜像）",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    GlassTextField(
                        value = configUrlInput,
                        onValueChange = { configUrlInput = it },
                        label = "留空默认拉取 ${LeshuangClient.DEFAULT_GITHUB_CONFIG_URL}",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassButton(
                            text = if (syncingConfig) "同步中…" else "保存地址并拉取配置",
                            enabled = !syncingConfig,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    controller.setCustomConfigUrl(configUrlInput.trim())
                                    triggerSyncFromGitHub(force = true, showToast = true)
                                }
                            }
                        )
                    }

                    GlassDivider()
                    Text(
                        "2. 绑定个人 userId（仅高阶用户，解锁查余额与余额直付）",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (config.isBound) {
                        Text(
                            "当前已绑定个人账号（${config.userName.ifBlank { "已连接" }}），可在顶部余额卡右侧解绑。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        GlassTextField(
                            value = bindInput,
                            onValueChange = {
                                bindInput = it
                                bindError = null
                            },
                            label = "粘贴个人 userId（36 位 UUID）",
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!bindError.isNullOrBlank()) {
                            Text(bindError!!, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassButton(
                                text = "粘贴",
                                icon = Icons.Outlined.ContentPaste,
                                enabled = !bindBusy,
                                modifier = Modifier.weight(0.8f),
                                onClick = {
                                    bindInput = readClipboardText().orEmpty()
                                    bindError = null
                                }
                            )
                            GlassButton(
                                text = if (bindBusy) "绑定中…" else "绑定个人账号",
                                primary = true,
                                enabled = !bindBusy && bindInput.isNotBlank(),
                                modifier = Modifier.weight(1.2f),
                                onClick = {
                                    val uid = LeshuangCatalog.extractUserId(bindInput)
                                    if (uid == null) {
                                        bindError = "未识别到有效 36 位 userId"
                                        return@GlassButton
                                    }
                                    scope.launch {
                                        bindBusy = true
                                        bindError = null
                                        runCatching { controller.bind(uid) }
                                            .onSuccess {
                                                bindInput = ""
                                                Toast.makeText(context, "个人乐爽账号已绑定", Toast.LENGTH_SHORT).show()
                                            }
                                            .onFailure { bindError = it.message ?: "绑定失败" }
                                        bindBusy = false
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // 微信直达二维码 + 复制唤起微信 + 一键预约取衣提醒弹窗
    weChatQrDialog?.let { action ->
        val qrBitmap = remember(action.url) { generateQrBitmap(action.url, 520) }
        AlertDialog(
            onDismissRequest = { weChatQrDialog = null },
            title = { Text(action.title) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        action.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = action.url,
                                modifier = Modifier.size(196.dp)
                            )
                        }
                    }
                    Text(
                        action.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidColors.Blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        action.tip,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (action.machine != null) {
                        GlassButton(
                            text = "盯紧这台机器 · 结束/空闲自动提醒",
                            primary = true,
                            icon = Icons.Outlined.NotificationsActive,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                startWatchMachine(action.machine)
                            }
                        )
                    }
                    if (action.reminderMinutes != null && !action.reminderLabel.isNullOrBlank()) {
                        GlassButton(
                            text = "设 ${action.reminderMinutes} 分钟倒计时（点此可自定义）",
                            icon = Icons.Outlined.NotificationsActive,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (action.machine != null) {
                                    weChatQrDialog = null
                                    customMinutesInput = action.reminderMinutes.toString()
                                    customTimerMachine = action.machine
                                } else {
                                    scheduleCustomTimer(action.reminderLabel, action.reminderMinutes)
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = action.url
                    weChatQrDialog = null
                    copyAndOpenWeChat(u, "链接已复制，在微信发给「文件传输助手」点开即可进入官方小程序")
                }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("复制并打开微信")
                }
            },
            dismissButton = {
                TextButton(onClick = { weChatQrDialog = null }) { Text("关闭") }
            }
        )
    }

    // 单机扫码/手输详情弹窗
    singleMachine?.let { m ->
        AlertDialog(
            onDismissRequest = { singleMachine = null },
            title = { Text("${m.address} · ${m.sn}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${m.typeName} · ${m.stateLabel}" +
                            if (m.remainingMinutes > 0) "（剩 ${m.remainingMinutes} 分钟）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (m.isIdle) LiquidColors.Mint else LiquidColors.Orange,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (m.prices.isEmpty()) {
                        Text("未获取到价格档位", style = MaterialTheme.typography.bodySmall)
                    } else {
                        m.prices.forEach { tier ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable(enabled = m.isIdle) {
                                        singleMachine = null
                                        handlePickTier(m, tier)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${tier.name}（${tier.times} 分钟）",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    String.format(Locale.US, "¥%.2f", tier.effectivePrice),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (m.isIdle) LiquidColors.Blue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = m
                    singleMachine = null
                    openMachinePayDialog(target)
                }) { Text("去微信付款") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val target = m
                        singleMachine = null
                        startWatchMachine(target)
                    }) { Text("盯紧结束") }
                    TextButton(onClick = {
                        val target = m
                        singleMachine = null
                        customMinutesInput = (target.remainingMinutes.takeIf { it > 0 } ?: 35).toString()
                        customTimerMachine = target
                    }) { Text("设倒计时") }
                    TextButton(onClick = { singleMachine = null }) { Text("关闭") }
                }
            }
        )
    }

    // 自定义倒计时 / 自动盯防双模式弹窗（解决不确定各档位准确时长的问题）
    customTimerMachine?.let { m ->
        AlertDialog(
            onDismissRequest = { customTimerMachine = null },
            title = { Text("洗衣结束提醒 · #${m.sn}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${m.address} · ${m.typeName}（当前${m.stateLabel}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "不确定这档要洗多久？推荐直接开启「状态盯防」，检测到机器停止运行/空闲会立刻响铃！也可选择下方倒计时：",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(25 to "25分", 35 to "35分(标准)", 45 to "45分", 60 to "60分").forEach { (mins, label) ->
                            GlassChip(
                                label = label,
                                selected = customMinutesInput == mins.toString(),
                                accent = LiquidColors.Blue,
                                onClick = { customMinutesInput = mins.toString() }
                            )
                        }
                    }
                    GlassTextField(
                        value = customMinutesInput,
                        onValueChange = { s -> customMinutesInput = s.filter { it.isDigit() }.take(3) },
                        label = "自定义分钟数（1–240）",
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassButton(
                        text = "盯紧这台机器 · 变空闲自动响铃（推荐）",
                        primary = true,
                        icon = Icons.Outlined.NotificationsActive,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val target = m
                            customTimerMachine = null
                            startWatchMachine(target)
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val mins = customMinutesInput.toIntOrNull()?.coerceIn(1, 240)
                    if (mins == null) {
                        Toast.makeText(context, "请输入 1 到 240 之间的分钟数", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    val label = "乐爽 ${m.address} #${m.sn}"
                    customTimerMachine = null
                    scheduleCustomTimer(label, mins)
                }) { Text("设倒计时闹钟") }
            },
            dismissButton = {
                TextButton(onClick = { customTimerMachine = null }) { Text("取消") }
            }
        )
    }

    // 已绑定个人账号时的双轨确认弹窗（余额直付 + 微信付款）
    pendingOrderConfirm?.let { (machine, tier) ->
        val enoughBalance = config.totalBalance + 1e-6 >= tier.effectivePrice
        AlertDialog(
            onDismissRequest = { if (!ordering) pendingOrderConfirm = null },
            title = { Text(if (enoughBalance) "选择付款方式并启动" else "余额不足，建议微信付款") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("设备：${machine.address} · ${machine.sn}（${machine.typeName}）")
                    Text("模式：${tier.name}（约 ${tier.times} 分钟）")
                    Text(
                        String.format(Locale.US, "费用：¥%.2f（当前余额 ¥%.2f）", tier.effectivePrice, config.totalBalance),
                        fontWeight = FontWeight.Bold,
                        color = if (enoughBalance) LiquidColors.Blue else LiquidColors.Orange
                    )
                    Text(
                        if (enoughBalance) {
                            "可直接扣除个人乐爽钱包余额立即启动（并自动预约取衣提醒），也可切去微信官方付款。"
                        } else {
                            "当前余额不足以直接扣款。点击下方「去微信付款 / 充值」将展示该台机器专属二维码并一键唤起微信。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                if (enoughBalance) {
                    TextButton(
                        enabled = !ordering,
                        onClick = {
                            ordering = true
                            scope.launch {
                                runCatching { controller.buyAndStart(machine, tier) }
                                    .onSuccess { active ->
                                        pendingOrderConfirm = null
                                        WasherReminders.schedule(
                                            context,
                                            "乐爽 ${active.address} ${active.sn}",
                                            active.durationMinutes
                                        )
                                        Toast.makeText(
                                            context,
                                            "已启动 ${active.sn}，并设 ${active.durationMinutes} 分钟后取衣提醒",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        if (config.pinnedFloor.isNotBlank()) loadPinnedFloor(config.pinnedFloor)
                                    }
                                    .onFailure {
                                        Toast.makeText(context, it.message ?: "下单启动失败", Toast.LENGTH_LONG).show()
                                    }
                                ordering = false
                            }
                        }
                    ) { Text(if (ordering) "启动中…" else "余额直接启动") }
                } else {
                    TextButton(onClick = {
                        pendingOrderConfirm = null
                        openMachinePayDialog(machine, tier)
                    }) { Text("去微信付款 / 充值") }
                }
            },
            dismissButton = {
                Row {
                    if (enoughBalance) {
                        TextButton(
                            enabled = !ordering,
                            onClick = {
                                pendingOrderConfirm = null
                                openMachinePayDialog(machine, tier)
                            }
                        ) { Text("去微信付") }
                    }
                    TextButton(enabled = !ordering, onClick = { pendingOrderConfirm = null }) { Text("取消") }
                }
            }
        )
    }

    // 停止运行确认弹窗
    if (showStopConfirm) {
        val active = config.activeOrder
        AlertDialog(
            onDismissRequest = { if (!stopping) showStopConfirm = false },
            title = { Text("确认结束运行？") },
            text = {
                Text("将向乐爽发送停止指令（设备 ${active?.sn ?: ""}）。若机器已经洗完，点击后也会同步清理本地运行记录。")
            },
            confirmButton = {
                TextButton(
                    enabled = !stopping && active != null,
                    onClick = {
                        stopping = true
                        scope.launch {
                            runCatching { controller.stopActiveOrder(active!!.orderId) }
                                .onSuccess {
                                    showStopConfirm = false
                                    WasherReminders.cancel(context)
                                    Toast.makeText(context, "已发送停止指令", Toast.LENGTH_SHORT).show()
                                    if (config.pinnedFloor.isNotBlank()) loadPinnedFloor(config.pinnedFloor)
                                }
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "停止失败", Toast.LENGTH_LONG).show()
                                }
                            stopping = false
                        }
                    }
                ) { Text(if (stopping) "停止中…" else "确认停止", color = LiquidColors.Red) }
            },
            dismissButton = {
                TextButton(enabled = !stopping, onClick = { showStopConfirm = false }) { Text("取消") }
            }
        )
    }

    // 手输 6 位设备号弹窗
    if (showManualSnDialog) {
        AlertDialog(
            onDismissRequest = { showManualSnDialog = false },
            title = { Text("输入乐爽设备编号") },
            text = {
                GlassTextField(
                    value = manualSnInput,
                    onValueChange = { manualSnInput = it },
                    label = "6 位编号（如 801699）或二维码链接",
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val raw = manualSnInput.trim()
                    showManualSnDialog = false
                    manualSnInput = ""
                    lookupSingle(raw)
                }) { Text("查询") }
            },
            dismissButton = {
                TextButton(onClick = { showManualSnDialog = false }) { Text("取消") }
            }
        )
    }

    // 常驻楼层选择弹窗
    if (showFloorPicker) {
        val floors = LeshuangCatalog.floorsForDistrict(floorPickerDistrict)
        AlertDialog(
            onDismissRequest = { showFloorPicker = false },
            title = { Text("选择常驻宿舍楼层") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("1区", "2区", "烘干/其他").forEach { d ->
                            GlassChip(
                                label = d,
                                selected = floorPickerDistrict == d,
                                onClick = { floorPickerDistrict = d }
                            )
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(floors.size) { idx ->
                            val floor = floors[idx]
                            val count = LeshuangCatalog.BY_FLOOR[floor]?.size ?: 0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showFloorPicker = false
                                        scope.launch {
                                            controller.setPinnedFloor(floor)
                                            if (canQuery) loadPinnedFloor(floor)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    floor,
                                    fontWeight = if (floor == config.pinnedFloor) FontWeight.Bold else FontWeight.Normal,
                                    color = if (floor == config.pinnedFloor) LiquidColors.Blue else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "$count 台",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFloorPicker = false }) { Text("关闭") }
            }
        )
    }

    // 解绑个人账号确认弹窗
    if (showUnbindConfirm) {
        AlertDialog(
            onDismissRequest = { showUnbindConfirm = false },
            title = { Text("解绑个人乐爽账号") },
            text = { Text("解绑仅清除本机加密保存的个人 userId，保留常驻楼层并退回免登录查空闲模式。") },
            confirmButton = {
                TextButton(onClick = {
                    showUnbindConfirm = false
                    scope.launch {
                        controller.unbind()
                        Toast.makeText(context, "已解绑个人账号", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("确认解绑", color = LiquidColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { showUnbindConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun LeshuangActiveOrderCard(
    order: LeshuangActiveOrder,
    stopping: Boolean,
    onScheduleReminder: (Int) -> Unit,
    onStopClick: () -> Unit,
    onDismissLocal: () -> Unit
) {
    val elapsedMin = ((System.currentTimeMillis() - order.startedAtMillis) / 60_000L).toInt().coerceAtLeast(0)
    val remainMin = (order.durationMinutes - elapsedMin).coerceAtLeast(0)

    GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "运行中 · ${order.address} ${order.sn}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    String.format(
                        Locale.US,
                        "%s（¥%.2f）· 预计剩余 %d 分钟",
                        order.priceName, order.money, remainMin
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onDismissLocal) { Text("清除卡片") }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (remainMin > 0) {
                GlassButton(
                    text = "设 $remainMin 分提醒",
                    icon = Icons.Outlined.NotificationsActive,
                    modifier = Modifier.weight(1f),
                    onClick = { onScheduleReminder(remainMin) }
                )
            }
            GlassButton(
                text = if (stopping) "停止中…" else "结束运行",
                primary = true,
                enabled = !stopping,
                icon = Icons.Outlined.StopCircle,
                modifier = Modifier.weight(1f),
                onClick = onStopClick
            )
        }
    }
}

@Composable
private fun LeshuangWatchingCard(
    watch: LeshuangWatchState,
    onCheckNow: () -> Unit,
    onStopWatch: () -> Unit
) {
    val elapsedMin = ((System.currentTimeMillis() - watch.startedAtMillis) / 60_000L).toInt().coerceAtLeast(0)
    GlassCard(tint = LiquidColors.Mint, contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        tint = LiquidColors.Mint,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            "正在自动盯防 · ${watch.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val statusHint = when {
                            !watch.sawRunning && watch.lastState == LeshuangMachineState.IDLE ->
                                "等待机器启动中 · 启动后洗完变空闲立刻响铃"
                            watch.remainingMinutes > 0 ->
                                "${watch.lastStateLabel}（剩 ${watch.remainingMinutes} 分）· 已盯 ${elapsedMin} 分"
                            else ->
                                "${watch.lastStateLabel} · 每 60 秒自动检测 · 已盯 ${elapsedMin} 分"
                        }
                        Text(
                            statusHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = "立即检测一次",
                    icon = Icons.Outlined.Refresh,
                    modifier = Modifier.weight(1f),
                    onClick = onCheckNow
                )
                GlassButton(
                    text = "停止盯防",
                    icon = Icons.Outlined.StopCircle,
                    modifier = Modifier.weight(1f),
                    onClick = onStopWatch
                )
            }
        }
    }
}

@Composable
private fun LeshuangFloorCard(
    floorName: String,
    machines: List<LeshuangMachine>,
    loading: Boolean,
    isPinned: Boolean,
    expandedSn: Int?,
    watchingSn: Int?,
    onToggleExpand: (Int) -> Unit,
    onRefresh: () -> Unit,
    onChangePin: () -> Unit,
    onPickTier: (LeshuangMachine, LeshuangPriceTier) -> Unit,
    onOpenWeChatPay: (LeshuangMachine) -> Unit,
    onWatchMachine: (LeshuangMachine) -> Unit,
    onOpenCustomTimer: (LeshuangMachine) -> Unit
) {
    val idleCount = machines.count { it.isIdle }
    GlassCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(floorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (loading) "正在刷新实时状态…" else "空闲 $idleCount / ${machines.size} 台",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (idleCount > 0) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onChangePin) {
                    Text(if (isPinned) "换楼层" else "设为常驻", style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = onRefresh, enabled = !loading) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (machines.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            machines.forEachIndexed { idx, m ->
                LeshuangMachineRow(
                    machine = m,
                    expanded = expandedSn == m.sn,
                    isWatching = watchingSn == m.sn,
                    onClick = { onToggleExpand(m.sn) },
                    onPickTier = { tier -> onPickTier(m, tier) },
                    onOpenWeChatPay = { onOpenWeChatPay(m) },
                    onWatch = { onWatchMachine(m) },
                    onCustomTimer = { onOpenCustomTimer(m) }
                )
                if (idx < machines.lastIndex) GlassDivider()
            }
        }
    }
}

@Composable
private fun LeshuangMachineRow(
    machine: LeshuangMachine,
    expanded: Boolean,
    isWatching: Boolean,
    onClick: () -> Unit,
    onPickTier: (LeshuangPriceTier) -> Unit,
    onOpenWeChatPay: () -> Unit,
    onWatch: () -> Unit,
    onCustomTimer: () -> Unit
) {
    val statusColor = when {
        machine.isIdle -> LiquidColors.Mint
        machine.state == LeshuangMachineState.RUNNING -> LiquidColors.Blue
        machine.state == LeshuangMachineState.RESERVED -> LiquidColors.Orange
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.LocalLaundryService,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${machine.sn} · ${machine.typeName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (machine.state == LeshuangMachineState.RUNNING && machine.remainingMinutes > 0) {
                        "运行中 · 剩 ${machine.remainingMinutes} 分"
                    } else {
                        machine.stateLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassChip(
                    label = if (isWatching) "盯防中（点此停止）" else "盯紧结束/空闲",
                    selected = isWatching,
                    accent = LiquidColors.Mint,
                    onClick = onWatch
                )
                GlassChip(
                    label = "自定义定时",
                    selected = false,
                    accent = LiquidColors.Orange,
                    onClick = onCustomTimer
                )
                machine.prices.forEach { tier ->
                    GlassChip(
                        label = String.format(Locale.US, "%s ¥%.2f", tier.name, tier.effectivePrice),
                        selected = machine.isIdle,
                        accent = if (machine.isIdle) LiquidColors.Blue else Color.Gray,
                        onClick = {
                            if (machine.isIdle) onPickTier(tier)
                        }
                    )
                }
                GlassChip(
                    label = "微信付款码",
                    selected = false,
                    accent = LiquidColors.Teal,
                    onClick = onOpenWeChatPay
                )
            }
        }
    }
}

/** 本地使用 ZXing Core 生成清晰二维码位图，零新增依赖。 */
private fun generateQrBitmap(content: String, sizePx: Int): ImageBitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 1
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val rowOffset = y * sizePx
        for (x in 0 until sizePx) {
            pixels[rowOffset + x] = if (matrix.get(x, y)) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()
