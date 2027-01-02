package com.mju.campus.ui.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.feature.campus.CampusOverview
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuBottomBarInset
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular

private fun fmtNum(v: Double): String =
    if (v == v.toLong().toDouble()) "%.0f".format(v) else "%.2f".format(v)

/**
 * 「校园」功能聚合中心：
 * 1. 顶部置顶「驿站取件 + 校园通行码」双亮码 HERO 折射主卡（五平台身份码 + 进出校门动态通行码）；
 * 2. 「宿舍生活」2×2 实时状态 Bento 磁贴（电费 / 洗浴 / 洗衣机 / 直饮水）+ 充电桩横卡；
 * 3. 「学业与校园」整洁双列入口（校园地图 / 图书馆预约 / 成绩学业 / 考试安排 / 空闲教室 / 课程笔记 / 综测计算 / 教务服务）。
 */
@Composable
fun CampusHubScreen(
    overview: CampusOverview,
    onOpenPickup: () -> Unit,
    onOpenPassCode: () -> Unit,
    onOpenElectricity: () -> Unit,
    onOpenShower: () -> Unit,
    onOpenWasher: () -> Unit,
    onOpenWater: () -> Unit,
    onOpenCharger: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenReserve: () -> Unit,
    onOpenGrades: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenClassroom: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenComprehensive: () -> Unit,
    onOpenServices: () -> Unit
) {
    val pickupSummary by overview.pickupSummary.collectAsState()
    val passCodeSummary by overview.passCodeSummary.collectAsState()
    val chargerSummary by overview.chargerSummary.collectAsState()
    val whqConfig by overview.whqConfig.collectAsState()
    val showerConfig by overview.showerConfig.collectAsState()
    val washerConfig by overview.washerConfig.collectAsState()
    val leshuangConfig by overview.leshuangConfig.collectAsState()
    val washerPlatform by overview.washerPlatform.collectAsState()
    val waterConfig by overview.waterConfig.collectAsState()
    val grades by overview.grades.collectAsState()
    val exams by overview.exams.collectAsState()
    val notes by overview.notes.collectAsState()
    val settings by overview.settings.collectAsState()
    val semantic = LocalMjuSemanticColors.current
    val bottomBarInset = LocalMjuBottomBarInset.current

    MjuPageScaffold(
        title = "校园",
        subtitle = "通行码 · 驿站取件 · 宿舍生活 · 学业工具"
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe + bottomBarInset),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.sectionGap)
        ) {
            // ── 置顶双亮码 HERO 折射主卡：驿站取件 + 校园通行码 ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MjuSpacing.md)
            ) {
                GlassCard(
                    modifier = Modifier.weight(1f),
                    level = GlassSurfaceLevel.HERO,
                    shape = MjuRadius.lgShape,
                    tint = LiquidColors.Orange,
                    contentPadding = PaddingValues(14.dp),
                    haptic = true,
                    onClick = onOpenPickup
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(MjuRadius.smShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(LiquidColors.Orange, Color(0xFFFF5E3A))
                                        )
                                    )
                                    .border(0.85.dp, Color.White.copy(alpha = 0.42f), MjuRadius.smShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.QrCode2,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            GlassBadge(
                                text = if (pickupSummary.waitPickupCount > 0) "${pickupSummary.waitPickupCount} 待取" else "亮码",
                                tone = if (pickupSummary.waitPickupCount > 0) GlassBadgeTone.DANGER else GlassBadgeTone.WARNING
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "驿站取件",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                if (pickupSummary.loggedInCount > 0) {
                                    "已绑 ${pickupSummary.loggedInCount}/5 平台"
                                } else {
                                    "五平台身份码"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val passAccent = if (passCodeSummary.expired) semantic.danger else Color(0xFF35AE81)
                GlassCard(
                    modifier = Modifier.weight(1f),
                    level = GlassSurfaceLevel.HERO,
                    shape = MjuRadius.lgShape,
                    tint = passAccent,
                    contentPadding = PaddingValues(14.dp),
                    haptic = true,
                    onClick = onOpenPassCode
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(MjuRadius.smShape)
                                    .background(
                                        Brush.linearGradient(
                                            if (passCodeSummary.expired) {
                                                listOf(semantic.danger, Color(0xFFD9382E))
                                            } else {
                                                listOf(Color(0xFF35AE81), Color(0xFF1F8E68))
                                            }
                                        )
                                    )
                                    .border(0.85.dp, Color.White.copy(alpha = 0.42f), MjuRadius.smShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.VerifiedUser,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                            GlassBadge(
                                text = when {
                                    passCodeSummary.expired -> "已到期"
                                    passCodeSummary.ready -> "绿码"
                                    else -> "亮码"
                                },
                                tone = when {
                                    passCodeSummary.expired -> GlassBadgeTone.DANGER
                                    passCodeSummary.ready -> GlassBadgeTone.SUCCESS
                                    else -> GlassBadgeTone.ACCENT
                                }
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "校园通行码",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                when {
                                    passCodeSummary.realName.isNotBlank() -> "${passCodeSummary.realName} · 动态刷新"
                                    else -> "进出校门一秒亮码"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // ── 分区 1：宿舍生活（2×2 实时状态 Bento 磁贴 + 充电桩横卡）──
            Column(verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)) {
                GlassSectionLabel("宿舍生活")

                val elecVal = whqConfig.lastBalance?.let { "${fmtNum(it)} 度" }
                    ?: if (whqConfig.hasRoom) "点击刷新" else "未选宿舍"
                val elecLow = whqConfig.lastBalance != null && whqConfig.lastBalance!! < whqConfig.threshold
                val elecSub = if (whqConfig.hasRoom) whqConfig.roomLabel else "免登录直连查电"

                val showerRunning = showerConfig.activeOrder != null
                val showerVal = when {
                    showerRunning -> "使用中"
                    !showerConfig.isBound -> "未绑定"
                    else -> showerConfig.displayBalanceText ?: "已绑定"
                }
                val showerSub = when {
                    showerRunning -> showerConfig.activeOrder?.deviceName.orEmpty().ifBlank { "热水开启中" }
                    showerConfig.isBound -> showerConfig.lastDevice?.name ?: "4G / 蓝牙控水"
                    else -> "趣智校园洗浴"
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MjuSpacing.md)) {
                    DormBentoTile(
                        title = "宿舍电费",
                        value = elecVal,
                        subtitle = elecSub,
                        icon = Icons.Outlined.Bolt,
                        accent = if (elecLow) semantic.danger else LiquidColors.Orange,
                        highlightBadge = if (elecLow) "偏低" else null,
                        badgeTone = GlassBadgeTone.DANGER,
                        onClick = onOpenElectricity,
                        modifier = Modifier.weight(1f)
                    )
                    DormBentoTile(
                        title = "宿舍洗浴",
                        value = showerVal,
                        subtitle = showerSub,
                        icon = Icons.Outlined.Shower,
                        accent = if (showerRunning) LiquidColors.Orange else LiquidColors.Teal,
                        highlightBadge = if (showerRunning) "供水中" else null,
                        badgeTone = GlassBadgeTone.WARNING,
                        onClick = onOpenShower,
                        modifier = Modifier.weight(1f)
                    )
                }

                val useLeshuang = washerPlatform == "leshuang" || (!washerConfig.isLoggedIn && leshuangConfig.isBound)
                val washerRunning = if (useLeshuang) {
                    leshuangConfig.activeOrder != null
                } else {
                    washerConfig.isLoggedIn && washerConfig.lastStatusCode == 2 && washerConfig.lastLeftMinutes > 0
                }
                val washerVal = if (useLeshuang) {
                    when {
                        leshuangConfig.activeOrder != null -> "运行中"
                        leshuangConfig.isBound -> "¥${fmtNum(leshuangConfig.totalBalance)}"
                        leshuangConfig.pinnedFloor.isNotBlank() -> leshuangConfig.pinnedFloor
                        leshuangConfig.hasSharedQueryCred -> "免登查空闲"
                        else -> "双平台"
                    }
                } else {
                    when {
                        !washerConfig.isLoggedIn -> "未登录"
                        washerConfig.lastStatusCode == 2 && washerConfig.lastLeftMinutes > 0 ->
                            "剩 ${washerConfig.lastLeftMinutes} 分"
                        washerConfig.lastRemainDays > 0 -> "月卡 ${washerConfig.lastRemainDays} 天"
                        washerConfig.hasDevice -> "待机"
                        else -> "已登录"
                    }
                }
                val washerSub = if (useLeshuang) "乐爽 / 小依双平台" else washerConfig.deviceName.ifBlank { "小依 / 乐爽洗衣" }

                val waterVal = waterConfig.lastBalance?.let { "¥${fmtNum(it)}" }
                    ?: if (waterConfig.isBound) "待刷新" else "未绑定"
                val waterSub = if (waterConfig.isBound) waterConfig.displayTitle else "余额与用水流水"

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MjuSpacing.md)) {
                    DormBentoTile(
                        title = "宿舍洗衣机",
                        value = washerVal,
                        subtitle = washerSub,
                        icon = Icons.Outlined.LocalLaundryService,
                        accent = LiquidColors.Blue,
                        highlightBadge = if (washerRunning) "洗衣中" else null,
                        badgeTone = GlassBadgeTone.ACCENT,
                        onClick = onOpenWasher,
                        modifier = Modifier.weight(1f)
                    )
                    DormBentoTile(
                        title = "直饮水",
                        value = waterVal,
                        subtitle = waterSub,
                        icon = Icons.Outlined.WaterDrop,
                        accent = semantic.success,
                        onClick = onOpenWater,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 校园电动自行车充电桩（免登直达支付宝 / 项目组只读缓存实时空闲）
                val chargerAccent = when {
                    chargerSummary.isExpired -> semantic.danger
                    chargerSummary.knownIdleCount != null && chargerSummary.knownIdleCount!! > 0 -> semantic.success
                    chargerSummary.isBound -> LiquidColors.Teal
                    else -> semantic.success
                }
                val chargerValue = when {
                    chargerSummary.isExpired -> "已过期"
                    chargerSummary.knownIdleCount != null && chargerSummary.knownTotalCount != null ->
                        "空 ${chargerSummary.knownIdleCount}/${chargerSummary.knownTotalCount} 口"
                    chargerSummary.outdated -> "待更新"
                    chargerSummary.isBound -> "待查询"
                    else -> "免登直达"
                }
                val chargerSub = when {
                    chargerSummary.isExpired -> "个人 Cookie 已到期 · 点此更新或切换免登"
                    chargerSummary.isBound -> listOfNotNull(
                        chargerSummary.selectedZone,
                        chargerSummary.balanceText?.let { "余额 $it" }
                    ).joinToString(" · ")
                    else -> "校内 4 片区 23 台桩 · 一键跳支付宝查空闲"
                }
                GlassCard(
                    shape = MjuRadius.mdShape,
                    tint = chargerAccent,
                    contentPadding = PaddingValues(horizontal = MjuSpacing.lg, vertical = MjuSpacing.cardCompact),
                    haptic = true,
                    onClick = onOpenCharger
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MjuSpacing.md)
                    ) {
                        GlassIconContainer(
                            icon = Icons.Outlined.EvStation,
                            accent = chargerAccent,
                            size = 40.dp,
                            iconSize = 21.dp,
                            shape = MjuRadius.smShape
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "校园充电桩",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                chargerSub,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        GlassBadge(
                            text = chargerValue,
                            customColor = chargerAccent
                        )
                    }
                }
            }

            // ── 分区 2：学业与校园（整洁双列卡片网格）──
            Column(verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)) {
                GlassSectionLabel("学业与校园")

                val pendingNotes = notes.count { !it.done }
                val tools = listOf(
                    ToolEntry("校园地图", "离线导航与教室定位", Icons.Outlined.Map, semantic.success, onOpenMap),
                    ToolEntry("图书馆预约", "座位 · 空间 · 扫码落座", Icons.Outlined.LocalLibrary, LiquidColors.Teal, onOpenReserve),
                    ToolEntry(
                        "成绩与学业",
                        if (grades.isEmpty()) "绩点 · 明细 · 进度" else "${grades.size} 门 · ${settings.gpaFormula.displayName}",
                        Icons.Outlined.BarChart,
                        LiquidColors.Blue,
                        onOpenGrades
                    ),
                    ToolEntry(
                        "考试安排",
                        if (exams.isEmpty()) "考场座位与倒计时" else "本学期 ${exams.size} 场",
                        Icons.AutoMirrored.Outlined.EventNote,
                        LiquidColors.Orange,
                        onOpenExams
                    ),
                    ToolEntry("空闲教室", "按周次与节次速查", Icons.Outlined.MeetingRoom, LiquidColors.Teal, onOpenClassroom),
                    ToolEntry(
                        "课程笔记",
                        if (pendingNotes > 0) "$pendingNotes 项待办作业/考点" else "作业 · 笔记 · 考点",
                        Icons.Outlined.EditNote,
                        LiquidColors.Pink,
                        onOpenNotes
                    ),
                    ToolEntry("综测计算", "德智体美劳折算", Icons.Outlined.Calculate, LiquidColors.Indigo, onOpenComprehensive),
                    ToolEntry("教务服务", "选课 · 教材 · 培养方案", Icons.Outlined.Widgets, LiquidColors.Purple, onOpenServices)
                )

                tools.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MjuSpacing.md)) {
                        pair.forEach { entry ->
                            ToolCompactTile(entry = entry, modifier = Modifier.weight(1f))
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private data class ToolEntry(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val onClick: () -> Unit
)

@Composable
private fun GlassIconContainer(
    icon: ImageVector,
    accent: Color,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    shape: androidx.compose.ui.graphics.Shape
) {
    val dark = LocalAppAppearance.current.isDark
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(accent.copy(alpha = if (dark) 0.22f else 0.14f))
            .border(0.75.dp, accent.copy(alpha = if (dark) 0.36f else 0.26f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun DormBentoTile(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlightBadge: String? = null,
    badgeTone: GlassBadgeTone = GlassBadgeTone.ACCENT
) {
    GlassCard(
        modifier = modifier,
        shape = MjuRadius.mdShape,
        tint = accent,
        contentPadding = PaddingValues(MjuSpacing.cardCompact),
        haptic = true,
        onClick = onClick
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(MjuSpacing.sm)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconContainer(
                    icon = icon,
                    accent = accent,
                    size = 36.dp,
                    iconSize = 19.dp,
                    shape = CircleShape
                )
                if (highlightBadge != null) {
                    GlassBadge(text = highlightBadge, tone = badgeTone)
                } else {
                    Text(
                        title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                value,
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (highlightBadge != null) "$title · $subtitle" else subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ToolCompactTile(
    entry: ToolEntry,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier,
        shape = MjuRadius.mdShape,
        contentPadding = PaddingValues(horizontal = MjuSpacing.cardCompact, vertical = MjuSpacing.md),
        haptic = true,
        onClick = entry.onClick
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassIconContainer(
                icon = entry.icon,
                accent = entry.accent,
                size = 38.dp,
                iconSize = 20.dp,
                shape = MjuRadius.xsShape
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    entry.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
