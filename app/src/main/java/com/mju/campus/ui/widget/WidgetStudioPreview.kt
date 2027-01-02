package com.mju.campus.ui.widget

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.PlannedSlotCard
import com.mju.campus.data.ResolvedWidgetPalette
import com.mju.campus.data.WeekSlotLayoutPlanner
import com.mju.campus.data.WeekWidgetLayout
import com.mju.campus.data.WidgetPaletteResolver
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.widget.CampusWidgetKind
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import kotlin.math.roundToInt
@Composable
internal fun LivePreviewStage(
    kind: CampusWidgetKind,
    style: WidgetStyleConfig,
    palette: ResolvedWidgetPalette,
    backdrop: Bitmap?,
    wallpaper: MockWallpaper,
    onSelectWallpaper: (MockWallpaper) -> Unit,
    allowKindSwitch: Boolean,
    onSelectKind: (CampusWidgetKind) -> Unit
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        // 模拟桌面壁纸画布
        Box(
            Modifier
                .fillMaxWidth()
                .height(178.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(wallpaper.colors))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
        ) {
            // 右上角壁纸切换胶囊
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.28f))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MockWallpaper.entries.forEach { wp ->
                    val active = wp == wallpaper
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(wp.colors))
                            .border(
                                width = if (active) 1.8.dp else 0.8.dp,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.45f),
                                shape = CircleShape
                            )
                            .clickable { onSelectWallpaper(wp) }
                    )
                }
            }

            // 居中真实比例小组件预览
            val ratio = (kind.defaultWidthDp.toFloat() / kind.defaultHeightDp.toFloat())
                .coerceIn(0.62f, 2.75f)
            val previewHeight = when (kind) {
                CampusWidgetKind.NEXT_CLASS -> 94.dp
                CampusWidgetKind.PASS_CODE -> 84.dp
                CampusWidgetKind.WEEK_SCHEDULE,
                CampusWidgetKind.WEEK7_SCHEDULE,
                CampusWidgetKind.TODAY_VERTICAL,
                CampusWidgetKind.TODAY_TOMORROW -> 142.dp
                else -> 124.dp
            }
            Box(
                Modifier
                    .align(Alignment.Center)
                    .padding(top = 18.dp, bottom = 10.dp, start = 16.dp, end = 16.dp)
                    .height(previewHeight)
                    .aspectRatio(ratio)
            ) {
                if (backdrop != null) {
                    Image(
                        bitmap = backdrop.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                WidgetPreviewOverlayContent(kind = kind, style = style, palette = palette)
            }
        }

        // 组件类型切换栏（全局工坊下可切换 5 种组件实时看效果）
        if (allowKindSwitch) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CampusWidgetKind.entries.forEach { item ->
                    GlassChip(
                        label = "${item.displayName} ${item.sizeLabel}",
                        selected = item == kind,
                        onClick = { onSelectKind(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetPreviewOverlayContent(
    kind: CampusWidgetKind,
    style: WidgetStyleConfig,
    palette: ResolvedWidgetPalette
) {
    val primary = Color(palette.primaryText)
    val secondary = Color(palette.secondaryText)
    val accent = Color(palette.accentText)
    val ongoing = Color(palette.ongoingText)
    val countdown = Color(palette.countdownText)
    val pillBg = if (style.itemSurfaceOpacity < 0.04f) Color.Transparent else Color(palette.pillBgArgb)
    val itemBg = if (style.itemSurfaceOpacity < 0.04f) Color.Transparent else Color(palette.itemBgArgb)
    val itemActiveBg = Color(palette.itemActiveBgArgb)
    val scale = style.textScale

    when (kind) {
        CampusWidgetKind.NEXT_CLASS, CampusWidgetKind.COMPACT_NEXT -> {
            val compact = kind == CampusWidgetKind.COMPACT_NEXT
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = if (compact) 10.dp else 13.dp,
                        vertical = if (compact) 10.dp else 8.dp
                    ),
                verticalArrangement = if (compact) Arrangement.Top else Arrangement.Center
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(pillBg)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "今天",
                            color = accent,
                            fontSize = ((if (compact) 9.5f else 10f) * scale).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (compact) "24分" else "距上课 24:10",
                        color = countdown,
                        fontSize = ((if (compact) 9.5f else 10f) * scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    if (style.showRefreshButton) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = secondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) 7.dp else 4.dp))
                Text(
                    "数据结构与算法",
                    color = primary,
                    fontSize = ((if (compact) 13f else 14.5f) * scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                if (compact) {
                    Text(
                        "第 3-4 节 · 10:15 - 11:50",
                        color = secondary,
                        fontSize = (10f * scale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (style.showLocation) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "@工科楼 C-302",
                            color = accent,
                            fontSize = (10f * scale).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "第 3-4 节 · 10:15 - 11:50",
                            color = secondary,
                            fontSize = (10f * scale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (style.showLocation) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "@工科楼 C-302",
                                color = accent,
                                fontSize = (10f * scale).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        CampusWidgetKind.TODAY_SCHEDULE -> {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "今日课表 · 周三",
                        color = primary,
                        fontSize = (11.5f * scale).sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(pillBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (style.hideFinishedToday) "第14周 · 2节" else "第14周 · 3节",
                            color = accent,
                            fontSize = (9.5f * scale).sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (style.showRefreshButton) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.Refresh, null, tint = secondary, modifier = Modifier.size(13.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (!style.hideFinishedToday) {
                    PreviewTodayRow("08:20", "高等数学", "教2-105", itemBg, Color(palette.mutedText), Color(palette.mutedText), secondary, style.showLocation, scale)
                    Spacer(Modifier.height(4.dp))
                }
                PreviewTodayRow("上课中 · 10:15", "数据结构", "工C-302", itemActiveBg, ongoing, primary, secondary, style.showLocation, scale)
                Spacer(Modifier.height(4.dp))
                PreviewTodayRow("14:30", "操作系统", "实验楼401", itemBg, accent, primary, secondary, style.showLocation, scale)
            }
        }

        CampusWidgetKind.TODAY_VERTICAL -> {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 9.dp, vertical = 8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "今日课表",
                        color = primary,
                        fontSize = (11f * scale).sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    if (style.showRefreshButton) {
                        Icon(Icons.Outlined.Refresh, null, tint = secondary, modifier = Modifier.size(12.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(pillBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text("周三 · 14周", color = accent, fontSize = (8.5f * scale).sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(itemActiveBg)
                        .padding(5.dp)
                ) {
                    Column {
                        Text("正在上 10:15", color = ongoing, fontSize = (8f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("数据结构", color = primary, fontSize = (9.5f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        if (style.showLocation) {
                            Text("@工C-302", color = secondary, fontSize = (8f * scale).sp, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(itemBg)
                        .padding(5.dp)
                ) {
                    Column {
                        Text("5-6节 14:30", color = accent, fontSize = (8f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("操作系统", color = primary, fontSize = (9.5f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }

        CampusWidgetKind.TODAY_TOMORROW -> {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "今明课表",
                        color = primary,
                        fontSize = (10.5f * scale).sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(pillBg)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text("第14周", color = accent, fontSize = (8.5f * scale).sp, fontWeight = FontWeight.Bold)
                    }
                    if (style.showRefreshButton) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.Refresh, null, tint = secondary, modifier = Modifier.size(12.dp))
                    }
                }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("今日 · 周三", color = accent, fontSize = (8.5f * scale).sp, fontWeight = FontWeight.Bold)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(itemActiveBg)
                                .padding(4.dp)
                        ) {
                            Column {
                                Text("上课中 10:15", color = ongoing, fontSize = (7.5f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("数据结构", color = primary, fontSize = (8.8f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                if (style.showLocation) Text("@工C-302", color = secondary, fontSize = (7.2f * scale).sp, maxLines = 1)
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(itemBg)
                                .padding(4.dp)
                        ) {
                            Column {
                                Text("14:30 5-6节", color = accent, fontSize = (7.5f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("操作系统", color = primary, fontSize = (8.8f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("明日 · 周四", color = countdown, fontSize = (8.5f * scale).sp, fontWeight = FontWeight.Bold)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(itemBg)
                                .padding(4.dp)
                        ) {
                            Column {
                                Text("08:20 1-2节", color = countdown, fontSize = (7.5f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("计算机网络", color = primary, fontSize = (8.8f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                if (style.showLocation) Text("@教2-204", color = secondary, fontSize = (7.2f * scale).sp, maxLines = 1)
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(itemBg)
                                .padding(4.dp)
                        ) {
                            Column {
                                Text("16:15 7-8节", color = countdown, fontSize = (7.5f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("软件工程", color = primary, fontSize = (8.8f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        CampusWidgetKind.WEEK_SCHEDULE, CampusWidgetKind.WEEK7_SCHEDULE -> {
            val is7Day = kind == CampusWidgetKind.WEEK7_SCHEDULE
            val dayLabels = if (is7Day) listOf("一", "二", "三", "四", "五", "六", "日")
            else listOf("一", "二", "三", "四", "五")
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (is7Day) 6.dp else 9.dp, vertical = 8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(pillBg)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text("第 14 周", color = accent, fontSize = (9f * scale).sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(if (is7Day) "周一至周日 · 14 节" else "12 节", color = secondary, fontSize = (8.5f * scale).sp)
                    if (style.showRefreshButton) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.Refresh, null, tint = secondary, modifier = Modifier.size(12.dp))
                    }
                }
                Spacer(Modifier.height(5.dp))
                if (style.weekLayout == WeekWidgetLayout.TIME_GRID) {
                    val planned = remember(is7Day) {
                        WeekSlotLayoutPlanner.plan(WeekSlotLayoutPlanner.samplePreviewColumns(is7Day))
                    }
                    val slotCount = if (planned.hasEvening) 5 else 4
                    Row(
                        Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(if (is7Day) 2.dp else 3.dp)
                    ) {
                        planned.columns.forEachIndexed { idx, col ->
                            Column(
                                Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (col.isToday) Color(palette.todayColBgArgb) else Color.Transparent)
                                    .padding(if (is7Day) 1.dp else 1.5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    dayLabels.getOrElse(idx) { col.dayLabel },
                                    color = if (col.isToday) accent else secondary,
                                    fontSize = ((if (is7Day) 7.5f else 8f) * scale).sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Spacer(Modifier.height(2.dp))
                                Box(Modifier.fillMaxWidth().weight(1f)) {
                                    // 单大节层（空槽纯透明留白）
                                    Column(Modifier.fillMaxSize()) {
                                        for (s in 0 until slotCount) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .weight(1f)
                                                    .padding(vertical = 1.dp)
                                            ) {
                                                col.slots[s]?.let { card ->
                                                    PreviewAlignedSlotCard(
                                                        card = card,
                                                        is7Day = is7Day,
                                                        showLocation = style.showLocation,
                                                        scale = scale,
                                                        maxNameLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    // 跨槽长课层（0..1 与 2..3）
                                    Column(Modifier.fillMaxSize()) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .weight(2f)
                                                .padding(vertical = 1.dp)
                                        ) {
                                            col.span01?.let { card ->
                                                PreviewAlignedSlotCard(
                                                    card = card,
                                                    is7Day = is7Day,
                                                    showLocation = style.showLocation,
                                                    scale = scale,
                                                    maxNameLines = 3
                                                )
                                            }
                                        }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .weight(2f)
                                                .padding(vertical = 1.dp)
                                        ) {
                                            col.span23?.let { card ->
                                                PreviewAlignedSlotCard(
                                                    card = card,
                                                    is7Day = is7Day,
                                                    showLocation = style.showLocation,
                                                    scale = scale,
                                                    maxNameLines = 3
                                                )
                                            }
                                        }
                                        if (planned.hasEvening) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(if (is7Day) 2.dp else 3.dp)
                    ) {
                        dayLabels.forEachIndexed { i, day ->
                            val isToday = i == 2
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (isToday) Color(palette.todayColBgArgb) else Color.Transparent)
                                    .padding(if (is7Day) 1.5.dp else 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    day,
                                    color = if (isToday) accent else secondary,
                                    fontSize = ((if (is7Day) 8f else 8.5f) * scale).sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(3.dp))
                                if (!is7Day || i != 6) {
                                    val blockColor = when (i % 5) {
                                        0 -> LiquidColors.Blue
                                        1 -> LiquidColors.Purple
                                        2 -> LiquidColors.Mint
                                        3 -> LiquidColors.Orange
                                        else -> LiquidColors.Pink
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(blockColor.copy(alpha = 0.86f))
                                            .padding(if (is7Day) 2.dp else 3.dp)
                                    ) {
                                        Text(
                                            when (i) {
                                                2 -> "算法"
                                                5 -> "选修"
                                                else -> "高数"
                                            },
                                            color = Color.White,
                                            fontSize = ((if (is7Day) 7f else 7.5f) * scale).sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        CampusWidgetKind.PASS_CODE -> {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF35AE81), Color(0xFF1F8E68))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.QrCode2,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "校园通行码",
                        color = primary,
                        fontSize = (13f * scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        "一键亮码入校",
                        color = Color(0xFF35AE81),
                        fontSize = (10f * scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewAlignedSlotCard(
    card: PlannedSlotCard,
    is7Day: Boolean,
    showLocation: Boolean,
    scale: Float,
    maxNameLines: Int
) {
    val bgColor = when (Math.floorMod(card.colorIndex, 6)) {
        0 -> Color(0xE64A6FE3)
        1 -> Color(0xE62E9E8F)
        2 -> Color(0xE6E07A3F)
        3 -> Color(0xE6B65FCF)
        4 -> Color(0xE6D94D6A)
        else -> Color(0xE65AA02C)
    }
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(if (is7Day) 4.dp else 5.dp))
            .background(bgColor)
            .padding(horizontal = if (is7Day) 2.dp else 3.dp, vertical = if (is7Day) 1.5.dp else 2.dp)
    ) {
        Text(
            text = card.courseName,
            color = Color.White,
            fontSize = ((if (is7Day) 5.8f else 6.6f) * scale).sp,
            lineHeight = ((if (is7Day) 6.8f else 7.6f) * scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = maxNameLines,
            overflow = TextOverflow.Ellipsis
        )
        if (showLocation && card.location.isNotBlank() && maxNameLines >= 2) {
            Text(
                text = "@${card.location}",
                color = Color(0xE6FFFFFF),
                fontSize = ((if (is7Day) 5.2f else 5.8f) * scale).sp,
                lineHeight = ((if (is7Day) 6.0f else 6.8f) * scale).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PreviewTodayRow(
    time: String,
    name: String,
    place: String,
    bg: Color,
    timeColor: Color,
    nameColor: Color,
    placeColor: Color,
    showLocation: Boolean,
    scale: Float
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(time, color = timeColor, fontSize = (9f * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.width(5.dp))
        Text(
            name,
            color = nameColor,
            fontSize = (10f * scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (showLocation) {
            Spacer(Modifier.width(4.dp))
            Text("@$place", color = placeColor, fontSize = (8.5f * scale).sp, maxLines = 1)
        }
    }
}

@Composable
internal fun PresetTile(
    name: String,
    tag: String,
    bgArgb: Int,
    accentArgb: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val dark = LocalAppAppearance.current.isDark
    Column(
        Modifier
            .width(96.dp)
            .clip(shape)
            .background(
                if (selected) Color(accentArgb).copy(alpha = if (dark) 0.24f else 0.14f)
                else Color.White.copy(alpha = if (dark) 0.08f else 0.42f)
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Color(accentArgb) else Color.White.copy(alpha = if (dark) 0.18f else 0.72f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(Color(bgArgb), Color(accentArgb).copy(alpha = 0.55f))
                    )
                )
                .border(1.2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            tag,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

@Composable
internal fun ColorDot(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(color)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) LiquidColors.Blue else Color.Gray.copy(alpha = 0.35f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                val lum = WidgetPaletteResolver.perceivedLuminance(
                    android.graphics.Color.rgb(
                        (color.red * 255).roundToInt(),
                        (color.green * 255).roundToInt(),
                        (color.blue * 255).roundToInt()
                    )
                )
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    tint = if (lum > 0.6f) Color(0xFF16181D) else Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) LiquidColors.Blue else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
internal fun StudioSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelMedium,
                color = LiquidColors.Blue,
                fontWeight = FontWeight.SemiBold
            )
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(
                thumbColor = LiquidColors.Blue,
                activeTrackColor = LiquidColors.Blue,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            ),
            modifier = Modifier.height(34.dp)
        )
    }
}

@Composable
internal fun StudioSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    if (divider) GlassDivider(alpha = 0.22f)
}
