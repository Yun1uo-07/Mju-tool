package com.mju.campus.ui.pickup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.pickup.CampusPickupStation
import com.mju.campus.data.pickup.ExpressCarrier
import com.mju.campus.data.pickup.ExpressCarrierResolver
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar

/**
 * 快递品牌矢量色卡 Logo 徽章（纯本地绘制，零网络图片依赖，深浅色模式下均清晰可辨）。
 */
@Composable
fun CarrierLogoBadge(
    carrier: ExpressCarrier,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier,
) {
    val startColor = Color(carrier.brandColorHex)
    val endColor = Color(carrier.brandDarkHex)
    val corner = (size.value * 0.27f).dp
    val showSubCode = size >= 38.dp
    val shortCode = when (carrier) {
        ExpressCarrier.YUNDA -> "YD"
        ExpressCarrier.JT -> "J&T"
        ExpressCarrier.DEPPON -> "DB"
        ExpressCarrier.CAINIAO -> "CN"
        ExpressCarrier.OTHER -> "PKG"
        else -> carrier.code
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(startColor, endColor)))
            .border(
                width = 0.8.dp,
                color = Color.White.copy(alpha = 0.26f),
                shape = RoundedCornerShape(corner)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (showSubCode) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = carrier.monogram,
                    color = Color.White,
                    fontSize = (size.value * 0.30f).coerceIn(11f, 15f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = (size.value * 0.34f).sp,
                    maxLines = 1
                )
                Text(
                    text = shortCode,
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = (size.value * 0.19f).coerceIn(7.5f, 10f).sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = (size.value * 0.22f).sp,
                    maxLines = 1
                )
            }
        } else {
            Text(
                text = carrier.monogram,
                color = Color.White,
                fontSize = (size.value * 0.36f).coerceIn(8.5f, 12f).sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

/**
 * 校内取件站点位置徽章（东门快递站 / 三堂菜鸟驿站），支持一键点击跳 3D 地图导航。
 */
@Composable
fun CampusStationPill(
    station: CampusPickupStation,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val accent = Color(station.accentHex)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.14f))
            .border(0.7.dp, accent.copy(alpha = 0.32f), RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.LocationOn,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = station.shortName,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1
        )
    }
}

/**
 * 独立页面：闽江学院校内快递位置指南
 * - 清晰呈现「东门快递站（中通/申通）」与「三堂旁菜鸟驿站（其余全部快递）」
 * - 实时关联用户当前待取件包裹数量（按站点与按品牌统计）
 * - 每个站点与每个快递品牌均支持一键跳转 3D 校园地图步行导航
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CampusExpressGuideScreen(
    pickupController: PickupController,
    onNavigateToMap: (String) -> Unit,
    onBack: () -> Unit,
) {
    val controller = pickupController
    val expressState by controller.expressState.collectAsState()

    LaunchedEffect(Unit) {
        controller.refreshExpress(force = false)
    }

    val waitItems = remember(expressState.stations) {
        expressState.stations.flatMap { it.items }
    }
    val resolvedWait = remember(waitItems) {
        waitItems.map { it to ExpressCarrierResolver.resolve(it) }
    }
    val stationCounts = remember(resolvedWait) {
        resolvedWait.groupingBy { it.second.station }.eachCount()
    }
    val carrierCounts = remember(resolvedWait) {
        resolvedWait.groupingBy { it.second.carrier }.eachCount()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LiquidTopBar(
            title = "校内快递位置",
            subtitle = "东门快递站 · 三堂旁菜鸟驿站",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 速记口诀横幅
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(LiquidColors.Blue.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Storefront,
                            contentDescription = null,
                            tint = LiquidColors.Blue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "一秒记住取件规律",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "中通、申通在东门快递站；其余所有快递均在三堂旁菜鸟驿站。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 两大校内站点详情卡
            GlassSectionLabel("校内两大取件站点")
            CampusPickupStation.entries.forEach { station ->
                StationGuideCard(
                    station = station,
                    carriers = ExpressCarrier.forStation(station),
                    pendingCount = stationCounts[station] ?: 0,
                    carrierCounts = carrierCounts,
                    onNavigate = { onNavigateToMap(station.mapQuery) }
                )
            }

            // 全部快递品牌索引表
            GlassSectionLabel("全部快递品牌位置对照（点击直接导航）")
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                ExpressCarrier.MAJOR_CARRIERS.forEachIndexed { index, carrier ->
                    if (index > 0) {
                        Spacer(Modifier.height(10.dp))
                        GlassDivider()
                        Spacer(Modifier.height(10.dp))
                    }
                    val count = carrierCounts[carrier] ?: 0
                    val stationAccent = Color(carrier.station.accentHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToMap(carrier.station.mapQuery) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CarrierLogoBadge(carrier = carrier, size = 40.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = carrier.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (count > 0) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(stationAccent.copy(alpha = 0.18f))
                                            .padding(horizontal = 7.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = "待取 $count 件",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = stationAccent
                                        )
                                    }
                                }
                            }
                            Text(
                                text = carrier.station.landmark,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        CampusStationPill(
                            station = carrier.station,
                            onClick = { onNavigateToMap(carrier.station.mapQuery) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationGuideCard(
    station: CampusPickupStation,
    carriers: List<ExpressCarrier>,
    pendingCount: Int,
    carrierCounts: Map<ExpressCarrier, Int>,
    onNavigate: () -> Unit,
) {
    val accent = Color(station.accentHex)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Place,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = station.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = station.landmark,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (pendingCount > 0) accent.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (pendingCount > 0) "你有 $pendingCount 件待取" else "暂无待取件",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (pendingCount > 0) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 该站点覆盖的品牌 Logo 阵列
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                carriers.forEach { carrier ->
                    val cnt = carrierCounts[carrier] ?: 0
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (cnt > 0) Color(carrier.brandColorHex).copy(alpha = 0.12f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f)
                            )
                            .border(
                                width = 0.8.dp,
                                color = if (cnt > 0) Color(carrier.brandColorHex).copy(alpha = 0.35f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        CarrierLogoBadge(carrier = carrier, size = 28.dp)
                        Text(
                            text = carrier.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (cnt > 0) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cnt.toString(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
                if (station == CampusPickupStation.THIRD_CANTEEN_CAINIAO) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "及其他所有快递",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            GlassButton(
                text = "3D 地图导航到${station.shortName}",
                icon = Icons.Outlined.Navigation,
                primary = true,
                onClick = onNavigate,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
