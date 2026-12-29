package com.mju.campus.ui.washer

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherRecord
import com.mju.campus.feature.washer.LaundryFeature
import com.mju.campus.feature.washer.LoginMode
import com.mju.campus.feature.washer.StartChannel
import com.mju.campus.feature.washer.StartConfirmation
import com.mju.campus.notify.WasherReminders
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

private val COMMON_WASH_MODES = listOf(
    1 to "强力洗",
    2 to "标准洗",
    3 to "快速洗",
    4 to "单脱水",
    8 to "洁桶"
)

private val WATER_LEVELS = listOf(
    1 to "低水位",
    2 to "中水位",
    3 to "高水位"
)

private class WasherEntry(laundry: LaundryFeature) : ViewModel() {
    val session = laundry.newSession(viewModelScope)
    override fun onCleared() = session.leave()
}

@Composable
fun WasherScreen(laundry: LaundryFeature, onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val model = viewModel { WasherEntry(laundry) }
    val session = model.session
    val state by session.state.collectAsState()
    val auth = session.auth
    val login by auth.state.collectAsState()
    val config by laundry.washerConfig.collectAsState()
    val platform by laundry.washerPlatform.collectAsState()
    val leshuangConfig by laundry.leshuangConfig.collectAsState()
    val loggedIn = state.loggedIn
    val device = state.data.device
    val balance = state.data.balance
    val priceTable = state.data.prices
    val records = state.data.records
    val loading = state.loading
    val error = state.error
    val actionMsg = state.message
    val starting = state.starting
    val bleStatusText = state.linkLabel
    val bleState = state.reading
    val authLoading = login.sending
    val captcha = login.captcha
    val captchaLoading = login.captchaLoading
    val authError = login.error
    val smsSentTip = login.smsTip

    var loginMode by rememberSaveable { mutableStateOf(LoginMode.PASSWORD) }
    var phoneInput by rememberSaveable { mutableStateOf(config.phone) }
    var passwordInput by remember { mutableStateOf("") }
    var captchaCode by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf("") }
    // 切换设备弹窗
    var showSwitchDevice by remember { mutableStateOf(false) }
    var switchDeviceInput by remember { mutableStateOf(config.deviceName) }

    // 启动洗衣选项
    var selectedMode by rememberSaveable { mutableIntStateOf(2) }
    var selectedLevel by rememberSaveable { mutableIntStateOf(3) }
    var confirmation by remember { mutableStateOf<StartConfirmation?>(null) }
    // 洗完提醒闹钟
    var reminderAtMillis by rememberSaveable { mutableLongStateOf(0L) }
    var pendingBleAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val blePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = grants.values.all { it }
        if (allGranted) {
            pendingBleAction?.invoke()
        } else {
            Toast.makeText(context, "未授予蓝牙权限，无法使用近场直连", Toast.LENGTH_SHORT).show()
        }
        pendingBleAction = null
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun ensureBlePermissions(action: () -> Unit) {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingBleAction = action
            blePermLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(owner, platform) {
        if (platform != "leshuang") owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            session.enter()
            try {
                awaitCancellation()
            } finally {
                session.leave()
            }
        }
    }
    LaunchedEffect(loggedIn, loginMode, platform, state.initialized) {
        if (loggedIn) {
            passwordInput = ""
            smsCode = ""
            tokenInput = ""
        } else if (state.initialized && platform != "leshuang" && loginMode != LoginMode.TOKEN && captcha == null) {
            auth.loadImage()
        }
    }
    LaunchedEffect(captcha) { captchaCode = "" }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = "宿舍洗衣机",
                subtitle = if (platform == "leshuang") {
                    if (leshuangConfig.isBound) {
                        listOf(
                            leshuangConfig.pinnedFloor.ifBlank { "乐爽洗衣" },
                            String.format(Locale.US, "余额 ¥%.2f", leshuangConfig.totalBalance)
                        ).joinToString(" · ")
                    } else {
                        "乐爽洗衣机 & 烘干机 · 107 台设备实时空闲与余额下单"
                    }
                } else if (loggedIn) {
                    val devLabel = device?.name?.ifBlank { config.deviceName } ?: config.deviceName
                    if (devLabel.isNotBlank()) "小依 · 设备 $devLabel" else "小依账号已登录"
                } else {
                    "支持小依与乐爽双平台洗衣机，查状态与一键启动"
                },
                onBack = onBack
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassCard(contentPadding = PaddingValues(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassChip(
                        label = "小依洗衣机",
                        selected = platform != "leshuang",
                        accent = LiquidColors.Blue,
                        modifier = Modifier.weight(1f),
                        onClick = { laundry.setWasherPlatform("xiaoyi") }
                    )
                    GlassChip(
                        label = "乐爽洗衣 / 烘干",
                        selected = platform == "leshuang",
                        accent = LiquidColors.Teal,
                        modifier = Modifier.weight(1f),
                        onClick = { laundry.setWasherPlatform("leshuang") }
                    )
                }
            }

            if (platform == "leshuang") {
                LeshuangWasherPanel(laundry = laundry)
            } else if (!loggedIn) {
                // ==================== 未登录：小依账号登录卡 ====================
                GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(18.dp)) {
                    Text("登录小依洗衣机账号", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "账号与计费完全走小依官方服务，会话 Token 使用系统 Keystore 加密仅存本机，不随云备份外泄。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LoginMode.entries.forEach { mode ->
                            GlassChip(
                                label = mode.label,
                                selected = loginMode == mode,
                                onClick = {
                                    loginMode = mode
                                    auth.clearError()
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    GlassTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it.filter(Char::isDigit).take(11) },
                        label = "手机号",
                        keyboardType = KeyboardType.Phone,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (loginMode == LoginMode.PASSWORD) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("小依账号密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (loginMode == LoginMode.PASSWORD || loginMode == LoginMode.SMS) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassTextField(
                                value = captchaCode,
                                onValueChange = { captchaCode = it.take(6) },
                                label = "图形验证码",
                                modifier = Modifier.weight(1f)
                            )
                            val bmp = remember(captcha?.imageBytes) {
                                captcha?.imageBytes?.let {
                                    runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull()
                                }
                            }
                            Box(
                                Modifier
                                    .width(108.dp)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.72f))
                                    .border(0.8.dp, LiquidColors.Blue.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                    .clickable(enabled = !captchaLoading) {
                                        auth.clearError()
                                        auth.loadImage()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    captchaLoading -> CircularProgressIndicator(
                                        Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = LiquidColors.Blue
                                    )
                                    bmp != null -> Image(
                                        bitmap = bmp,
                                        contentDescription = "点击刷新验证码",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                    else -> Text(
                                        "点此获取",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = LiquidColors.Blue,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    if (loginMode == LoginMode.SMS) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassTextField(
                                value = smsCode,
                                onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                                label = "短信验证码",
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "发短信",
                                enabled = !authLoading && !captchaLoading && phoneInput.length == 11 && captcha != null && captchaCode.isNotBlank(),
                                onClick = {
                                    auth.sendCode(phoneInput, captchaCode)
                                },
                                modifier = Modifier.width(104.dp)
                            )
                        }
                        smsSentTip?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, style = MaterialTheme.typography.labelSmall, color = LiquidColors.Mint)
                        }
                    }

                    if (loginMode == LoginMode.TOKEN) {
                        Spacer(Modifier.height(10.dp))
                        GlassTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it.trim() },
                            label = "32 位会话 Token",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    authError?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                    }

                    Spacer(Modifier.height(14.dp))
                    GlassButton(
                        text = if (authLoading) "登录中…" else "登录并同步设备",
                        primary = true,
                        enabled = !authLoading && !captchaLoading && phoneInput.length == 11,
                        onClick = {
                            auth.login(loginMode, phoneInput, passwordInput, captchaCode, smsCode, tokenInput)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                // ==================== 已登录：1. 设备实时状态主卡 ====================
                val cur = device
                val displayDevName = cur?.name?.ifBlank { config.deviceName } ?: config.deviceName
                val displayStatusCode = cur?.statusCode ?: config.lastStatusCode
                val displayLeftMin = cur?.leftMinutes ?: config.lastLeftMinutes
                val isRunning = displayStatusCode == 2

                GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidColors.Blue.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.LocalLaundryService,
                                contentDescription = null,
                                tint = LiquidColors.Blue,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (displayDevName.isNotBlank()) "洗衣机 $displayDevName" else "未绑定设备",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                buildString {
                                    append(cur?.areaName?.ifBlank { config.areaName } ?: config.areaName.ifBlank { "宿舍区" })
                                    if (cur != null && cur.firmwareVersion.isNotBlank()) {
                                        append(" · v${cur.firmwareVersion}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            text = when {
                                cur == null && displayStatusCode < 0 -> "待同步"
                                cur != null && !cur.online -> "离线"
                                else -> WasherDevice.statusLabel(displayStatusCode)
                            },
                            color = when {
                                cur != null && !cur.online -> LiquidColors.Orange
                                isRunning -> LiquidColors.Blue
                                displayStatusCode in 4..8 -> LiquidColors.Red
                                else -> LiquidColors.Mint
                            }
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    if (loading && cur == null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.2.dp, color = LiquidColors.Blue)
                            Spacer(Modifier.width(10.dp))
                            Text("正在连接小依服务同步设备状态…", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (isRunning) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                            Text(
                                displayLeftMin.toString(),
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp),
                                color = LiquidColors.Blue
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "分钟后完成",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            if (cur != null) {
                                StatusPill(
                                    text = "${cur.washModeText} · ${cur.washStageText}",
                                    color = LiquidColors.Indigo
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val hasActiveReminder = reminderAtMillis > System.currentTimeMillis()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(
                                text = if (hasActiveReminder) {
                                    "已设 ${formatClock(reminderAtMillis)} 取衣提醒"
                                } else {
                                    "洗完提醒我取衣"
                                },
                                icon = if (hasActiveReminder) Icons.Outlined.NotificationsOff else Icons.Outlined.NotificationsActive,
                                primary = !hasActiveReminder,
                                onClick = {
                                    if (hasActiveReminder) {
                                        WasherReminders.cancel(context)
                                        reminderAtMillis = 0L
                                        Toast.makeText(context, "已取消取衣提醒", Toast.LENGTH_SHORT).show()
                                    } else {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        val mins = displayLeftMin.coerceAtLeast(1)
                                        val targetAt = WasherReminders.schedule(context, displayDevName, mins)
                                        reminderAtMillis = targetAt
                                        Toast.makeText(
                                            context,
                                            "已设好约 $mins 分钟后（${formatClock(targetAt)}）提醒取衣",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Text(
                            when {
                                displayDevName.isBlank() -> "当前账号未绑定活跃设备，请点击下方「切换设备」输入机器编号。"
                                cur != null && !cur.online -> "设备当前离线，可走近洗衣机使用「蓝牙近场直连」查看状态。"
                                else -> "机器当前空闲，可选择下方模式与水位启动洗衣。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (config.lastCheck > 0L) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "更新于 ${formatDateTime(config.lastCheck)}" +
                                if (isRunning) " · 每 10 秒自动刷新" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                    }
                    actionMsg?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Mint)
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton(
                            text = if (loading) "刷新中…" else "刷新状态",
                            icon = Icons.Outlined.Refresh,
                            enabled = !loading,
                            primary = !isRunning,
                            onClick = { session.refresh() },
                            modifier = Modifier.weight(1.1f)
                        )
                        GlassButton(
                            text = "切换设备",
                            onClick = {
                                switchDeviceInput = displayDevName
                                showSwitchDevice = true
                            },
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }

                // ==================== 2. 余额、月卡与价格表 ====================
                val bal = balance
                val remainDays = cur?.remainDays ?: bal?.deviceRemainDays ?: config.lastRemainDays
                val remainMoney = bal?.remainMoney ?: config.lastRemainMoney
                val cardCounts = bal?.cardCounts ?: 0

                GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("月卡与账户余额", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        GlassTextButton(
                            text = "退出登录",
                            onClick = {
                                if (starting) return@GlassTextButton
                                session.logout()
                                Toast.makeText(context, "已退出小依账号", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = "包月剩余",
                            value = if (remainDays > 0) "$remainDays 天" else "未开通",
                            color = if (remainDays > 0) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "钱包余额",
                            value = "${formatMoney(remainMoney)} 元",
                            color = LiquidColors.Blue,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "洗衣次卡",
                            value = "$cardCounts 次",
                            color = LiquidColors.Purple,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    priceTable?.let { pt ->
                        Spacer(Modifier.height(10.dp))
                        GlassDivider(alpha = 0.16f)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            buildString {
                                append("单次参考价：强洗 ¥${formatMoney(pt.strong)} · 标准 ¥${formatMoney(pt.standard)} · 快洗 ¥${formatMoney(pt.fast)} · 脱水 ¥${formatMoney(pt.drain)}")
                                if (pt.monthlyTotal > 0 && pt.monthlyDays > 0) {
                                    append("\n包月套餐：¥${formatMoney(pt.monthlyTotal)} / ${pt.monthlyDays} 天")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "余额、月卡续费与支付请前往「小依」官方 App 操作，本页面不经手资金。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // ==================== 3. 洗衣控制（联网 + 蓝牙近场） ====================
                if (displayDevName.isNotBlank()) {
                    GlassCard(tint = LiquidColors.Indigo, contentPadding = PaddingValues(18.dp)) {
                        Text("选择模式与水位", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            COMMON_WASH_MODES.forEach { (modeCode, label) ->
                                val mins = cur?.durationMinutes(modeCode)
                                val chipLabel = if (mins != null && modeCode != 8) "$label ${mins}分" else label
                                GlassChip(
                                    label = chipLabel,
                                    selected = selectedMode == modeCode,
                                    accent = LiquidColors.Indigo,
                                    onClick = { selectedMode = modeCode }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WATER_LEVELS.forEach { (lv, label) ->
                                GlassChip(
                                    label = label,
                                    selected = selectedLevel == lv,
                                    accent = LiquidColors.Blue,
                                    onClick = { selectedLevel = lv }
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        val lockHint = when {
                            isRunning -> "当前洗衣机正在运行中（剩余 ${displayLeftMin} 分钟），待本轮完成回到「待机空闲」后即可点击启动"
                            cur == null -> "正在等待同步设备在线状态，请先点上方「刷新状态」"
                            !cur.online -> "设备当前离线，无法联网启动；可走近洗衣机使用「蓝牙启动」"
                            else -> null
                        }
                        if (lockHint != null) {
                            Text(
                                lockHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isRunning) LiquidColors.Blue else LiquidColors.Orange
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(
                                text = if (starting) "下发中…" else "联网启动",
                                icon = Icons.Outlined.Wifi,
                                primary = true,
                                enabled = !starting && cur?.online == true && !isRunning,
                                onClick = { confirmation = session.prepare(selectedMode, selectedLevel, StartChannel.ONLINE) },
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "蓝牙启动",
                                icon = Icons.Outlined.PlayArrow,
                                enabled = !starting && !isRunning && cur != null,
                                onClick = { confirmation = session.prepare(selectedMode, selectedLevel, StartChannel.BLUETOOTH) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        GlassDivider(alpha = 0.16f)
                        Spacer(Modifier.height(10.dp))

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (state.connected) {
                                    Icons.Outlined.BluetoothConnected
                                } else {
                                    Icons.Outlined.Bluetooth
                                },
                                contentDescription = null,
                                tint = if (state.connected) {
                                    LiquidColors.Mint
                                } else {
                                    LiquidColors.Blue
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "蓝牙近场状态：$bleStatusText",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                bleState?.let { st ->
                                    Text(
                                        "${st.deviceStateText} · ${st.washingStateText} · 剩余 ${st.leftMinutes} 分",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiquidColors.Blue
                                    )
                                }
                            }
                            GlassChip(
                                label = if (!state.linkActive) "近场连接" else "断开",
                                selected = state.linkActive,
                                onClick = {
                                    if (!state.linkActive) {
                                        ensureBlePermissions {
                                            session.monitor(displayDevName)
                                        }
                                    } else {
                                        session.disconnect()
                                    }
                                }
                            )
                        }
                    }
                }

                // ==================== 4. 近期洗衣记录 ====================
                GlassCard(contentPadding = PaddingValues(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = null,
                            tint = LiquidColors.Purple,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("近期洗衣记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (records.isNotEmpty()) {
                            Text(
                                "最近 ${records.size} 条",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (records.isEmpty()) {
                        Text(
                            "暂无洗衣记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    } else {
                        records.forEachIndexed { idx, rec ->
                            WashRecordRow(rec)
                            if (idx < records.lastIndex) GlassDivider(alpha = 0.16f)
                        }
                    }
                }

                Text(
                    "数据来自小依校园洗衣平台，启动指令经由官方服务端鉴权与计费。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    // 切换设备编号弹窗
    if (showSwitchDevice) {
        AlertDialog(
            onDismissRequest = { showSwitchDevice = false },
            title = { Text("切换洗衣机编号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "输入机身二维码下方的纯数字编号（即小依设备名），即可切换查看状态与控制。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = switchDeviceInput,
                        onValueChange = { switchDeviceInput = it.trim() },
                        singleLine = true,
                        label = { Text("设备编号") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = switchDeviceInput.isNotBlank(),
                    onClick = {
                        val target = switchDeviceInput.trim()
                        showSwitchDevice = false
                        session.refresh(target)
                    }
                ) { Text("切换并查询") }
            },
            dismissButton = {
                TextButton(onClick = { showSwitchDevice = false }) { Text("取消") }
            }
        )
    }

    // 启动二次确认弹窗（避免误触扣费）
    confirmation?.let { choice ->
        val devName = choice.deviceName
        val modeLabel = WasherDevice.modeLabel(choice.mode)
        val levelLabel = WasherDevice.levelLabel(choice.level)
        val channelLabel = if (choice.channel == StartChannel.ONLINE) "小依云端联网启动" else "云端授信蓝牙近场启动"
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("确认启动洗衣机？") },
            text = {
                Text(
                    "设备：$devName\n模式：$modeLabel · $levelLabel\n方式：$channelLabel\n\n" +
                        "启动后将按小依账号当前月卡 / 次卡 / 余额规则由官方服务端计费，请确认衣物已放入且门盖已关好。",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    if (choice.channel == StartChannel.ONLINE) session.confirm(choice)
                    else ensureBlePermissions { session.confirm(choice) }
                }) { Text("确认启动") }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun WashRecordRow(rec: WasherRecord) {
    val badgeColor = when {
        rec.isRunning -> LiquidColors.Blue
        rec.isRefunded -> LiquidColors.Orange
        rec.isDone -> LiquidColors.Mint
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                rec.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                buildString {
                    if (rec.deviceName.isNotBlank()) append("设备 ${rec.deviceName} · ")
                    append(rec.statusTime.ifBlank { rec.begTime.ifBlank { "—" } })
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                rec.statusText.ifBlank { "已记录" },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = badgeColor
            )
            Text(
                if (rec.realPay > 0.0) "¥${formatMoney(rec.realPay)}" else "月卡/¥0.00",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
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
private fun StatusPill(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.30f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
    }
}

private fun formatMoney(value: Double): String = String.format(Locale.CHINA, "%.2f", value)

private fun formatDateTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

private fun formatClock(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
