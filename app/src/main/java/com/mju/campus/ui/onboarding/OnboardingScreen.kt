package com.mju.campus.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.R
import com.mju.campus.feature.campus.CampusOverview
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.feature.settings.SettingsFeature
import com.mju.campus.feature.study.StudyFeature
import com.mju.campus.ui.chaoxing.ChaoxingLoginSheet
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuReducedMotion
import com.mju.design.theme.MjuControlSize
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val STEP_LABELS = listOf("欢迎", "教务", "服务", "偏好", "完成")

/**
 * 首次安装 5 步引导配置向导（「初次设置」1/5 ~ 5/5）：
 * 1. 欢迎：品牌徽标、核心能力一览、开始设置 / 暂时跳过
 * 2. 教务：绑定正方教务并导入本学期课表
 * 3. 服务：按需快速绑定驿站取件、宿舍电费、洗浴、洗衣机、直饮水
 * 4. 偏好：开学第一周日期、周末列与上课提醒开关、桌面小组件装扮
 * 5. 完成：配置汇总并进入 App
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    overview: CampusOverview,
    preferences: SettingsFeature,
    schedule: ScheduleFeature,
    learning: StudyFeature,
    onOpenJiaowu: () -> Unit,
    onOpenPickup: () -> Unit,
    onOpenElectricity: () -> Unit,
    onOpenShower: () -> Unit,
    onOpenWasher: () -> Unit,
    onOpenWater: () -> Unit,
    onOpenWidgetStudio: () -> Unit,
    onFinish: () -> Unit
) {
    val courses by schedule.courses.collectAsState()
    val jwglConfig by schedule.jwglConfig.collectAsState()
    val cxConnected by learning.connected.collectAsState()
    val settings by schedule.settings.collectAsState()
    val whqConfig by overview.whqConfig.collectAsState()
    val showerConfig by overview.showerConfig.collectAsState()
    val washerConfig by overview.washerConfig.collectAsState()
    val leshuangConfig by overview.leshuangConfig.collectAsState()
    val waterConfig by overview.waterConfig.collectAsState()
    val pickupSummary by overview.pickupSummary.collectAsState()

    var step by rememberSaveable { mutableIntStateOf(0) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showChaoxingLogin by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    BackHandler(enabled = step > 0) {
        step = (step - 1).coerceAtLeast(0)
    }

    fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val boundServiceCount = listOf(
        pickupSummary.loggedInCount > 0,
        whqConfig.hasRoom,
        showerConfig.isBound,
        washerConfig.isLoggedIn || leshuangConfig.isBound,
        waterConfig.isBound
    ).count { it }

    val enabledReminderCount = listOf(
        settings.remindBeforeClass,
        settings.remindAtClassStart,
        settings.remindEarlyMorning
    ).count { it }

    val theme = LocalAppAppearance.current
    val reducedMotion = LocalMjuReducedMotion.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = MjuSpacing.screenHorizontal, vertical = 14.dp)
    ) {
        // ── 顶部标题栏 + 5 段进度条（参考初次设置 1/5 设计） ──
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "初次设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "${step + 1} / ${STEP_LABELS.size}",
                style = MaterialTheme.typography.labelLarge.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            STEP_LABELS.forEachIndexed { idx, label ->
                val active = idx <= step
                val isCurrent = idx == step
                val barColor by animateColorAsState(
                    targetValue = if (active) theme.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    animationSpec = tween(if (reducedMotion) 1 else 220),
                    label = "step-bar"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(MjuRadius.xsShape)
                        .clickable(role = Role.Tab) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            step = idx
                        }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(MjuRadius.pillShape)
                            .background(barColor)
                    )
                    Spacer(Modifier.height(7.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) theme.accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // ── 主体分步内容区 ──
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(1)).togetherWith(fadeOut(tween(1)))
                } else {
                    val forward = targetState > initialState
                    if (forward) {
                        (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { it / 12 })
                            .togetherWith(fadeOut(tween(120)))
                    } else {
                        (fadeIn(tween(170)) +
                            slideInHorizontally(tween(190)) { -it / 14 })
                            .togetherWith(fadeOut(tween(120)))
                    }
                }
            },
            label = "onboarding-step"
        ) { curStep ->
            when (curStep) {
                // ── Step 1: 欢迎 ──
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .clip(RoundedCornerShape(30.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF0A54B5), LiquidColors.Blue, LiquidColors.Indigo)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color.White.copy(alpha = 0.94f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.mju_logo),
                                    contentDescription = "闽江校园通",
                                    modifier = Modifier.size(66.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(24.dp))
                        Text(
                            "欢迎使用 闽江校园通",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "课表、宿舍生活与驿站取件，一站搞定",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(26.dp))

                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            WelcomeFeaturePill(
                                icon = Icons.Outlined.CalendarMonth,
                                accent = LiquidColors.Blue,
                                title = "课程",
                                desc = "教务直连同步课表与桌面小组件"
                            )
                            WelcomeFeaturePill(
                                icon = Icons.Outlined.QrCode2,
                                accent = LiquidColors.Orange,
                                title = "驿站",
                                desc = "五平台身份码一秒亮码与包裹聚合"
                            )
                            WelcomeFeaturePill(
                                icon = Icons.Outlined.Bolt,
                                accent = LiquidColors.Teal,
                                title = "宿舍",
                                desc = "电费、洗浴、洗衣机与直饮水直连"
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }

                // ── Step 2: 教务与学习通 ──
                1 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            "连接教务与学习通",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "全部采用纯本地协议直连，账号凭据仅以 AES-256 加密保存在本机。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val connected = jwglConfig.cookieEnc.isNotBlank() || courses.isNotEmpty()
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = if (connected) LiquidColors.Mint else LiquidColors.Blue,
                            contentPadding = PaddingValues(18.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background((if (connected) LiquidColors.Mint else LiquidColors.Blue).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (connected) Icons.Outlined.CheckCircle else Icons.Outlined.School,
                                        contentDescription = null,
                                        tint = if (connected) LiquidColors.Mint else LiquidColors.Blue,
                                        modifier = Modifier.size(25.dp)
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        if (courses.isNotEmpty()) "正方教务 · 已导 ${courses.size} 门课"
                                        else if (jwglConfig.cookieEnc.isNotBlank()) "正方教务 · 已连接"
                                        else "正方教务系统",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        if (jwglConfig.username.isNotBlank()) "学号 ${jwglConfig.username} · 课表 / 成绩 / 考试"
                                        else "一键导入本学期课表、成绩与考场安排",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            GlassButton(
                                text = if (connected) "重新同步 / 切换教务账号" else "登录正方教务并导课表",
                                icon = Icons.Outlined.School,
                                primary = !connected,
                                onClick = onOpenJiaowu,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = if (cxConnected) LiquidColors.Mint else LiquidColors.Indigo,
                            contentPadding = PaddingValues(18.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background((if (cxConnected) LiquidColors.Mint else LiquidColors.Indigo).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (cxConnected) Icons.Outlined.CheckCircle else Icons.Outlined.NotificationsActive,
                                        contentDescription = null,
                                        tint = if (cxConnected) LiquidColors.Mint else LiquidColors.Indigo,
                                        modifier = Modifier.size(25.dp)
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        if (cxConnected) "超星学习通 · 已连接" else "超星学习通",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        if (cxConnected) "已就绪，可同步课堂签到、作业与错题"
                                        else "原生玻璃登录，免跳转网页即可同步通知与作业",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            GlassButton(
                                text = if (cxConnected) "重新登录学习通" else "登录超星学习通",
                                icon = Icons.Outlined.NotificationsActive,
                                primary = connected && !cxConnected,
                                onClick = { showChaoxingLogin = true },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // ── Step 3: 宿舍与驿站服务 ──
                2 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "按需启用校园与宿舍服务",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "所有服务均为纯本地直连，挑你常用的现在配好，不需要的直接跳过即可。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                            ServiceSetupRow(
                                icon = Icons.Outlined.QrCode2,
                                accent = LiquidColors.Orange,
                                title = "驿站取件（五平台亮码）",
                                subtitle = "淘宝菜鸟 / 拼多多 / 京东 / 顺丰 / 如意邻里",
                                status = if (pickupSummary.loggedInCount > 0) "已绑 ${pickupSummary.loggedInCount}/5" else "去绑定",
                                done = pickupSummary.loggedInCount > 0,
                                divider = true,
                                onClick = onOpenPickup
                            )
                            ServiceSetupRow(
                                icon = Icons.Outlined.Bolt,
                                accent = LiquidColors.Orange,
                                title = "宿舍电费",
                                subtitle = if (whqConfig.hasRoom) whqConfig.roomLabel else "免登录选择宿舍房间，支持低电预警",
                                status = if (whqConfig.hasRoom) "已选房" else "去选择",
                                done = whqConfig.hasRoom,
                                divider = true,
                                onClick = onOpenElectricity
                            )
                            ServiceSetupRow(
                                icon = Icons.Outlined.Shower,
                                accent = LiquidColors.Teal,
                                title = "宿舍洗浴",
                                subtitle = "趣智校园 4G / 蓝牙双通道控水",
                                status = if (showerConfig.isBound) "已绑定" else "去绑定",
                                done = showerConfig.isBound,
                                divider = true,
                                onClick = onOpenShower
                            )
                            val washerReady = washerConfig.isLoggedIn || leshuangConfig.isBound
                            ServiceSetupRow(
                                icon = Icons.Outlined.LocalLaundryService,
                                accent = LiquidColors.Blue,
                                title = "宿舍洗衣机",
                                subtitle = "乐爽 / 小依双平台查空闲与取衣提醒",
                                status = if (washerReady) "已配置" else "去查看",
                                done = washerReady,
                                divider = true,
                                onClick = onOpenWasher
                            )
                            ServiceSetupRow(
                                icon = Icons.Outlined.WaterDrop,
                                accent = LiquidColors.Mint,
                                title = "直饮水余额",
                                subtitle = "水卡余额与用水流水直连查询",
                                status = if (waterConfig.isBound) "已绑定" else "去绑定",
                                done = waterConfig.isBound,
                                divider = false,
                                onClick = onOpenWater
                            )
                        }
                    }
                }

                // ── Step 4: 偏好与提醒 ──
                3 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "课表偏好与上课提醒",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "确认开学第一周日期与提醒开关，避免错过早八和调课。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                            ServiceSetupRow(
                                icon = Icons.Outlined.CalendarMonth,
                                accent = LiquidColors.Blue,
                                title = "开学第一周（周一）",
                                subtitle = "自动按周一对齐，用于计算当前教学周",
                                status = formatWeekStart(settings.weekStartMillis),
                                done = settings.weekStartMillis > 0L,
                                divider = true,
                                onClick = { showDatePicker = true }
                            )
                            PreferenceSwitchRow(
                                title = "课表显示周六与周日",
                                subtitle = "周末有选修或实验课时建议开启",
                                checked = settings.showWeekend,
                                divider = true,
                                onCheckedChange = { schedule.saveSettings(settings.copy(showWeekend = it)) }
                            )
                            PreferenceSwitchRow(
                                title = "课前 ${settings.resolvedRemindBeforeMinutes} 分钟提醒",
                                subtitle = "提前提示下一节课时间与教室",
                                checked = settings.remindBeforeClass,
                                divider = true,
                                onCheckedChange = {
                                    if (it) requestNotifPermissionIfNeeded()
                                    schedule.saveSettings(settings.copy(remindBeforeClass = it))
                                }
                            )
                            PreferenceSwitchRow(
                                title = "晚间早八预告提醒",
                                subtitle = "前一天晚上 21:00 预告次日第一节课",
                                checked = settings.remindEarlyMorning,
                                divider = true,
                                onCheckedChange = {
                                    if (it) requestNotifPermissionIfNeeded()
                                    schedule.saveSettings(settings.copy(remindEarlyMorning = it))
                                }
                            )
                            ServiceSetupRow(
                                icon = Icons.Outlined.Palette,
                                accent = LiquidColors.Teal,
                                title = "桌面小组件装扮",
                                subtitle = "本周课表留白对齐 · 液态玻璃配色",
                                status = "去预览",
                                done = false,
                                divider = false,
                                onClick = onOpenWidgetStudio
                            )
                        }
                    }
                }

                // ── Step 5: 完成 ──
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(CircleShape)
                                .background(LiquidColors.Mint.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = LiquidColors.Mint,
                                modifier = Modifier.size(52.dp)
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            "全部准备就绪",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "你随时可以在「我的 → 重新运行初次设置」再次打开本向导",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(22.dp))

                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SummaryItemRow(
                                    label = "教务与学习通",
                                    value = buildList {
                                        if (courses.isNotEmpty()) add("${courses.size} 门课")
                                        if (cxConnected) add("学习通已连")
                                    }.joinToString(" · ").ifBlank { "稍后绑定" },
                                    accent = if (courses.isNotEmpty() || cxConnected) LiquidColors.Mint else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                GlassDivider()
                                SummaryItemRow(
                                    label = "校园与宿舍服务",
                                    value = if (boundServiceCount > 0) "已配置 $boundServiceCount 项" else "随时可在「校园」页配置",
                                    accent = if (boundServiceCount > 0) LiquidColors.Blue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                GlassDivider()
                                SummaryItemRow(
                                    label = "上课提醒",
                                    value = if (enabledReminderCount > 0) "已开启 $enabledReminderCount 项" else "未开启",
                                    accent = if (enabledReminderCount > 0) LiquidColors.Orange else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ── 底部行动按钮栏 ──
        when (step) {
            0 -> {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassButton(
                        text = "开始设置",
                        icon = Icons.AutoMirrored.Filled.ArrowForward,
                        primary = true,
                        onClick = { step = 1 },
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassTextButton(
                        text = "暂时跳过",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = {
                            preferences.completeOnboarding()
                            onFinish()
                        }
                    )
                }
            }

            STEP_LABELS.lastIndex -> {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "上一步",
                        onClick = { step -= 1 },
                        modifier = Modifier.weight(0.38f)
                    )
                    GlassButton(
                        text = "进入闽江校园通",
                        primary = true,
                        onClick = {
                            preferences.completeOnboarding()
                            onFinish()
                        },
                        modifier = Modifier.weight(0.62f)
                    )
                }
            }

            else -> {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassButton(
                        text = "上一步",
                        onClick = { step -= 1 },
                        modifier = Modifier.weight(0.38f)
                    )
                    GlassButton(
                        text = "下一步",
                        icon = Icons.AutoMirrored.Filled.ArrowForward,
                        primary = true,
                        onClick = { step += 1 },
                        modifier = Modifier.weight(0.62f)
                    )
                }
            }
        }
    }

    if (showChaoxingLogin) {
        ChaoxingLoginSheet(
            learning = learning,
            onDismiss = { showChaoxingLogin = false },
            onLoggedIn = {
                learning.syncChaoxing { _, _ -> learning.syncChaoxingStudy { _, _ -> } }
            }
        )
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = settings.weekStartMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                GlassTextButton(
                    text = "确定",
                    onClick = {
                        pickerState.selectedDateMillis?.let { picked ->
                            schedule.saveSettings(settings.copy(weekStartMillis = alignToMondayMillis(picked)))
                        }
                        showDatePicker = false
                    }
                )
            },
            dismissButton = {
                GlassTextButton(
                    text = "取消",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = { showDatePicker = false }
                )
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun WelcomeFeaturePill(
    icon: ImageVector,
    accent: Color,
    title: String,
    desc: String
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        level = GlassSurfaceLevel.SUBTLE,
        shape = MjuRadius.pillShape,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ServiceSetupRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    subtitle: String,
    status: String,
    done: Boolean,
    divider: Boolean,
    onClick: () -> Unit
) {
    val dark = LocalAppAppearance.current.isDark
    val haptic = LocalHapticFeedback.current
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = MjuControlSize.settingRowMinHeight)
                .clickable(role = Role.Button) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(MjuRadius.xsShape)
                    .background(accent.copy(alpha = if (dark) 0.20f else 0.14f))
                    .border(0.65.dp, accent.copy(alpha = if (dark) 0.34f else 0.24f), MjuRadius.xsShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassBadge(
                text = status,
                tone = if (done) GlassBadgeTone.SUCCESS else GlassBadgeTone.ACCENT
            )
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        if (divider) {
            GlassDivider(Modifier.padding(start = 64.dp, end = 16.dp))
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    divider: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = MjuControlSize.settingRowMinHeight)
                .clickable(role = Role.Switch) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(!checked)
                }
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        if (divider) {
            GlassDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun SummaryItemRow(label: String, value: String, accent: Color) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = accent)
    }
}

private fun alignToMondayMillis(millis: Long): Long {
    val c = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        val dow = get(Calendar.DAY_OF_WEEK)
        val diff = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
        add(Calendar.DAY_OF_MONTH, diff)
    }
    return c.timeInMillis
}

private fun formatWeekStart(millis: Long): String =
    if (millis <= 0L) "未设置"
    else SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(millis))
