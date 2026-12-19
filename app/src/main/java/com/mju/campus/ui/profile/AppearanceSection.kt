package com.mju.campus.ui.profile

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.AppAppearanceConfig
import com.mju.campus.data.AppColorMath
import com.mju.campus.data.AppThemeMode
import com.mju.campus.data.AppThemePreset
import com.mju.campus.data.AppThemePresets
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.LocalAppAppearance
import com.mju.campus.ui.theme.ResolvedAppAppearance
import kotlin.math.roundToInt

/**
 * 「我的 → 外观与护眼主题」二级页内容：
 * 所有调节均实时写入 DataStore 并立即刷新全 App（含登录/更新/详情等独立页面）。
 */
@Composable
fun AppearanceSection(
    config: AppAppearanceConfig,
    onUpdate: (AppAppearanceConfig) -> Unit,
    onSyncToWidgets: (isDark: Boolean) -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    val resolved = LocalAppAppearance.current
    val accent = resolved.accent
    val dark = resolved.isDark
    var editingHexTarget by remember { mutableStateOf<HexTarget?>(null) }

    // 1. 实时效果预览卡
    AppearanceLivePreview(resolved = resolved)

    // 2. 明暗模式（无需开系统深色模式也可一键切换）
    GlassCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "外观模式",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "平时不开系统深色模式，也能在这里直接切换到柔和浅色或夜间深色。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.70f)
                    )
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AppThemeMode.entries.forEach { mode ->
                    val selected = config.themeMode == mode
                    val icon = when (mode) {
                        AppThemeMode.SYSTEM -> Icons.Outlined.Smartphone
                        AppThemeMode.LIGHT -> Icons.Outlined.LightMode
                        AppThemeMode.DARK -> Icons.Outlined.DarkMode
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) accent else Color.Transparent
                            )
                            .clickable { onUpdate(config.copy(themeMode = mode)) },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = if (selected) resolved.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) resolved.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // 3. 护眼预设主题（横向精致色卡）
    GlassCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "护眼主题预设",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "点击即刻换肤",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppThemePresets.all.forEach { preset ->
                    val isCustomTile = preset.id == AppThemePresets.CUSTOM_ID
                    val displayPreset = if (isCustomTile) {
                        AppThemePresets.buildCustomPreset(config.customBgArgb, config.accentArgb)
                    } else {
                        preset
                    }
                    PresetPreviewTile(
                        preset = displayPreset,
                        isDark = dark,
                        isCustom = isCustomTile,
                        selected = config.presetId == preset.id,
                        onClick = {
                            if (isCustomTile) {
                                // 从其他预设切到自定义时，沿用当前预设底色与主色作为起点，过渡更顺滑
                                val basePreset = AppThemePresets.resolve(config.presetId)
                                val seedBg = if (config.presetId == AppThemePresets.CUSTOM_ID) {
                                    config.customBgArgb
                                } else {
                                    basePreset.lightBackgroundArgb
                                }
                                onUpdate(
                                    config.copy(
                                        presetId = AppThemePresets.CUSTOM_ID,
                                        customBgArgb = seedBg
                                    )
                                )
                            } else {
                                onUpdate(preset.toConfig(keepThemeMode = config.themeMode))
                            }
                        }
                    )
                }
            }
            val currentPreset = resolved.preset
            Text(
                "${currentPreset.name} · ${currentPreset.description}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // 3.5 自定义背景与 Hex 色值调色板（选中「自定义」预设时展开）
    AnimatedVisibility(
        visible = config.presetId == AppThemePresets.CUSTOM_ID,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        CustomColorEditorCard(
            config = config,
            accent = accent,
            onUpdate = onUpdate,
            onEditHex = { editingHexTarget = it }
        )
    }

    // 4. 强调色色板
    GlassCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Outlined.Palette,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    "主强调色",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AppThemePresets.accentSwatches.forEach { swatch ->
                    val color = Color(swatch.argb)
                    val selected = (config.accentArgb or (0xFF shl 24)) == (swatch.argb or (0xFF shl 24))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onUpdate(config.copy(accentArgb = swatch.argb)) }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else Color.White.copy(alpha = 0.55f),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = "已选中",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            swatch.name,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = if (selected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    // 5. 光斑浓度、雾感透明度与护眼动效
    GlassCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "柔和度与玻璃质感",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // 光斑浓度滑块
            AppearanceSliderRow(
                label = "背景光斑浓度",
                valueText = if (config.blobIntensity <= 0.01f) "已关闭" else "${(config.blobIntensity * 100).roundToInt()}%",
                hint = "调至 0% 可变为纯净柔和渐变底色",
                value = config.blobIntensity,
                valueRange = 0f..1f,
                accent = accent,
                onValueChange = { onUpdate(config.copy(blobIntensity = it)) }
            )

            GlassDivider()

            // 卡片雾感透明度滑块
            AppearanceSliderRow(
                label = "卡片雾面遮罩",
                valueText = "${(config.cardOpacity * 100).roundToInt()}%",
                hint = "数值越高越稳重清晰、文字越护眼",
                value = config.cardOpacity,
                valueRange = 0.35f..0.96f,
                accent = accent,
                onValueChange = { onUpdate(config.copy(cardOpacity = it)) }
            )

            GlassDivider()

            // 斜向流光开关
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "斜向流光扫过",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "默认关闭以减少白光反光，喜欢极光质感可开启",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.enableSheen,
                    onCheckedChange = { onUpdate(config.copy(enableSheen = it)) }
                )
            }

            GlassDivider()

            // 光斑缓慢呼吸开关
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "光斑缓慢呼吸动画",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "关闭后背景保持静止，更安静省电",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.enableDrift,
                    onCheckedChange = { onUpdate(config.copy(enableDrift = it)) }
                )
            }
        }
    }

    // 6. 同步到桌面小组件 & 恢复默认
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GlassButton(
            text = "恢复默认",
            icon = Icons.Outlined.Refresh,
            onClick = {
                onReset()
                Toast.makeText(context, "已恢复默认护眼「柔雾蓝」", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.weight(0.9f)
        )
        GlassButton(
            text = "同步主色到小组件",
            icon = Icons.Outlined.Widgets,
            primary = true,
            onClick = {
                onSyncToWidgets(dark)
                Toast.makeText(context, "已将主色与柔和度同步到小组件", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.weight(1.3f)
        )
    }

    // Hex 精准色值输入弹窗
    editingHexTarget?.let { target ->
        val initialArgb = when (target) {
            HexTarget.BACKGROUND -> config.customBgArgb
            HexTarget.ACCENT -> config.accentArgb
        }
        HexColorInputDialog(
            title = if (target == HexTarget.BACKGROUND) "输入自定义背景色值" else "输入主强调色值",
            initialArgb = initialArgb,
            onDismiss = { editingHexTarget = null },
            onConfirm = { newArgb ->
                when (target) {
                    HexTarget.BACKGROUND -> onUpdate(
                        config.copy(
                            presetId = AppThemePresets.CUSTOM_ID,
                            customBgArgb = newArgb
                        )
                    )
                    HexTarget.ACCENT -> onUpdate(
                        config.copy(accentArgb = newArgb)
                    )
                }
                editingHexTarget = null
            }
        )
    }
}

private enum class HexTarget { BACKGROUND, ACCENT }

@Composable
private fun CustomColorEditorCard(
    config: AppAppearanceConfig,
    accent: Color,
    onUpdate: (AppAppearanceConfig) -> Unit,
    onEditHex: (HexTarget) -> Unit
) {
    val hsl = remember(config.customBgArgb) { AppColorMath.rgbToHsl(config.customBgArgb) }
    val hue = hsl[0]
    val sat = hsl[1].coerceIn(0f, 0.55f)
    val lum = hsl[2].coerceIn(0.80f, 0.97f)
    val hueStops = remember {
        listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map {
            Color(AppColorMath.hslToRgb(it, 0.62f, 0.72f))
        }
    }

    GlassCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "自定义调色板",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    "深色模式自动适配同色系",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 快捷 Hex 色值胶囊
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HexChipButton(
                    label = "背景",
                    argb = config.customBgArgb,
                    onClick = { onEditHex(HexTarget.BACKGROUND) },
                    modifier = Modifier.weight(1f)
                )
                HexChipButton(
                    label = "主色",
                    argb = config.accentArgb,
                    onClick = { onEditHex(HexTarget.ACCENT) },
                    modifier = Modifier.weight(1f)
                )
            }

            GlassDivider()

            // 背景色相（带彩虹渐变预览条）
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "背景色相",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "${hue.roundToInt()}°",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(hueStops))
                )
                Slider(
                    value = hue,
                    onValueChange = { newHue ->
                        val nextBg = AppColorMath.hslToRgb(newHue, sat.coerceAtLeast(0.14f), lum)
                        onUpdate(
                            config.copy(
                                presetId = AppThemePresets.CUSTOM_ID,
                                customBgArgb = nextBg
                            )
                        )
                    },
                    valueRange = 0f..360f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent
                    )
                )
            }

            // 背景浓郁度（饱和度）
            AppearanceSliderRow(
                label = "背景浓郁度",
                valueText = "${((sat / 0.55f) * 100).roundToInt()}%",
                hint = "0% 为中性纸灰，向右逐步增添柔和色调",
                value = sat,
                valueRange = 0f..0.55f,
                accent = accent,
                onValueChange = { newSat ->
                    val nextBg = AppColorMath.hslToRgb(hue, newSat, lum)
                    onUpdate(
                        config.copy(
                            presetId = AppThemePresets.CUSTOM_ID,
                            customBgArgb = nextBg
                        )
                    )
                }
            )

            // 浅色明亮度
            AppearanceSliderRow(
                label = "浅色背景明度",
                valueText = "${(lum * 100).roundToInt()}%",
                hint = "控制在柔和区间，保证任意颜色都清晰护眼",
                value = lum,
                valueRange = 0.80f..0.97f,
                accent = accent,
                onValueChange = { newLum ->
                    val nextBg = AppColorMath.hslToRgb(hue, sat, newLum)
                    onUpdate(
                        config.copy(
                            presetId = AppThemePresets.CUSTOM_ID,
                            customBgArgb = nextBg
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun HexChipButton(
    label: String,
    argb: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hex = AppColorMath.formatHex(argb)
    val swatch = Color(argb or (0xFF shl 24))
    Row(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(
                0.75.dp,
                Color.White.copy(alpha = LocalAppAppearance.current.borderAlpha),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(swatch)
                .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape)
        )
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                hex,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        Icon(
            Icons.Outlined.Edit,
            contentDescription = "编辑色值",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun HexColorInputDialog(
    title: String,
    initialArgb: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember(initialArgb) { mutableStateOf(AppColorMath.formatHex(initialArgb)) }
    val parsed = AppColorMath.parseHex(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(parsed ?: initialArgb))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { if (it.length <= 7) text = it.uppercase() },
                        label = { Text("#RRGGBB") },
                        singleLine = true,
                        isError = text.isNotBlank() && parsed == null,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    if (parsed == null) "请输入 6 位十六进制色值，例如 #E8EEF5" else "点击确认立即预览应用",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (parsed == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null,
                onClick = { parsed?.let(onConfirm) }
            ) { Text("应用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun AppearanceLivePreview(resolved: ResolvedAppAppearance) {
    val shape = RoundedCornerShape(24.dp)
    val dark = resolved.isDark
    val intensity = resolved.config.blobIntensity.coerceIn(0f, 1f)
    val cardAlpha = resolved.config.cardOpacity.coerceIn(0.35f, 0.96f)
    val accent = resolved.accent

    Box(
        Modifier
            .fillMaxWidth()
            .height(144.dp)
            .clip(shape)
            .background(Brush.verticalGradient(resolved.bgStops))
            .border(0.75.dp, Color.White.copy(alpha = resolved.borderAlpha), shape)
    ) {
        if (intensity > 0.01f) {
            Canvas(Modifier.fillMaxSize()) {
                val cs = resolved.blobColors
                val baseA = (if (dark) 0.42f else 0.64f) * intensity
                if (cs.isNotEmpty()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(cs[0].copy(alpha = baseA), Color.Transparent),
                            center = Offset(size.width * 0.16f, size.height * 0.22f),
                            radius = size.width * 0.50f
                        ),
                        radius = size.width * 0.50f,
                        center = Offset(size.width * 0.16f, size.height * 0.22f)
                    )
                }
                if (cs.size > 1) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(cs[1].copy(alpha = baseA * 0.9f), Color.Transparent),
                            center = Offset(size.width * 0.86f, size.height * 0.78f),
                            radius = size.width * 0.54f
                        ),
                        radius = size.width * 0.54f,
                        center = Offset(size.width * 0.86f, size.height * 0.78f)
                    )
                }
            }
        }

        // 模拟课表玻璃卡片
        Column(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            resolved.cardTop.copy(alpha = cardAlpha),
                            resolved.cardBottom.copy(alpha = (cardAlpha - 0.14f).coerceAtLeast(0.24f))
                        )
                    )
                )
                .border(0.75.dp, Color.White.copy(alpha = resolved.borderAlpha), RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = if (dark) 0.28f else 0.14f))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        "实时预览 · ${resolved.preset.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Text(
                    if (dark) "深色" else "浅色",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "数据结构与算法",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                "第 3–4 节 · 10:15 – 11:50 · 3A302",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PresetPreviewTile(
    preset: AppThemePreset,
    isDark: Boolean,
    isCustom: Boolean = false,
    selected: Boolean,
    onClick: () -> Unit
) {
    val stops = (if (isDark) preset.darkBgStops else preset.lightBgStops).map(::Color)
    val dot = Color(preset.defaultAccentArgb)
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (selected) LocalAppAppearance.current.accent
    else Color.White.copy(alpha = LocalAppAppearance.current.borderAlpha)

    Column(
        Modifier
            .width(92.dp)
            .clip(shape)
            .background(
                MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.45f else 0.72f)
            )
            .border(if (selected) 2.dp else 0.75.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(stops))
                .border(0.6.dp, Color.White.copy(alpha = 0.50f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(dot)
                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isCustom) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Text(
            preset.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            preset.tag,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppearanceSliderRow(
    label: String,
    valueText: String,
    hint: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                valueText,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = accent.copy(alpha = 0.18f)
            )
        )
    }
}
