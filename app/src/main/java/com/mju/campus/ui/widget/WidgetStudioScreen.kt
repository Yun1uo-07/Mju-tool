package com.mju.campus.ui.widget

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mju.campus.data.PlannedSlotCard
import com.mju.campus.data.ResolvedWidgetPalette
import com.mju.campus.data.WeekSlotLayoutPlanner
import com.mju.campus.data.WeekWidgetLayout
import com.mju.campus.data.WidgetPaletteResolver
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.data.WidgetStylePresets
import com.mju.campus.data.WidgetStyleStore
import com.mju.campus.data.WidgetTextTone
import com.mju.campus.data.WidgetThemeMode
import com.mju.campus.feature.settings.SettingsFeature
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import com.mju.campus.widget.CampusWidgetKind
import com.mju.campus.widget.NextClassWidget
import com.mju.campus.widget.PinWidgetStatus
import com.mju.campus.widget.PlacedWidgetInfo
import com.mju.campus.widget.WidgetGlassRenderer
import com.mju.campus.widget.WidgetPhotoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 装扮工坊内的模拟桌面壁纸，用来测试半透明 / 全透明小组件在各种壁纸上的真实观感。 */
private enum class MockWallpaper(val label: String, val colors: List<Color>) {
    AURORA("极光", listOf(Color(0xFF1C3A70), Color(0xFF56327C), Color(0xFF1E6E8C))),
    DAYLIGHT("浅昼", listOf(Color(0xFFD6E9FF), Color(0xFFF3E5FF), Color(0xFFFFE5EE))),
    MIDNIGHT("夜空", listOf(Color(0xFF070A12), Color(0xFF121829), Color(0xFF1E132B))),
    SUNSET("暖霞", listOf(Color(0xFFFF8E72), Color(0xFFD65A8E), Color(0xFF4D4A9E)))
}

/**
 * App 内「桌面小组件装扮工坊」页面。
 * 支持编辑全局默认样式，也可在页面顶部切换任意一个已放置到桌面的组件实例做独立微调。
 */
@Composable
fun WidgetStudioScreen(
    preferences: SettingsFeature,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val store by preferences.widgetStyleStore.collectAsState()
    var placedWidgets by remember { mutableStateOf(NextClassWidget.getPlacedWidgets(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // 每次回到前台刷新已放置组件列表（用户可能刚固定了新组件），并补刷一次确保新组件按真实尺寸渲染
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val latest = NextClassWidget.getPlacedWidgets(context)
                val changed = latest.size != placedWidgets.size
                placedWidgets = latest
                if (changed && latest.isNotEmpty()) {
                    NextClassWidget.refreshAsync(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // null 表示编辑「全局默认」；非 null 表示编辑某个具体桌面实例
    var selectedWidgetId by remember { mutableStateOf<Int?>(null) }
    val selectedPlaced = placedWidgets.firstOrNull { it.appWidgetId == selectedWidgetId }
    LaunchedEffect(placedWidgets) {
        if (selectedWidgetId != null && selectedPlaced == null) {
            selectedWidgetId = null
        }
    }

    var previewKind by remember { mutableStateOf(CampusWidgetKind.NEXT_CLASS) }
    var pinGuideKind by remember { mutableStateOf<CampusWidgetKind?>(null) }
    var pinGuideReason by remember { mutableStateOf("") }
    LaunchedEffect(selectedPlaced) {
        if (selectedPlaced != null) previewKind = selectedPlaced.kind
    }

    val initialStyle = remember(selectedWidgetId, store) {
        val id = selectedWidgetId
        if (id == null) store.global else store.resolve(id)
    }

    WidgetStudioEditor(
        title = "桌面小组件装扮",
        subtitle = if (selectedPlaced == null) {
            "液态玻璃风格 · 实时预览并同步到桌面"
        } else {
            "独立配置：${selectedPlaced.kind.displayName} (#${selectedPlaced.appWidgetId})"
        },
        initialStyle = initialStyle,
        styleKey = selectedWidgetId ?: -1,
        previewKind = previewKind,
        onPreviewKindChange = { if (selectedPlaced == null) previewKind = it },
        allowKindSwitch = selectedPlaced == null,
        isSingleWidgetMode = selectedPlaced != null,
        hasOverrideForSingle = selectedWidgetId?.let { store.hasOverride(it) } == true,
        placedWidgets = placedWidgets,
        styleStore = store,
        selectedWidgetId = selectedWidgetId,
        onSelectWidgetTarget = { selectedWidgetId = it },
        onPinWidget = { kind ->
            when (NextClassWidget.requestPin(context, kind)) {
                PinWidgetStatus.REQUESTED -> {
                    Toast.makeText(
                        context,
                        "已向桌面发起添加「${kind.displayName}」；若未弹出确认框请点右侧「添加指引」",
                        Toast.LENGTH_LONG
                    ).show()
                }
                PinWidgetStatus.UNSUPPORTED -> {
                    pinGuideReason = "当前手机桌面不支持应用内一键固定小组件，请按下方步骤手动添加："
                    pinGuideKind = kind
                }
                PinWidgetStatus.FAILED -> {
                    pinGuideReason = "系统桌面拦截了添加请求（常见于小米 / OPPO / vivo / 华为未开启「桌面快捷方式」权限）："
                    pinGuideKind = kind
                }
            }
        },
        onOpenPinGuide = { kind ->
            pinGuideReason = "小米 / OPPO / vivo / 华为等系统常默认拦截应用内添加小组件，可按以下两种方式解决："
            pinGuideKind = kind
        },
        onBack = onBack,
        onSavePrimary = { draft ->
            val targetId = selectedWidgetId
            if (targetId == null) {
                preferences.saveGlobalWidgetStyle(draft) {
                    Toast.makeText(context, "全局默认样式已应用到桌面", Toast.LENGTH_SHORT).show()
                }
            } else {
                preferences.saveWidgetOverride(targetId, draft) {
                    Toast.makeText(context, "该小组件独立样式已更新", Toast.LENGTH_SHORT).show()
                }
            }
        },
        onSecondaryAction = { draft ->
            val targetId = selectedWidgetId
            if (targetId == null) {
                preferences.applyStyleToAllWidgets(draft) {
                    Toast.makeText(context, "已同步覆盖全部桌面小组件", Toast.LENGTH_SHORT).show()
                }
            } else {
                preferences.clearWidgetOverride(targetId) {
                    Toast.makeText(context, "已恢复跟随全局默认样式", Toast.LENGTH_SHORT).show()
                }
            }
        }
    )

    pinGuideKind?.let { kind ->
        AlertDialog(
            onDismissRequest = { pinGuideKind = null },
            title = { Text("如何添加「${kind.displayName}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        pinGuideReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "方法一（推荐·最稳定）：\n1. 点击下方「回到桌面」\n2. 在桌面空白处双指捏合或长按 → 点「添加小组件 / 卡片」\n3. 搜索「Mju」，选择「${kind.displayName} (${kind.sizeLabel})」拖到桌面即可。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "方法二（启用一键添加）：\n点击「去开启权限」→ 权限管理 → 允许「桌面快捷方式 / 创建桌面组件」，回来再点一键添加。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pinGuideKind = null
                    val home = Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(home) }
                }) { Text("回到桌面") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        pinGuideKind = null
                        val settingsIntent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(settingsIntent) }
                    }) { Text("去开启权限") }
                    TextButton(onClick = { pinGuideKind = null }) { Text("知道了") }
                }
            }
        )
    }
}

/**
 * 可复用的液态玻璃装扮编辑器：
 * - App 内工坊（[WidgetStudioScreen]）
 * - 桌面长按「设置/配置」单组件页（[com.mju.campus.widget.WidgetConfigActivity]）
 */
@Composable
fun WidgetStudioEditor(
    title: String,
    subtitle: String,
    initialStyle: WidgetStyleConfig,
    styleKey: Int,
    previewKind: CampusWidgetKind,
    onPreviewKindChange: (CampusWidgetKind) -> Unit,
    allowKindSwitch: Boolean,
    isSingleWidgetMode: Boolean,
    hasOverrideForSingle: Boolean,
    placedWidgets: List<PlacedWidgetInfo> = emptyList(),
    styleStore: WidgetStyleStore = WidgetStyleStore(),
    selectedWidgetId: Int? = null,
    onSelectWidgetTarget: ((Int?) -> Unit)? = null,
    onPinWidget: ((CampusWidgetKind) -> Unit)? = null,
    onOpenPinGuide: ((CampusWidgetKind) -> Unit)? = null,
    onBack: () -> Unit,
    onSavePrimary: (WidgetStyleConfig) -> Unit,
    onSecondaryAction: (WidgetStyleConfig) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()

    var draft by remember(styleKey, initialStyle) { mutableStateOf(initialStyle.normalized()) }
    var wallpaper by remember { mutableStateOf(MockWallpaper.AURORA) }
    var showHexDialog by remember { mutableStateOf(false) }
    var hexInput by remember { mutableStateOf(WidgetPaletteResolver.formatHexRgb(draft.bgColorArgb)) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val slot = if (isSingleWidgetMode) "w_${selectedWidgetId ?: styleKey}" else "global"
            val path = withContext(Dispatchers.IO) {
                WidgetPhotoManager.importPhoto(context, uri, slot)
            }
            if (path != null) {
                draft = draft.copy(
                    presetId = "custom",
                    customPhotoPath = path
                )
                Toast.makeText(context, "背景图已载入，可拖动下方模糊与蒙版滑块微调", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "读取图片失败，请换一张图片试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 异步离屏渲染真实 RemoteViews 同款玻璃底图（所见即所得）
    var renderedPreview by remember(previewKind) {
        mutableStateOf<WidgetGlassRenderer.RenderedGlassBackdrop?>(null)
    }
    LaunchedEffect(draft, previewKind, systemDark) {
        val style = draft
        renderedPreview = withContext(Dispatchers.Default) {
            WidgetGlassRenderer.renderBackdrop(
                context = context,
                rawStyle = style,
                widthDp = previewKind.defaultWidthDp,
                heightDp = previewKind.defaultHeightDp,
                isSystemNight = systemDark
            )
        }
    }

    val palette = renderedPreview?.palette
        ?: remember(draft, systemDark) { WidgetPaletteResolver.resolve(draft, systemDark) }

    Column(Modifier.fillMaxSize()) {
        LiquidTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack
        )

        // ==================== 顶部固定实时预览舞台 ====================
        LivePreviewStage(
            kind = previewKind,
            style = draft,
            palette = palette,
            backdrop = renderedPreview?.bitmap,
            wallpaper = wallpaper,
            onSelectWallpaper = { wallpaper = it },
            allowKindSwitch = allowKindSwitch,
            onSelectKind = onPreviewKindChange
        )

        // ==================== 中间可滚动参数面板 ====================
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1) 编辑目标选择（全局默认 vs 已放置在桌面的具体实例）
            if (onSelectWidgetTarget != null) {
                GlassCard(contentPadding = PaddingValues(14.dp)) {
                    GlassSectionLabel("装扮目标（支持全局统一或单组件独立换肤）")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassChip(
                            label = "全局默认",
                            selected = selectedWidgetId == null,
                            onClick = { onSelectWidgetTarget(null) }
                        )
                        placedWidgets.forEach { item ->
                            val customTag = if (styleStore.hasOverride(item.appWidgetId)) " · 独立" else ""
                            GlassChip(
                                label = "${item.kind.displayName}$customTag",
                                selected = selectedWidgetId == item.appWidgetId,
                                accent = LiquidColors.Purple,
                                onClick = { onSelectWidgetTarget(item.appWidgetId) }
                            )
                        }
                    }
                    if (onPinWidget != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassButton(
                                text = "添加到桌面",
                                icon = Icons.AutoMirrored.Outlined.AddToHomeScreen,
                                primary = placedWidgets.isEmpty(),
                                onClick = { onPinWidget(previewKind) },
                                modifier = Modifier.weight(1.15f)
                            )
                            if (onOpenPinGuide != null) {
                                GlassButton(
                                    text = "添加指引",
                                    onClick = { onOpenPinGuide(previewKind) },
                                    modifier = Modifier.weight(0.85f)
                                )
                            }
                        }
                    }
                    if (placedWidgets.isEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "支持 7 款小组件（含今明课表与七天周课表）；国产桌面若拦截应用内添加，可点「添加指引」看步骤。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 2) 一键液态玻璃预设
            GlassCard(contentPadding = PaddingValues(14.dp)) {
                GlassSectionLabel("一键玻璃预设")
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WidgetStylePresets.all.forEach { preset ->
                        val selected = draft.presetId == preset.id
                        PresetTile(
                            name = preset.name,
                            tag = preset.tag,
                            bgArgb = preset.config.bgColorArgb,
                            accentArgb = preset.config.accentColorArgb,
                            selected = selected,
                            onClick = {
                                // 切换预设时保留用户的功能偏好开关（如地点/刷新按钮/隐藏已结束/周课表排版）
                                draft = preset.config.copy(
                                    textScale = draft.textScale,
                                    showLocation = draft.showLocation,
                                    hideFinishedToday = draft.hideFinishedToday,
                                    showRefreshButton = draft.showRefreshButton,
                                    weekLayout = draft.weekLayout
                                )
                            }
                        )
                    }
                }
            }

            // 3) 玻璃背景与材质
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                GlassSectionLabel("背景颜色与玻璃材质")
                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        label = "自定义底色",
                        selected = draft.themeMode == WidgetThemeMode.CUSTOM,
                        onClick = { draft = draft.copy(presetId = "custom", themeMode = WidgetThemeMode.CUSTOM) }
                    )
                    GlassChip(
                        label = "跟随系统深浅",
                        selected = draft.themeMode == WidgetThemeMode.FOLLOW_SYSTEM,
                        accent = LiquidColors.Indigo,
                        onClick = { draft = draft.copy(presetId = "custom", themeMode = WidgetThemeMode.FOLLOW_SYSTEM) }
                    )
                }

                if (draft.themeMode == WidgetThemeMode.CUSTOM) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WidgetStylePresets.bgSwatches.forEach { swatch ->
                            ColorDot(
                                color = Color(swatch.argb),
                                label = swatch.name,
                                selected = (draft.bgColorArgb and 0x00FFFFFF) == (swatch.argb and 0x00FFFFFF),
                                onClick = {
                                    draft = draft.copy(presetId = "custom", bgColorArgb = swatch.argb)
                                }
                            )
                        }
                        // 自定义 HEX 色值入口
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    hexInput = WidgetPaletteResolver.formatHexRgb(draft.bgColorArgb)
                                    showHexDialog = true
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.sweepGradient(
                                            listOf(
                                                LiquidColors.Blue,
                                                LiquidColors.Purple,
                                                LiquidColors.Pink,
                                                LiquidColors.Orange,
                                                LiquidColors.Mint,
                                                LiquidColors.Blue
                                            )
                                        )
                                    )
                                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Palette,
                                    contentDescription = "自定义色值",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "自定义",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                StudioSlider(
                    label = "背景不透明度",
                    valueText = "${(draft.bgOpacity * 100).roundToInt()}%",
                    value = draft.bgOpacity,
                    onValueChange = { draft = draft.copy(presetId = "custom", bgOpacity = it) }
                )
                StudioSlider(
                    label = "卡片圆角",
                    valueText = "${draft.cornerRadiusDp}dp",
                    value = (draft.cornerRadiusDp - 8) / 26f,
                    onValueChange = {
                        val dp = (8 + it * 26f).roundToInt().coerceIn(8, 34)
                        draft = draft.copy(presetId = "custom", cornerRadiusDp = dp)
                    }
                )
                StudioSlider(
                    label = "液态极光折射光斑",
                    valueText = "${(draft.ambientGlow * 100).roundToInt()}%",
                    value = draft.ambientGlow,
                    onValueChange = { draft = draft.copy(presetId = "custom", ambientGlow = it) }
                )
                StudioSlider(
                    label = "玻璃白雾与高光扫光",
                    valueText = "${(draft.glassSheen * 100).roundToInt()}%",
                    value = draft.glassSheen,
                    onValueChange = { draft = draft.copy(presetId = "custom", glassSheen = it) }
                )
                StudioSlider(
                    label = "玻璃高光描边",
                    valueText = "${(draft.borderOpacity * 100).roundToInt()}%",
                    value = draft.borderOpacity,
                    onValueChange = { draft = draft.copy(presetId = "custom", borderOpacity = it) }
                )
                StudioSlider(
                    label = "内层课程卡片通透度",
                    valueText = "${(draft.itemSurfaceOpacity * 100).roundToInt()}%",
                    value = draft.itemSurfaceOpacity,
                    onValueChange = { draft = draft.copy(presetId = "custom", itemSurfaceOpacity = it) }
                )
            }

            // 4) 自定义相册磨砂底图
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                GlassSectionLabel("自定义相册磨砂背景（可选）")
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassButton(
                        text = if (draft.customPhotoPath.isBlank()) "从相册选择图片" else "更换背景图片",
                        icon = Icons.Outlined.Image,
                        onClick = { photoPicker.launch("image/*") },
                        modifier = Modifier.weight(1f)
                    )
                    if (draft.customPhotoPath.isNotBlank()) {
                        GlassChip(
                            label = "清除图片",
                            selected = false,
                            onClick = { draft = draft.copy(presetId = "custom", customPhotoPath = "") }
                        )
                    }
                }
                if (draft.customPhotoPath.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    StudioSlider(
                        label = "磨砂模糊强度",
                        valueText = if (draft.photoBlurRadius == 0) "原图" else "模糊 ${draft.photoBlurRadius}",
                        value = draft.photoBlurRadius / 25f,
                        onValueChange = {
                            draft = draft.copy(
                                presetId = "custom",
                                photoBlurRadius = (it * 25f).roundToInt().coerceIn(0, 25)
                            )
                        }
                    )
                    StudioSlider(
                        label = "压暗 / 调色蒙版",
                        valueText = "${(draft.photoScrimOpacity * 100).roundToInt()}%",
                        value = draft.photoScrimOpacity / 0.80f,
                        onValueChange = {
                            draft = draft.copy(
                                presetId = "custom",
                                photoScrimOpacity = (it * 0.80f).coerceIn(0f, 0.80f)
                            )
                        }
                    )
                }
            }

            // 5) 文字对比度、强调色与字号
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                GlassSectionLabel("文字配色、强调色与字号")
                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        label = "自动反色",
                        selected = draft.textTone == WidgetTextTone.AUTO,
                        onClick = { draft = draft.copy(presetId = "custom", textTone = WidgetTextTone.AUTO) }
                    )
                    GlassChip(
                        label = "深色文字",
                        selected = draft.textTone == WidgetTextTone.DARK,
                        onClick = { draft = draft.copy(presetId = "custom", textTone = WidgetTextTone.DARK) }
                    )
                    GlassChip(
                        label = "浅色文字",
                        selected = draft.textTone == WidgetTextTone.LIGHT,
                        onClick = { draft = draft.copy(presetId = "custom", textTone = WidgetTextTone.LIGHT) }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "强调色（胶囊标签 / 上课地点 / 今日高亮）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WidgetStylePresets.accentSwatches.forEach { swatch ->
                        ColorDot(
                            color = Color(swatch.argb),
                            label = swatch.name,
                            selected = (draft.accentColorArgb and 0x00FFFFFF) == (swatch.argb and 0x00FFFFFF),
                            onClick = {
                                draft = draft.copy(presetId = "custom", accentColorArgb = swatch.argb)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "字号缩放",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        0.88f to "紧凑",
                        1.00f to "标准",
                        1.10f to "偏大",
                        1.20f to "超大"
                    ).forEach { (scale, label) ->
                        GlassChip(
                            label = label,
                            selected = kotlin.math.abs(draft.textScale - scale) < 0.03f,
                            accent = Color(draft.accentColorArgb),
                            onClick = { draft = draft.copy(textScale = scale) }
                        )
                    }
                }
            }

            // 6) 内容与交互开关
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                GlassSectionLabel("周课表排版风格（本周 / 七天组件）")
                Spacer(Modifier.height(6.dp))
                Text(
                    "保持原版清晰原生字体，可选紧凑堆叠或按大节对齐留白；「空余留白」把无课时段直接留空、跨节长课自动拉长，一眼看清何时有空。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassChip(
                        label = "紧凑卡片（原版）",
                        selected = draft.weekLayout == WeekWidgetLayout.COMPACT_LIST,
                        accent = Color(draft.accentColorArgb),
                        onClick = {
                            draft = draft.copy(weekLayout = WeekWidgetLayout.COMPACT_LIST)
                            if (allowKindSwitch &&
                                previewKind != CampusWidgetKind.WEEK_SCHEDULE &&
                                previewKind != CampusWidgetKind.WEEK7_SCHEDULE
                            ) {
                                onPreviewKindChange(CampusWidgetKind.WEEK_SCHEDULE)
                            }
                        }
                    )
                    GlassChip(
                        label = "空余留白 · 对齐",
                        selected = draft.weekLayout == WeekWidgetLayout.TIME_GRID,
                        accent = Color(draft.accentColorArgb),
                        onClick = {
                            draft = draft.copy(weekLayout = WeekWidgetLayout.TIME_GRID)
                            if (allowKindSwitch &&
                                previewKind != CampusWidgetKind.WEEK_SCHEDULE &&
                                previewKind != CampusWidgetKind.WEEK7_SCHEDULE
                            ) {
                                onPreviewKindChange(CampusWidgetKind.WEEK_SCHEDULE)
                            }
                        }
                    )
                }
                Spacer(Modifier.height(14.dp))
                GlassDivider()
                Spacer(Modifier.height(10.dp))
                GlassSectionLabel("显示内容与快捷交互")
                Spacer(Modifier.height(4.dp))
                StudioSwitchRow(
                    title = "显示上课地点",
                    subtitle = "关闭后隐藏 @教学楼，画面更极简",
                    checked = draft.showLocation,
                    onCheckedChange = { draft = draft.copy(showLocation = it) },
                    divider = true
                )
                StudioSwitchRow(
                    title = "今日课表隐藏已结束课程",
                    subtitle = "只看正在上和接下来要上的课",
                    checked = draft.hideFinishedToday,
                    onCheckedChange = { draft = draft.copy(hideFinishedToday = it) },
                    divider = true
                )
                StudioSwitchRow(
                    title = "显示右上角一键刷新图标",
                    subtitle = "点一下直接刷新桌面课表，无需打开 App",
                    checked = draft.showRefreshButton,
                    onCheckedChange = { draft = draft.copy(showRefreshButton = it) },
                    divider = false
                )
            }

            Spacer(Modifier.height(8.dp))
        }

        // ==================== 底部常驻应用按钮 ====================
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isSingleWidgetMode) {
                GlassButton(
                    text = if (hasOverrideForSingle) "恢复跟随全局" else "已跟随全局",
                    enabled = hasOverrideForSingle,
                    onClick = { onSecondaryAction(draft) },
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "应用到此组件",
                    primary = true,
                    icon = Icons.Outlined.Check,
                    onClick = { onSavePrimary(draft) },
                    modifier = Modifier.weight(1.25f)
                )
            } else {
                GlassButton(
                    text = "同步覆盖全部",
                    onClick = { onSecondaryAction(draft) },
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = "保存全局默认",
                    primary = true,
                    icon = Icons.Outlined.Check,
                    onClick = { onSavePrimary(draft) },
                    modifier = Modifier.weight(1.25f)
                )
            }
        }
    }

    // 自定义 HEX 弹窗
    if (showHexDialog) {
        val parsed = WidgetPaletteResolver.parseHexRgb(hexInput)
        AlertDialog(
            onDismissRequest = { showHexDialog = false },
            title = { Text("自定义底色（HEX）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(parsed ?: draft.bgColorArgb))
                                .border(1.dp, Color.Gray.copy(alpha = 0.4f), CircleShape)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (parsed != null) "输入有效，点击确定即可预览" else "请输入 6 位十六进制色值，如 #1A2438",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { if (it.length <= 7) hexInput = it },
                        singleLine = true,
                        label = { Text("#RRGGBB") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsed != null,
                    onClick = {
                        parsed?.let {
                            draft = draft.copy(presetId = "custom", bgColorArgb = it)
                            showHexDialog = false
                        }
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showHexDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun LivePreviewStage(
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
private fun PresetTile(
    name: String,
    tag: String,
    bgArgb: Int,
    accentArgb: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val dark = isSystemInDarkTheme()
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
private fun ColorDot(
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
private fun StudioSlider(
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
private fun StudioSwitchRow(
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
