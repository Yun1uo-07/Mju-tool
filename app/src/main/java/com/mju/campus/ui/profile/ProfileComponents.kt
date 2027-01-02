package com.mju.campus.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.data.GpaFormula
import com.mju.campus.data.ScheduleTimePreset
import com.mju.campus.data.ScheduleTiming
import com.mju.design.theme.GlassBadge
import com.mju.design.theme.GlassBadgeTone
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassDialog
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LocalAppAppearance
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuControlSize
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.tabular

@Composable
internal fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassSectionLabel(title)
        GlassCard(
            shape = MjuRadius.mdShape,
            contentPadding = PaddingValues(0.dp),
            content = content
        )
    }
}

@Composable
internal fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    icon: ImageVector,
    iconTint: Color,
    divider: Boolean,
    onClick: (() -> Unit)? = null
) {
    val dark = LocalAppAppearance.current.isDark
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MjuControlSize.settingRowMinHeight)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                } else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(MjuRadius.xsShape)
                .background(iconTint.copy(alpha = if (dark) 0.20f else 0.13f))
                .border(0.65.dp, iconTint.copy(alpha = if (dark) 0.34f else 0.24f), MjuRadius.xsShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                value,
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = valueColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(start = 64.dp), alpha = 0.20f)
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    divider: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MjuControlSize.settingRowMinHeight)
            .clickable(role = Role.Switch) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(horizontal = 16.dp), alpha = 0.20f)
    }
}

@Composable
internal fun SettingsValueRow(label: String, value: String, divider: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End
        )
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(horizontal = 16.dp), alpha = 0.20f)
    }
}

/** 个人资料与偏好编辑液态玻璃弹窗：昵称 + 默认绩点公式。 */
@Composable
internal fun ProfileEditDialog(
    name: String,
    onNameChange: (String) -> Unit,
    studentId: String,
    formulaId: String,
    onFormulaChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = "个人资料与偏好",
        subtitle = if (studentId.isNotBlank()) "教务学号：$studentId · 本机加密保存" else "信息仅保存在本机，不会上传",
        icon = Icons.Outlined.PersonOutline,
        actions = {
            GlassButton(
                text = "取消",
                onClick = onDismiss,
                variant = GlassButtonVariant.SECONDARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = "保存资料",
                onClick = onSave,
                variant = GlassButtonVariant.PRIMARY,
                size = GlassButtonSize.COMPACT,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassTextField(
                value = name,
                onValueChange = onNameChange,
                label = "昵称",
                modifier = Modifier.fillMaxWidth()
            )
            GlassSectionLabel("默认绩点公式")
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GpaFormula.PRESETS.forEach { preset ->
                    GlassChip(
                        label = preset.displayName,
                        selected = formulaId == preset.id,
                        onClick = { onFormulaChange(preset.id) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun TimingPresetsPage(
    currentTiming: ScheduleTiming,
    presets: List<ScheduleTimePreset>,
    canUndo: Boolean,
    onApply: (ScheduleTiming) -> Unit,
    onUndo: () -> Unit,
    onSavePreset: (String, ScheduleTiming) -> Unit,
    onDeletePreset: (String) -> Unit
) {
    val semantic = LocalMjuSemanticColors.current
    var draft by remember(currentTiming) { mutableStateOf(currentTiming) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val validationErr = remember(draft) { draft.validate(requireComplete = false) }
    val builtIn = remember { ScheduleTiming.builtInPresets() }

    SettingsGroup(title = "快速套用预设") {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                builtIn.forEach { preset ->
                    GlassChip(
                        label = preset.name,
                        selected = draft == preset.timing,
                        onClick = { draft = preset.timing }
                    )
                }
            }
            if (presets.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            GlassChip(
                                label = preset.name,
                                selected = draft == preset.timing,
                                onClick = { draft = preset.timing }
                            )
                            GlassIconButton(
                                onClick = { onDeletePreset(preset.id) },
                                tint = semantic.danger,
                                contentDescription = "删除预设 ${preset.name}"
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = semantic.danger,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    SettingsGroup(title = "节次与时间（24小时制 HH:mm）") {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("每日总节数", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(
                    onClick = {
                        if (draft.count > ScheduleTiming.MIN_PERIODS) {
                            draft = draft.withCount(draft.count - 1)
                        }
                    },
                    enabled = draft.count > ScheduleTiming.MIN_PERIODS,
                    contentDescription = "减少每日节数"
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Text(
                    "${draft.count} 节",
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(52.dp),
                    textAlign = TextAlign.Center
                )
                GlassIconButton(
                    onClick = {
                        if (draft.count < ScheduleTiming.MAX_PERIODS) {
                            draft = draft.withCount(draft.count + 1)
                        }
                    },
                    enabled = draft.count < ScheduleTiming.MAX_PERIODS,
                    contentDescription = "增加每日节数"
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
        GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.20f)
        draft.times.forEachIndexed { idx, pt ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "第${pt.period}节",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(46.dp)
                )
                GlassTextField(
                    value = pt.start,
                    onValueChange = { v ->
                        val next = draft.times.map {
                            if (it.period == pt.period) it.copy(start = v.take(5)) else it
                        }
                        draft = draft.copy(times = next)
                    },
                    label = "开始",
                    placeholder = "08:30",
                    modifier = Modifier.weight(1f)
                )
                Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                GlassTextField(
                    value = pt.end,
                    onValueChange = { v ->
                        val next = draft.times.map {
                            if (it.period == pt.period) it.copy(end = v.take(5)) else it
                        }
                        draft = draft.copy(times = next)
                    },
                    label = "结束",
                    placeholder = "09:15",
                    modifier = Modifier.weight(1f)
                )
            }
            if (idx != draft.times.lastIndex) {
                GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.14f)
            }
        }
    }

    if (validationErr != null) {
        Text(
            validationErr,
            style = MaterialTheme.typography.labelMedium,
            color = semantic.danger,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassButton(
            text = "应用到当前学期",
            onClick = { onApply(draft) },
            variant = GlassButtonVariant.PRIMARY,
            enabled = validationErr == null,
            modifier = Modifier.weight(1.2f)
        )
        GlassButton(
            text = "存为预设",
            onClick = {
                presetName = ""
                showSaveDialog = true
            },
            variant = GlassButtonVariant.SECONDARY,
            enabled = validationErr == null,
            modifier = Modifier.weight(0.8f)
        )
    }
    if (canUndo) {
        GlassButton(
            text = "撤回上次作息更改",
            onClick = onUndo,
            variant = GlassButtonVariant.TONAL,
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showSaveDialog) {
        GlassDialog(
            onDismissRequest = { showSaveDialog = false },
            title = "保存为作息预设",
            subtitle = "最多 32 字，保存后可在不同学期快速复用",
            icon = Icons.Outlined.BookmarkAdd,
            actions = {
                GlassButton(
                    text = "取消",
                    onClick = { showSaveDialog = false },
                    variant = GlassButtonVariant.SECONDARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "保存预设",
                    enabled = presetName.isNotBlank(),
                    onClick = {
                        onSavePreset(presetName, draft)
                        showSaveDialog = false
                    },
                    variant = GlassButtonVariant.PRIMARY,
                    size = GlassButtonSize.COMPACT,
                    modifier = Modifier.weight(1f)
                )
            }
        ) {
            GlassTextField(
                value = presetName,
                onValueChange = { presetName = it.take(ScheduleTiming.PRESET_NAME_LIMIT) },
                label = "预设名称",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun ReminderHealthRow(
    label: String,
    ok: Boolean,
    actionText: String,
    onAction: () -> Unit
) {
    val semantic = LocalMjuSemanticColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        if (ok) {
            GlassBadge(text = "已就绪", tone = GlassBadgeTone.SUCCESS)
        } else {
            GlassTextButton(
                text = actionText,
                color = semantic.warning,
                onClick = onAction
            )
        }
    }
}
