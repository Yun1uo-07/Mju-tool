package com.mju.design.theme

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全站 4dp / 8dp 网格间距令牌。
 * 所有页面的水平边距、区块间距、卡片内边距统一从此取值，避免零散魔数。
 */
object MjuSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp

    /** 全站页面主体左右边距 */
    val screenHorizontal: Dp = 20.dp

    /** 页面主垂直分组间距 */
    val sectionGap: Dp = 16.dp

    /** 列表项 / 卡片间标准垂直间距 */
    val itemGap: Dp = 12.dp

    /** 滚动页底部安全留白 */
    val bottomSafe: Dp = 28.dp

    /** 卡片内边距三档：紧凑 / 默认 / 主卡 */
    val cardCompact: Dp = 14.dp
    val cardDefault: Dp = 18.dp
    val cardHero: Dp = 20.dp
}

/**
 * 全站 5 档圆角令牌（强 iOS 26 液态玻璃圆润几何比例）。
 */
object MjuRadius {
    val xs: Dp = 10.dp
    val sm: Dp = 14.dp
    val md: Dp = 20.dp
    val lg: Dp = 26.dp

    val xsShape: Shape = RoundedCornerShape(xs)
    val smShape: Shape = RoundedCornerShape(sm)
    val mdShape: Shape = RoundedCornerShape(md)
    val lgShape: Shape = RoundedCornerShape(lg)
    val pillShape: Shape = RoundedCornerShape(50)
    val sheetTopShape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

/**
 * 控件尺寸与最小触控热区规范（严格满足 M3 >= 48dp 无障碍标准）。
 */
object MjuControlSize {
    val minTouchTarget: Dp = 48.dp
    val buttonRegularHeight: Dp = 50.dp
    val buttonCompactHeight: Dp = 40.dp
    val iconButtonVisual: Dp = 42.dp
    val chipVisualHeight: Dp = 36.dp
    val textButtonMinHeight: Dp = 40.dp
    val settingRowMinHeight: Dp = 56.dp
    val segmentedHeight: Dp = 44.dp
}

/**
 * 液态玻璃表面材质分级（全多主题自适应）：
 * - [HERO]：置顶重点大卡，启用实时光斑折射 + 镜面顶高光 + 双层玻璃边
 * - [REGULAR]：常规卡片，保留液态镜面雾感与双层高光描边，默认关闭逐帧光斑折射以保障 120fps 滑动
 * - [SUBTLE]：嵌套次级条/内嵌块，轻透明度与柔边，避免玻璃叠玻璃脏乱
 * - [OVERLAY]：弹窗、底部抽屉、悬浮操作栏，高不透明度玻璃材质保证对比度 >= 4.5:1
 */
enum class GlassSurfaceLevel {
    HERO,
    REGULAR,
    SUBTLE,
    OVERLAY
}

/**
 * 全站 5 档按钮语义变体（统一替代裸 Material3 按钮与手搓胶囊）。
 */
enum class GlassButtonVariant {
    PRIMARY,
    SECONDARY,
    TONAL,
    GHOST,
    DESTRUCTIVE
}

/** 按钮尺寸档位。 */
enum class GlassButtonSize {
    REGULAR,
    COMPACT
}

/**
 * 全站动效与弹簧参数令牌，内置系统“减少动态效果”自动降级。
 */
object MjuMotion {
    fun pressScaleSpec(reduced: Boolean): FiniteAnimationSpec<Float> =
        if (reduced) tween(durationMillis = 1)
        else spring(dampingRatio = 0.56f, stiffness = 780f)

    fun cardPressSpec(reduced: Boolean): FiniteAnimationSpec<Float> =
        if (reduced) tween(durationMillis = 1)
        else spring(dampingRatio = 0.62f, stiffness = 680f)

    fun indicatorSpec(reduced: Boolean): FiniteAnimationSpec<Float> =
        if (reduced) tween(durationMillis = 1)
        else spring(dampingRatio = 0.80f, stiffness = 440f)

    fun iconScaleSpec(reduced: Boolean): FiniteAnimationSpec<Float> =
        if (reduced) tween(durationMillis = 1)
        else spring(dampingRatio = 0.76f, stiffness = 560f)

    fun quickFadeSpec(reduced: Boolean): FiniteAnimationSpec<Float> =
        if (reduced) tween(durationMillis = 1)
        else tween(durationMillis = 160, easing = FastOutSlowInEasing)

    val subtleBounce: FiniteAnimationSpec<Float> =
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
}

/**
 * 读取系统级动画缩放设置（`ANIMATOR_DURATION_SCALE == 0f` 时视为开启减少动态效果）。
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

val LocalMjuReducedMotion = staticCompositionLocalOf { false }

/**
 * 悬浮液态玻璃底栏占用的底部净空高度（不含系统手势导航栏本身，供主 Tab 滚动容器在底部预留，
 * 使内容可穿底滑过半透明底栏，同时滚至最底端时末项完整露出不被遮挡）。
 */
val LocalMjuBottomBarInset = staticCompositionLocalOf { 0.dp }

/**
 * 多主题自适应语义色板：无论当前处于柔雾蓝、暖纸护眼、莫兰迪、森屿青绿、原版极光
 * 还是自定义深浅主题，均保证足够可读性，用来取代分散在页面里的硬编码 `Color(0x...)`。
 */
@Immutable
data class MjuSemanticColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val neutralBadge: Color,
    val neutralBadgeText: Color,
    val specularHighlight: Color,
    val innerRimLight: Color,
    val glassShadow: Color
)

fun resolveSemanticColors(
    isDark: Boolean,
    surface: Color,
    accent: Color
): MjuSemanticColors {
    val success = if (isDark) Color(0xFF32D74B) else Color(0xFF1F9D4C)
    val warning = if (isDark) Color(0xFFFFB340) else Color(0xFFD97706)
    val danger = if (isDark) Color(0xFFFF6961) else Color(0xFFD93025)
    val info = if (isDark) lerp(accent, Color(0xFF64D2FF), 0.30f) else accent

    return MjuSemanticColors(
        success = success,
        successContainer = lerp(surface, success, if (isDark) 0.24f else 0.14f),
        warning = warning,
        warningContainer = lerp(surface, warning, if (isDark) 0.24f else 0.15f),
        danger = danger,
        dangerContainer = lerp(surface, danger, if (isDark) 0.26f else 0.14f),
        info = info,
        infoContainer = lerp(surface, info, if (isDark) 0.24f else 0.14f),
        neutralBadge = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f),
        neutralBadgeText = if (isDark) Color.White.copy(alpha = 0.78f) else Color.Black.copy(alpha = 0.62f),
        specularHighlight = Color.White.copy(alpha = if (isDark) 0.16f else 0.52f),
        innerRimLight = Color.White.copy(alpha = if (isDark) 0.10f else 0.34f),
        glassShadow = Color.Black.copy(alpha = if (isDark) 0.36f else 0.10f)
    )
}

val LocalMjuSemanticColors = staticCompositionLocalOf {
    resolveSemanticColors(
        isDark = false,
        surface = Color(0xFFF7F9FC),
        accent = Color(0xFF4E79A7)
    )
}
