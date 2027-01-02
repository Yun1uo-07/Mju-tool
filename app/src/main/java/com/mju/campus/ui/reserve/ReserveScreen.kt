package com.mju.campus.ui.reserve

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.reserve.ReserveController
import com.mju.campus.data.reserve.ReserveRecord
import com.mju.campus.data.reserve.ReserveRoomType
import com.mju.campus.data.reserve.ReserveUiState
import com.mju.campus.data.reserve.ReserveVenue
import com.mju.campus.ui.common.QrScanActivity
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassConfirmDialog
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LiquidTopBar

/**
 * 液态玻璃图书馆预约中心（reserve.mju.edu.cn:7090）：
 * - 统一身份认证一次授权取加密 Blade-Auth Token（401 自动 refresh_token 续期）；
 * - 原生展示「我的当前预约」（签到倒计时 / 扫码落座 / 暂离 / 退座 / 取消）与 5 类场馆余位；
 * - 阅览室 / 微学习空间 / 5D 影院支持原生选日期、连续时段与选座预约；
 * - 顶部右上角与研讨/特色空间提供「官方网页版」一键兜底，支持平面座位图与申请表上传。
 */
@Composable
fun ReserveScreen(
    reserveController: ReserveController,
    onBack: () -> Unit,
    onOpenRecords: () -> Unit = {}
) {
    val controller = reserveController
    val state by controller.state.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        controller.ensureLoadedAndRefresh(force = false)
    }

    LaunchedEffect(state.notice) {
        val msg = state.notice
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            controller.consumeNotice()
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val raw = res.data?.getStringExtra(ReserveWebActivity.EXTRA_SESSION_JSON).orEmpty()
            if (raw.isNotBlank()) controller.saveSessionFromWeb(raw)
        }
    }

    val qrScanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val scanned = res.data?.getStringExtra(QrScanActivity.EXTRA_RESULT).orEmpty()
            if (scanned.isNotBlank()) controller.signInWithScannedQr(scanned)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = "图书馆预约",
            subtitle = if (state.session.isLoggedIn) {
                "${state.session.displayName} · 座位 / 空间 / 扫码落座"
            } else {
                "闽江学院图书馆 · 需校园网或校内 VPN"
            },
            onBack = onBack,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.session.isLoggedIn) {
                        GlassIconButton(onClick = {
                            qrScanLauncher.launch(
                                QrScanActivity.createIntent(context, "对准图书馆签到屏或会议室二维码")
                            )
                        }) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = "扫码落座", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    GlassIconButton(onClick = {
                        context.startActivity(ReserveWebActivity.createWebIntent(context))
                    }) {
                        Icon(Icons.Outlined.Language, contentDescription = "官方网页版", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    if (state.session.isLoggedIn) {
                        GlassIconButton(onClick = { controller.refreshDashboard() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.session.isLoggedIn) {
                if (state.autoLoggingIn) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Teal,
                        contentPadding = PaddingValues(24.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 2.5.dp, color = LiquidColors.Teal)
                            Text("正在复用教务统一身份认证…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "无需重复输入密码，正在自动换取图书馆预约会话",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Teal,
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(LiquidColors.Teal.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.LocalLibrary, null, tint = LiquidColors.Teal, modifier = Modifier.size(30.dp))
                            }
                            Text("登录图书馆预约系统", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                if (state.hasSavedCasCredentials) {
                                    "检测到你已绑定教务统一身份认证，可直接一键复用登录，无需再次输入密码。"
                                } else {
                                    "通过统一身份认证授权一次，原生查看 5 类场馆实时余位、一键选座预约与扫码落座；令牌仅 AES-256 加密保存在本机。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            if (state.hasSavedCasCredentials) {
                                GlassButton(
                                    text = "使用已绑教务账号一键登录",
                                    primary = true,
                                    onClick = controller::loginWithSavedCas,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            GlassButton(
                                text = "统一身份认证网页登录",
                                primary = !state.hasSavedCasCredentials,
                                onClick = { loginLauncher.launch(ReserveWebActivity.createLoginIntent(context)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassButton(
                                text = "直接打开官方 H5 网页版",
                                icon = Icons.Outlined.Language,
                                onClick = { context.startActivity(ReserveWebActivity.createWebIntent(context)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (!state.error.isNullOrBlank()) {
                    Text(state.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                }
            } else {
                // 黑名单提醒
                state.blacklist?.let { bl ->
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Red,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.WarningAmber, null, tint = LiquidColors.Red, modifier = Modifier.size(22.dp))
                            Column(Modifier.weight(1f)) {
                                Text("当前处于预约黑名单", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = LiquidColors.Red)
                                Text(
                                    "${bl.reason.ifBlank { "违约限制" }}（${bl.blackBeginTime} ~ ${bl.blackEndTime}）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 我的当前预约
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassSectionLabel("我的当前预约")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassTextButton(
                            text = "预约记录 ›",
                            onClick = onOpenRecords
                        )
                        GlassTextButton(
                            text = "退出账号",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = controller::logout
                        )
                    }
                }

                if (state.currentRecords.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                        Text(
                            "暂无进行中的预约，请在下方选择场馆与座位。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    state.currentRecords.forEach { rec ->
                        CurrentReserveCard(
                            record = rec,
                            onScanSignIn = {
                                qrScanLauncher.launch(
                                    QrScanActivity.createIntent(context, "扫描图书馆签到屏或会议室二维码")
                                )
                            },
                            onShortLeave = { controller.shortLeave(rec) },
                            onReturnSeat = { controller.returnSeat(rec) },
                            onCancel = { controller.cancelRecord(rec) },
                            onAddCalendar = { launchReserveCalendarReminder(context, rec) }
                        )
                    }
                }

                // 5 大场馆分类
                GlassSectionLabel("选择场馆空间")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReserveRoomType.entries.forEach { type ->
                        GlassChip(
                            label = type.label,
                            selected = state.selectedType == type,
                            accent = if (type.supportsNativeSeatBooking) LiquidColors.Teal else LiquidColors.Indigo,
                            onClick = { controller.selectRoomType(type) }
                        )
                    }
                }

                if (state.selectedType.isRoomApplyType) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Indigo,
                        contentPadding = PaddingValues(13.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = null,
                                tint = LiquidColors.Indigo,
                                modifier = Modifier.size(18.dp).padding(top = 1.dp)
                            )
                            Text(
                                text = if (state.selectedType == ReserveRoomType.SEMINAR_ROOM) {
                                    "研讨空间需 3 人及以上提交申请并等待审核：西馆 2 楼 4 间全开放，西馆 3 楼 2/7/8 号开放（1/3/4/5/6 号目前停止运营）。"
                                } else {
                                    "特色空间（录音室/直播间/虚拟演播室）仅周三、周五 14:30~16:30 开放；至少 3 人并需上传「特色空间申请表」，提交后等待审核。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (state.loading) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在查询实时余位…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (!state.error.isNullOrBlank()) {
                    GlassCard(modifier = Modifier.fillMaxWidth(), tint = LiquidColors.Red, contentPadding = PaddingValues(14.dp)) {
                        Text(state.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = LiquidColors.Red)
                    }
                }

                if (!state.loading && state.venues.isEmpty() && state.error.isNullOrBlank()) {
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                        Text(
                            "当前类型暂无开放场馆，可点右上角「网页版」查看官方公告。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    state.venues.forEach { venue ->
                        VenueCard(
                            venue = venue,
                            roomType = state.selectedType,
                            onClick = { controller.onVenueClick(venue) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    // 原生液态玻璃选座弹窗
    if (state.activeVenue != null) {
        SeatBookingSheet(
            controller = controller,
            state = state,
            onOpenOfficialWeb = {
                controller.closeSeatBooking()
                context.startActivity(ReserveWebActivity.createWebIntent(context))
            },
            onDismiss = controller::closeSeatBooking
        )
    }

    // 原生液态玻璃研讨/特色空间申请弹窗
    if (state.activeApplyVenue != null) {
        ReserveRoomApplySheet(
            controller = controller,
            state = state,
            onOpenOfficialWeb = {
                controller.closeRoomApply()
                context.startActivity(ReserveWebActivity.createWebIntent(context))
            },
            onDismiss = controller::closeRoomApply
        )
    }

    // 周五 14:00~22:00 特殊管理闭馆提醒（与 H5 规则一致）
    state.fridayCloseWarningVenue?.let {
        GlassConfirmDialog(
            onDismissRequest = { controller.dismissFridayCloseWarning(proceed = false) },
            title = "温馨提示",
            message = "每周五 14:00 - 22:00 该场馆暂停开放，预约无效！是否仍要继续查看？",
            confirmText = "我知道了",
            cancelText = "取消",
            icon = Icons.Outlined.WarningAmber,
            onConfirm = { controller.dismissFridayCloseWarning(proceed = true) }
        )
    }
}

@Composable
private fun CurrentReserveCard(
    record: ReserveRecord,
    onScanSignIn: () -> Unit,
    onShortLeave: () -> Unit,
    onReturnSeat: () -> Unit,
    onCancel: () -> Unit,
    onAddCalendar: () -> Unit
) {
    val badgeColor = when {
        record.reviewStatus == "2" -> LiquidColors.Red
        record.reviewStatus == "0" -> LiquidColors.Orange
        record.usingStatus == 0 -> LiquidColors.Orange
        record.usingStatus == 1 -> LiquidColors.Mint
        record.usingStatus == 3 -> LiquidColors.Blue
        record.usingStatus == 4 -> LiquidColors.Red
        else -> LiquidColors.Indigo
    }
    GlassCard(modifier = Modifier.fillMaxWidth(), tint = badgeColor, contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    record.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(badgeColor.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(record.statusLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = badgeColor)
                }
            }
            if (record.reservePeriod.isNotBlank() || record.firstReserveTime.isNotBlank()) {
                Text(
                    "时段：${record.reservePeriod.ifBlank { "${record.firstReserveTime} ~ ${record.endReserveTime}" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (record.otherAttendNames.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Outlined.Groups, null, tint = LiquidColors.Indigo, modifier = Modifier.size(15.dp))
                    Text(
                        "其他组员：${record.otherAttendNames}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (record.reviewStatus == "2" && record.failureReason.isNotBlank()) {
                Text(
                    "拒绝理由：${record.failureReason}",
                    style = MaterialTheme.typography.labelSmall,
                    color = LiquidColors.Red,
                    fontWeight = FontWeight.Medium
                )
            }
            if (record.requireSignInTime.isNotBlank()) {
                Text(
                    "最迟签到：${record.requireSignInTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = LiquidColors.Orange,
                    fontWeight = FontWeight.Medium
                )
            }
            if (record.requireSitDownTime.isNotBlank()) {
                Text(
                    "暂离返回截止：${record.requireSitDownTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = LiquidColors.Blue
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if ((record.usingStatus == 0 || record.usingStatus == 3) && record.reviewStatus != "0" && record.reviewStatus != "2") {
                    GlassTextButton(text = "扫码签到", color = LiquidColors.Mint, onClick = onScanSignIn)
                }
                if (record.usingStatus == 1 && !record.isMeetingType) {
                    GlassTextButton(text = "暂离", color = LiquidColors.Blue, onClick = onShortLeave)
                }
                if (record.usingStatus == 1 || record.usingStatus == 3) {
                    GlassTextButton(text = "退座", color = LiquidColors.Orange, onClick = onReturnSeat)
                }
                if (record.canCancel) {
                    GlassTextButton(
                        text = if (record.isMeetingType) "取消申请" else "取消预约",
                        color = LiquidColors.Red,
                        onClick = onCancel
                    )
                }
                if (record.reviewStatus != "2") {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onAddCalendar)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.CalendarMonth, null, tint = LiquidColors.Blue, modifier = Modifier.size(14.dp))
                        Text("加日历", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LiquidColors.Blue)
                    }
                }
            }
        }
    }
}

@Composable
private fun VenueCard(
    venue: ReserveVenue,
    roomType: ReserveRoomType,
    onClick: () -> Unit
) {
    val accent = when {
        venue.isClosed -> MaterialTheme.colorScheme.onSurfaceVariant
        roomType.isRoomApplyType -> LiquidColors.Indigo
        venue.canReserveNum > 0 -> LiquidColors.Mint
        else -> LiquidColors.Orange
    }
    val statusText = when {
        venue.isClosed -> "暂停运营"
        roomType.isRoomApplyType -> "进入申请 ›"
        venue.canReserveNum > 0 -> "余 ${venue.canReserveNum} 座"
        else -> "已满"
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(15.dp),
        onClick = onClick
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (roomType.isRoomApplyType) Icons.Outlined.MeetingRoom else Icons.Outlined.EventSeat,
                    null,
                    tint = accent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    venue.venueName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    venue.address.ifBlank { roomType.subtitle },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(statusText, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeatBookingSheet(
    controller: ReserveController,
    state: ReserveUiState,
    onOpenOfficialWeb: () -> Unit,
    onDismiss: () -> Unit
) {
    val venue = state.activeVenue ?: return
    val page = state.pageData
    val hasVisualMap = page?.seatMap?.isRenderable == true
    var showMapMode by remember(venue.id, hasVisualMap) { mutableStateOf(hasVisualMap) }
    var inspectedListSeat by remember(venue.id) { mutableStateOf<com.mju.campus.data.reserve.ReserveSeat?>(null) }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = venue.venueName,
        subtitle = "选择日期与连续时段，然后点选空闲座位",
        trailing = {
            GlassTextButton(text = "官方网页", onClick = onOpenOfficialWeb)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            if (state.pageLoading || page == null) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            } else {
                // 日期选择
                Text("预约日期", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    page.openDateList.forEach { d ->
                        GlassChip(
                            label = d.substringAfter('-'),
                            selected = state.selectedDate == d,
                            onClick = { controller.selectBookingDate(d) }
                        )
                    }
                }

                // 连续时段选择
                val periods = controller.periodsForDate(page, state.selectedDate)
                Text(
                    "预约时段（可连选多个连续时段）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (periods.isEmpty()) {
                    Text("所选日期暂无可预约时段", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        periods.forEach { p ->
                            GlassChip(
                                label = p,
                                selected = p in state.selectedPeriods,
                                accent = LiquidColors.Indigo,
                                onClick = { controller.toggleBookingPeriod(p) }
                            )
                        }
                    }
                }

                // 座位区标题 + 平面图 / 列表切换
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val availCount = if (state.seatAvailabilityLoaded) {
                        page.seatList.count { seat ->
                            seat.status == 0 && state.seatAvailability[seat.id] == true
                        }
                    } else 0
                    val occupiedCount = if (state.seatAvailabilityLoaded) {
                        (page.seatList.size - availCount).coerceAtLeast(0)
                    } else 0
                    val seatHeading = when {
                        state.seatsLoading -> "正在查询空闲座位…"
                        state.seatAvailabilityError != null -> "座位状态同步失败"
                        !state.seatAvailabilityLoaded -> "请选择预约时段查看空闲座位"
                        else -> "选择座位（可选 $availCount · 不可选 $occupiedCount）"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            seatHeading,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (state.seatsLoading) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    }
                    if (hasVisualMap) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GlassChip(
                                label = "平面图",
                                selected = showMapMode,
                                accent = LiquidColors.Teal,
                                onClick = { showMapMode = true }
                            )
                            GlassChip(
                                label = "列表",
                                selected = !showMapMode,
                                accent = LiquidColors.Blue,
                                onClick = { showMapMode = false }
                            )
                        }
                    }
                }

                state.seatAvailabilityError?.let { errMsg ->
                    GlassCard(
                        tint = LiquidColors.Red,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "无法获取实时占用状态：$errMsg",
                                style = MaterialTheme.typography.bodySmall,
                                color = LiquidColors.Red,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            GlassChip(
                                label = "重试",
                                selected = true,
                                accent = LiquidColors.Red,
                                onClick = controller::retrySeatAvailability
                            )
                        }
                    }
                }

                val seatMap = page.seatMap
                if (page.seatList.isEmpty() && !hasVisualMap) {
                    Text("未返回座位列表，请使用右上角「官方网页」选座", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (showMapMode && seatMap != null && seatMap.isRenderable) {
                    ReserveSeatMapView(
                        seatMap = seatMap,
                        seatList = page.seatList,
                        seatAvailability = state.seatAvailability,
                        availabilityLoaded = state.seatAvailabilityLoaded,
                        seatsLoading = state.seatsLoading,
                        selectedSeatId = state.selectedSeatId,
                        onSelectSeat = { sid -> controller.selectSeat(sid) }
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        page.seatList.chunked(4).forEach { rowSeats ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowSeats.forEach { seat ->
                                    val visual = resolveSeatVisualState(
                                        seatId = seat.id,
                                        seatStatus = seat.status,
                                        seatAvailability = state.seatAvailability,
                                        availabilityLoaded = state.seatAvailabilityLoaded,
                                        seatsLoading = state.seatsLoading,
                                        selectedSeatId = state.selectedSeatId
                                    )
                                    val selected = visual == SeatVisualState.SELECTED
                                    val available = visual == SeatVisualState.AVAILABLE
                                    val blocked = visual == SeatVisualState.OCCUPIED || visual == SeatVisualState.DISABLED
                                    val bg = when (visual) {
                                        SeatVisualState.SELECTED -> LiquidColors.Blue
                                        SeatVisualState.AVAILABLE -> LiquidColors.Mint.copy(alpha = 0.14f)
                                        SeatVisualState.OCCUPIED -> LiquidColors.Red.copy(alpha = 0.08f)
                                        SeatVisualState.DISABLED -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                        SeatVisualState.PENDING -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                    }
                                    val borderColor = when (visual) {
                                        SeatVisualState.SELECTED -> Color.White.copy(alpha = 0.65f)
                                        SeatVisualState.AVAILABLE -> LiquidColors.Mint.copy(alpha = 0.40f)
                                        SeatVisualState.OCCUPIED -> LiquidColors.Red.copy(alpha = 0.28f)
                                        SeatVisualState.DISABLED -> MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                        SeatVisualState.PENDING -> MaterialTheme.colorScheme.outline.copy(alpha = 0.20f)
                                    }
                                    val fg = when (visual) {
                                        SeatVisualState.SELECTED -> Color.White
                                        SeatVisualState.AVAILABLE -> MaterialTheme.colorScheme.onSurface
                                        SeatVisualState.OCCUPIED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f)
                                        SeatVisualState.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                        SeatVisualState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(bg)
                                            .border(
                                                width = if (selected) 1.5.dp else 0.75.dp,
                                                color = borderColor,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable {
                                                inspectedListSeat = seat
                                                if (available || selected) controller.selectSeat(seat.id)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.padding(horizontal = 4.dp)
                                        ) {
                                            Text(
                                                seat.seatName,
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = fg,
                                                textDecoration = if (blocked) TextDecoration.LineThrough else TextDecoration.None,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (blocked) {
                                                Text(
                                                    if (visual == SeatVisualState.OCCUPIED) "已占" else "停用",
                                                    fontSize = 9.sp,
                                                    color = if (visual == SeatVisualState.OCCUPIED) LiquidColors.Red.copy(alpha = 0.78f) else fg,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                                repeat(4 - rowSeats.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        inspectedListSeat?.let { s ->
                            val visual = resolveSeatVisualState(
                                seatId = s.id,
                                seatStatus = s.status,
                                seatAvailability = state.seatAvailability,
                                availabilityLoaded = state.seatAvailabilityLoaded,
                                seatsLoading = state.seatsLoading,
                                selectedSeatId = state.selectedSeatId
                            )
                            val tint = when (visual) {
                                SeatVisualState.SELECTED -> LiquidColors.Blue
                                SeatVisualState.AVAILABLE -> LiquidColors.Mint
                                SeatVisualState.OCCUPIED -> LiquidColors.Red
                                SeatVisualState.DISABLED -> LiquidColors.Orange
                                SeatVisualState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            val statusText = when (visual) {
                                SeatVisualState.SELECTED -> "已选定"
                                SeatVisualState.AVAILABLE -> "可预约"
                                SeatVisualState.OCCUPIED -> "已被预约 · 不可选"
                                SeatVisualState.DISABLED -> "维护停用 · 不可选"
                                SeatVisualState.PENDING -> "正在同步状态…"
                            }
                            GlassCard(
                                tint = tint,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "完整座位名：${s.seatName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = tint
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                val chosenSeatName = page.seatList.firstOrNull { it.id == state.selectedSeatId }?.seatName
                GlassButton(
                    text = when {
                        state.bookingBusy -> "正在提交预约…"
                        state.seatsLoading -> "正在查询座位状态…"
                        chosenSeatName != null -> "确认预约 $chosenSeatName 座位"
                        else -> "请先点选一个空闲座位"
                    },
                    primary = true,
                    enabled = !state.bookingBusy && !state.seatsLoading && state.seatAvailabilityLoaded &&
                        state.selectedSeatId != null && state.selectedPeriods.isNotEmpty(),
                    onClick = controller::submitSeatBooking,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
