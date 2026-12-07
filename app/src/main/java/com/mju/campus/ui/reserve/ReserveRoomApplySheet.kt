package com.mju.campus.ui.reserve

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.reserve.AttendeeEntry
import com.mju.campus.data.reserve.ReserveApi
import com.mju.campus.data.reserve.ReserveController
import com.mju.campus.data.reserve.ReserveRoom
import com.mju.campus.data.reserve.ReserveRoomType
import com.mju.campus.data.reserve.ReserveUiState
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 研讨空间（`seminar_room`）与特色空间（`maker_space`）原生申请弹窗：
 * - 日期与单选时段联动查询各房间实时可用状态，清晰标注「停止运营」房间
 * - 本人学号固定首行 + 动态增删组员学号并实时校验脱敏姓名
 * - 特色空间内置申请表模板下载与原生文件/图片上传（`put-file`）
 * - 提交成功后弹窗支持一键写入手机系统日历提醒
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReserveRoomApplySheet(
    controller: ReserveController,
    state: ReserveUiState,
    onOpenOfficialWeb: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val venue = state.activeApplyVenue ?: return
    val page = state.applyPageData
    val isMaker = venue.roomType == ReserveRoomType.MAKER_SPACE.code
    val selectedRoom = page?.rooms?.firstOrNull { it.id == state.selectedRoomId }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val cr = context.contentResolver
            val mime = cr.getType(uri) ?: "application/octet-stream"
            var name = "apply_${System.currentTimeMillis()}"
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val found = c.getString(idx)
                        if (!found.isNullOrBlank()) name = found
                    }
                }
            }
            val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
            controller.uploadMakerApplyFile(name, mime, bytes)
        }.onFailure {
            Toast.makeText(context, "读取所选文件失败：${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (dark) Color(0xFF141824) else Color(0xFFF7F9FE)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${venue.venueName} · ${if (isMaker) "特色空间" else "研讨空间"}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isMaker) {
                            "周三/周五 14:30~16:30 开放 · 至少 3 人 · 需上传申请表"
                        } else {
                            "选日期与单个时段 · 至少 3 人 · 提交后进入审核"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassTextButton(text = "官方网页", onClick = onOpenOfficialWeb)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭")
                    }
                }
            }

            if (state.applyPageLoading || page == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            } else {
                // 1. 预约日期
                Text("1. 选择预约日期", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                if (page.openDateList.isEmpty()) {
                    Text(
                        "当前暂无开放预约日期",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        page.openDateList.forEach { d ->
                            val label = remember(d) { formatDateWithWeekday(d) }
                            GlassChip(
                                label = label,
                                selected = state.applySelectedDate == d,
                                accent = LiquidColors.Indigo,
                                onClick = { controller.selectApplyDate(d) }
                            )
                        }
                    }
                }

                // 2. 预约时段（单选）
                val periods = controller.periodsForDate(page, state.applySelectedDate)
                Text(
                    "2. 选择预约时段（每次限选 1 个时段）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (periods.isEmpty()) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Orange,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Text(
                            if (isMaker) {
                                "所选日期暂无可约时段（特色空间仅周三、周五 14:30~16:30 开放，请切换上方其他日期）。"
                            } else {
                                "今日可预约时段已截止，请切换上方其他开放日期。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = LiquidColors.Orange
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        periods.forEach { p ->
                            GlassChip(
                                label = p,
                                selected = state.applySelectedPeriod == p,
                                accent = LiquidColors.Teal,
                                onClick = { controller.selectApplyPeriod(p) }
                            )
                        }
                    }
                }

                // 3. 选择房间
                val openCount = remember(page.rooms) { page.rooms.count { !it.isClosed } }
                val closedCount = page.rooms.size - openCount
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "3. 选择房间（开放 $openCount 间" +
                                (if (closedCount > 0) " · 停运 $closedCount 间" else "") + "）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (state.roomsLoading) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    }
                }

                if (page.rooms.isEmpty()) {
                    Text(
                        "未获取到房间列表，可使用右上角「官方网页」查看",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        page.rooms.chunked(2).forEach { rowRooms ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowRooms.forEach { room ->
                                    RoomChoiceTile(
                                        room = room,
                                        selected = state.selectedRoomId == room.id,
                                        available = state.roomAvailability[room.id],
                                        hasPeriodSelected = state.applySelectedPeriod.isNotBlank(),
                                        onClick = { controller.selectApplyRoom(room.id) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowRooms.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                // 4. 参与人员（至少 3 人）
                val maxAttend = selectedRoom?.maxAttendNum ?: 8
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "4. 参与人员（${state.attendees.size} / 3~$maxAttend 人）",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    GlassTextButton(
                        text = "+ 新增成员",
                        color = LiquidColors.Blue,
                        onClick = controller::addAttendeeRow
                    )
                }

                GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.attendees.forEachIndexed { idx, entry ->
                            AttendeeInputRow(
                                index = idx,
                                entry = entry,
                                canDelete = !entry.isSelf && state.attendees.size > 3,
                                onCodeChange = { controller.updateAttendeeCode(idx, it) },
                                onVerify = { controller.verifyAttendee(idx) },
                                onDelete = { controller.removeAttendeeRow(idx) }
                            )
                        }
                    }
                }

                // 5. 申请事由 / 申请表 / 联系电话
                Text(
                    text = if (isMaker) "5. 上传申请表与联系方式" else "5. 填写申请事由与联系方式",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )

                if (!isMaker) {
                    GlassTextField(
                        value = state.applyTopic,
                        onValueChange = controller::updateApplyTopic,
                        label = "申请事由 / 研讨议题（必填）",
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = LiquidColors.Indigo,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "特色空间申请表（必填）",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            val url = state.makerTemplateUrl.ifBlank { ReserveApi.DEFAULT_MAKER_TEMPLATE_URL }
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            }.onFailure {
                                                Toast.makeText(context, "无法打开模板下载链接", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Outlined.Download, null, tint = LiquidColors.Blue, modifier = Modifier.size(15.dp))
                                    Text("下载模板", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LiquidColors.Blue)
                                }
                            }
                            if (state.applyFileUrl.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LiquidColors.Mint.copy(alpha = 0.14f))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Outlined.CheckCircle, null, tint = LiquidColors.Mint, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = state.applyFileName.ifBlank { "申请表已上传" },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    GlassTextButton(
                                        text = "重选",
                                        color = LiquidColors.Red,
                                        onClick = controller::clearMakerApplyFile
                                    )
                                }
                            } else {
                                GlassButton(
                                    text = if (state.applyFileUploading) "正在上传申请表…" else "选择并上传申请表（照片/文档）",
                                    icon = Icons.Outlined.UploadFile,
                                    enabled = !state.applyFileUploading,
                                    onClick = { filePicker.launch("*/*") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                GlassTextField(
                    value = state.applyPhone,
                    onValueChange = controller::updateApplyPhone,
                    label = "联系电话（必填）",
                    keyboardType = KeyboardType.Phone,
                    modifier = Modifier.fillMaxWidth()
                )

                // 提交摘要与按钮
                if (selectedRoom != null && state.applySelectedDate.isNotBlank() && state.applySelectedPeriod.isNotBlank()) {
                    Text(
                        text = "即将申请：${venue.venueName} · ${selectedRoom.roomName}（${state.applySelectedDate} ${state.applySelectedPeriod}，${state.attendees.size} 人）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                GlassButton(
                    text = when {
                        state.applySubmitting -> "正在校验并提交申请…"
                        selectedRoom != null -> "提交预约申请（等待审核）"
                        else -> "请先选择可预约房间"
                    },
                    primary = true,
                    enabled = !state.applySubmitting && !state.applyFileUploading &&
                        selectedRoom != null && state.applySelectedPeriod.isNotBlank(),
                    onClick = controller::submitRoomApply,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    // 提交结果弹窗（成功支持一键写入日历提醒）
    state.applyResultDialog?.let { res ->
        val chosenRoomName = selectedRoom?.roomName.orEmpty()
        val fullPlace = listOf(venue.venueName, chosenRoomName).filter { it.isNotBlank() }.joinToString(" · ")
        AlertDialog(
            onDismissRequest = controller::dismissApplyResultDialog,
            icon = {
                Icon(
                    imageVector = if (res.ok) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = if (res.ok) LiquidColors.Mint else LiquidColors.Red
                )
            },
            title = {
                Text(if (res.ok) "申请已提交" else "申请未通过")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(res.message, style = MaterialTheme.typography.bodyMedium)
                    if (res.ok) {
                        Text(
                            text = "空间：$fullPlace\n时间：${state.applySelectedDate} ${state.applySelectedPeriod}\n状态：待管理员审核（可在「预约记录」查看进度）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = controller::dismissApplyResultDialog) {
                    Text(if (res.ok) "完成" else "知道了")
                }
            },
            dismissButton = if (res.ok) {
                {
                    TextButton(
                        onClick = {
                            launchReserveCalendarReminder(
                                context = context,
                                title = "图书馆：$fullPlace",
                                location = fullPlace,
                                dateStr = state.applySelectedDate,
                                periodStr = state.applySelectedPeriod,
                                description = "图书馆空间预约申请（请留意审核结果与准时签到）"
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.CalendarMonth, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("加日历提醒")
                    }
                }
            } else null
        )
    }
}

@Composable
private fun RoomChoiceTile(
    room: ReserveRoom,
    selected: Boolean,
    available: Boolean?,
    hasPeriodSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAvailable = !room.isClosed && (available == true || (!hasPeriodSelected && available == null))
    val bg = when {
        selected -> LiquidColors.Blue
        room.isClosed -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        available == true -> LiquidColors.Mint.copy(alpha = 0.14f)
        available == false -> LiquidColors.Orange.copy(alpha = 0.12f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val borderColor = when {
        selected -> Color.White.copy(alpha = 0.6f)
        available == true && !room.isClosed -> LiquidColors.Mint.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
    }
    val fg = when {
        selected -> Color.White
        room.isClosed -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val statusText = when {
        room.isClosed -> "停止运营"
        !hasPeriodSelected -> "限 ${room.seatNum} 人"
        available == true -> "可预约 · 限 ${room.seatNum} 人"
        available == false -> "该时段已满"
        else -> "查询中…"
    }
    val statusColor = when {
        selected -> Color.White.copy(alpha = 0.9f)
        room.isClosed -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        available == true -> LiquidColors.Mint
        available == false -> LiquidColors.Orange
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (selected) 1.5.dp else 0.8.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(enabled = isAvailable || room.isClosed || available == false, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.MeetingRoom,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = room.roomName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = statusText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = statusColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AttendeeInputRow(
    index: Int,
    entry: AttendeeEntry,
    canDelete: Boolean,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (entry.isSelf && entry.code.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LiquidColors.Teal.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "成员 1（本人）：${entry.code}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = entry.maskedName.ifBlank { "本人" },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = LiquidColors.Teal
                        )
                    }
                }
            } else {
                GlassTextField(
                    value = entry.code,
                    onValueChange = onCodeChange,
                    label = if (entry.isSelf) "成员 1（本人学号）" else "成员 ${index + 1} 学号",
                    modifier = Modifier.weight(1f)
                )
                if (!entry.isSelf) {
                    if (entry.verifying) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else if (entry.verified && entry.maskedName.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LiquidColors.Mint.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = entry.maskedName,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = LiquidColors.Mint
                            )
                        }
                    } else {
                        GlassTextButton(
                            text = "校验",
                            color = LiquidColors.Blue,
                            onClick = onVerify
                        )
                    }
                }
                if (canDelete) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "删除成员",
                            tint = LiquidColors.Red,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        if (!entry.error.isNullOrBlank()) {
            Text(
                text = entry.error,
                style = MaterialTheme.typography.labelSmall,
                color = LiquidColors.Red
            )
        }
    }
}

private fun formatDateWithWeekday(isoDate: String): String {
    val shortDate = isoDate.substringAfter('-')
    val d = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return shortDate
    val wk = when (d.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
    return "$shortDate $wk"
}
