package com.mju.campus.ui.reserve

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.LiquidColors
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 图书馆可视化交互选座平面图：
 * - 基于 `enterReservePage` 的 `visualData` 实时绘制桌子、座位与过道；
 * - 支持双指捏合缩放 + 平移拖拽 + 一键缩放/重置按钮；
 * - 每个座位清晰绘制编号（过长时格内自动精简，放大可看完整名）；
 * - 点击任意座位（含已占用或名字超长的座位）立即在下方信息卡完整展示座位全称、行列位置与状态。
 */
@Composable
fun ReserveSeatMapView(
    seatMap: ReserveSeatMap,
    seatList: List<ReserveSeat>,
    seatAvailability: Map<String, Boolean>,
    selectedSeatId: String?,
    onSelectSeat: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val seatById = remember(seatList) { seatList.associateBy { it.id } }
    val cellIndex = remember(seatMap) {
        seatMap.cells.associateBy { it.row to it.col }
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(seatMap) { mutableFloatStateOf(1f) }
    var pan by remember(seatMap) { mutableStateOf(Offset.Zero) }
    var inspectedCell by remember(seatMap) { mutableStateOf<ReserveMapCell?>(null) }

    // 若外部选中了某个座位，同步更新下方详情条
    LaunchedEffect(selectedSeatId, seatMap) {
        if (!selectedSeatId.isNullOrBlank()) {
            seatMap.cells.firstOrNull { it.seatId == selectedSeatId }?.let {
                inspectedCell = it
            }
        }
    }

    fun isCellAvailable(cell: ReserveMapCell): Boolean {
        val sid = cell.seatId ?: return false
        if (cell.kind != ReserveMapCellKind.SEAT) return false
        return if (seatAvailability.isEmpty()) {
            seatById[sid]?.status == 0
        } else {
            seatAvailability[sid] == true
        }
    }

    fun computeMetrics(size: IntSize): MapMetrics {
        val w = size.width.toFloat().coerceAtLeast(1f)
        val h = size.height.toFloat().coerceAtLeast(1f)
        val pad = 20f
        val availW = (w - pad * 2f).coerceAtLeast(1f)
        val availH = (h - pad * 2f).coerceAtLeast(1f)
        val fitCell = min(availW / seatMap.columns.coerceAtLeast(1), availH / seatMap.rows.coerceAtLeast(1))
        // 保证超大场馆（如 30×50）初始缩放到至少可清晰点按，小场馆也不过大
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
    val busyFill = if (dark) Color(0xFF232B3A) else Color(0xFFDCE2EC)
    val busyStroke = if (dark) Color(0xFF3D495E) else Color(0xFFB5C0D0)
    val busyText = if (dark) Color(0xFF7B89A1) else Color(0xFF6B778C)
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
                LegendDot(color = availStroke, label = "空闲")
                LegendDot(color = LiquidColors.Blue, label = "已选")
                LegendDot(color = busyStroke, label = "已占")
                LegendDot(color = tableStroke, label = "桌子")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = {
                        val next = (zoom / 1.3f).coerceIn(0.75f, 4.5f)
                        zoom = next
                        pan = clampPan(pan, next)
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "缩小", modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        zoom = 1f
                        pan = Offset.Zero
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(Icons.Outlined.CenterFocusStrong, contentDescription = "重置视图", modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        val next = (zoom * 1.3f).coerceIn(0.75f, 4.5f)
                        zoom = next
                        pan = clampPan(pan, next)
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "放大", modifier = Modifier.size(16.dp))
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
                .pointerInput(seatMap, seatAvailability, canvasSize) {
                    detectTapGestures { offset ->
                        val m = computeMetrics(canvasSize)
                        val col = floor((offset.x - m.originX) / m.cellSize).toInt()
                        val row = floor((offset.y - m.originY) / m.cellSize).toInt()
                        val hit = cellIndex[row to col]
                        if (hit != null && (hit.kind == ReserveMapCellKind.SEAT || hit.kind == ReserveMapCellKind.OTHER_SPACE)) {
                            inspectedCell = hit
                            if (hit.kind == ReserveMapCellKind.SEAT && isCellAvailable(hit) && hit.seatId != null) {
                                onSelectSeat(hit.seatId)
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
                    // 视口裁剪，超大场馆也保持 60fps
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
                            val selected = item.seatId != null && item.seatId == selectedSeatId
                            val inspected = inspectedCell?.row == item.row && inspectedCell?.col == item.col
                            val avail = isCellAvailable(item)

                            if (selected) {
                                // 选中外圈柔光环
                                drawRoundRect(
                                    color = LiquidColors.Blue.copy(alpha = 0.28f),
                                    topLeft = Offset(left - 3f, top - 3f),
                                    size = Size(innerSize + 6f, innerSize + 6f),
                                    cornerRadius = CornerRadius(radius + 3f, radius + 3f)
                                )
                            }

                            val fill = when {
                                selected -> LiquidColors.Blue
                                avail -> availFill
                                else -> busyFill
                            }
                            val strokeColor = when {
                                selected -> Color.White.copy(alpha = 0.85f)
                                inspected && !avail -> LiquidColors.Orange
                                avail -> availStroke
                                else -> busyStroke
                            }
                            val labelColor = when {
                                selected -> Color.White
                                avail -> availText
                                else -> busyText
                            }

                            drawRoundRect(
                                color = fill,
                                topLeft = Offset(left, top),
                                size = Size(innerSize, innerSize),
                                cornerRadius = CornerRadius(radius, radius)
                            )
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

            // 右下角操作提示胶囊
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (dark) Color(0xCC111827) else Color(0xE6FFFFFF)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    "双指缩放 · 拖动 · 点座位看全称",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 点击任意座位后的完整信息条（编号再长也能完整查看）
        val detailCell = inspectedCell
        if (detailCell != null) {
            val isAvail = isCellAvailable(detailCell)
            val isSelected = detailCell.seatId != null && detailCell.seatId == selectedSeatId
            val accent = when {
                isSelected -> LiquidColors.Blue
                detailCell.kind == ReserveMapCellKind.OTHER_SPACE -> LiquidColors.Indigo
                isAvail -> LiquidColors.Mint
                else -> LiquidColors.Orange
            }
            val statusLabel = when {
                isSelected -> "已选定"
                detailCell.kind == ReserveMapCellKind.OTHER_SPACE -> "其他空间"
                isAvail -> "当前空闲"
                else -> "该时段已占"
            }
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
                            Icons.Outlined.EventSeat,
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
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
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
    // 有 `-` 或 `_` 分隔时优先提取尾部短号（如 F1-032 -> 032）
    val tail = clean.substringAfterLast('-').substringAfterLast('_').trim()
    if (tail.isNotEmpty() && tail.length <= 5) return tail
    return if (clean.length > 5) clean.takeLast(4) else clean
}
