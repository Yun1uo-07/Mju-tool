package com.mju.campus.data

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * 全 App 外观明暗模式：
 * - [SYSTEM]：跟随系统深浅色
 * - [LIGHT]：始终使用护眼浅色主题
 * - [DARK]：始终使用深色主题
 */
@Serializable
enum class AppThemeMode(val code: String, val label: String, val subtitle: String) {
    SYSTEM("system", "跟随系统", "自动匹配手机深浅色"),
    LIGHT("light", "始终浅色", "柔和护眼浅色界面"),
    DARK("dark", "始终深色", "低亮度夜间护眼模式");

    companion object {
        fun fromCode(code: String?): AppThemeMode =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

/**
 * 全 App 视觉外观与护眼配色配置（以 JSON 持久化到 DataStore）。
 *
 * 所有颜色字段均为不透明 `0xFFRRGGBB` ARGB 整数，确保跨 Compose / RemoteViews 零损互通。
 */
@Serializable
data class AppAppearanceConfig(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val presetId: String = AppThemePresets.DEFAULT_ID,
    val accentArgb: Int = AppThemePresets.mistBlue.defaultAccentArgb,
    /** 自定义背景主色（当 presetId == AppThemePresets.CUSTOM_ID 时用于生成全套柔和浅/深色阶） */
    val customBgArgb: Int = AppThemePresets.DEFAULT_CUSTOM_BG_ARGB,
    /** 背景与卡片内光斑浓度（0f = 纯净柔和底色无光斑，1f = 最强氛围光斑） */
    val blobIntensity: Float = AppThemePresets.mistBlue.defaultBlobIntensity,
    /** 玻璃卡片雾面不透明度（越高越稳重清晰、越不刺眼） */
    val cardOpacity: Float = AppThemePresets.mistBlue.defaultCardOpacity,
    /** 是否开启卡片与按钮上的斜向白色流光扫过效果（默认关闭，减少视觉晃眼） */
    val enableSheen: Boolean = AppThemePresets.mistBlue.defaultEnableSheen,
    /** 是否开启背景光斑缓慢呼吸漂移（blobIntensity 为 0 时自动静止） */
    val enableDrift: Boolean = true
) {
    fun normalized(): AppAppearanceConfig = copy(
        presetId = if (presetId == AppThemePresets.CUSTOM_ID) {
            AppThemePresets.CUSTOM_ID
        } else {
            AppThemePresets.resolve(presetId).id
        },
        accentArgb = accentArgb or (0xFF shl 24),
        customBgArgb = customBgArgb or (0xFF shl 24),
        blobIntensity = blobIntensity.coerceIn(0f, 1f),
        cardOpacity = cardOpacity.coerceIn(0.35f, 0.96f)
    )

    fun resolvePreset(): AppThemePreset =
        if (presetId == AppThemePresets.CUSTOM_ID) {
            AppThemePresets.buildCustomPreset(customBgArgb, accentArgb)
        } else {
            AppThemePresets.resolve(presetId)
        }

    fun resolveDarkTheme(systemDark: Boolean): Boolean = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    /** 将主色与光斑柔和度同步生成桌面小组件样式补丁（保留小组件自身的圆角、排版、自定义照片等设置）。 */
    fun toWidgetStylePatch(base: WidgetStyleConfig, isDark: Boolean): WidgetStyleConfig {
        val normalized = normalized()
        val preset = normalized.resolvePreset()
        val bgArgb = if (isDark) preset.darkCardTopArgb else preset.lightCardTopArgb
        val targetOpacity = normalized.cardOpacity.coerceIn(0.55f, 0.95f)
        val widgetThemeMode = when (themeMode) {
            AppThemeMode.SYSTEM -> WidgetThemeMode.FOLLOW_SYSTEM
            AppThemeMode.LIGHT, AppThemeMode.DARK -> WidgetThemeMode.CUSTOM
        }
        return base.copy(
            themeMode = widgetThemeMode,
            bgColorArgb = bgArgb,
            bgOpacity = ((targetOpacity * 100f).roundToInt() / 100f),
            accentColorArgb = normalized.accentArgb,
            ambientGlow = normalized.blobIntensity.coerceIn(0f, 0.85f),
            glassSheen = if (normalized.enableSheen) 0.72f else 0.18f,
            borderOpacity = if (isDark) 0.28f else 0.55f
        ).normalized()
    }
}

/** 强调色快捷色板条目。 */
data class AppAccentSwatch(
    val name: String,
    val argb: Int
)

/** 单个预设主题的完整浅色 / 深色语义色板（纯数据，无 Android UI 依赖）。 */
data class AppThemePreset(
    val id: String,
    val name: String,
    val tag: String,
    val description: String,
    val defaultAccentArgb: Int,
    val defaultBlobIntensity: Float,
    val defaultCardOpacity: Float,
    val defaultEnableSheen: Boolean,
    // 浅色语义色
    val lightBgStops: List<Int>,
    val lightBlobColors: List<Int>,
    val lightBackgroundArgb: Int,
    val lightSurfaceArgb: Int,
    val lightSurfaceVariantArgb: Int,
    val lightOnSurfaceArgb: Int,
    val lightOnSurfaceVariantArgb: Int,
    val lightOutlineArgb: Int,
    val lightOutlineVariantArgb: Int,
    val lightCardTopArgb: Int,
    val lightCardBottomArgb: Int,
    val lightNavBarTopArgb: Int,
    val lightNavBarBottomArgb: Int,
    val lightBorderAlpha: Float,
    // 深色语义色
    val darkBgStops: List<Int>,
    val darkBlobColors: List<Int>,
    val darkBackgroundArgb: Int,
    val darkSurfaceArgb: Int,
    val darkSurfaceVariantArgb: Int,
    val darkOnSurfaceArgb: Int,
    val darkOnSurfaceVariantArgb: Int,
    val darkOutlineArgb: Int,
    val darkOutlineVariantArgb: Int,
    val darkCardTopArgb: Int,
    val darkCardBottomArgb: Int,
    val darkNavBarTopArgb: Int,
    val darkNavBarBottomArgb: Int,
    val darkBorderAlpha: Float
) {
    /** 应用该预设时的默认配置（保留用户当前的明暗模式偏好）。 */
    fun toConfig(keepThemeMode: AppThemeMode = AppThemeMode.SYSTEM): AppAppearanceConfig =
        AppAppearanceConfig(
            themeMode = keepThemeMode,
            presetId = id,
            accentArgb = defaultAccentArgb,
            customBgArgb = lightBackgroundArgb,
            blobIntensity = defaultBlobIntensity,
            cardOpacity = defaultCardOpacity,
            enableSheen = defaultEnableSheen,
            enableDrift = true
        ).normalized()
}

object AppThemePresets {
    const val DEFAULT_ID = "mist_blue"
    const val CUSTOM_ID = "custom"
    const val DEFAULT_CUSTOM_BG_ARGB = 0xFFE8EEF5.toInt()

    val mistBlue = AppThemePreset(
        id = "mist_blue",
        name = "柔雾蓝",
        tag = "默认护眼",
        description = "低饱和淡蓝灰，久看不刺眼",
        defaultAccentArgb = 0xFF4E79A7.toInt(),
        defaultBlobIntensity = 0.28f,
        defaultCardOpacity = 0.80f,
        defaultEnableSheen = false,
        lightBgStops = listOf(0xFFECEFF4.toInt(), 0xFFE6EDF3.toInt(), 0xFFEFF2F6.toInt()),
        lightBlobColors = listOf(0xFF9CB8D4.toInt(), 0xFFB3BED6.toInt(), 0xFFA2BDD8.toInt(), 0xFFC8C2D4.toInt()),
        lightBackgroundArgb = 0xFFECEFF4.toInt(),
        lightSurfaceArgb = 0xFFF7F9FC.toInt(),
        lightSurfaceVariantArgb = 0xFFE3E9F0.toInt(),
        lightOnSurfaceArgb = 0xFF1F2733.toInt(),
        lightOnSurfaceVariantArgb = 0xFF5A6575.toInt(),
        lightOutlineArgb = 0xFFBCC6D3.toInt(),
        lightOutlineVariantArgb = 0xFFD9E1EA.toInt(),
        lightCardTopArgb = 0xFFF8FAFC.toInt(),
        lightCardBottomArgb = 0xFFEEF3F8.toInt(),
        lightNavBarTopArgb = 0xFFF4F7FA.toInt(),
        lightNavBarBottomArgb = 0xFFE9EFF5.toInt(),
        lightBorderAlpha = 0.56f,
        darkBgStops = listOf(0xFF0A0F17.toInt(), 0xFF0F1622.toInt(), 0xFF111824.toInt()),
        darkBlobColors = listOf(0xFF3E6385.toInt(), 0xFF485075.toInt(), 0xFF345678.toInt(), 0xFF524B68.toInt()),
        darkBackgroundArgb = 0xFF0B1018.toInt(),
        darkSurfaceArgb = 0xFF151C27.toInt(),
        darkSurfaceVariantArgb = 0xFF1F2836.toInt(),
        darkOnSurfaceArgb = 0xFFECEFF4.toInt(),
        darkOnSurfaceVariantArgb = 0xFF9FAABB.toInt(),
        darkOutlineArgb = 0xFF394456.toInt(),
        darkOutlineVariantArgb = 0xFF252E3C.toInt(),
        darkCardTopArgb = 0xFF202836.toInt(),
        darkCardBottomArgb = 0xFF151B25.toInt(),
        darkNavBarTopArgb = 0xFF1B2230.toInt(),
        darkNavBarBottomArgb = 0xFF121721.toInt(),
        darkBorderAlpha = 0.18f
    )

    val warmPaper = AppThemePreset(
        id = "warm_paper",
        name = "暖纸护眼",
        tag = "少蓝光",
        description = "温润米白纸感，适合长时间看课表",
        defaultAccentArgb = 0xFF8C5E3C.toInt(),
        defaultBlobIntensity = 0.22f,
        defaultCardOpacity = 0.84f,
        defaultEnableSheen = false,
        lightBgStops = listOf(0xFFF5F0E6.toInt(), 0xFFEFE8DA.toInt(), 0xFFF3ECE1.toInt()),
        lightBlobColors = listOf(0xFFDCC7A7.toInt(), 0xFFD2C1AE.toInt(), 0xFFC8CBB3.toInt(), 0xFFD9C0AF.toInt()),
        lightBackgroundArgb = 0xFFF4EEE3.toInt(),
        lightSurfaceArgb = 0xFFFAF6EE.toInt(),
        lightSurfaceVariantArgb = 0xFFEAE2D4.toInt(),
        lightOnSurfaceArgb = 0xFF2D251E.toInt(),
        lightOnSurfaceVariantArgb = 0xFF6B5E52.toInt(),
        lightOutlineArgb = 0xFFCCC0B0.toInt(),
        lightOutlineVariantArgb = 0xFFE3DACB.toInt(),
        lightCardTopArgb = 0xFFFBF8F2.toInt(),
        lightCardBottomArgb = 0xFFF3ECE0.toInt(),
        lightNavBarTopArgb = 0xFFF8F3EA.toInt(),
        lightNavBarBottomArgb = 0xFFEEE6D8.toInt(),
        lightBorderAlpha = 0.52f,
        darkBgStops = listOf(0xFF120F0C.toInt(), 0xFF1A1511.toInt(), 0xFF16120F.toInt()),
        darkBlobColors = listOf(0xFF6B5138.toInt(), 0xFF5D4C3E.toInt(), 0xFF4F5440.toInt(), 0xFF66473B.toInt()),
        darkBackgroundArgb = 0xFF13100D.toInt(),
        darkSurfaceArgb = 0xFF1D1814.toInt(),
        darkSurfaceVariantArgb = 0xFF29221C.toInt(),
        darkOnSurfaceArgb = 0xFFF3ECE2.toInt(),
        darkOnSurfaceVariantArgb = 0xFFB0A396.toInt(),
        darkOutlineArgb = 0xFF4C4036.toInt(),
        darkOutlineVariantArgb = 0xFF332B24.toInt(),
        darkCardTopArgb = 0xFF27211C.toInt(),
        darkCardBottomArgb = 0xFF1B1612.toInt(),
        darkNavBarTopArgb = 0xFF221C17.toInt(),
        darkNavBarBottomArgb = 0xFF171310.toInt(),
        darkBorderAlpha = 0.16f
    )

    val morandiLavender = AppThemePreset(
        id = "morandi_lavender",
        name = "莫兰迪灰紫",
        tag = "温柔低饱和",
        description = "克制淡紫灰调，柔和不发飘",
        defaultAccentArgb = 0xFF7A6A9B.toInt(),
        defaultBlobIntensity = 0.26f,
        defaultCardOpacity = 0.80f,
        defaultEnableSheen = false,
        lightBgStops = listOf(0xFFF0EDF3.toInt(), 0xFFEAE5F0.toInt(), 0xFFF1EDF2.toInt()),
        lightBlobColors = listOf(0xFFC3B7D6.toInt(), 0xFFD4BDD0.toInt(), 0xFFAEBBD1.toInt(), 0xFFCDBDC8.toInt()),
        lightBackgroundArgb = 0xFFEFECF2.toInt(),
        lightSurfaceArgb = 0xFFF8F6FA.toInt(),
        lightSurfaceVariantArgb = 0xFFE7E1ED.toInt(),
        lightOnSurfaceArgb = 0xFF26222E.toInt(),
        lightOnSurfaceVariantArgb = 0xFF665F73.toInt(),
        lightOutlineArgb = 0xFFC7BFD1.toInt(),
        lightOutlineVariantArgb = 0xFFDFD9E6.toInt(),
        lightCardTopArgb = 0xFFF9F7FB.toInt(),
        lightCardBottomArgb = 0xFFF0ECF4.toInt(),
        lightNavBarTopArgb = 0xFFF6F3F9.toInt(),
        lightNavBarBottomArgb = 0xFFECE7F2.toInt(),
        lightBorderAlpha = 0.56f,
        darkBgStops = listOf(0xFF0E0B14.toInt(), 0xFF15111E.toInt(), 0xFF14101B.toInt()),
        darkBlobColors = listOf(0xFF564770.toInt(), 0xFF684A63.toInt(), 0xFF3E4E6E.toInt(), 0xFF5E4758.toInt()),
        darkBackgroundArgb = 0xFF0F0C15.toInt(),
        darkSurfaceArgb = 0xFF191522.toInt(),
        darkSurfaceVariantArgb = 0xFF241E30.toInt(),
        darkOnSurfaceArgb = 0xFFF0ECF5.toInt(),
        darkOnSurfaceVariantArgb = 0xFFA8A0B8.toInt(),
        darkOutlineArgb = 0xFF453C57.toInt(),
        darkOutlineVariantArgb = 0xFF2D273B.toInt(),
        darkCardTopArgb = 0xFF231E2E.toInt(),
        darkCardBottomArgb = 0xFF17131F.toInt(),
        darkNavBarTopArgb = 0xFF1E1928.toInt(),
        darkNavBarBottomArgb = 0xFF14101B.toInt(),
        darkBorderAlpha = 0.18f
    )

    val sageGreen = AppThemePreset(
        id = "sage_green",
        name = "森屿青绿",
        tag = "清爽舒缓",
        description = "淡鼠尾草绿雾，视觉放松舒压",
        defaultAccentArgb = 0xFF4D7C6F.toInt(),
        defaultBlobIntensity = 0.26f,
        defaultCardOpacity = 0.80f,
        defaultEnableSheen = false,
        lightBgStops = listOf(0xFFECF1ED.toInt(), 0xFFE4ECE7.toInt(), 0xFFEDF2EF.toInt()),
        lightBlobColors = listOf(0xFFA7C7B9.toInt(), 0xFFB8C9BD.toInt(), 0xFF9EC1C7.toInt(), 0xFFC5CCB6.toInt()),
        lightBackgroundArgb = 0xFFECF0ED.toInt(),
        lightSurfaceArgb = 0xFFF6FAF7.toInt(),
        lightSurfaceVariantArgb = 0xFFE0E9E3.toInt(),
        lightOnSurfaceArgb = 0xFF1E2924.toInt(),
        lightOnSurfaceVariantArgb = 0xFF566860.toInt(),
        lightOutlineArgb = 0xFFB8C8BF.toInt(),
        lightOutlineVariantArgb = 0xFFD6E2DB.toInt(),
        lightCardTopArgb = 0xFFF7FBF8.toInt(),
        lightCardBottomArgb = 0xFFECF3EE.toInt(),
        lightNavBarTopArgb = 0xFFF2F7F4.toInt(),
        lightNavBarBottomArgb = 0xFFE7EFEA.toInt(),
        lightBorderAlpha = 0.56f,
        darkBgStops = listOf(0xFF09110E.toInt(), 0xFF0F1915.toInt(), 0xFF0E1715.toInt()),
        darkBlobColors = listOf(0xFF345E50.toInt(), 0xFF3D594B.toInt(), 0xFF2D555E.toInt(), 0xFF4A593F.toInt()),
        darkBackgroundArgb = 0xFF0A110E.toInt(),
        darkSurfaceArgb = 0xFF141E1A.toInt(),
        darkSurfaceVariantArgb = 0xFF1D2A25.toInt(),
        darkOnSurfaceArgb = 0xFFECF2EE.toInt(),
        darkOnSurfaceVariantArgb = 0xFF9BAFA5.toInt(),
        darkOutlineArgb = 0xFF364B42.toInt(),
        darkOutlineVariantArgb = 0xFF23322C.toInt(),
        darkCardTopArgb = 0xFF1E2A25.toInt(),
        darkCardBottomArgb = 0xFF141C19.toInt(),
        darkNavBarTopArgb = 0xFF19241F.toInt(),
        darkNavBarBottomArgb = 0xFF101815.toInt(),
        darkBorderAlpha = 0.18f
    )

    val classicAurora = AppThemePreset(
        id = "classic_aurora",
        name = "原版极光",
        tag = "炫彩玻璃",
        description = "经典 iOS 26 极光光斑与流光质感",
        defaultAccentArgb = 0xFF0A84FF.toInt(),
        defaultBlobIntensity = 0.85f,
        defaultCardOpacity = 0.50f,
        defaultEnableSheen = true,
        lightBgStops = listOf(0xFFE6F0FF.toInt(), 0xFFF1ECFF.toInt(), 0xFFFFEFF4.toInt()),
        lightBlobColors = listOf(0xFF64D2FF.toInt(), 0xFFBF5AF2.toInt(), 0xFF0A84FF.toInt(), 0xFFFF375F.toInt()),
        lightBackgroundArgb = 0xFFF2F5FB.toInt(),
        lightSurfaceArgb = 0xFFFDFDFF.toInt(),
        lightSurfaceVariantArgb = 0xFFE9EEF8.toInt(),
        lightOnSurfaceArgb = 0xFF16181D.toInt(),
        lightOnSurfaceVariantArgb = 0xFF60646C.toInt(),
        lightOutlineArgb = 0xFFB8C1D1.toInt(),
        lightOutlineVariantArgb = 0xFFDDE3EE.toInt(),
        lightCardTopArgb = 0xFFFFFFFF.toInt(),
        lightCardBottomArgb = 0xFFFFFFFF.toInt(),
        lightNavBarTopArgb = 0xFFFFFFFF.toInt(),
        lightNavBarBottomArgb = 0xFFFFFFFF.toInt(),
        lightBorderAlpha = 0.70f,
        darkBgStops = listOf(0xFF04060B.toInt(), 0xFF0A0E1A.toInt(), 0xFF120D18.toInt()),
        darkBlobColors = listOf(0xFF64D2FF.toInt(), 0xFFBF5AF2.toInt(), 0xFF0A84FF.toInt(), 0xFFFF375F.toInt()),
        darkBackgroundArgb = 0xFF070A11.toInt(),
        darkSurfaceArgb = 0xFF141821.toInt(),
        darkSurfaceVariantArgb = 0xFF1E2430.toInt(),
        darkOnSurfaceArgb = 0xFFF2F3F7.toInt(),
        darkOnSurfaceVariantArgb = 0xFFA7ADBA.toInt(),
        darkOutlineArgb = 0xFF3E4654.toInt(),
        darkOutlineVariantArgb = 0xFF262D39.toInt(),
        darkCardTopArgb = 0xFF232733.toInt(),
        darkCardBottomArgb = 0xFF12151E.toInt(),
        darkNavBarTopArgb = 0xFF1A1F2E.toInt(),
        darkNavBarBottomArgb = 0xFF10131D.toInt(),
        darkBorderAlpha = 0.24f
    )

    /**
     * 自定义主题占位预设（固定排在预设列表最前面；实际色板由 [buildCustomPreset] 根据
     * 用户的 `customBgArgb` 与 `accentArgb` 动态派生）。
     */
    val custom: AppThemePreset = buildCustomPreset(
        bgArgb = DEFAULT_CUSTOM_BG_ARGB,
        accentArgb = 0xFF4E79A7.toInt()
    )

    /**
     * 根据任意自定义背景主色与强调色，自动派生一套协调且保证文字高对比度的浅色/深色双色板。
     */
    fun buildCustomPreset(
        bgArgb: Int,
        accentArgb: Int = 0xFF4E79A7.toInt()
    ): AppThemePreset {
        val opaqueBg = bgArgb or (0xFF shl 24)
        val opaqueAccent = accentArgb or (0xFF shl 24)
        val hsl = AppColorMath.rgbToHsl(opaqueBg)
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]

        // 浅色背景维持柔和区间，避免不小心拖出纯荧光背景导致文字看不清
        val lightS = s.coerceIn(0f, 0.55f)
        val lightL = l.coerceIn(0.80f, 0.97f)
        val lightBase = AppColorMath.hslToRgb(h, lightS, lightL)
        val lightStop1 = AppColorMath.hslToRgb(h, (lightS * 0.92f).coerceAtMost(0.50f), (lightL + 0.015f).coerceAtMost(0.98f))
        val lightStop2 = AppColorMath.hslToRgb((h + 10f) % 360f, (lightS * 1.05f).coerceAtMost(0.58f), (lightL - 0.025f).coerceAtLeast(0.76f))
        val lightStop3 = AppColorMath.hslToRgb((h + 350f) % 360f, (lightS * 0.85f).coerceAtMost(0.48f), (lightL + 0.020f).coerceAtMost(0.98f))

        val blobS = (lightS + 0.14f).coerceIn(0.14f, 0.50f)
        val lightBlobs = listOf(
            AppColorMath.hslToRgb((h + 8f) % 360f, blobS, 0.74f),
            AppColorMath.hslToRgb((h + 34f) % 360f, (blobS * 0.90f), 0.76f),
            AppColorMath.hslToRgb((h + 332f) % 360f, (blobS * 0.88f), 0.75f),
            AppColorMath.hslToRgb((h + 22f) % 360f, (blobS * 0.75f), 0.78f)
        )

        val lightSurface = AppColorMath.hslToRgb(h, (lightS * 0.50f).coerceAtMost(0.24f), 0.975f)
        val lightSurfaceVar = AppColorMath.hslToRgb(h, (lightS * 0.85f).coerceAtMost(0.38f), (lightL - 0.045f).coerceAtLeast(0.76f))
        val lightCardTop = AppColorMath.hslToRgb(h, (lightS * 0.40f).coerceAtMost(0.18f), 0.985f)
        val lightCardBot = AppColorMath.hslToRgb(h, (lightS * 0.65f).coerceAtMost(0.28f), (lightL + 0.01f).coerceIn(0.91f, 0.96f))
        val lightNavTop = AppColorMath.hslToRgb(h, (lightS * 0.45f).coerceAtMost(0.22f), 0.965f)
        val lightNavBot = AppColorMath.hslToRgb(h, (lightS * 0.60f).coerceAtMost(0.28f), (lightL - 0.01f).coerceIn(0.89f, 0.94f))
        val lightOnSurface = AppColorMath.hslToRgb(h, (lightS * 0.45f).coerceAtMost(0.22f), 0.16f)
        val lightOnSurfaceVar = AppColorMath.hslToRgb(h, (lightS * 0.35f).coerceAtMost(0.18f), 0.40f)
        val lightOutline = AppColorMath.hslToRgb(h, (lightS * 0.40f).coerceAtMost(0.20f), 0.76f)
        val lightOutlineVar = AppColorMath.hslToRgb(h, (lightS * 0.40f).coerceAtMost(0.20f), 0.86f)

        // 深色模式下从同一色相自动派生沉稳低亮暗色系
        val darkS = (s * 0.55f).coerceIn(0.06f, 0.28f)
        val darkBg = AppColorMath.hslToRgb(h, darkS, 0.075f)
        val darkStops = listOf(
            AppColorMath.hslToRgb(h, darkS, 0.065f),
            AppColorMath.hslToRgb((h + 10f) % 360f, (darkS * 1.1f).coerceAtMost(0.32f), 0.095f),
            AppColorMath.hslToRgb((h + 348f) % 360f, darkS, 0.085f)
        )
        val darkBlobS = (darkS + 0.16f).coerceIn(0.18f, 0.40f)
        val darkBlobs = listOf(
            AppColorMath.hslToRgb((h + 8f) % 360f, darkBlobS, 0.34f),
            AppColorMath.hslToRgb((h + 36f) % 360f, (darkBlobS * 0.90f), 0.32f),
            AppColorMath.hslToRgb((h + 332f) % 360f, (darkBlobS * 0.90f), 0.30f),
            AppColorMath.hslToRgb((h + 22f) % 360f, (darkBlobS * 0.80f), 0.32f)
        )

        val darkSurface = AppColorMath.hslToRgb(h, darkS, 0.12f)
        val darkSurfaceVar = AppColorMath.hslToRgb(h, darkS, 0.17f)
        val darkCardTop = AppColorMath.hslToRgb(h, darkS, 0.165f)
        val darkCardBot = AppColorMath.hslToRgb(h, darkS, 0.115f)
        val darkNavTop = AppColorMath.hslToRgb(h, darkS, 0.145f)
        val darkNavBot = AppColorMath.hslToRgb(h, darkS, 0.10f)
        val darkOnSurface = AppColorMath.hslToRgb(h, (darkS * 0.45f), 0.93f)
        val darkOnSurfaceVar = AppColorMath.hslToRgb(h, (darkS * 0.45f), 0.67f)
        val darkOutline = AppColorMath.hslToRgb(h, darkS, 0.28f)
        val darkOutlineVar = AppColorMath.hslToRgb(h, darkS, 0.19f)

        return AppThemePreset(
            id = CUSTOM_ID,
            name = "自定义",
            tag = "自由调色",
            description = "自选背景色与强调色，自动匹配明暗文字对比度",
            defaultAccentArgb = opaqueAccent,
            defaultBlobIntensity = 0.26f,
            defaultCardOpacity = 0.80f,
            defaultEnableSheen = false,
            lightBgStops = listOf(lightStop1, lightStop2, lightStop3),
            lightBlobColors = lightBlobs,
            lightBackgroundArgb = lightBase,
            lightSurfaceArgb = lightSurface,
            lightSurfaceVariantArgb = lightSurfaceVar,
            lightOnSurfaceArgb = lightOnSurface,
            lightOnSurfaceVariantArgb = lightOnSurfaceVar,
            lightOutlineArgb = lightOutline,
            lightOutlineVariantArgb = lightOutlineVar,
            lightCardTopArgb = lightCardTop,
            lightCardBottomArgb = lightCardBot,
            lightNavBarTopArgb = lightNavTop,
            lightNavBarBottomArgb = lightNavBot,
            lightBorderAlpha = 0.56f,
            darkBgStops = darkStops,
            darkBlobColors = darkBlobs,
            darkBackgroundArgb = darkBg,
            darkSurfaceArgb = darkSurface,
            darkSurfaceVariantArgb = darkSurfaceVar,
            darkOnSurfaceArgb = darkOnSurface,
            darkOnSurfaceVariantArgb = darkOnSurfaceVar,
            darkOutlineArgb = darkOutline,
            darkOutlineVariantArgb = darkOutlineVar,
            darkCardTopArgb = darkCardTop,
            darkCardBottomArgb = darkCardBot,
            darkNavBarTopArgb = darkNavTop,
            darkNavBarBottomArgb = darkNavBot,
            darkBorderAlpha = 0.18f
        )
    }

    val all: List<AppThemePreset> = listOf(
        custom,
        mistBlue,
        warmPaper,
        morandiLavender,
        sageGreen,
        classicAurora
    )

    val accentSwatches: List<AppAccentSwatch> = listOf(
        AppAccentSwatch("雾蓝", 0xFF4E79A7.toInt()),
        AppAccentSwatch("暖棕", 0xFF8C5E3C.toInt()),
        AppAccentSwatch("灰紫", 0xFF7A6A9B.toInt()),
        AppAccentSwatch("青绿", 0xFF4D7C6F.toInt()),
        AppAccentSwatch("暮玫", 0xFF9E6375.toInt()),
        AppAccentSwatch("靛灰", 0xFF5B6B8C.toInt()),
        AppAccentSwatch("极光蓝", 0xFF0A84FF.toInt()),
        AppAccentSwatch("极光紫", 0xFFBF5AF2.toInt())
    )

    fun resolve(presetId: String?): AppThemePreset =
        all.firstOrNull { it.id == presetId } ?: mistBlue
}

/** 纯 Kotlin 颜色换算工具（RGB ↔ HSL 与 Hex 解析），零 Android 依赖便于单测。 */
object AppColorMath {

    fun rgbToHsl(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val l = (max + min) / 2f
        if (delta < 1e-5f) return floatArrayOf(0f, 0f, l)

        val s = if (l > 0.5f) delta / (2f - max - min) else delta / (max + min)
        val rawH = when (max) {
            r -> ((g - b) / delta + if (g < b) 6f else 0f)
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        return floatArrayOf(((rawH * 60f) % 360f + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    fun hslToRgb(h: Float, s: Float, l: Float): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val lum = l.coerceIn(0f, 1f)
        if (sat < 1e-5f) {
            val v = (lum * 255f).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val q = if (lum < 0.5f) lum * (1f + sat) else lum + sat - lum * sat
        val p = 2f * lum - q
        val hk = hue / 360f
        val r = (hueToChannel(p, q, hk + 1f / 3f) * 255f).roundToInt().coerceIn(0, 255)
        val g = (hueToChannel(p, q, hk) * 255f).roundToInt().coerceIn(0, 255)
        val b = (hueToChannel(p, q, hk - 1f / 3f) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun hueToChannel(p: Float, q: Float, rawT: Float): Float {
        var t = rawT
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    fun formatHex(argb: Int): String =
        String.format(java.util.Locale.US, "#%06X", argb and 0xFFFFFF)

    /** 解析 `#RRGGBB` 或 `RRGGBB`，无效输入返回 `null`。 */
    fun parseHex(input: String): Int? {
        val clean = input.trim().removePrefix("#")
        if (clean.length != 6) return null
        val rgb = clean.toIntOrNull(16) ?: return null
        return (0xFF shl 24) or rgb
    }
}
