package com.mju.campus.ui.theme

import androidx.compose.material3.LocalContentColor
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.mju.campus.data.AppAppearanceConfig
import com.mju.campus.appearanceFlow
import com.mju.campus.data.AppThemePreset
import com.mju.campus.data.AppThemePresets

/** 当前已解析的全 App 外观令牌，供 Theme、LiquidBackground、GlassCard、BottomBar 等统一读取。 */
@Immutable
data class ResolvedAppAppearance(
    val config: AppAppearanceConfig,
    val preset: AppThemePreset,
    val isDark: Boolean,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val bgStops: List<Color>,
    val blobColors: List<Color>,
    val cardTop: Color,
    val cardBottom: Color,
    val navBarTop: Color,
    val navBarBottom: Color,
    val borderAlpha: Float
)

fun resolveAppAppearance(
    config: AppAppearanceConfig,
    systemDark: Boolean
): ResolvedAppAppearance {
    val clean = config.normalized()
    val preset = clean.resolvePreset()
    val dark = clean.resolveDarkTheme(systemDark)
    val rawAccent = Color(clean.accentArgb)
    // 深色模式下适当提亮过暗的强调色，保证图标和文字对比度
    val accent = if (dark && rawAccent.luminance() < 0.22f) {
        lerp(rawAccent, Color.White, 0.34f)
    } else {
        rawAccent
    }
    val onAccent = if (accent.luminance() > 0.56f) Color(0xFF14181F) else Color.White
    val surfaceColor = Color(if (dark) preset.darkSurfaceArgb else preset.lightSurfaceArgb)
    val accentSoft = lerp(surfaceColor, accent, if (dark) 0.22f else 0.14f)
    return ResolvedAppAppearance(
        config = clean,
        preset = preset,
        isDark = dark,
        accent = accent,
        accentSoft = accentSoft,
        onAccent = onAccent,
        bgStops = (if (dark) preset.darkBgStops else preset.lightBgStops).map(::Color),
        blobColors = (if (dark) preset.darkBlobColors else preset.lightBlobColors).map(::Color),
        cardTop = Color(if (dark) preset.darkCardTopArgb else preset.lightCardTopArgb),
        cardBottom = Color(if (dark) preset.darkCardBottomArgb else preset.lightCardBottomArgb),
        navBarTop = Color(if (dark) preset.darkNavBarTopArgb else preset.lightNavBarTopArgb),
        navBarBottom = Color(if (dark) preset.darkNavBarBottomArgb else preset.lightNavBarBottomArgb),
        borderAlpha = if (dark) preset.darkBorderAlpha else preset.lightBorderAlpha
    )
}

val LocalAppAppearance = staticCompositionLocalOf<ResolvedAppAppearance> {
    resolveAppAppearance(AppAppearanceConfig(), systemDark = false)
}

private fun buildColorScheme(resolved: ResolvedAppAppearance): ColorScheme {
    val p = resolved.preset
    val accent = resolved.accent
    return if (resolved.isDark) {
        val bg = Color(p.darkBackgroundArgb)
        val surface = Color(p.darkSurfaceArgb)
        darkColorScheme(
            primary = accent,
            onPrimary = resolved.onAccent,
            primaryContainer = lerp(surface, accent, 0.30f),
            onPrimaryContainer = lerp(accent, Color.White, 0.72f),
            secondary = lerp(accent, Color(0xFFB9B5FF), 0.35f),
            onSecondary = Color(0xFF1A1738),
            secondaryContainer = lerp(surface, accent, 0.20f),
            onSecondaryContainer = Color(p.darkOnSurfaceArgb),
            tertiary = Color(0xFFD2A8E8),
            background = bg,
            onBackground = Color(p.darkOnSurfaceArgb),
            surface = surface,
            onSurface = Color(p.darkOnSurfaceArgb),
            surfaceVariant = Color(p.darkSurfaceVariantArgb),
            onSurfaceVariant = Color(p.darkOnSurfaceVariantArgb),
            outline = Color(p.darkOutlineArgb),
            outlineVariant = Color(p.darkOutlineVariantArgb),
            error = Color(0xFFFF6961)
        )
    } else {
        val bg = Color(p.lightBackgroundArgb)
        val surface = Color(p.lightSurfaceArgb)
        lightColorScheme(
            primary = accent,
            onPrimary = resolved.onAccent,
            primaryContainer = lerp(surface, accent, 0.16f),
            onPrimaryContainer = lerp(accent, Color(0xFF111824), 0.55f),
            secondary = lerp(accent, Color(0xFF5E5CE6), 0.28f),
            onSecondary = Color.White,
            secondaryContainer = lerp(surface, accent, 0.12f),
            onSecondaryContainer = Color(p.lightOnSurfaceArgb),
            tertiary = Color(0xFF8C6BB1),
            background = bg,
            onBackground = Color(p.lightOnSurfaceArgb),
            surface = surface,
            onSurface = Color(p.lightOnSurfaceArgb),
            surfaceVariant = Color(p.lightSurfaceVariantArgb),
            onSurfaceVariant = Color(p.lightOnSurfaceVariantArgb),
            outline = Color(p.lightOutlineArgb),
            outlineVariant = Color(p.lightOutlineVariantArgb),
            error = LiquidColors.Red
        )
    }
}

private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun MjuCampusTheme(
    darkTheme: Boolean? = null,
    appearanceOverride: AppAppearanceConfig? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()

    val storedAppearance = if (appearanceOverride == null) {
        val flow = remember(context.applicationContext) {
            appearanceFlow(context)
        }
        val state by flow.collectAsState(initial = AppAppearanceConfig())
        state
    } else {
        appearanceOverride
    }

    val effectiveDark = darkTheme ?: storedAppearance.resolveDarkTheme(systemDark)
    val effectiveConfig = if (darkTheme != null) {
        storedAppearance.copy(themeMode = if (effectiveDark) {
            com.mju.campus.data.AppThemeMode.DARK
        } else {
            com.mju.campus.data.AppThemeMode.LIGHT
        })
    } else {
        storedAppearance
    }

    val resolved = remember(effectiveConfig, systemDark) {
        resolveAppAppearance(effectiveConfig, systemDark)
    }
    val colorScheme = remember(resolved) { buildColorScheme(resolved) }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !resolved.isDark
            controller.isAppearanceLightNavigationBars = !resolved.isDark
        }
    }

    CompositionLocalProvider(
        LocalAppAppearance provides resolved,
        LocalContentColor provides colorScheme.onSurface
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MjuTypography,
            content = content
        )
    }
}
