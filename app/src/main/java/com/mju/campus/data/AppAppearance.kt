package com.mju.campus.data

import kotlin.math.roundToInt

/** 全 App 外观配置与主题预设已下沉至独立设计系统模块 `:core:design`。 */
typealias AppThemeMode = com.mju.design.theme.AppThemeMode
typealias AppAppearanceConfig = com.mju.design.theme.AppAppearanceConfig
typealias AppAccentSwatch = com.mju.design.theme.AppAccentSwatch
typealias AppThemePreset = com.mju.design.theme.AppThemePreset
typealias AppThemePresets = com.mju.design.theme.AppThemePresets
typealias AppColorMath = com.mju.design.theme.AppColorMath

/** 将主色与光斑柔和度同步生成桌面小组件样式补丁（保留小组件自身的圆角、排版、自定义照片等设置）。 */
fun AppAppearanceConfig.toWidgetStylePatch(base: WidgetStyleConfig, isDark: Boolean): WidgetStyleConfig {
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
