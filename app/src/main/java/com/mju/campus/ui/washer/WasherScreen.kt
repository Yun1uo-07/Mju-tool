package com.mju.campus.ui.washer

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.mju.campus.data.SecureStore
import com.mju.campus.data.washer.WasherBalance
import com.mju.campus.data.washer.WasherBleController
import com.mju.campus.data.washer.WasherBleState
import com.mju.campus.data.washer.WasherCaptcha
import com.mju.campus.data.washer.WasherDevice
import com.mju.campus.data.washer.WasherHttpClient
import com.mju.campus.data.washer.WasherPriceTable
import com.mju.campus.data.washer.WasherRecord
import com.mju.campus.data.washer.WasherTcpClient
import com.mju.campus.notify.WasherReminders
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LoginMode(val label: String) {
    PASSWORD("密码登录"),
    SMS("短信验证码"),
    TOKEN("Token 导入")
}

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

@Composable
fun WasherScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by vm.washerConfig.collectAsState()
    val tokenEnc by vm.washerTokenEnc.collectAsState()
    val platform by vm.washerPlatform.collectAsState()
    val leshuangConfig by vm.leshuangConfig.collectAsState()
    val token = remember(tokenEnc) {
        if (tokenEnc.isBlank()) "" else runCatching { SecureStore.decrypt(tokenEnc) }.getOrDefault("")
    }
    val loggedIn = config.isLoggedIn && token.isNotBlank()

    // 登录表单状态
    var loginMode by rememberSaveable { mutableStateOf(LoginMode.PASSWORD) }
    var phoneInput by rememberSaveable { mutableStateOf(config.phone) }
    var passwordInput by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<WasherCaptcha?>(null) }
    var captchaCode by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var smsSentTip by remember { mutableStateOf<String?>(null) }
    var tokenInput by remember { mutableStateOf("") }
    var captchaLoading by remember { mutableStateOf(false) }
    var authLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    // 设备 / 余额 / 策略 / 记录状态
    var device by remember { mutableStateOf<WasherDevice?>(null) }
    var balance by remember { mutableStateOf<WasherBalance?>(null) }
    var priceTable by remember { mutableStateOf<WasherPriceTable?>(null) }
    var records by remember { mutableStateOf<List<WasherRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionMsg by remember { mutableStateOf<String?>(null) }

    // 切换设备弹窗
    var showSwitchDevice by remember { mutableStateOf(false) }
    var switchDeviceInput by remember { mutableStateOf(config.deviceName) }

    // 启动洗衣选项
    var selectedMode by rememberSaveable { mutableIntStateOf(2) }
    var selectedLevel by rememberSaveable { mutableIntStateOf(3) }
    var confirmStartKind by remember { mutableStateOf<String?>(null) } // "online" | "ble"
    var starting by remember { mutableStateOf(false) }

    // 洗完提醒闹钟
    var reminderAtMillis by rememberSaveable { mutableLongStateOf(0L) }

    // BLE 近场控制器
    val bleController = remember(context) { WasherBleController(context.applicationContext) }
    var blePhase by remember { mutableStateOf(WasherBleController.LinkPhase.IDLE) }
    var bleStatusText by remember { mutableStateOf("未连接") }
    var bleState by remember { mutableStateOf<WasherBleState?>(null) }
    var pendingBleAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(bleController) {
        bleController.onPhaseChanged = { phase, msg ->
            blePhase = phase
            bleStatusText = msg
        }
        bleController.onState = { st ->
            bleState = st
            val cur = device
            if (cur != null && st.deviceState >= 0) {
                device = cur.copy(
                    statusCode = st.deviceState,
                    washStatus = if (st.washingState >= 0) st.washingState else cur.washStatus,
                    leftMinutes = st.leftMinutes
                )
            }
        }
        bleController.onError = { err ->
            starting = false
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        }
        bleController.onStartSucceeded = { msg ->
            starting = false
            actionMsg = msg
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
        onDispose {
            bleController.close()
        }
    }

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

    fun refreshAll(overrideDeviceName: String? = null, quiet: Boolean = false) {
        if (!loggedIn) return
        scope.launch {
            if (!quiet) {
                loading = true
                error = null
            }
            try {
                val snap = withContext(Dispatchers.IO) {
                    val targetName = overrideDeviceName?.trim()?.takeIf { it.isNotBlank() }
                        ?: config.deviceName.takeIf { it.isNotBlank() }

                    var activeDev: WasherDevice? = null
                    if (targetName != null) {
                        // 优先 TCP CMD06 查实时运行状态，失败回退 HTTP getDevice
                        activeDev = runCatching { WasherTcpClient.queryDeviceStatus(token, targetName) }.getOrNull()
                            ?: runCatching { WasherHttpClient.getDevice(config.phone, token, targetName) }.getOrNull()
                    }
                    if (activeDev == null) {
                        val tcpList = runCatching { WasherTcpClient.fetchDevices(token) }.getOrDefault(emptyList())
                        activeDev = tcpList.firstOrNull { it.online } ?: tcpList.firstOrNull()
                    }
                    if (activeDev != null && activeDev.name.isNotBlank()) {
                        // 用 getDevice 补齐固件/包月字段（若 TCP 未带全）
                        val httpDev = runCatching {
                            WasherHttpClient.getDevice(config.phone, token, activeDev.name)
                        }.getOrNull()
                        if (httpDev != null && activeDev.remainDays == 0 && httpDev.remainDays > 0) {
                            activeDev = activeDev.copy(remainDays = httpDev.remainDays)
                        }
                    }

                    val areaCode = activeDev?.areaCode?.takeIf { it.isNotBlank() } ?: config.areaCode
                    val bal = runCatching {
                        WasherHttpClient.getUserInfo(config.phone, token, areaCode, activeDev)
                    }.getOrNull()
                    val strat = activeDev?.name?.takeIf { it.isNotBlank() }?.let { devName ->
                        runCatching { WasherHttpClient.getStrategy(config.phone, token, devName) }.getOrNull()
                    }
                    val hist = runCatching {
                        WasherHttpClient.getHistory(config.phone, token, page = 1, size = 15)
                    }.getOrDefault(emptyList())
                    Quad(activeDev, bal, strat, hist)
                }
                if (snap.first != null) device = snap.first
                if (snap.second != null) balance = snap.second
                if (snap.third != null) priceTable = snap.third
                records = snap.fourth
                if (snap.first != null || snap.second != null) {
                    vm.updateWasherSnapshot(snap.first, snap.second)
                }
            } catch (e: Exception) {
                if (!quiet) error = e.message ?: "刷新洗衣机状态失败"
            } finally {
                if (!quiet) loading = false
            }
        }
    }

    // 进入页面自动刷新
    LaunchedEffect(loggedIn, config.deviceName) {
        if (loggedIn) {
            refreshAll()
        }
    }

    // 运行中每 10 秒自动静默轮询剩余分钟
    LaunchedEffect(loggedIn, device?.name, device?.statusCode) {
        val dev = device ?: return@LaunchedEffect
        if (!loggedIn || !dev.isRunning) return@LaunchedEffect
        while (true) {
            delay(10_000L)
            refreshAll(overrideDeviceName = dev.name, quiet = true)
        }
    }

    fun loadCaptchaImage(forceNewUuid: Boolean = true) {
        scope.launch {
            captchaLoading = true
            try {
                val targetUuid = if (forceNewUuid) null else captcha?.uuid
                captcha = withContext(Dispatchers.IO) { WasherHttpClient.fetchCaptcha(targetUuid) }
                captchaCode = ""
            } catch (e: Exception) {
                authError = e.message ?: "获取图形验证码失败"
            } finally {
                captchaLoading = false
            }
        }
    }

    // 未登录切到密码/短信页时自动拉取图形验证码
    LaunchedEffect(loggedIn, loginMode) {
        if (!loggedIn && (loginMode == LoginMode.PASSWORD || loginMode == LoginMode.SMS) && captcha == null) {
            loadCaptchaImage(forceNewUuid = true)
        }
    }

    fun triggerOnlineStart() {
        val dev = device ?: return
        scope.launch {
            starting = true
            actionMsg = null
            error = null
            try {
                val payCategory = if (dev.remainDays > 0) 5 else 1
                val msg = withContext(Dispatchers.IO) {
                    if (dev.isCatOne) {
                        WasherHttpClient.controlOnline(
                            phone = config.phone,
                            token = token,
                            deviceName = dev.name,
                            washingMode = selectedMode,
                            waterLevel = selectedLevel
                        )
                    } else {
                        // Legacy/普通联网机优先走小依官方 TCP CMD08（自动按月卡/按次计费），失败时回退 HTTP
                        val tcpRes = runCatching {
                            WasherTcpClient.sendOnlineControl(
                                token = token,
                                device = dev,
                                washingMode = selectedMode,
                                waterLevel = selectedLevel,
                                payCategory = payCategory
                            )
                        }
                        if (tcpRes.isSuccess) {
                            val payLabel = if (payCategory == 5) "包月卡" else "余额/次卡"
                            "联网启动指令已下发（$payLabel），请留意洗衣机响应"
                        } else {
                            WasherHttpClient.controlOnline(
                                phone = config.phone,
                                token = token,
                                deviceName = dev.name,
                                washingMode = selectedMode,
                                waterLevel = selectedLevel
                            )
                        }
                    }
                }
                actionMsg = msg
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                delay(1800L)
                refreshAll(overrideDeviceName = dev.name, quiet = true)
            } catch (e: Exception) {
                error = e.message ?: "联网启动失败"
            } finally {
                starting = false
            }
        }
    }

    fun triggerCloudBleStart() {
        val dev = device ?: return
        ensureBlePermissions {
            starting = true
            actionMsg = null
            error = null
            bleController.connectAndStartWithCloudAuth(
                WasherBleController.CloudStartRequest(
                    phone = config.phone,
                    token = token,
                    deviceName = dev.name,
                    washingMode = selectedMode,
                    waterLevel = selectedLevel
                )
            )
        }
    }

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
                        onClick = { vm.setWasherPlatform("xiaoyi") }
                    )
                    GlassChip(
                        label = "乐爽洗衣 / 烘干",
                        selected = platform == "leshuang",
                        accent = LiquidColors.Teal,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.setWasherPlatform("leshuang") }
                    )
                }
            }

            if (platform == "leshuang") {
                LeshuangWasherPanel(vm = vm)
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
                                    authError = null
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
                                        authError = null
                                        loadCaptchaImage(forceNewUuid = true)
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
                                enabled = !authLoading && phoneInput.length == 11 && captcha != null && captchaCode.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        authLoading = true
                                        authError = null
                                        try {
                                            val msg = withContext(Dispatchers.IO) {
                                                WasherHttpClient.sendSmsCode(
                                                    phoneInput,
                                                    captcha!!.uuid,
                                                    captchaCode
                                                )
                                            }
                                            smsSentTip = msg
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        } catch (e: Exception) {
                                            authError = e.message ?: "发送短信验证码失败"
                                            loadCaptchaImage(forceNewUuid = false)
                                        } finally {
                                            authLoading = false
                                        }
                                    }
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
                        enabled = !authLoading && phoneInput.length == 11,
                        onClick = {
                            scope.launch {
                                authLoading = true
                                authError = null
                                try {
                                    val res = withContext(Dispatchers.IO) {
                                        when (loginMode) {
                                            LoginMode.PASSWORD -> {
                                                val cap = captcha ?: error("请先点击右侧获取图形验证码")
                                                if (passwordInput.isBlank()) error("请输入密码")
                                                if (captchaCode.isBlank()) error("请输入图形验证码")
                                                WasherHttpClient.loginWithPassword(
                                                    phoneInput, passwordInput, cap.uuid, captchaCode
                                                )
                                            }
                                            LoginMode.SMS -> {
                                                val cap = captcha ?: error("请先获取图形验证码并发送短信")
                                                if (smsCode.isBlank()) error("请输入短信验证码")
                                                WasherHttpClient.loginWithSms(phoneInput, cap.uuid, smsCode)
                                            }
                                            LoginMode.TOKEN -> {
                                                if (tokenInput.length < 16) error("请输入有效 Token")
                                                WasherHttpClient.autoLogin(phoneInput, tokenInput)
                                            }
                                        }
                                    }
                                    vm.saveWasherSession(res)
                                    Toast.makeText(context, "小依账号登录成功", Toast.LENGTH_SHORT).show()
                                } catch (e: Exception) {
                                    authError = e.message ?: "登录失败，请检查账号或验证码"
                                    if (loginMode == LoginMode.PASSWORD) {
                                        loadCaptchaImage(forceNewUuid = false)
                                    }
                                } finally {
                                    authLoading = false
                                }
                            }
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
                            onClick = { refreshAll() },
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
                                bleController.close()
                                vm.clearWasherSession()
                                device = null
                                balance = null
                                priceTable = null
                                records = emptyList()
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
                                onClick = { confirmStartKind = "online" },
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "蓝牙启动",
                                icon = Icons.Outlined.PlayArrow,
                                enabled = !starting && !isRunning,
                                onClick = { confirmStartKind = "ble" },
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
                                if (blePhase == WasherBleController.LinkPhase.CONNECTED) {
                                    Icons.Outlined.BluetoothConnected
                                } else {
                                    Icons.Outlined.Bluetooth
                                },
                                contentDescription = null,
                                tint = if (blePhase == WasherBleController.LinkPhase.CONNECTED) {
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
                                label = if (blePhase == WasherBleController.LinkPhase.IDLE) "近场连接" else "断开",
                                selected = blePhase != WasherBleController.LinkPhase.IDLE,
                                onClick = {
                                    if (blePhase == WasherBleController.LinkPhase.IDLE) {
                                        ensureBlePermissions {
                                            bleController.connectAndMonitor(displayDevName)
                                        }
                                    } else {
                                        bleController.close()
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
                        refreshAll(overrideDeviceName = target)
                    }
                ) { Text("切换并查询") }
            },
            dismissButton = {
                TextButton(onClick = { showSwitchDevice = false }) { Text("取消") }
            }
        )
    }

    // 启动二次确认弹窗（避免误触扣费）
    confirmStartKind?.let { kind ->
        val devName = device?.name?.ifBlank { config.deviceName } ?: config.deviceName
        val modeLabel = WasherDevice.modeLabel(selectedMode)
        val levelLabel = WasherDevice.levelLabel(selectedLevel)
        val channelLabel = if (kind == "online") "小依云端联网启动" else "云端授信蓝牙近场启动"
        AlertDialog(
            onDismissRequest = { confirmStartKind = null },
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
                    val chosen = kind
                    confirmStartKind = null
                    if (chosen == "online") triggerOnlineStart() else triggerCloudBleStart()
                }) { Text("确认启动") }
            },
            dismissButton = {
                TextButton(onClick = { confirmStartKind = null }) { Text("取消") }
            }
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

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
