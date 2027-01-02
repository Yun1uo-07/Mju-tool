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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangMachineState
import com.mju.campus.data.leshuang.LeshuangPriceTier
import com.mju.campus.data.leshuang.OrderStage
import com.mju.campus.feature.washer.LaundryFeature
import com.mju.campus.notify.LeshuangWatchService
import com.mju.campus.notify.LeshuangWatchState
import com.mju.campus.notify.ReminderAlarms
import com.mju.campus.notify.WasherReminders
import com.mju.campus.ui.common.QrScanActivity
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassConfirmDialog
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.tabular
import java.util.Locale
import kotlinx.coroutines.launch

private data class WeChatQrAction(
    val title: String,
    val subtitle: String,
    val url: String,
    val tip: String,
    val reminderLabel: String? = null,
    val reminderMinutes: Int? = null,
    val machine: LeshuangMachine? = null
)

/** 设备列表、账号和订单由 LaundryFeature 持有。页面仅保留弹窗、输入与系统权限交互。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeshuangWasherPanel(laundry: LaundryFeature) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val feature = laundry.leshuang
    val state by feature.state.collectAsState()
    val config by laundry.leshuangConfig.collectAsState()
    val activeWatch by LeshuangWatchService.activeWatch.collectAsState()
    val district by feature.district.state.collectAsState()
    val pinned by feature.floor.state.collectAsState()
    val refreshingProfile = state.refreshing
    val loadingPinned = pinned.loading
    val loadingDistrict = district.loading
    val selectedDistrict = district.key
    val pinnedMachines = if (pinned.key == config.pinnedFloor) pinned.rows else emptyList()
    val districtMachines = district.rows
    val singleMachine = state.single
    var expandedSn by remember { mutableStateOf<Int?>(null) }
    var customTimerMachine by remember { mutableStateOf<LeshuangMachine?>(null) }
    var customMinutesInput by remember { mutableStateOf("35") }
    val ordering = state.ordering
    val stopping = state.stopping
    var dismissTarget by remember { mutableStateOf<LeshuangActiveOrder?>(null) }
    var showUnbindConfirm by remember { mutableStateOf(false) }
    var showManualSnDialog by remember { mutableStateOf(false) }
    var manualSnInput by remember { mutableStateOf("") }
    var showFloorPicker by remember { mutableStateOf(false) }
    var floorPickerDistrict by remember { mutableStateOf("1区") }
    val statusError = state.error
    var weChatQrDialog by remember { mutableStateOf<WeChatQrAction?>(null) }

    // 底部折叠高级设置：GitHub 配置同步 & 可选个人绑定
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var configUrlInput by remember(config.customConfigUrl) { mutableStateOf(config.customConfigUrl) }
    val syncingConfig = state.syncing
    var bindInput by remember { mutableStateOf("") }
    val bindBusy = state.binding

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
            feature.prepare(machine, tier)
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
            if (raw.isNotBlank()) feature.find(raw)
        }
    }

    DisposableEffect(lifecycleOwner, feature) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) feature.enter()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            feature.dismissSingle()
            feature.dismissPayment()
            feature.prepareStop(null)
        }
    }
    LaunchedEffect(feature) {
        feature.messages.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(config.isBound) { if (config.isBound) bindInput = "" }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // ==================== 1. 顶部状态 / 余额卡 ====================
        if (config.isBound) {
            GlassCard(
                level = GlassSurfaceLevel.HERO,
                tint = LiquidColors.Teal,
                contentPadding = PaddingValues(18.dp)
            ) {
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
                            style = MaterialTheme.typography.headlineMedium.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        val detailParts = buildList {
                            add(String.format(Locale.US, "现金 ¥%.2f · 赠送 ¥%.2f", config.lastCash, config.lastGift))
                            if (config.userName.isNotBlank()) add(config.userName)
                        }
                        Text(
                            detailParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        GlassIconButton(
                            enabled = !refreshingProfile,
                            contentDescription = "刷新余额",
                            onClick = feature::refreshBalance
                        ) {
                            if (refreshingProfile) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, tint = LiquidColors.Blue)
                            }
                        }
                        GlassIconButton(
                            contentDescription = "解绑个人账号",
                            onClick = { showUnbindConfirm = true }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = null,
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
            GlassCard(
                level = GlassSurfaceLevel.HERO,
                tint = LiquidColors.Teal,
                contentPadding = PaddingValues(16.dp)
            ) {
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
                    GlassIconButton(
                        enabled = !syncingConfig,
                        contentDescription = "重新同步 GitHub 配置",
                        onClick = { feature.syncConfig(force = true) }
                    ) {
                        if (syncingConfig) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = LiquidColors.Blue)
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
                        onClick = { feature.syncConfig(force = true) }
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
                onStopClick = { feature.prepareStop(active) },
                onDismissLocal = { dismissTarget = active },
                working = ordering || stopping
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
                Text(statusError, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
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
            pinned.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            LeshuangFloorCard(
                floorName = config.pinnedFloor,
                machines = if (config.onlyIdle) pinnedMachines.filter { it.isIdle } else pinnedMachines,
                loading = loadingPinned,
                isPinned = true,
                expandedSn = expandedSn,
                watchingSn = activeWatch?.sn,
                onToggleExpand = { sn -> expandedSn = if (expandedSn == sn) null else sn },
                onRefresh = { feature.floor.refresh(config.pinnedFloor) },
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
                        onClick = { feature.district.select(d) }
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
                    onClick = { feature.onlyIdle(!config.onlyIdle) }
                )
                GlassButton(
                    text = if (loadingDistrict) "查询中…" else "刷新「$selectedDistrict」状态",
                    primary = true,
                    enabled = !loadingDistrict,
                    icon = Icons.Outlined.Refresh,
                    onClick = { feature.district.refresh(selectedDistrict) }
                )
            }
        }

        district.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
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
                        onRefresh = { feature.district.refresh(selectedDistrict) },
                        onChangePin = { feature.selectFloor(floor) },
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
                        label = "留空默认拉取 ${feature.defaultUrl}",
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
                                feature.syncConfig(force = true, newAddress = configUrlInput)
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
                            },
                            label = "粘贴个人 userId（36 位 UUID）",
                            modifier = Modifier.fillMaxWidth()
                        )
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
                                }
                            )
                            GlassButton(
                                text = if (bindBusy) "绑定中…" else "绑定个人账号",
                                primary = true,
                                enabled = !bindBusy && bindInput.isNotBlank(),
                                modifier = Modifier.weight(1.2f),
                                onClick = {
                                    feature.bind(bindInput)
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
        GlassDialog(
            onDismissRequest = { weChatQrDialog = null },
            title = action.title,
            subtitle = action.subtitle,
            icon = Icons.Outlined.QrCode2,
            actions = {
                GlassButton(
                    text = "关闭",
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(0.85f),
                    onClick = { weChatQrDialog = null }
                )
                GlassButton(
                    text = "复制并打开微信",
                    icon = Icons.Outlined.ContentCopy,
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1.4f),
                    onClick = {
                        val u = action.url
                        weChatQrDialog = null
                        copyAndOpenWeChat(u, "链接已复制，在微信发给「文件传输助手」点开即可进入官方小程序")
                    }
                )
            }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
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
        }
    }

    // 单机扫码/手输详情底部抽屉
    singleMachine?.let { m ->
        GlassBottomSheet(
            onDismissRequest = { feature.dismissSingle() },
            title = "${m.address} · #${m.sn}",
            subtitle = "${m.typeName} · ${m.stateLabel}" +
                if (m.remainingMinutes > 0) "（剩 ${m.remainingMinutes} 分钟）" else ""
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (m.isIdle) "当前空闲，点选下方洗涤档位或直接去微信付款："
                    else "当前${m.stateLabel}，可开启盯防或设倒计时提醒：",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (m.isIdle) LiquidColors.Mint else LiquidColors.Orange,
                    fontWeight = FontWeight.SemiBold
                )
                if (m.prices.isEmpty()) {
                    Text(
                        "未获取到价格档位",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    m.prices.forEach { tier ->
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            level = GlassSurfaceLevel.SUBTLE,
                            enabled = m.isIdle,
                            onClick = if (m.isIdle) {
                                {
                                    feature.dismissSingle()
                                    handlePickTier(m, tier)
                                }
                            } else null,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${tier.name}（${tier.times} 分钟）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    String.format(Locale.US, "¥%.2f", tier.effectivePrice),
                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = if (m.isIdle) LiquidColors.Blue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                GlassButton(
                    text = "去微信付款",
                    icon = Icons.Outlined.QrCode2,
                    primary = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val target = m
                        feature.dismissSingle()
                        openMachinePayDialog(target)
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "盯紧结束",
                        icon = Icons.Outlined.NotificationsActive,
                        variant = GlassButtonVariant.SECONDARY,
                        size = GlassButtonSize.COMPACT,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val target = m
                            feature.dismissSingle()
                            startWatchMachine(target)
                        }
                    )
                    GlassButton(
                        text = "设倒计时",
                        variant = GlassButtonVariant.SECONDARY,
                        size = GlassButtonSize.COMPACT,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val target = m
                            feature.dismissSingle()
                            customMinutesInput = (target.remainingMinutes.takeIf { it > 0 } ?: 35).toString()
                            customTimerMachine = target
                        }
                    )
                }
            }
        }
    }

    // 自定义倒计时 / 自动盯防双模式弹窗（解决不确定各档位准确时长的问题）
    customTimerMachine?.let { m ->
        GlassDialog(
            onDismissRequest = { customTimerMachine = null },
            title = "洗衣结束提醒 · #${m.sn}",
            subtitle = "${m.address} · ${m.typeName}（当前${m.stateLabel}）",
            icon = Icons.Outlined.NotificationsActive,
            actions = {
                GlassButton(
                    text = "取消",
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(0.85f),
                    onClick = { customTimerMachine = null }
                )
                GlassButton(
                    text = "设倒计时闹钟",
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1.3f),
                    onClick = {
                        val mins = customMinutesInput.toIntOrNull()?.coerceIn(1, 240)
                        if (mins == null) {
                            Toast.makeText(context, "请输入 1 到 240 之间的分钟数", Toast.LENGTH_SHORT).show()
                            return@GlassButton
                        }
                        val label = "乐爽 ${m.address} #${m.sn}"
                        customTimerMachine = null
                        scheduleCustomTimer(label, mins)
                    }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "不确定这档要洗多久？推荐直接开启「状态盯防」，检测到机器停止运行/空闲会立刻响铃！也可选择下方倒计时：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
        }
    }

    // 已绑定个人账号时的双轨确认弹窗（余额直付 + 微信付款，严格保留防连点锁与核对说明）
    state.confirm?.let { selection ->
        val (machine, tier) = selection
        val enoughBalance = config.totalBalance + 1e-6 >= tier.effectivePrice
        GlassDialog(
            onDismissRequest = { if (!ordering) feature.dismissPayment() },
            title = if (enoughBalance) "选择付款方式并启动" else "余额不足，建议微信付款",
            icon = Icons.Outlined.AccountBalanceWallet,
            iconTint = if (enoughBalance) LiquidColors.Blue else LiquidColors.Orange,
            actions = {
                GlassButton(
                    text = "取消",
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    enabled = !ordering,
                    modifier = Modifier.weight(0.85f),
                    onClick = { feature.dismissPayment() }
                )
                if (enoughBalance) {
                    GlassButton(
                        text = if (ordering) "启动中…" else "余额直接启动",
                        variant = GlassButtonVariant.PRIMARY,
                        size = GlassButtonSize.COMPACT,
                        enabled = !ordering,
                        loading = ordering,
                        modifier = Modifier.weight(1.35f),
                        onClick = { feature.confirmPayment(selection) }
                    )
                } else {
                    GlassButton(
                        text = "去微信付款 / 充值",
                        variant = GlassButtonVariant.PRIMARY,
                        size = GlassButtonSize.COMPACT,
                        modifier = Modifier.weight(1.35f),
                        onClick = {
                            feature.dismissPayment()
                            openMachinePayDialog(machine, tier)
                        }
                    )
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "设备：${machine.address} · ${machine.sn}（${machine.typeName}）",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "模式：${tier.name}（约 ${tier.times} 分钟）",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    String.format(Locale.US, "费用：¥%.2f（当前余额 ¥%.2f）", tier.effectivePrice, config.totalBalance),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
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
                if (enoughBalance) {
                    GlassButton(
                        text = "改去微信官方付款",
                        icon = Icons.Outlined.QrCode2,
                        variant = GlassButtonVariant.TONAL,
                        size = GlassButtonSize.COMPACT,
                        enabled = !ordering,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            feature.dismissPayment()
                            openMachinePayDialog(machine, tier)
                        }
                    )
                }
            }
        }
    }

    // 停止运行确认弹窗
    state.stopTarget?.let { active ->
        GlassConfirmDialog(
            onDismissRequest = { if (!stopping) feature.prepareStop(null) },
            title = "确认结束运行？",
            message = "将向乐爽发送停止指令（设备 ${active.sn}）。若机器已经洗完，点击后也会同步清理本地运行记录。",
            confirmText = if (stopping) "停止中…" else "确认停止",
            onConfirm = { feature.confirmStop(active) },
            icon = Icons.Outlined.StopCircle,
            destructive = true,
            confirmLoading = stopping,
            confirmEnabled = !stopping
        )
    }

    // 手输 6 位设备号弹窗
    if (showManualSnDialog) {
        GlassDialog(
            onDismissRequest = { showManualSnDialog = false },
            title = "输入乐爽设备编号",
            icon = Icons.Outlined.Edit,
            actions = {
                GlassButton(
                    text = "取消",
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f),
                    onClick = { showManualSnDialog = false }
                )
                GlassButton(
                    text = "查询",
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val raw = manualSnInput.trim()
                        showManualSnDialog = false
                        manualSnInput = ""
                        feature.find(raw)
                    }
                )
            }
        ) {
            GlassTextField(
                value = manualSnInput,
                onValueChange = { manualSnInput = it },
                label = "6 位编号（如 801699）或二维码链接",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // 常驻楼层选择抽屉
    if (showFloorPicker) {
        val floors = LeshuangCatalog.floorsForDistrict(floorPickerDistrict)
        GlassBottomSheet(
            onDismissRequest = { showFloorPicker = false },
            title = "选择常驻宿舍楼层",
            subtitle = "选定后首页优先展示该楼层实时空闲状态"
        ) {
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
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(floors.size) { idx ->
                        val floor = floors[idx]
                        val count = LeshuangCatalog.BY_FLOOR[floor]?.size ?: 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    showFloorPicker = false
                                    feature.selectFloor(floor)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                floor,
                                fontWeight = if (floor == config.pinnedFloor) FontWeight.Bold else FontWeight.Normal,
                                color = if (floor == config.pinnedFloor) LiquidColors.Blue else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "$count 台",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // 不确定订单本地记录清除二次核对弹窗
    dismissTarget?.let { target ->
        GlassConfirmDialog(
            onDismissRequest = { dismissTarget = null },
            title = "清除这条本地记录？",
            message = "请先在乐爽官方页面核对 ${target.sn} 的订单、扣款和运行状态。清除本地记录不会退款或关停设备。",
            confirmText = "已核对，清除记录",
            onConfirm = {
                feature.dismissOrder(target)
                dismissTarget = null
            },
            destructive = true
        )
    }

    // 解绑个人账号确认弹窗
    if (showUnbindConfirm) {
        GlassConfirmDialog(
            onDismissRequest = { showUnbindConfirm = false },
            title = "解绑个人乐爽账号",
            message = "解绑仅清除本机加密保存的个人 userId，保留常驻楼层并退回免登录查空闲模式。",
            confirmText = "确认解绑",
            onConfirm = {
                showUnbindConfirm = false
                feature.bind(null)
            },
            icon = Icons.AutoMirrored.Outlined.Logout,
            destructive = true
        )
    }
}

@Composable
private fun LeshuangActiveOrderCard(
    order: LeshuangActiveOrder,
    working: Boolean,
    stopping: Boolean,
    onScheduleReminder: (Int) -> Unit,
    onStopClick: () -> Unit,
    onDismissLocal: () -> Unit
) {
    if (order.stage != OrderStage.RUNNING) {
        GlassCard(
            level = GlassSurfaceLevel.HERO,
            tint = LiquidColors.Orange,
            contentPadding = PaddingValues(16.dp)
        ) {
            Text(
                "${order.address} ${order.sn} · " + if (working) "正在处理" else "订单状态待核对",
                fontWeight = FontWeight.Bold
            )
            if (!working) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "请到乐爽官方页面核对订单与扣款，避免重复支付。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                GlassTextButton(text = "清除本地记录", color = LiquidColors.Orange, onClick = onDismissLocal)
            }
        }
        return
    }
    val elapsedMin = ((System.currentTimeMillis() - order.startedAtMillis) / 60_000L).toInt().coerceAtLeast(0)
    val remainMin = (order.durationMinutes - elapsedMin).coerceAtLeast(0)

    GlassCard(
        level = GlassSurfaceLevel.HERO,
        tint = LiquidColors.Blue,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${if (remainMin > 0) "预计运行中" else "预计已结束"} · ${order.address} ${order.sn}",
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
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!working) {
                GlassTextButton(text = "清除卡片", onClick = onDismissLocal)
            }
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
                variant = GlassButtonVariant.DESTRUCTIVE,
                enabled = !stopping,
                loading = stopping,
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GlassTextButton(
                    text = if (isPinned) "换楼层" else "设为常驻",
                    onClick = onChangePin
                )
                GlassIconButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    contentDescription = "刷新楼层设备状态"
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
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
