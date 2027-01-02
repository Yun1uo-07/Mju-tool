package com.mju.campus.ui.reserve

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.reserve.ReserveMapCell
import com.mju.campus.data.reserve.ReserveMapCellKind
import com.mju.campus.data.reserve.ReserveSeat
import com.mju.campus.data.reserve.ReserveSeatMap
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalAppAppearance
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** 单个座位的视觉与可交互状态。 */
internal enum class SeatVisualState {
    /** 当前用户已选定 */
    SELECTED,
    /** 实时核验空闲可选 */
    AVAILABLE,
    /** 当前时段已被他人预约（不可选） */
    OCCUPIED,
    /** 座位停用 / 维护中（不可选） */
    DISABLED,
    /** 正在查询实时状态或尚未完成核验（中性态，暂不可选） */
    PENDING
}

internal fun resolveSeatVisualState(
    seatId: String?,
    seatStatus: Int?,
    seatAvailability: Map<String, Boolean>,
    availabilityLoaded: Boolean,
    seatsLoading: Boolean,
    selectedSeatId: String?
): SeatVisualState {
    if (seatId.isNullOrBlank()) return SeatVisualState.DISABLED
    if (seatStatus != null && seatStatus != 0) return SeatVisualState.DISABLED
    if (seatsLoading || !availabilityLoaded) return SeatVisualState.PENDING
    if (seatId == selectedSeatId && seatAvailability[seatId] == true) return SeatVisualState.SELECTED
    return if (seatAvailability[seatId] == true) SeatVisualState.AVAILABLE else SeatVisualState.OCCUPIED
}

/**
 * 图书馆可视化交互选座平面图：
 * - 基于 `enterReservePage` 的 `visualData` 实时绘制桌子、座位与过道；
 * - 严格按 `getAvailableInfoBySeat` 实时结果区分可选（翠绿）、已选（高亮蓝）、已占不可选（灰底 + 对角斜线禁用纹 + 红橙占位点）与查询中（中性灰）；
 * - 不可选座位禁用点选提交，点击仅在下方详情卡显示完整座位名与不可选原因。
 */
@Composable
fun ReserveSeatMapView(
    seatMap: ReserveSeatMap,
    seatList: List<ReserveSeat>,
    seatAvailability: Map<String, Boolean>,
    availabilityLoaded: Boolean,
    seatsLoading: Boolean,
    selectedSeatId: String?,
    onSelectSeat: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = LocalAppAppearance.current.isDark
    val seatById = remember(seatList) { seatList.associateBy { it.id } }
    val cellIndex = remember(seatMap) {
        seatMap.cells.associateBy { it.row to it.col }
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(seatMap) { mutableFloatStateOf(1f) }
    var pan by remember(seatMap) { mutableStateOf(Offset.Zero) }
    var inspectedCell by remember(seatMap) { mutableStateOf<ReserveMapCell?>(null) }

    LaunchedEffect(selectedSeatId, seatMap) {
        if (!selectedSeatId.isNullOrBlank()) {
            seatMap.cells.firstOrNull { it.seatId == selectedSeatId }?.let {
                inspectedCell = it
            }
        }
    }

    fun seatStateOf(cell: ReserveMapCell): SeatVisualState {
        if (cell.kind != ReserveMapCellKind.SEAT) return SeatVisualState.DISABLED
        val sid = cell.seatId
        return resolveSeatVisualState(
            seatId = sid,
            seatStatus = sid?.let { seatById[it]?.status },
            seatAvailability = seatAvailability,
            availabilityLoaded = availabilityLoaded,
            seatsLoading = seatsLoading,
            selectedSeatId = selectedSeatId
        )
    }

    fun computeMetrics(size: IntSize): MapMetrics {
        val w = size.width.toFloat().coerceAtLeast(1f)
        val h = size.height.toFloat().coerceAtLeast(1f)
        val pad = 20f
        val availW = (w - pad * 2f).coerceAtLeast(1f)
        val availH = (h - pad * 2f).coerceAtLeast(1f)
        val fitCell = min(availW / seatMap.columns.coerceAtLeast(1), availH / seatMap.rows.coerceAtLeast(1))
        val baseCell = fitCell.coerceIn(18f, 64f)
        val cell = baseCell * zoom
        val totalW = cell * seatMap.columns
        val totalH = cell * seatMap.rows
        val originX = (w - totalW) * 0.5f + pan.x
        val originY = (h - totalH) * 0.5f + pan.y
        return MapMetrics(cell, originX, originY, totalW, totalH, w, h)
    }

    fun clampPan(rawPan: Offset, targetZoom: Float): Offset {
        if (canvasSize.width == 0 || canvasSize.height == 0) return Offset.Zero
        val w = canvasSize.width.toFloat()
        val h = canvasSize.height.toFloat()
        val fitCell = min((w - 40f) / seatMap.columns.coerceAtLeast(1), (h - 40f) / seatMap.rows.coerceAtLeast(1))
        val baseCell = fitCell.coerceIn(18f, 64f)
        val totalW = baseCell * targetZoom * seatMap.columns
        val totalH = baseCell * targetZoom * seatMap.rows
        val maxX = max(w * 0.38f, (totalW - w) * 0.5f + 72f)
        val maxY = max(h * 0.38f, (totalH - h) * 0.5f + 72f)
        return Offset(
            x = rawPan.x.coerceIn(-maxX, maxX),
            y = rawPan.y.coerceIn(-maxY, maxY)
        )
    }

    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    val mapBg = if (dark) Color(0xFF0E1626) else Color(0xFFEEF4FC)
    val mapBorder = if (dark) Color(0x3393C5FD) else Color(0x332563EB)
    val tableFill = if (dark) Color(0xFF3A2F26) else Color(0xFFE7D3B5)
    val tableStroke = if (dark) Color(0xFF6B533E) else Color(0xFFC5A375)

    val availFill = if (dark) Color(0xFF123C34) else Color(0xFFD6F6EA)
    val availStroke = if (dark) Color(0xFF34D399) else Color(0xFF10B981)
    val availText = if (dark) Color(0xFFD1FAE5) else Color(0xFF065F46)

    // 已被预约（不可选）：低饱和暗灰红底 + 对角斜线禁用纹 + 右上角红橙占位点
    val occupiedFill = if (dark) Color(0xFF251E27) else Color(0xFFE6E9F0)
    val occupiedStroke = if (dark) Color(0xFF5A424E) else Color(0xFFB4BDCB)
    val occupiedSlash = if (dark) Color(0x66F87171) else Color(0x59DC2626)
    val occupiedDot = if (dark) Color(0xFFF87171) else Color(0xFFEF4444)
    val occupiedText = if (dark) Color(0xFF8C8696) else Color(0xFF7A8599)

    // 停用/维护中（不可选）：中性深灰 + 交叉细纹
    val disabledFill = if (dark) Color(0xFF1A202C) else Color(0xFFD8DEE9)
    val disabledStroke = if (dark) Color(0xFF343E52) else Color(0xFFA8B3C5)
    val disabledText = if (dark) Color(0xFF647087) else Color(0xFF8A94A6)

    // 查询中 / 未核验：中性柔和雾灰（绝不误绘为绿色）
    val pendingFill = if (dark) Color(0xFF1B2436) else Color(0xFFE2E8F2)
    val pendingStroke = if (dark) Color(0xFF3B4A66) else Color(0xFFBAC6D8)
    val pendingText = if (dark) Color(0xFF8FA0BD) else Color(0xFF64748B)

    val otherFill = if (dark) Color(0xFF23213D) else Color(0xFFE5E3F7)
    val otherStroke = if (dark) Color(0xFF5B5698) else Color(0xFFA7A1E0)
    val landmarkFill = if (dark) Color(0xFF1C263B) else Color(0xFFDCE4F2)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 图例 + 缩放操作栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LegendSeatSample(fill = availFill, stroke = availStroke, slashed = false, label = "可选")
                LegendSeatSample(fill = LiquidColors.Blue, stroke = LiquidColors.Blue, slashed = false, label = "已选")
                LegendSeatSample(fill = occupiedFill, stroke = occupiedStroke, slashed = true, slashColor = occupiedDot, label = "不可选")
                LegendSeatSample(fill = tableFill, stroke = tableStroke, slashed = false, label = "桌子")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                GlassIconButton(
                    onClick = {
                        val next = (zoom / 1.3f).coerceIn(0.75f, 4.5f)
                        zoom = next
                        pan = clampPan(pan, next)
                    },
                    contentDescription = "缩小座位图"
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = null, modifier = Modifier.size(17.dp))
                }
                GlassIconButton(
                    onClick = {
                        zoom = 1f
                        pan = Offset.Zero
                    },
                    contentDescription = "重置视图"
                ) {
                    Icon(Icons.Outlined.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(17.dp))
                }
                GlassIconButton(
                    onClick = {
                        val next = (zoom * 1.3f).coerceIn(0.75f, 4.5f)
                        zoom = next
                        pan = clampPan(pan, next)
                    },
                    contentDescription = "放大座位图"
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                }
            }
        }

        // 可双指缩放 + 拖拽的矢量平面图画布
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(mapBg)
                .border(1.dp, mapBorder, RoundedCornerShape(18.dp))
                .onSizeChanged { canvasSize = it }
                .pointerInput(seatMap, canvasSize) {
                    detectTransformGestures { _, gesturePan, gestureZoom, _ ->
                        val nextZoom = (zoom * gestureZoom).coerceIn(0.75f, 4.5f)
                        val nextPan = clampPan(pan + gesturePan, nextZoom)
                        zoom = nextZoom
                        pan = nextPan
                    }
                }
                .pointerInput(seatMap, seatAvailability, availabilityLoaded, seatsLoading, canvasSize) {
                    detectTapGestures { offset ->
                        val m = computeMetrics(canvasSize)
                        val col = floor((offset.x - m.originX) / m.cellSize).toInt()
                        val row = floor((offset.y - m.originY) / m.cellSize).toInt()
                        val hit = cellIndex[row to col]
                        if (hit != null && (hit.kind == ReserveMapCellKind.SEAT || hit.kind == ReserveMapCellKind.OTHER_SPACE)) {
                            inspectedCell = hit
                            val hitSeatId = hit.seatId
                            val visual = seatStateOf(hit)
                            if (hit.kind == ReserveMapCellKind.SEAT &&
                                (visual == SeatVisualState.AVAILABLE || visual == SeatVisualState.SELECTED) &&
                                hitSeatId != null
                            ) {
                                onSelectSeat(hitSeatId)
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val m = computeMetrics(IntSize(size.width.toInt(), size.height.toInt()))
                val cell = m.cellSize
                val gap = (cell * 0.11f).coerceIn(1.5f, 5f)
                val innerSize = (cell - gap * 2f).coerceAtLeast(4f)
                val radius = (innerSize * 0.24f).coerceIn(3f, 12f)

                for (item in seatMap.cells) {
                    val left = m.originX + item.col * cell + gap
                    val top = m.originY + item.row * cell + gap
                    if (left + innerSize < -8f || left > size.width + 8f || top + innerSize < -8f || top > size.height + 8f) {
                        continue
                    }

                    when (item.kind) {
                        ReserveMapCellKind.TABLE -> {
                            val tablePad = gap * 0.25f
                            val tLeft = left - tablePad
                            val tTop = top - tablePad
                            val tSize = innerSize + tablePad * 2f
                            drawRoundRect(
                                color = tableFill,
                                topLeft = Offset(tLeft, tTop),
                                size = Size(tSize, tSize),
                                cornerRadius = CornerRadius(radius * 0.7f, radius * 0.7f)
                            )
                            drawRoundRect(
                                color = tableStroke,
                                topLeft = Offset(tLeft, tTop),
                                size = Size(tSize, tSize),
                                cornerRadius = CornerRadius(radius * 0.7f, radius * 0.7f),
                                style = Stroke(width = 1.1f)
                            )
                        }

                        ReserveMapCellKind.LANDMARK -> {
                            drawRoundRect(
                                color = landmarkFill,
                                topLeft = Offset(left, top),
                                size = Size(innerSize, innerSize),
                                cornerRadius = CornerRadius(radius * 0.5f, radius * 0.5f)
                            )
                        }

                        ReserveMapCellKind.OTHER_SPACE -> {
                            val isInspected = inspectedCell?.row == item.row && inspectedCell?.col == item.col
                            drawRoundRect(
                                color = otherFill,
                                topLeft = Offset(left, top),
                                size = Size(innerSize, innerSize),
                                cornerRadius = CornerRadius(radius, radius)
                            )
                            drawRoundRect(
                                color = if (isInspected) LiquidColors.Orange else otherStroke,
                                topLeft = Offset(left, top),
                                size = Size(innerSize, innerSize),
                                cornerRadius = CornerRadius(radius, radius),
                                style = Stroke(width = if (isInspected) 2.6f else 1.1f)
                            )
                            drawSeatLabel(
                                paint = textPaint,
                                label = compactSeatLabel(item.seatName, innerSize),
                                centerX = left + innerSize * 0.5f,
                                centerY = top + innerSize * 0.5f,
                                tilePx = innerSize,
                                textColor = if (dark) Color(0xFFC4B5FD) else Color(0xFF4C1D95)
                            )
                        }

                        ReserveMapCellKind.SEAT -> {
                            val state = seatStateOf(item)
                            val selected = state == SeatVisualState.SELECTED
                            val inspected = inspectedCell?.row == item.row && inspectedCell?.col == item.col

                            if (selected) {
                                drawRoundRect(
                                    color = LiquidColors.Blue.copy(alpha = 0.28f),
                                    topLeft = Offset(left - 3f, top - 3f),
                                    size = Size(innerSize + 6f, innerSize + 6f),
                                    cornerRadius = CornerRadius(radius + 3f, radius + 3f)
                                )
                            }

                            val fill = when (state) {
                                SeatVisualState.SELECTED -> LiquidColors.Blue
                                SeatVisualState.AVAILABLE -> availFill
                                SeatVisualState.OCCUPIED -> occupiedFill
                                SeatVisualState.DISABLED -> disabledFill
                                SeatVisualState.PENDING -> pendingFill
                            }
                            val strokeColor = when {
                                selected -> Color.White.copy(alpha = 0.90f)
                                inspected && (state == SeatVisualState.OCCUPIED || state == SeatVisualState.DISABLED) -> LiquidColors.Red
                                state == SeatVisualState.AVAILABLE -> availStroke
                                state == SeatVisualState.OCCUPIED -> occupiedStroke
                                state == SeatVisualState.DISABLED -> disabledStroke
                                else -> pendingStroke
                            }
                            val labelColor = when (state) {
                                SeatVisualState.SELECTED -> Color.White
                                SeatVisualState.AVAILABLE -> availText
                                SeatVisualState.OCCUPIED -> occupiedText
                                SeatVisualState.DISABLED -> disabledText
                                SeatVisualState.PENDING -> pendingText
                            }

                            drawRoundRect(
                                color = fill,
                                topLeft = Offset(left, top),
                                size = Size(innerSize, innerSize),
                                cornerRadius = CornerRadius(radius, radius)
                            )

                            // 已被预约 / 停用座位绘制禁用斜线与状态标记，保证远看也能一眼识别为不可选
                            if (state == SeatVisualState.OCCUPIED || state == SeatVisualState.DISABLED) {
                                val inset = (innerSize * 0.16f).coerceIn(2f, 6f)
                                val slashW = (innerSize * 0.075f).coerceIn(1.1f, 2.2f)
                                val slashColor = if (state == SeatVisualState.OCCUPIED) occupiedSlash else disabledStroke
                                drawLine(
                                    color = slashColor,
                                    start = Offset(left + inset, top + innerSize - inset),
                                    end = Offset(left + innerSize - inset, top + inset),
                                    strokeWidth = slashW,
                                    cap = StrokeCap.Round
                                )
                                if (state == SeatVisualState.DISABLED) {
                                    drawLine(
                                        color = slashColor,
                                        start = Offset(left + inset, top + inset),
                                        end = Offset(left + innerSize - inset, top + innerSize - inset),
                                        strokeWidth = slashW,
                                        cap = StrokeCap.Round
                                    )
                                } else if (innerSize >= 14f) {
                                    val dotR = (innerSize * 0.10f).coerceIn(2.0f, 4.0f)
                                    drawCircle(
                                        color = occupiedDot,
                                        radius = dotR,
                                        center = Offset(left + innerSize - dotR - 2.5f, top + dotR + 2.5f)
                                    )
                                }
                            }

                            drawRoundRect(
                                color = strokeColor,
                                topLeft = Offset(left, top),
                                size = Size(innerSize, innerSize),
                                cornerRadius = CornerRadius(radius, radius),
                                style = Stroke(width = if (selected || inspected) 2.4f else 1.2f)
                            )

                            drawSeatLabel(
                                paint = textPaint,
                                label = compactSeatLabel(item.seatName, innerSize),
                                centerX = left + innerSize * 0.5f,
                                centerY = top + innerSize * 0.5f,
                                tilePx = innerSize,
                                textColor = labelColor
                            )
                        }
                    }
                }
            }

            if (seatsLoading || !availabilityLoaded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (dark) Color(0xD9111827) else Color(0xEBFFFFFF))
                        .border(0.75.dp, mapBorder, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (seatsLoading) "正在同步当前时段实时座位状态…" else "等待时段座位状态同步",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 右下角操作提示胶囊
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (dark) Color(0xCC111827) else Color(0xE6FFFFFF))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    "双指缩放 · 拖动 · 点座位看详情",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 点击任意座位后的完整信息条
        val detailCell = inspectedCell
        if (detailCell != null) {
            val cellVisual = if (detailCell.kind == ReserveMapCellKind.SEAT) seatStateOf(detailCell) else null
            val accent = when {
                detailCell.kind == ReserveMapCellKind.OTHER_SPACE -> LiquidColors.Indigo
                cellVisual == SeatVisualState.SELECTED -> LiquidColors.Blue
                cellVisual == SeatVisualState.AVAILABLE -> LiquidColors.Mint
                cellVisual == SeatVisualState.OCCUPIED -> LiquidColors.Red
                cellVisual == SeatVisualState.DISABLED -> LiquidColors.Orange
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val statusLabel = when {
                detailCell.kind == ReserveMapCellKind.OTHER_SPACE -> "其他空间"
                cellVisual == SeatVisualState.SELECTED -> "已选定"
                cellVisual == SeatVisualState.AVAILABLE -> "当前空闲 · 可选"
                cellVisual == SeatVisualState.OCCUPIED -> "已被预约 · 不可选"
                cellVisual == SeatVisualState.DISABLED -> "维护停用 · 不可选"
                else -> "状态同步中"
            }
            val blocked = cellVisual == SeatVisualState.OCCUPIED || cellVisual == SeatVisualState.DISABLED
            GlassCard(
                tint = accent,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (blocked) Icons.Outlined.Block else Icons.Outlined.EventSeat,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            detailCell.seatName.ifBlank { "座位 #${detailCell.seatId.orEmpty()}" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "第 ${detailCell.row + 1} 排 · 第 ${detailCell.col + 1} 列",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            statusLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}

private data class MapMetrics(
    val cellSize: Float,
    val originX: Float,
    val originY: Float,
    val totalW: Float,
    val totalH: Float,
    val canvasW: Float,
    val canvasH: Float
)

@Composable
private fun LegendSeatSample(
    fill: Color,
    stroke: Color,
    slashed: Boolean,
    slashColor: Color = stroke,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.size(11.dp)) {
            drawRoundRect(
                color = fill,
                cornerRadius = CornerRadius(3f, 3f)
            )
            if (slashed) {
                drawLine(
                    color = slashColor.copy(alpha = 0.78f),
                    start = Offset(2f, size.height - 2f),
                    end = Offset(size.width - 2f, 2f),
                    strokeWidth = 1.6f,
                    cap = StrokeCap.Round
                )
            }
            drawRoundRect(
                color = stroke,
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(width = 1.2f)
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeatLabel(
    paint: Paint,
    label: String,
    centerX: Float,
    centerY: Float,
    tilePx: Float,
    textColor: Color
) {
    if (label.isBlank() || tilePx < 13f) return
    val maxWidth = tilePx * 0.88f
    var fontSize = (tilePx * 0.34f).coerceIn(7.5f, 26f)
    paint.color = textColor.toArgb()
    paint.textSize = fontSize
    val measured = paint.measureText(label)
    if (measured > maxWidth && measured > 0f) {
        fontSize = (fontSize * (maxWidth / measured)).coerceAtLeast(6.5f)
        paint.textSize = fontSize
    }
    val fm = paint.fontMetrics
    val baseline = centerY - (fm.ascent + fm.descent) * 0.5f
    drawContext.canvas.nativeCanvas.drawText(label, centerX, baseline, paint)
}

/**
 * 座位格内自适应精简标签：
 * - 当格子较大（放大后或小场馆）直接显示完整座位名；
 * - 当格子较窄且名字很长（如 `F1-032`、`自主学习区-A108`）优先保留末尾编号，点击后下方详情条完整显示全名。
 */
internal fun compactSeatLabel(rawName: String, tilePx: Float): String {
    val clean = rawName.trim()
    if (clean.isEmpty()) return ""
    if (tilePx >= 56f) return if (clean.length <= 10) clean else clean.take(9) + "…"
    if (clean.length <= 4) return clean
    if (tilePx >= 36f && clean.length <= 6) return clean
    val tail = clean.substringAfterLast('-').substringAfterLast('_').trim()
    if (tail.isNotEmpty() && tail.length <= 5) return tail
    return if (clean.length > 5) clean.takeLast(4) else clean
}
