package com.mju.campus.ui.passcode

import android.app.Activity
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mju.campus.feature.passcode.PassCodeFeature
import com.mju.design.components.QrCodeImage
import com.mju.design.components.ScreenBrightnessEffect
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassConfirmDialog
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import com.mju.campus.widget.CampusWidgetKind
import com.mju.campus.widget.NextClassWidget
import com.mju.campus.widget.PinWidgetStatus
import com.mju.sdk.passcode.PassCodeUserInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PassEmerald = Color(0xFF35AE81)
private val PassEmeraldDeep = Color(0xFF1F8E68)
private const val PASS_QR_REFRESH_SEC = 15

@Composable
fun PassCodeScreen(
    passCode: PassCodeFeature,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val state by passCode.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val t = System.currentTimeMillis()
                nowMillis = t
                delay(1_000L - (t % 1_000L))
            }
        }
    }

    var usernameInput by rememberSaveable { mutableStateOf("") }
    var passwordInput by rememberSaveable { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showPortraitZoom by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(PASS_QR_REFRESH_SEC) }
    val semantic = LocalMjuSemanticColors.current

    LaunchedEffect(state.savedUsername) {
        if (usernameInput.isBlank() && state.savedUsername.isNotBlank()) {
            usernameInput = state.savedUsername
        }
    }

    // 进页自动拉高屏幕亮度便于闸机/门卫扫码，离页恢复原始亮度
    ScreenBrightnessEffect(brightness = 0.92f)

    // 页面可见时加载最新动态码，并启动 15 秒倒计时自动刷新；退后台自动停止零耗电
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            passCode.openAndRefresh(forceUserInfo = false)
        }
    }

    val userInfo = state.userInfo
    val isExpired = remember(userInfo, nowMillis / 60_000L) {
        userInfo?.isExpired(nowMillis) == true
    }

    LaunchedEffect(lifecycleOwner, state.hasSession, state.needAuth, isExpired, state.qrUpdatedAt) {
        if (!state.hasSession || state.needAuth || isExpired) {
            countdown = PASS_QR_REFRESH_SEC
            return@LaunchedEffect
        }
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var remaining = PASS_QR_REFRESH_SEC
            countdown = remaining
            while (true) {
                delay(1_000L)
                remaining -= 1
                if (remaining <= 0) {
                    countdown = PASS_QR_REFRESH_SEC
                    passCode.refreshQrOnly(manual = false)
                    remaining = PASS_QR_REFRESH_SEC
                } else {
                    countdown = remaining
                }
            }
        }
    }

    val webLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val data = res.data ?: return@rememberLauncherForActivityResult
        val ticket = data.getStringExtra(PassCodeWebActivity.EXTRA_TICKET).orEmpty()
        val token = data.getStringExtra(PassCodeWebActivity.EXTRA_WX_TOKEN).orEmpty()
        val cookie = data.getStringExtra(PassCodeWebActivity.EXTRA_COOKIE).orEmpty()
        when {
            ticket.isNotBlank() -> passCode.completeWithWebTicket(ticket)
            token.isNotBlank() -> passCode.completeWithWebToken(token, cookie)
        }
    }

    fun openOfficialWeb() {
        context.startActivity(
            PassCodeWebActivity.createWebIntent(
                context = context,
                seedToken = state.webSessionToken,
                seedCookie = state.webCookieHeader
            )
        )
    }

    fun pinPassWidget() {
        when (NextClassWidget.requestPin(context, CampusWidgetKind.PASS_CODE)) {
            PinWidgetStatus.REQUESTED ->
                Toast.makeText(context, "已请求添加到桌面，请在系统弹窗确认", Toast.LENGTH_SHORT).show()
            PinWidgetStatus.UNSUPPORTED ->
                Toast.makeText(context, "当前桌面不支持直接添加，请长按桌面空白处添加「Mju · 校园通行码」小组件", Toast.LENGTH_LONG).show()
            PinWidgetStatus.FAILED ->
                Toast.makeText(context, "添加失败，请在桌面小组件列表中手动添加「校园通行码」", Toast.LENGTH_LONG).show()
        }
    }

    val portraitBmp = remember(state.portraitFilePath, state.portraitVersion) {
        val path = state.portraitFilePath
        if (path.isBlank()) null else runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
    }

    val clockFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.CHINA) }
    val dateFmt = remember { SimpleDateFormat("yyyy年MM月dd日 EEEE", Locale.CHINA) }
    val timeText = remember(nowMillis / 1_000L) { clockFmt.format(Date(nowMillis)) }
    val dateText = remember(nowMillis / 60_000L) { dateFmt.format(Date(nowMillis)) }

    MjuPageScaffold(
        title = "校园通行码",
        subtitle = when {
            state.loading -> "正在连接统一身份认证…"
            state.hasSession && !state.needAuth && !isExpired -> "实时动态绿码 · 每 15 秒自动刷新"
            state.hasSession && isExpired -> "通行权限已到期"
            else -> "闽江学院进出校园通行证"
        },
        onBack = onBack,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                GlassIconButton(
                    onClick = { pinPassWidget() },
                    contentDescription = "添加到桌面小组件",
                    tint = PassEmerald
                ) {
                    Icon(
                        Icons.Outlined.Widgets,
                        contentDescription = null,
                        tint = PassEmerald,
                        modifier = Modifier.size(19.dp)
                    )
                }
                GlassIconButton(
                    onClick = { openOfficialWeb() },
                    contentDescription = "打开学校原网页"
                ) {
                    Icon(
                        Icons.Outlined.OpenInBrowser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
                GlassIconButton(
                    onClick = {
                        countdown = PASS_QR_REFRESH_SEC
                        passCode.openAndRefresh(forceUserInfo = true)
                    },
                    contentDescription = "刷新通行码"
                ) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            if (state.needAuth && userInfo == null) {
                PassCodeAuthCard(
                    username = usernameInput,
                    password = passwordInput,
                    showPassword = showPassword,
                    loading = state.loading,
                    preferWeb = state.preferWebAuth,
                    error = state.error,
                    statusHint = state.statusHint,
                    onUsernameChange = { usernameInput = it },
                    onPasswordChange = { passwordInput = it },
                    onTogglePassword = { showPassword = !showPassword },
                    onLogin = { passCode.loginWithCredentials(usernameInput, passwordInput) },
                    onWebLogin = {
                        webLoginLauncher.launch(PassCodeWebActivity.createLoginIntent(context))
                    },
                    onOpenOfficialWeb = { openOfficialWeb() }
                )
            } else {
                // ── 主体液态玻璃 HERO 通行证卡 ──
                val accent = if (isExpired) semantic.danger else PassEmerald
                GlassCard(
                    level = GlassSurfaceLevel.HERO,
                    tint = accent,
                    shape = MjuRadius.lgShape,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 1. 顶部身份头：证件照 + 姓名 + 有效状态徽章
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(MjuRadius.smShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(accent.copy(alpha = 0.25f), accent.copy(alpha = 0.10f))
                                        )
                                    )
                                    .border(1.5.dp, accent.copy(alpha = 0.45f), MjuRadius.smShape)
                                    .clickable(enabled = portraitBmp != null) { showPortraitZoom = true },
                                contentAlignment = Alignment.Center
                            ) {
                                if (portraitBmp != null) {
                                    Image(
                                        bitmap = portraitBmp.asImageBitmap(),
                                        contentDescription = "个人证件照",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    val initial = userInfo?.realName?.trim()?.take(1).orEmpty().ifBlank { "闽" }
                                    Text(
                                        initial,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                            }

                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        userInfo?.realName?.ifBlank { "闽江学子" } ?: "正在同步身份…",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    GlassBadge(
                                        text = if (isExpired) "已到期" else "允许通行",
                                        icon = if (isExpired) Icons.Outlined.WarningAmber else Icons.Outlined.VerifiedUser,
                                        tone = if (isExpired) GlassBadgeTone.DANGER else GlassBadgeTone.SUCCESS
                                    )
                                }
                                Text(
                                    userInfo?.orgName?.ifBlank { "闽江学院 · 校园通行证" } ?: "闽江学院 · 校园通行证",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        GlassDivider(alpha = 0.14f)

                        // 2. 实时跳动秒表与日期（核验动态真伪）
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                timeText,
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.5.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = accent
                            )
                            Text(
                                dateText,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // 3. 高对比白底托盘 + 翠绿动态二维码
                        Box(
                            modifier = Modifier
                                .size(236.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color.White)
                                .border(1.5.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
                                .clickable(enabled = !state.loading && !isExpired) {
                                    countdown = PASS_QR_REFRESH_SEC
                                    passCode.refreshQrOnly(manual = true)
                                }
                                .padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isExpired -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.WarningAmber,
                                            contentDescription = null,
                                            tint = LiquidColors.Red,
                                            modifier = Modifier.size(44.dp)
                                        )
                                        Text(
                                            "通行权限已到期",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = LiquidColors.Red
                                        )
                                        Text(
                                            "请联系院系或打开原网页核实",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF666666),
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                state.qrContent.isNotBlank() -> {
                                    QrCodeImage(
                                        content = state.qrContent,
                                        foregroundArgb = 0xFF35AE81.toInt(),
                                        margin = 1,
                                        contentDescription = "校园动态通行二维码",
                                        modifier = Modifier.fillMaxSize(),
                                        loadingPlaceholder = {
                                            CircularProgressIndicator(
                                                color = PassEmerald,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    )
                                }
                                else -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            color = PassEmerald,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(34.dp)
                                        )
                                        Text(
                                            state.statusHint.ifBlank { "正在获取动态通行码…" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color(0xFF555555),
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        // 4. 15 秒刷新进度条与操作提示
                        if (!isExpired && state.hasSession && !state.needAuth) {
                            Column(
                                modifier = Modifier.fillMaxWidth(0.82f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                LinearProgressIndicator(
                                    progress = { countdown.toFloat() / PASS_QR_REFRESH_SEC.toFloat() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape),
                                    color = PassEmerald,
                                    trackColor = PassEmerald.copy(alpha = 0.16f)
                                )
                                Text(
                                    if (state.refreshingQr) {
                                        "正在刷新动态通行码…"
                                    } else {
                                        "请出示此码或扫码入校 · ${countdown}s 后自动刷新（点击码面立刷）"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // 5. 紧凑个人核验信息表
                        if (userInfo != null) {
                            PassInfoGrid(userInfo = userInfo, expired = isExpired)
                        }
                    }
                }

                // 若当前需要重新登录或有网络报错，在主卡下方展示紧凑提示与快速恢复操作
                if (state.error.isNotBlank() || state.needAuth) {
                    GlassCard(
                        tint = if (state.needAuth) LiquidColors.Orange else LiquidColors.Red,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                state.error.ifBlank { "通行码登录态已过期，请重新认证刷新动态码" },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.needAuth) LiquidColors.Orange else LiquidColors.Red
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GlassButton(
                                    text = "网页认证",
                                    primary = true,
                                    onClick = {
                                        webLoginLauncher.launch(PassCodeWebActivity.createLoginIntent(context))
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                GlassButton(
                                    text = "重试刷新",
                                    onClick = { passCode.openAndRefresh(forceUserInfo = true) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // ── 底部快捷工具条 ──
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "添加桌面小组件",
                        icon = Icons.Outlined.Widgets,
                        variant = GlassButtonVariant.TONAL,
                        size = GlassButtonSize.COMPACT,
                        onClick = { pinPassWidget() },
                        modifier = Modifier.weight(1.25f)
                    )
                    GlassButton(
                        text = "原网页备用",
                        icon = Icons.Outlined.OpenInBrowser,
                        variant = GlassButtonVariant.SECONDARY,
                        size = GlassButtonSize.COMPACT,
                        onClick = { openOfficialWeb() },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    GlassTextButton(
                        text = "清除通行码会话 / 切换账号",
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = { showLogoutConfirm = true }
                    )
                }
            }
        }
    }

    if (showLogoutConfirm) {
        GlassConfirmDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = "清除通行码会话？",
            message = "清除后需重新通过统一身份认证或网页验证才能刷新动态通行码，适合切换账号或排查凭证异常。",
            confirmText = "确认清除",
            onConfirm = {
                showLogoutConfirm = false
                passCode.logout()
            },
            icon = Icons.AutoMirrored.Outlined.Logout,
            destructive = true
        )
    }

    if (showPortraitZoom && portraitBmp != null) {
        GlassDialog(
            onDismissRequest = { showPortraitZoom = false },
            title = userInfo?.realName?.ifBlank { "个人证件照" } ?: "个人证件照",
            subtitle = userInfo?.orgName?.takeIf { it.isNotBlank() },
            actions = {
                GlassButton(
                    text = "关闭",
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showPortraitZoom = false }
                )
            }
        ) {
            Image(
                bitmap = portraitBmp.asImageBitmap(),
                contentDescription = "个人证件照大图",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MjuRadius.mdShape)
                    .clickable { showPortraitZoom = false }
            )
        }
    }
}

@Composable
private fun PassInfoGrid(userInfo: PassCodeUserInfo, expired: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.42f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        PassInfoRow(label = "学号 / 工号", value = userInfo.schoolNo.ifBlank { "—" })
        PassInfoRow(label = "院系 / 部门", value = userInfo.orgName.ifBlank { "—" })
        if (userInfo.maskedMobile.isNotBlank()) {
            PassInfoRow(label = "手机号", value = userInfo.maskedMobile)
        }
        PassInfoRow(
            label = "有效日期",
            value = if (expired) "已到期" else userInfo.validityLabel,
            valueColor = if (expired) LiquidColors.Red else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PassInfoRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun PassCodeAuthCard(
    username: String,
    password: String,
    showPassword: Boolean,
    loading: Boolean,
    preferWeb: Boolean,
    error: String,
    statusHint: String,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTogglePassword: () -> Unit,
    onLogin: () -> Unit,
    onWebLogin: () -> Unit,
    onOpenOfficialWeb: () -> Unit
) {
    GlassCard(
        level = GlassSurfaceLevel.HERO,
        tint = PassEmerald,
        shape = MjuRadius.lgShape,
        contentPadding = PaddingValues(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(MjuRadius.smShape)
                        .background(Brush.linearGradient(listOf(PassEmerald, PassEmeraldDeep))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.QrCode2,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "统一身份认证获取通行码",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "仅在本地加密保存通行会话，下次打开一秒亮码",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (error.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MjuRadius.xsShape)
                        .background(LiquidColors.Red.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = LiquidColors.Red
                    )
                }
            } else if (statusHint.isNotBlank()) {
                Text(
                    statusHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            GlassTextField(
                value = username,
                onValueChange = onUsernameChange,
                label = "学号 / 工号",
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth()
            )

            GlassTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = "统一身份认证密码",
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    GlassIconButton(
                        onClick = onTogglePassword,
                        contentDescription = if (showPassword) "隐藏密码" else "显示密码"
                    ) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                enabled = !loading,
                modifier = Modifier.fillMaxWidth()
            )

            GlassButton(
                text = if (loading) "正在认证…" else "一键获取校园通行码",
                variant = if (!preferWeb) GlassButtonVariant.PRIMARY else GlassButtonVariant.SECONDARY,
                loading = loading,
                enabled = !loading,
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = "网页认证（验证码兜底）",
                    variant = if (preferWeb) GlassButtonVariant.PRIMARY else GlassButtonVariant.TONAL,
                    size = GlassButtonSize.COMPACT,
                    enabled = !loading,
                    onClick = onWebLogin,
                    modifier = Modifier.weight(1.3f)
                )
                GlassButton(
                    text = "直开原网页",
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    enabled = !loading,
                    onClick = onOpenOfficialWeb,
                    modifier = Modifier.weight(0.9f)
                )
            }
        }
    }
}
