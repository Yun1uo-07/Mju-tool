package com.mju.campus.data

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * 小组件底色模式：
 * - [CUSTOM]：始终使用用户选定的玻璃底色（搭配自定义透明度与光斑）
 * - [FOLLOW_SYSTEM]：跟随系统深浅色自动切换浅色液态玻璃 / 深空暗色玻璃
 */
@Serializable
enum class WidgetThemeMode {
    CUSTOM,
    FOLLOW_SYSTEM
}

/**
 * 小组件文字深浅模式：
 * - [AUTO]：按有效底色亮度（或图片亮度）自动决定深色/浅色文字
 * - [DARK]：强制深色文字（适合全透明叠在浅色壁纸上）
 * - [LIGHT]：强制浅色文字（适合全透明叠在深色壁纸上）
 */
@Serializable
enum class WidgetTextTone {
    AUTO,
    DARK,
    LIGHT
}

/**
 * 本周/七天课表小组件排版风格：
 * - [COMPACT_LIST]：原版紧凑卡片流（按天紧凑堆叠课程卡片）
 * - [TIME_GRID]：原生清晰文字的「空余留白 · 时间对齐」版（按 4/5 大节对齐，无课时段纯透明留白，长课自动跨槽拉长）
 */
@Serializable
enum class WeekWidgetLayout {
    COMPACT_LIST,
    TIME_GRID
}

/**
 * 桌面小组件液态玻璃装扮配置。
 *
 * 所有颜色字段统一保存不透明 RGB（高 8 位 `0xFF`），具体透明度由独立比例控制，
 * 方便滑块连续调节且与 Android `Color` / Compose `Color` 双向无损互通。
 */
@Serializable
data class WidgetStyleConfig(
    val presetId: String = "liquid_light",
    val themeMode: WidgetThemeMode = WidgetThemeMode.CUSTOM,
    val bgColorArgb: Int = 0xFFFFFFFF.toInt(),
    val bgOpacity: Float = 0.88f,
    val cornerRadiusDp: Int = 26,
    val glassSheen: Float = 0.72f,
    val ambientGlow: Float = 0.48f,
    val borderOpacity: Float = 0.60f,
    val accentColorArgb: Int = 0xFF0A84FF.toInt(),
    val textTone: WidgetTextTone = WidgetTextTone.AUTO,
    val textScale: Float = 1.0f,
    val itemSurfaceOpacity: Float = 0.55f,
    val showLocation: Boolean = true,
    val hideFinishedToday: Boolean = false,
    val showRefreshButton: Boolean = true,
    val weekLayout: WeekWidgetLayout = WeekWidgetLayout.COMPACT_LIST,
    val customPhotoPath: String = "",
    val photoBlurRadius: Int = 14,
    val photoScrimOpacity: Float = 0.28f
) {
    fun normalized(): WidgetStyleConfig = copy(
        bgColorArgb = bgColorArgb or (0xFF shl 24),
        bgOpacity = bgOpacity.coerceIn(0f, 1f),
        cornerRadiusDp = cornerRadiusDp.coerceIn(8, 34),
        glassSheen = glassSheen.coerceIn(0f, 1f),
        ambientGlow = ambientGlow.coerceIn(0f, 1f),
        borderOpacity = borderOpacity.coerceIn(0f, 1f),
        accentColorArgb = accentColorArgb or (0xFF shl 24),
        textScale = textScale.coerceIn(0.85f, 1.20f),
        itemSurfaceOpacity = itemSurfaceOpacity.coerceIn(0f, 1f),
        photoBlurRadius = photoBlurRadius.coerceIn(0, 25),
        photoScrimOpacity = photoScrimOpacity.coerceIn(0f, 0.80f)
    )
}

/**
 * 全局默认样式 + 单组件独立覆盖（key 为 `appWidgetId`）。
 */
@Serializable
data class WidgetStyleStore(
    val global: WidgetStyleConfig = WidgetStyleConfig(),
    val overrides: Map<Int, WidgetStyleConfig> = emptyMap()
) {
    fun resolve(widgetId: Int): WidgetStyleConfig =
        (overrides[widgetId] ?: global).normalized()

    fun hasOverride(widgetId: Int): Boolean = overrides.containsKey(widgetId)
}

data class WidgetStylePreset(
    val id: String,
    val name: String,
    val tag: String,
    val config: WidgetStyleConfig
)

data class WidgetColorSwatch(
    val name: String,
    val argb: Int
)

object WidgetStylePresets {

    val all: List<WidgetStylePreset> = listOf(
        WidgetStylePreset(
            id = "liquid_light",
            name = "液态极光",
            tag = "App 同款",
            config = WidgetStyleConfig(
                presetId = "liquid_light",
                themeMode = WidgetThemeMode.CUSTOM,
                bgColorArgb = 0xFFF7FAFF.toInt(),
                bgOpacity = 0.84f,
                cornerRadiusDp = 26,
                glassSheen = 0.78f,
                ambientGlow = 0.56f,
                borderOpacity = 0.75f,
                accentColorArgb = 0xFF0A84FF.toInt(),
                textTone = WidgetTextTone.AUTO,
                itemSurfaceOpacity = 0.58f
            )
        ),
        WidgetStylePreset(
            id = "obsidian_dark",
            name = "深空曜石",
            tag = "暗色桌搭",
            config = WidgetStyleConfig(
                presetId = "obsidian_dark",
                themeMode = WidgetThemeMode.CUSTOM,
                bgColorArgb = 0xFF131722.toInt(),
                bgOpacity = 0.78f,
                cornerRadiusDp = 26,
                glassSheen = 0.62f,
                ambientGlow = 0.52f,
                borderOpacity = 0.42f,
                accentColorArgb = 0xFF64D2FF.toInt(),
                textTone = WidgetTextTone.LIGHT,
                itemSurfaceOpacity = 0.52f
            )
        ),
        WidgetStylePreset(
            id = "crystal_clear",
            name = "冰透无界",
            tag = "极简全透",
            config = WidgetStyleConfig(
                presetId = "crystal_clear",
                themeMode = WidgetThemeMode.CUSTOM,
                bgColorArgb = 0xFFFFFFFF.toInt(),
                bgOpacity = 0.16f,
                cornerRadiusDp = 26,
                glassSheen = 0.45f,
                ambientGlow = 0.22f,
                borderOpacity = 0.68f,
                accentColorArgb = 0xFF64D2FF.toInt(),
                textTone = WidgetTextTone.LIGHT,
                itemSurfaceOpacity = 0.26f
            )
        ),
        WidgetStylePreset(
            id = "follow_system",
            name = "跟随系统",
            tag = "日夜自动",
            config = WidgetStyleConfig(
                presetId = "follow_system",
                themeMode = WidgetThemeMode.FOLLOW_SYSTEM,
                bgColorArgb = 0xFFF7FAFF.toInt(),
                bgOpacity = 0.82f,
                cornerRadiusDp = 26,
                glassSheen = 0.72f,
                ambientGlow = 0.48f,
                borderOpacity = 0.62f,
                accentColorArgb = 0xFF0A84FF.toInt(),
                textTone = WidgetTextTone.AUTO,
                itemSurfaceOpacity = 0.55f
            )
        ),
        WidgetStylePreset(
            id = "glacier_blue",
            name = "冰川蓝雾",
            tag = "通透冷感",
            config = WidgetStyleConfig(
                presetId = "glacier_blue",
                themeMode = WidgetThemeMode.CUSTOM,
                bgColorArgb = 0xFFD9EEFF.toInt(),
                bgOpacity = 0.74f,
                cornerRadiusDp = 26,
                glassSheen = 0.82f,
                ambientGlow = 0.62f,
                borderOpacity = 0.78f,
                accentColorArgb = 0xFF0A84FF.toInt(),
                textTone = WidgetTextTone.DARK,
                itemSurfaceOpacity = 0.50f
            )
        ),
        WidgetStylePreset(
            id = "lavender_dream",
            name = "星云薰衣草",
            tag = "柔紫光晕",
            config = WidgetStyleConfig(
                presetId = "lavender_dream",
                themeMode = WidgetThemeMode.CUSTOM,
                bgColorArgb = 0xFFECE2FF.toInt(),
                bgOpacity = 0.76f,
                cornerRadiusDp = 26,
                glassSheen = 0.76f,
                ambientGlow = 0.68f,
                borderOpacity = 0.74f,
                accentColorArgb = 0xFF5E5CE6.toInt(),
                textTone = WidgetTextTone.DARK,
                itemSurfaceOpacity = 0.50f
            )
        ),
        WidgetStylePreset(
            id = "sakura_mist",
            name = "樱花柔雾",
            tag = "暖粉微光",
            config = WidgetStyleConfig(
                presetId = "sakura_mist",
                themeMode = WidgetThemeMode.CUSTOM,
                bgColorArgb = 0xFFFFE7F0.toInt(),
                bgOpacity = 0.78f,
                cornerRadiusDp = 26,
                glassSheen = 0.74f,
                ambientGlow = 0.60f,
                borderOpacity = 0.74f,
                accentColorArgb = 0xFFFF375F.toInt(),
                textTone = WidgetTextTone.DARK,
                itemSurfaceOpacity = 0.50f
            )
        )
    )

    val bgSwatches: List<WidgetColorSwatch> = listOf(
        WidgetColorSwatch("极光白", 0xFFF7FAFF.toInt()),
        WidgetColorSwatch("曜石黑", 0xFF131722.toInt()),
        WidgetColorSwatch("深海蓝", 0xFF0E1D36.toInt()),
        WidgetColorSwatch("冰川蓝", 0xFFD9EEFF.toInt()),
        WidgetColorSwatch("薰衣草", 0xFFECE2FF.toInt()),
        WidgetColorSwatch("樱花粉", 0xFFFFE7F0.toInt()),
        WidgetColorSwatch("薄荷青", 0xFFDDF8EC.toInt()),
        WidgetColorSwatch("暖奶杏", 0xFFFFF3E0.toInt()),
        WidgetColorSwatch("雾感灰", 0xFF2B303C.toInt())
    )

    val accentSwatches: List<WidgetColorSwatch> = listOf(
        WidgetColorSwatch("海蓝", 0xFF0A84FF.toInt()),
        WidgetColorSwatch("靛蓝", 0xFF5E5CE6.toInt()),
        WidgetColorSwatch("星紫", 0xFFBF5AF2.toInt()),
        WidgetColorSwatch("玫粉", 0xFFFF375F.toInt()),
        WidgetColorSwatch("薄荷", 0xFF30D158.toInt()),
        WidgetColorSwatch("冰青", 0xFF64D2FF.toInt()),
        WidgetColorSwatch("暖橙", 0xFFFF9F0A.toInt()),
        WidgetColorSwatch("珊瑚", 0xFFFF453A.toInt())
    )
}

/**
 * 解析后的小组件运行时调色板（纯数值，便于 JVM 单测与 RemoteViews / Compose 共用）。
 */
data class ResolvedWidgetPalette(
    val effectiveBgRgb: Int,
    val isDarkSurface: Boolean,
    val primaryText: Int,
    val secondaryText: Int,
    val mutedText: Int,
    val accentText: Int,
    val ongoingText: Int,
    val countdownText: Int,
    val pillBgArgb: Int,
    val itemBgArgb: Int,
    val itemActiveBgArgb: Int,
    val todayColBgArgb: Int,
    val borderTopArgb: Int,
    val borderMidArgb: Int,
    val borderBottomArgb: Int
)

object WidgetPaletteResolver {

    private const val FOLLOW_LIGHT_BG = 0xFFF7FAFF.toInt()
    private const val FOLLOW_DARK_BG = 0xFF141824.toInt()

    fun resolve(
        rawStyle: WidgetStyleConfig,
        isSystemNight: Boolean,
        photoLuminance: Float? = null
    ): ResolvedWidgetPalette {
        val style = rawStyle.normalized()
        val effectiveBgRgb = when (style.themeMode) {
            WidgetThemeMode.FOLLOW_SYSTEM -> if (isSystemNight) FOLLOW_DARK_BG else FOLLOW_LIGHT_BG
            WidgetThemeMode.CUSTOM -> style.bgColorArgb
        }

        val bgLum = perceivedLuminance(effectiveBgRgb)
        val isDarkSurface = when (style.textTone) {
            WidgetTextTone.LIGHT -> true
            WidgetTextTone.DARK -> false
            WidgetTextTone.AUTO -> {
                if (style.themeMode == WidgetThemeMode.FOLLOW_SYSTEM) {
                    isSystemNight
                } else if (photoLuminance != null) {
                    val blended = photoLuminance * (1f - style.photoScrimOpacity) +
                        bgLum * style.photoScrimOpacity
                    blended < 0.54f
                } else if (style.bgOpacity < 0.25f) {
                    isSystemNight
                } else {
                    bgLum < 0.52f
                }
            }
        }

        val accent = style.accentColorArgb
        val accentText = if (isDarkSurface) {
            // 深色玻璃上把强调色往白提亮，避免深蓝/深紫糊成一团
            blendRgb(accent, 0xFFFFFFFF.toInt(), 0.28f)
        } else {
            // 浅色玻璃上若用户选了很浅的冰青，稍微压暗保证可读性
            if (perceivedLuminance(accent) > 0.72f) {
                blendRgb(accent, 0xFF0A4B78.toInt(), 0.35f)
            } else {
                accent
            }
        }

        val ongoingText = if (isDarkSurface) 0xFF5CE682.toInt() else 0xFF1B8F3A.toInt()
        val countdownText = if (isDarkSurface) {
            blendRgb(accent, 0xFFFFFFFF.toInt(), 0.35f)
        } else {
            blendRgb(accent, 0xFF5E5CE6.toInt(), 0.35f)
        }

        val primaryText = if (isDarkSurface) 0xFFF5F8FF.toInt() else 0xFF16181D.toInt()
        val secondaryText = if (isDarkSurface) 0xC4E6EEFF.toInt() else 0xFF5C626E.toInt()
        val mutedText = if (isDarkSurface) 0x8CD5DFEE.toInt() else 0xFF8A919E.toInt()

        val itemScale = style.itemSurfaceOpacity
        val pillAlpha = (0.14f + 0.14f * itemScale).coerceIn(0.08f, 0.32f)
        val itemAlpha = if (isDarkSurface) {
            (0.06f + 0.18f * itemScale).coerceIn(0f, 0.32f)
        } else {
            (0.04f + 0.12f * itemScale).coerceIn(0f, 0.24f)
        }
        val itemActiveAlpha = (0.12f + 0.18f * itemScale).coerceIn(0.08f, 0.34f)
        val todayColAlpha = (0.08f + 0.12f * itemScale).coerceIn(0.05f, 0.24f)

        val pillBgArgb = withAlpha(accent, pillAlpha)
        val itemBgArgb = withAlpha(if (isDarkSurface) 0xFFFFFFFF.toInt() else 0xFF16181D.toInt(), itemAlpha)
        val itemActiveBgArgb = withAlpha(accent, itemActiveAlpha)
        val todayColBgArgb = withAlpha(accent, todayColAlpha)

        val borderBase = style.borderOpacity
        val borderTopArgb = withAlpha(0xFFFFFFFF.toInt(), (if (isDarkSurface) 0.42f else 0.96f) * borderBase)
        val borderMidArgb = withAlpha(0xFFFFFFFF.toInt(), (if (isDarkSurface) 0.08f else 0.22f) * borderBase)
        val borderBottomArgb = withAlpha(0xFFFFFFFF.toInt(), (if (isDarkSurface) 0.26f else 0.72f) * borderBase)

        return ResolvedWidgetPalette(
            effectiveBgRgb = effectiveBgRgb,
            isDarkSurface = isDarkSurface,
            primaryText = primaryText,
            secondaryText = secondaryText,
            mutedText = mutedText,
            accentText = accentText,
            ongoingText = ongoingText,
            countdownText = countdownText,
            pillBgArgb = pillBgArgb,
            itemBgArgb = itemBgArgb,
            itemActiveBgArgb = itemActiveBgArgb,
            todayColBgArgb = todayColBgArgb,
            borderTopArgb = borderTopArgb,
            borderMidArgb = borderMidArgb,
            borderBottomArgb = borderBottomArgb
        )
    }

    fun perceivedLuminance(argb: Int): Float {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }

    fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        return (a shl 24) or (argb and 0x00FFFFFF)
    }

    fun blendRgb(fromArgb: Int, toArgb: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val r1 = (fromArgb ushr 16) and 0xFF
        val g1 = (fromArgb ushr 8) and 0xFF
        val b1 = fromArgb and 0xFF
        val r2 = (toArgb ushr 16) and 0xFF
        val g2 = (toArgb ushr 8) and 0xFF
        val b2 = toArgb and 0xFF
        val r = (r1 + (r2 - r1) * t).roundToInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * t).roundToInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * t).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** 解析 `#RRGGBB` 或 `RRGGBB` 十六进制色值，失败返回 null。 */
    fun parseHexRgb(input: String): Int? {
        val cleaned = input.trim().removePrefix("#")
        if (cleaned.length != 6) return null
        val rgb = cleaned.toIntOrNull(16) ?: return null
        return (0xFF shl 24) or rgb
    }

    fun formatHexRgb(argb: Int): String =
        "#%06X".format(argb and 0x00FFFFFF)
}
