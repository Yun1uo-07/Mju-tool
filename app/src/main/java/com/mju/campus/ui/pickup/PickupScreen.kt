package com.mju.campus.ui.pickup

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.pickup.CampusPickupStation
import com.mju.campus.data.pickup.ExpressCarrier
import com.mju.campus.data.pickup.ExpressCarrierResolver
import com.mju.campus.data.pickup.ExpressTab
import com.mju.campus.data.pickup.ExpressUiState
import com.mju.campus.data.pickup.IdCodeUiState
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.data.pickup.PickupLoginUiState
import com.mju.campus.data.pickup.StationGroup
import com.mju.campus.data.pickup.model.CodeType
import com.mju.campus.data.pickup.model.ExpressItem
import com.mju.campus.data.pickup.model.ExpressStatus
import com.mju.campus.data.pickup.model.IdentityCode
import com.mju.campus.data.pickup.model.Platform
import com.mju.campus.data.pickup.model.PlatformLoginState
import com.mju.campus.ui.MainViewModel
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

/**
 * 驿站取件主页面（完整移植 MaShangQu-APP 五平台直连，液态玻璃风格）：
 * 顶部三段切换：身份码（默认，打开一秒亮码并自动提亮屏幕）/ 快递（三态聚合与查单）/ 账号（五平台直连登录）。
 */
@Composable
fun PickupScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    initialTab: Int = 0,
    onOpenExpressGuide: () -> Unit = {},
    onNavigateToMap: (String) -> Unit = {}
) {
    val controller = vm.pickupController
    val context = LocalContext.current

    val idState by controller.idCodeState.collectAsState()
    val expressState by controller.expressState.collectAsState()
    val loginState by controller.loginState.collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var fullscreenCode by remember { mutableStateOf<IdentityCode?>(null) }

    // 首次进入自动刷新身份码与存活巡检，并启动 1s 倒计时心跳
    LaunchedEffect(Unit) {
        controller.startCountdownTicker()
        controller.refreshIdentityCodes(force = false)
        controller.refreshLoginStates(force = false)
    }
    LaunchedEffect(tab) {
        if (tab == 1) controller.refreshExpress(force = false)
        if (tab == 2) controller.refreshLoginStates(force = false)
    }
    DisposableEffect(Unit) {
        onDispose { controller.stopCountdownTicker() }
    }

    // 在「身份码」Tab 或全屏亮码时自动提高屏幕亮度，离开自动恢复
    val shouldBoostBrightness = tab == 0 || fullscreenCode != null
    DisposableEffect(shouldBoostBrightness) {
        val window = (context as? Activity)?.window
        val oldBrightness = window?.attributes?.screenBrightness
        if (shouldBoostBrightness && window != null) {
            val lp = window.attributes
            lp.screenBrightness = 0.95f
            window.attributes = lp
        }
        onDispose {
            if (window != null && oldBrightness != null) {
                val lp = window.attributes
                lp.screenBrightness = oldBrightness
                window.attributes = lp
            }
        }
    }

    // 登录操作反馈 Toast
    LaunchedEffect(loginState.message) {
        val msg = loginState.message
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            controller.consumeLoginMessage()
        }
    }

    // 京东滑块原生 Activity 触发
    LaunchedEffect(loginState.jdCaptchaUrl) {
        val url = loginState.jdCaptchaUrl ?: return@LaunchedEffect
        PickupCaptchaActivity.onResult = { json ->
            if (json == null) controller.jdDismissCaptcha() else controller.jdOnCaptchaResult(json)
        }
        context.startActivity(
            Intent(context, PickupCaptchaActivity::class.java).putExtra(PickupCaptchaActivity.EXTRA_URL, url)
        )
    }

    // 顺丰极验 v4 原生 Activity 触发
    LaunchedEffect(loginState.sfGeetestOpen) {
        if (!loginState.sfGeetestOpen) return@LaunchedEffect
        PickupCaptchaActivity.onResult = { json ->
            if (json == null) controller.sfDismissCaptcha() else controller.sfOnCaptchaResult(json)
        }
        context.startActivity(
            Intent(context, PickupCaptchaActivity::class.java).putExtra(PickupCaptchaActivity.EXTRA_ASSET, true)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = "驿站取件",
            subtitle = "五平台身份码聚合 · 纯本地直连",
            onBack = onBack,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassIconButton(onClick = onOpenExpressGuide) {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = "校内快递位置",
                            tint = LiquidColors.Orange
                        )
                    }
                    GlassIconButton(
                        onClick = {
                            when (tab) {
                                0 -> controller.refreshIdentityCodes(force = true)
                                1 -> controller.refreshExpress(force = true)
                                else -> controller.refreshLoginStates(force = true)
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        )

        // 三段液态玻璃胶囊 Tab
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val waitCount = expressState.stations.sumOf { it.items.size }
            val loggedCount = loginState.loginStates.values.count { it.loggedIn }
            GlassChip(
                label = "身份码",
                selected = tab == 0,
                onClick = { tab = 0 },
                modifier = Modifier.weight(1f)
            )
            GlassChip(
                label = if (waitCount > 0) "快递 ($waitCount)" else "快递",
                selected = tab == 1,
                onClick = { tab = 1 },
                modifier = Modifier.weight(1f),
                accent = LiquidColors.Orange
            )
            GlassChip(
                label = if (loggedCount > 0) "账号 ($loggedCount/5)" else "账号",
                selected = tab == 2,
                onClick = { tab = 2 },
                modifier = Modifier.weight(1f),
                accent = LiquidColors.Indigo
            )
        }

        Spacer(Modifier.height(6.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> IdCodeTab(
                    controller = controller,
                    state = idState,
                    loginStates = loginState.loginStates,
                    onGoLogin = { tab = 2 },
                    onFullscreen = { fullscreenCode = it }
                )
                1 -> ExpressTabView(
                    controller = controller,
                    state = expressState,
                    onGoLogin = { tab = 2 },
                    onOpenExpressGuide = onOpenExpressGuide,
                    onNavigateToMap = onNavigateToMap
                )
                else -> AccountTabView(
                    controller = controller,
                    state = loginState
                )
            }
        }
    }

    // ── 各类弹窗 ──
    fullscreenCode?.let { code ->
        val rem by controller.countdown.collectAsState()
        PickupFullscreenCodeDialog(
            code = code,
            remainingSec = if (idState.selected == code.platform) rem else null,
            onRefresh = { controller.refreshIdentityCodes(force = true) },
            onDismiss = { fullscreenCode = null }
        )
    }

    if (idState.needCainiaoActivate) {
        PickupCainiaoActivateDialog(
            onDismiss = controller::dismissCainiaoActivate,
            onNeverShow = controller::neverShowCainiaoActivate
        )
    }

    expressState.detailFor?.let { item ->
        PickupExpressDetailSheet(
            item = item,
            detail = expressState.detail,
            loading = expressState.detailLoading,
            error = expressState.detailError,
            onMarkPicked = { controller.markPicked(item) },
            onDismiss = controller::dismissExpressDetail
        )
    }

    expressState.needSuffixFor?.let { waybill ->
        var suffix by remember(waybill) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = controller::dismissSuffix,
            title = { Text("输入手机号后 4 位") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "运单 $waybill 需要收/寄件人手机号后 4 位进行查件验证。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    GlassTextField(
                        value = suffix,
                        onValueChange = { suffix = it.filter(Char::isDigit).take(4) },
                        label = "手机号后 4 位",
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            dismissButton = { TextButton(onClick = controller::dismissSuffix) { Text("取消") } },
            confirmButton = {
                TextButton(
                    enabled = suffix.length == 4,
                    onClick = { controller.lookupWithSuffix(suffix) }
                ) { Text("查询") }
            }
        )
    }

    if (loginState.tbAccounts.isNotEmpty()) {
        PickupTaobaoAccountDialog(
            accounts = loginState.tbAccounts,
            onSelect = controller::tbSelectAccount,
            onDismiss = controller::tbDismissAccountSelect
        )
    }

    loginState.tbRiskUrl?.let { url ->
        PickupTaobaoRiskDialog(
            riskUrl = url,
            presetCookies = loginState.tbWebviewCookies,
            onPassed = controller::tbRiskCheckPassed,
            onDismiss = controller::tbDismissRiskCheck
        )
    }

    if (loginState.pddQrOpen) {
        PickupPddQrSheet(
            state = loginState,
            onVerifySms = controller::pddVerifySms,
            onAnswerQuiz = controller::pddAnswerQuiz,
            onDismiss = controller::dismissPddQr
        )
    }

    loginState.pddVerifyUrl?.let { url ->
        PickupPddVerifyWebSheet(
            verifyUrl = url,
            checkSuccess = controller::pddDetectLogin,
            onCredential = controller::onPddWebViewCredential,
            onManualFinish = controller::pddManualFinishVerify,
            onDismiss = controller::pddDismissVerifyUrl
        )
    }
}

// ══════════════════════════════════════════════════════════
//  Tab 1：五平台身份码大屏亮码
// ══════════════════════════════════════════════════════════

@Composable
private fun IdCodeTab(
    controller: PickupController,
    state: IdCodeUiState,
    loginStates: Map<Platform, PlatformLoginState>,
    onGoLogin: () -> Unit,
    onFullscreen: (IdentityCode) -> Unit
) {
    val selected = state.selected
    val currentCode = state.codes[selected]
    val isReal = state.isReal[selected] == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 横向 5 平台快速切换胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PickupController.DISPLAY_ORDER.forEach { plat ->
                val isSel = plat == selected
                val logged = loginStates[plat]?.loggedIn == true || state.isReal[plat] == true
                val accent = plat.accentColor()
                val shape = RoundedCornerShape(50)
                Row(
                    modifier = Modifier
                        .clip(shape)
                        .background(
                            if (isSel) accent
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSel) Color.White.copy(alpha = 0.55f) else accent.copy(alpha = 0.25f),
                            shape = shape
                        )
                        .clickable { controller.selectPlatform(plat) }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isSel -> Color.White
                                    logged -> LiquidColors.Mint
                                    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                }
                            )
                    )
                    Text(
                        plat.shortName(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // 主亮码卡片（内嵌纯白高对比扫码区，保证高拍仪秒扫）
        GlassCard(modifier = Modifier.fillMaxWidth(), tint = selected.accentColor()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(selected.accentColor())
                        )
                        Text(
                            "${selected.shortName()} 身份码",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    CountdownBadge(controller = controller, isReal = isReal)
                }

                if (state.loading && currentCode == null) {
                    Box(
                        Modifier.fillMaxWidth().height(176.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 2.5.dp)
                    }
                } else if (currentCode != null && isReal) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White)
                            .clickable { onFullscreen(currentCode) }
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (currentCode.type) {
                                CodeType.BARCODE -> {
                                    PickupBarcodeImage(
                                        content = currentCode.content,
                                        width = 1200,
                                        height = 360,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                    )
                                }
                                CodeType.QR -> {
                                    PickupQrImage(
                                        content = currentCode.content,
                                        size = 560,
                                        modifier = Modifier.size(200.dp)
                                    )
                                }
                                CodeType.IMAGE_URL -> {
                                    RemoteUrlImage(
                                        url = currentCode.content,
                                        contentDescription = "身份码",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(160.dp)
                                    )
                                }
                            }
                            if (currentCode.type != CodeType.IMAGE_URL) {
                                Text(
                                    currentCode.content.chunked(4).joinToString(" "),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF16181D),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassButton(
                            text = "全屏高亮亮码",
                            icon = Icons.Outlined.Fullscreen,
                            primary = true,
                            onClick = { onFullscreen(currentCode) },
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "刷新",
                            icon = Icons.Outlined.Refresh,
                            onClick = { controller.refreshIdentityCodes(force = true) }
                        )
                    }
                } else {
                    // 未登录该平台引导态
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Outlined.QrCode2,
                            contentDescription = null,
                            tint = selected.accentColor().copy(alpha = 0.75f),
                            modifier = Modifier.size(46.dp)
                        )
                        Text(
                            "尚未登录 ${selected.shortName()}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "登录后即可一秒亮出身份码，并自动同步待取件包裹。凭据仅 AES-256 加密保存在本机。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        GlassButton(
                            text = "去登录 ${selected.shortName()}",
                            icon = Icons.AutoMirrored.Outlined.Login,
                            primary = true,
                            onClick = onGoLogin,
                            modifier = Modifier.fillMaxWidth(0.75f)
                        )
                    }
                }
            }
        }

        // 贴心小提示
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = LiquidColors.Blue, modifier = Modifier.size(20.dp))
                Text(
                    "长按桌面 Mju 图标选择「驿站取件码」，可不经首页直接一秒亮码；进入本页时会自动提亮屏幕，退出后恢复原亮度。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 局部订阅 1s 倒计时，避免触发整页重组 */
@Composable
private fun CountdownBadge(controller: PickupController, isReal: Boolean) {
    val rem by controller.countdown.collectAsState()
    val text = when {
        !isReal -> "未登录"
        rem == null -> "长期有效"
        else -> "${rem}s 刷新"
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (isReal) LiquidColors.Mint.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            )
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isReal) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ══════════════════════════════════════════════════════════
//  Tab 2：五平台聚合快递列表与单号查件
// ══════════════════════════════════════════════════════════

@Composable
private fun ExpressTabView(
    controller: PickupController,
    state: ExpressUiState,
    onGoLogin: () -> Unit,
    onOpenExpressGuide: () -> Unit,
    onNavigateToMap: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedStationId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCarrierCode by rememberSaveable { mutableStateOf<String?>(null) }

    val allWaitItems = remember(state.stations) { state.stations.flatMap { it.items } }
    val eastGateWaitCount = remember(allWaitItems) {
        allWaitItems.count { ExpressCarrierResolver.resolve(it).station == CampusPickupStation.EAST_GATE }
    }
    val thirdCanteenWaitCount = remember(allWaitItems) {
        allWaitItems.count { ExpressCarrierResolver.resolve(it).station == CampusPickupStation.THIRD_CANTEEN_CAINIAO }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 运单号搜索条
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "输入运单号查取件码/物流",
                    modifier = Modifier.weight(1f)
                )
                GlassIconButton(onClick = { controller.lookupByTrackingNo(query) }) {
                    if (state.searching) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Search, contentDescription = "查询")
                    }
                }
            }
            if (!state.searchNotice.isNullOrBlank() || state.searchResult != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        state.searchResult?.let { pc ->
                            Text(
                                "取件码：${pc.code}（${pc.platform.shortName()}）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = pc.platform.accentColor()
                            )
                        }
                        if (!state.searchNotice.isNullOrBlank()) {
                            Text(
                                state.searchNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    GlassTextButton(text = "清除", onClick = {
                        query = ""
                        controller.clearSearch()
                    })
                }
            }
        }

        // 校内双站速览与位置指南入口卡
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = LiquidColors.Orange,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            "校内快递位置",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    GlassTextButton(
                        text = "完整位置指南 ›",
                        color = LiquidColors.Blue,
                        onClick = onOpenExpressGuide
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CampusStationQuickTile(
                        station = CampusPickupStation.EAST_GATE,
                        subLabel = "中通 / 申通",
                        waitCount = eastGateWaitCount,
                        onNavigate = { onNavigateToMap(CampusPickupStation.EAST_GATE.mapQuery) },
                        modifier = Modifier.weight(1f)
                    )
                    CampusStationQuickTile(
                        station = CampusPickupStation.THIRD_CANTEEN_CAINIAO,
                        subLabel = "其余全部快递",
                        waitCount = thirdCanteenWaitCount,
                        onNavigate = { onNavigateToMap(CampusPickupStation.THIRD_CANTEEN_CAINIAO.mapQuery) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 三态筛选胶囊
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val waitCnt = state.stations.sumOf { it.items.size }
            val transitCnt = state.inTransit.sumOf { it.items.size }
            val pickedCnt = state.picked.sumOf { it.items.size }
            GlassChip(
                label = "待取件 ($waitCnt)",
                selected = state.tab == ExpressTab.WAIT,
                onClick = { controller.setExpressTab(ExpressTab.WAIT) },
                modifier = Modifier.weight(1f),
                accent = LiquidColors.Orange
            )
            GlassChip(
                label = "运输中 ($transitCnt)",
                selected = state.tab == ExpressTab.TRANSIT,
                onClick = { controller.setExpressTab(ExpressTab.TRANSIT) },
                modifier = Modifier.weight(1f),
                accent = LiquidColors.Blue
            )
            GlassChip(
                label = "已签收 ($pickedCnt)",
                selected = state.tab == ExpressTab.PICKED,
                onClick = { controller.setExpressTab(ExpressTab.PICKED) },
                modifier = Modifier.weight(1f),
                accent = LiquidColors.Mint
            )
        }

        if (state.loading) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在同步各平台包裹…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (!state.error.isNullOrBlank()) {
            Text(state.error, style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
        }

        val rawGroups: List<StationGroup> = when (state.tab) {
            ExpressTab.WAIT -> state.stations
            ExpressTab.TRANSIT -> state.inTransit
            ExpressTab.PICKED -> state.picked
        }

        val presentCarriers = remember(rawGroups) {
            rawGroups
                .flatMap { it.items }
                .map { ExpressCarrierResolver.resolve(it).carrier }
                .filter { it != ExpressCarrier.OTHER }
                .distinct()
        }

        val selectedStation = CampusPickupStation.entries.firstOrNull { it.id == selectedStationId }
        val selectedCarrier = presentCarriers.firstOrNull { it.code == selectedCarrierCode }

        if (rawGroups.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassChip(
                    label = "全部",
                    selected = selectedStation == null && selectedCarrier == null,
                    onClick = {
                        selectedStationId = null
                        selectedCarrierCode = null
                    }
                )
                GlassChip(
                    label = "东门站",
                    selected = selectedStation == CampusPickupStation.EAST_GATE,
                    onClick = {
                        selectedStationId = if (selectedStationId == CampusPickupStation.EAST_GATE.id) null else CampusPickupStation.EAST_GATE.id
                        selectedCarrierCode = null
                    },
                    accent = Color(CampusPickupStation.EAST_GATE.accentHex)
                )
                GlassChip(
                    label = "三堂驿站",
                    selected = selectedStation == CampusPickupStation.THIRD_CANTEEN_CAINIAO,
                    onClick = {
                        selectedStationId = if (selectedStationId == CampusPickupStation.THIRD_CANTEEN_CAINIAO.id) null else CampusPickupStation.THIRD_CANTEEN_CAINIAO.id
                        selectedCarrierCode = null
                    },
                    accent = Color(CampusPickupStation.THIRD_CANTEEN_CAINIAO.accentHex)
                )
                presentCarriers.forEach { carrier ->
                    GlassChip(
                        label = carrier.shortLabel,
                        selected = selectedCarrier == carrier,
                        onClick = {
                            selectedCarrierCode = if (selectedCarrierCode == carrier.code) null else carrier.code
                            selectedStationId = null
                        },
                        accent = Color(carrier.brandColorHex)
                    )
                }
            }
        }

        val groups: List<StationGroup> = remember(rawGroups, selectedStation, selectedCarrier) {
            if (selectedStation == null && selectedCarrier == null) {
                rawGroups
            } else {
                rawGroups.mapNotNull { g ->
                    val filtered = g.items.filter { item ->
                        val loc = ExpressCarrierResolver.resolve(item)
                        (selectedStation == null || loc.station == selectedStation) &&
                            (selectedCarrier == null || loc.carrier == selectedCarrier)
                    }
                    if (filtered.isEmpty()) null else StationGroup(g.stationName, filtered)
                }
            }
        }

        if (state.loggedInPlatforms.isEmpty() && rawGroups.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Inventory2, null, tint = LiquidColors.Orange, modifier = Modifier.size(40.dp))
                    Text("登录后自动聚合全平台快递", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "支持淘宝菜鸟、拼多多、顺丰与如意邻里自动拉取待取件包裹，并跨平台去重补全取件码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    GlassButton(text = "前往登录平台账号", primary = true, onClick = onGoLogin)
                }
            }
        } else if (groups.isEmpty() && !state.loading) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.LocalShipping, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                    Text(
                        if (selectedStation != null || selectedCarrier != null) "该筛选条件下暂无包裹" else "当前分类暂无包裹",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    if (selectedStation != null || selectedCarrier != null) {
                        GlassTextButton(
                            text = "重置筛选查看全部",
                            color = LiquidColors.Blue,
                            onClick = {
                                selectedStationId = null
                                selectedCarrierCode = null
                            }
                        )
                    } else {
                        Text("下拉或点击右上角刷新同步最新动态", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            groups.forEach { group ->
                val groupStation = remember(group) {
                    val eastCount = group.items.count { ExpressCarrierResolver.resolve(it).station == CampusPickupStation.EAST_GATE }
                    if (eastCount > group.items.size / 2 || group.stationName.contains("东门")) {
                        CampusPickupStation.EAST_GATE
                    } else {
                        CampusPickupStation.THIRD_CANTEEN_CAINIAO
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassSectionLabel("${group.stationName} · ${group.items.size} 件")
                    GlassTextButton(
                        text = "导航 ›",
                        color = Color(groupStation.accentHex),
                        onClick = { onNavigateToMap(groupStation.mapQuery) }
                    )
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    group.items.forEachIndexed { idx, item ->
                        if (idx > 0) {
                            Spacer(Modifier.height(10.dp))
                            GlassDivider()
                            Spacer(Modifier.height(10.dp))
                        }
                        ExpressItemRow(
                            item = item,
                            onClick = { controller.loadExpressDetail(item) },
                            onMarkPicked = { controller.markPicked(item) },
                            onNavigateToStation = { station -> onNavigateToMap(station.mapQuery) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CampusStationQuickTile(
    station: CampusPickupStation,
    subLabel: String,
    waitCount: Int,
    onNavigate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = Color(station.accentHex)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.11f))
            .border(0.8.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .clickable(onClick = onNavigate)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = station.shortName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Outlined.Navigation,
                contentDescription = "导航",
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = if (waitCount > 0) "$subLabel · $waitCount 件待取" else subLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ExpressItemRow(
    item: ExpressItem,
    onClick: () -> Unit,
    onMarkPicked: () -> Unit,
    onNavigateToStation: (CampusPickupStation) -> Unit
) {
    val accent = item.platform.accentColor()
    val resolved = remember(item) { ExpressCarrierResolver.resolve(item) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 商品图或快递品牌色卡 Logo 徽章
        if (!item.imageUrl.isNullOrBlank()) {
            RemoteUrlImage(
                url = item.imageUrl,
                contentDescription = item.summary,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp)),
                fallback = {
                    CarrierLogoBadge(resolved.carrier, size = 46.dp)
                }
            )
        } else {
            CarrierLogoBadge(resolved.carrier, size = 46.dp)
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!item.pickupCode.isNullOrBlank()) {
                    Text(
                        item.pickupCode,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = accent
                    )
                }
                if (resolved.carrier != ExpressCarrier.OTHER) {
                    val carrierColor = Color(resolved.carrier.brandColorHex)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(carrierColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            resolved.carrier.shortLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = carrierColor
                        )
                    }
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        item.platform.shortName(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
            }
            Text(
                item.summary?.takeIf { it.isNotBlank() } ?: item.trackingNo ?: "快递包裹",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CampusStationPill(
                    station = resolved.station,
                    onClick = { onNavigateToStation(resolved.station) }
                )
                if (!item.trackingNo.isNullOrBlank()) {
                    Text(
                        item.trackingNo,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }

        if (item.status == ExpressStatus.WAIT_PICKUP) {
            GlassTextButton(text = "已取", color = LiquidColors.Mint, onClick = onMarkPicked)
        }
    }
}

@Composable
private fun PlatformInitialBadge(platform: Platform) {
    Box(
        Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(platform.accentColor().copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            platform.label.take(1),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = platform.accentColor()
        )
    }
}

// ══════════════════════════════════════════════════════════
//  Tab 3：五平台登录与会话巡检
// ══════════════════════════════════════════════════════════

@Composable
private fun AccountTabView(
    controller: PickupController,
    state: PickupLoginUiState
) {
    var expanded by rememberSaveable { mutableStateOf(Platform.TAOBAO) }
    var phone by rememberSaveable { mutableStateOf("") }
    var smsCode by rememberSaveable { mutableStateOf("") }
    var ryllCaptcha by rememberSaveable { mutableStateOf("") }
    var jdPtKey by rememberSaveable { mutableStateOf("") }
    var jdPin by rememberSaveable { mutableStateOf("") }
    var showJdCookiePaste by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 五平台状态总览网格（点击展开对应登录卡片）
        GlassSectionLabel("选择平台绑定或管理")
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PickupController.DISPLAY_ORDER.forEach { plat ->
                val ls = state.loginStates[plat]
                val isSel = expanded == plat
                val accent = plat.accentColor()
                val statusText = when {
                    ls?.loggedIn == true -> "已登录"
                    ls?.needRelogin == true -> "需重登"
                    else -> "未登录"
                }
                val statusColor = when {
                    ls?.loggedIn == true -> LiquidColors.Mint
                    ls?.needRelogin == true -> LiquidColors.Red
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    modifier = Modifier
                        .width(86.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isSel) accent.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.62f)
                        )
                        .border(
                            width = if (isSel) 1.5.dp else 1.dp,
                            color = if (isSel) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable {
                            expanded = plat
                            smsCode = ""
                            if (plat == Platform.RYLL && state.ryllVcodeBase64 == null) {
                                controller.ryllFetchVcode()
                            }
                        }
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                        Text(
                            plat.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(statusText, fontSize = 10.sp, color = statusColor, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        // 当前展开平台的登录表单
        GlassCard(modifier = Modifier.fillMaxWidth(), tint = expanded.accentColor()) {
            val curState = state.loginStates[expanded]
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${expanded.shortName()} 账号配置",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (curState?.loggedIn == true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Outlined.CheckCircle, null, tint = LiquidColors.Mint, modifier = Modifier.size(16.dp))
                            Text("已在线", style = MaterialTheme.typography.labelSmall, color = LiquidColors.Mint)
                        }
                    }
                }

                when (expanded) {
                    Platform.TAOBAO -> {
                        Text(
                            "手机号短信验证码直连登录，支持菜鸟驿站身份码与淘宝/菜鸟包裹聚合。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassTextField(
                            value = phone,
                            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
                            label = "11 位手机号",
                            keyboardType = KeyboardType.Phone,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                text = "发验证码",
                                enabled = !state.busy && phone.length == 11,
                                onClick = { controller.sendTaobaoSms(phone) }
                            )
                        }
                        GlassButton(
                            text = if (state.busy) "登录中…" else "登录淘宝菜鸟",
                            primary = true,
                            enabled = !state.busy && state.smsSent && smsCode.isNotBlank(),
                            onClick = { controller.loginTaobao(smsCode) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Platform.PDD -> {
                        Text(
                            "推荐使用官方二维码扫码登录（不踢手机拼多多 App 下线），自动获取多多驿站身份码与包裹。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(
                            text = "打开拼多多扫码登录",
                            icon = Icons.Outlined.QrCode2,
                            primary = true,
                            enabled = !state.busy,
                            onClick = controller::startPddQrLogin,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Platform.JD -> {
                        Text(
                            "手机号 + 滑块安全验证 + 短信验证码直连登录，pt_key 有效期约 1 年。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassTextField(
                            value = phone,
                            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
                            label = "11 位手机号",
                            keyboardType = KeyboardType.Phone,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(
                            text = if (state.busy) "准备中…" else "验证并获取短信验证码",
                            primary = !state.jdSmsSent,
                            enabled = !state.busy && phone.length == 11,
                            onClick = { controller.jdPrepareSms(phone) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (state.jdSmsSent) {
                            GlassTextField(
                                value = smsCode,
                                onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                                label = "短信验证码",
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassButton(
                                text = if (state.busy) "登录中…" else "确认登录京东",
                                primary = true,
                                enabled = !state.busy && smsCode.isNotBlank(),
                                onClick = { controller.jdVerifySms(smsCode) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        GlassTextButton(
                            text = if (showJdCookiePaste) "收起 Cookie 手动粘贴" else "或手动粘贴 pt_key / pin 兜底",
                            onClick = { showJdCookiePaste = !showJdCookiePaste }
                        )
                        if (showJdCookiePaste) {
                            GlassTextField(
                                value = jdPtKey,
                                onValueChange = { jdPtKey = it },
                                label = "pt_key",
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassTextField(
                                value = jdPin,
                                onValueChange = { jdPin = it },
                                label = "pt_pin / pin",
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassButton(
                                text = "保存京东 Cookie",
                                enabled = jdPtKey.isNotBlank() && jdPin.isNotBlank(),
                                onClick = { controller.loginJdCookie(jdPtKey, jdPin) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Platform.SF -> {
                        Text(
                            "手机号 + 极验安全验证 + 短信验证码登录。登录成功后顺丰身份码可永久本地动态生成。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassTextField(
                            value = phone,
                            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
                            label = "11 位手机号",
                            keyboardType = KeyboardType.Phone,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(
                            text = "人机验证并获取验证码",
                            primary = !state.sfSmsSent,
                            enabled = !state.busy && phone.length == 11,
                            onClick = { controller.sfStartCaptcha(phone) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (state.sfSmsSent) {
                            GlassTextField(
                                value = smsCode,
                                onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                                label = "短信验证码",
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassButton(
                                text = if (state.busy) "登录中…" else "确认登录顺丰",
                                primary = true,
                                enabled = !state.busy && smsCode.isNotBlank(),
                                onClick = { controller.loginSfSms(smsCode) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Platform.RYLL -> {
                        Text(
                            "如意邻里（圆通妈妈驿站）：输入手机号与图形码获取短信登录，静态身份码自动缓存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassTextField(
                            value = phone,
                            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
                            label = "11 位手机号",
                            keyboardType = KeyboardType.Phone,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val vBmp = remember(state.ryllVcodeBase64) {
                                state.ryllVcodeBase64?.let(::decodeBase64Bitmap)
                            }
                            if (vBmp != null) {
                                Image(
                                    bitmap = vBmp.asImageBitmap(),
                                    contentDescription = "点击刷新图形码",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .width(116.dp)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .clickable { controller.ryllFetchVcode() }
                                )
                            } else {
                                GlassButton(
                                    text = "取图形码",
                                    enabled = !state.busy,
                                    onClick = controller::ryllFetchVcode
                                )
                            }
                            GlassTextField(
                                value = ryllCaptcha,
                                onValueChange = { ryllCaptcha = it },
                                label = "图形验证码",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        GlassButton(
                            text = "发送短信验证码",
                            primary = !state.ryllSmsSent,
                            enabled = !state.busy && phone.length == 11 && ryllCaptcha.isNotBlank(),
                            onClick = { controller.ryllSendSms(phone, ryllCaptcha) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (state.ryllSmsSent) {
                            GlassTextField(
                                value = smsCode,
                                onValueChange = { smsCode = it.filter(Char::isDigit).take(6) },
                                label = "短信验证码",
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassButton(
                                text = if (state.busy) "登录中…" else "确认登录如意邻里",
                                primary = true,
                                enabled = !state.busy && smsCode.isNotBlank(),
                                onClick = { controller.ryllLogin(smsCode) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (curState != null && (curState.loggedIn || curState.needRelogin)) {
                    GlassDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        GlassTextButton(
                            text = "退出 ${expanded.shortName()} 登录",
                            color = LiquidColors.Red,
                            onClick = { controller.logout(expanded) }
                        )
                    }
                }
            }
        }

        GlassButton(
            text = "巡检全部平台登录状态",
            icon = Icons.Outlined.ManageAccounts,
            onClick = { controller.refreshLoginStates(force = true) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
    }
}
