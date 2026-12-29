package com.mju.campus.ui.campus

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.sp
import com.mju.campus.feature.campus.CampusOverview
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar

private fun fmtNum(v: Double): String =
    if (v == v.toLong().toDouble()) "%.0f".format(v) else "%.2f".format(v)

/**
 * 「校园」功能聚合中心：
 * 1. 顶部置顶「驿站取件 · 一秒亮码」快捷大卡（五平台身份码 + 待取件数）；
 * 2. 「宿舍生活」2×2 实时状态 Bento 磁贴（电费 / 洗浴 / 洗衣机 / 直饮水）；
 * 3. 「学业与校园」整洁双列入口（校园地图 / 成绩学业 / 考试安排 / 空闲教室 / 课程笔记 / 综测计算 / 教务服务）。
 */
@Composable
fun CampusHubScreen(
    overview: CampusOverview,
    onOpenPickup: () -> Unit,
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

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = "校园",
                subtitle = "驿站取件 · 宿舍生活 · 学业工具"
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ── 置顶快捷主卡：驿站取件一秒亮码 ──
            GlassCard(
                tint = LiquidColors.Orange,
                contentPadding = PaddingValues(18.dp),
                onClick = onOpenPickup
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(LiquidColors.Orange, Color(0xFFFF5E3A))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.QrCode2,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "驿站取件",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (pickupSummary.waitPickupCount > 0) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(LiquidColors.Red.copy(alpha = 0.16f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        "${pickupSummary.waitPickupCount} 件待取",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = LiquidColors.Red
                                    )
                                }
                            }
                        }
                        Text(
                            if (pickupSummary.loggedInCount > 0) {
                                "已绑定 ${pickupSummary.loggedInCount}/5 平台 · 点击一秒亮出身份码"
                            } else {
                                "聚合菜鸟 / 拼多多 / 京东 / 顺丰 / 如意邻里身份码"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.Orange)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "亮码",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

            // ── 分区 1：宿舍生活（2×2 实时状态 Bento 磁贴）──
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DormBentoTile(
                        title = "宿舍电费",
                        value = elecVal,
                        subtitle = elecSub,
                        icon = Icons.Outlined.Bolt,
                        accent = if (elecLow) LiquidColors.Red else LiquidColors.Orange,
                        onClick = onOpenElectricity,
                        modifier = Modifier.weight(1f)
                    )
                    DormBentoTile(
                        title = "宿舍洗浴",
                        value = showerVal,
                        subtitle = showerSub,
                        icon = Icons.Outlined.Shower,
                        accent = if (showerRunning) LiquidColors.Orange else LiquidColors.Teal,
                        onClick = onOpenShower,
                        modifier = Modifier.weight(1f)
                    )
                }

                val useLeshuang = washerPlatform == "leshuang" || (!washerConfig.isLoggedIn && leshuangConfig.isBound)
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

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DormBentoTile(
                        title = "宿舍洗衣机",
                        value = washerVal,
                        subtitle = washerSub,
                        icon = Icons.Outlined.LocalLaundryService,
                        accent = LiquidColors.Blue,
                        onClick = onOpenWasher,
                        modifier = Modifier.weight(1f)
                    )
                    DormBentoTile(
                        title = "直饮水",
                        value = waterVal,
                        subtitle = waterSub,
                        icon = Icons.Outlined.WaterDrop,
                        accent = LiquidColors.Mint,
                        onClick = onOpenWater,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 校园电动自行车充电桩（免登直达支付宝 / 项目组只读缓存实时空闲）
                val chargerAccent = when {
                    chargerSummary.isExpired -> LiquidColors.Red
                    chargerSummary.knownIdleCount != null && chargerSummary.knownIdleCount!! > 0 -> LiquidColors.Mint
                    chargerSummary.isBound -> LiquidColors.Teal
                    else -> LiquidColors.Mint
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
                    tint = chargerAccent,
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 13.dp),
                    onClick = onOpenCharger
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(chargerAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.EvStation,
                                contentDescription = null,
                                tint = chargerAccent,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "校园充电桩",
                                style = MaterialTheme.typography.bodyMedium,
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(chargerAccent.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                chargerValue,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = chargerAccent
                            )
                        }
                    }
                }
            }

            // ── 分区 2：学业与校园（整洁双列卡片网格）──
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassSectionLabel("学业与校园")

                val pendingNotes = notes.count { !it.done }
                val tools = listOf(
                    ToolEntry("校园地图", "离线导航与教室定位", Icons.Outlined.Map, LiquidColors.Mint, onOpenMap),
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
private fun DormBentoTile(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier,
        tint = accent,
        contentPadding = PaddingValues(14.dp),
        onClick = onClick
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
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
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp),
        onClick = entry.onClick
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(entry.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(entry.icon, contentDescription = null, tint = entry.accent, modifier = Modifier.size(20.dp))
            }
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
