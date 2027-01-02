package com.mju.design.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** iOS 26 / Liquid Glass 风格色板 */
object LiquidColors {
    val Blue = Color(0xFF0A84FF)
    val Indigo = Color(0xFF5E5CE6)
    val Purple = Color(0xFFBF5AF2)
    val Pink = Color(0xFFFF375F)
    val Mint = Color(0xFF30D158)
    val Teal = Color(0xFF64D2FF)
    val Orange = Color(0xFFFF9F0A)
    val Yellow = Color(0xFFFFD60A)
    val Red = Color(0xFFFF453A)
}

/** 背景光斑：Hero 卡片用它做“折射”，让玻璃后面真的是同一片背景。 */
data class AmbientBlob(
    val center: Offset,
    val radius: Float,
    val color: Color,
    val alpha: Float
)

/**
 * 不可变动画状态容器：通过 `staticCompositionLocalOf` 传递，
 * 具体的 `State<Float>` 只在 Draw 阶段读取，避免背景动画导致整棵 UI 树每秒 60~120 次全量重组。
 */
@Immutable
class LiquidMotionState(
    val t: State<Float>,
    val sheen: State<Float>,
    val widthPx: MutableFloatState,
    val heightPx: MutableFloatState
)

val LocalLiquidMotion = staticCompositionLocalOf<LiquidMotionState?> { null }

private fun computeBlobs(
    w: Float,
    h: Float,
    t: Float,
    theme: ResolvedAppAppearance
): List<AmbientBlob> {
    if (w <= 0f || h <= 0f) return emptyList()
    val intensity = theme.config.blobIntensity.coerceIn(0f, 1f)
    if (intensity <= 0.01f) return emptyList()
    val dark = theme.isDark
    val colors = theme.blobColors
    val c0 = colors.getOrElse(0) { LiquidColors.Teal }
    val c1 = colors.getOrElse(1) { LiquidColors.Purple }
    val c2 = colors.getOrElse(2) { LiquidColors.Blue }
    val c3 = colors.getOrElse(3) { LiquidColors.Pink }
    val drift = (t - 0.5f) * w * 0.18f
    return listOf(
        AmbientBlob(
            Offset(w * 0.08f + drift, h * 0.10f),
            w * 0.62f, c0,
            (if (dark) 0.40f else 0.68f) * intensity
        ),
        AmbientBlob(
            Offset(w * 0.94f - drift, h * 0.20f),
            w * 0.68f, c1,
            (if (dark) 0.35f else 0.62f) * intensity
        ),
        AmbientBlob(
            Offset(w * 0.18f, h * 0.60f - drift * 0.6f),
            w * 0.72f, c2,
            (if (dark) 0.28f else 0.48f) * intensity
        ),
        AmbientBlob(
            Offset(w * 0.96f, h * 0.84f + drift * 0.5f),
            w * 0.62f, c3,
            (if (dark) 0.26f else 0.44f) * intensity
        )
    )
}

@Composable
fun LiquidBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val theme = LocalAppAppearance.current
    val reducedMotion = LocalMjuReducedMotion.current
    val needDrift = !reducedMotion && theme.config.enableDrift && theme.config.blobIntensity > 0.01f
    val needSheen = !reducedMotion && theme.config.enableSheen

    val tState: State<Float> = if (needDrift) {
        val transition = rememberInfiniteTransition(label = "liquid-bg-drift")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(16000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "liquid-t"
        )
    } else {
        remember { mutableFloatStateOf(0.5f) }
    }

    val sheenState: State<Float> = if (needSheen) {
        val transition = rememberInfiniteTransition(label = "liquid-bg-sheen")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(7200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "liquid-sheen"
        )
    } else {
        remember { mutableFloatStateOf(-1f) }
    }

    val widthPx = remember { mutableFloatStateOf(0f) }
    val heightPx = remember { mutableFloatStateOf(0f) }
    val motion = remember(tState, sheenState) {
        LiquidMotionState(tState, sheenState, widthPx, heightPx)
    }
    val bgBrush = remember(theme.bgStops) {
        Brush.verticalGradient(theme.bgStops)
    }

    Box(
        modifier
            .background(bgBrush)
            .onSizeChanged {
                widthPx.floatValue = it.width.toFloat()
                heightPx.floatValue = it.height.toFloat()
            }
    ) {
        if (theme.config.blobIntensity > 0.01f) {
            Canvas(Modifier.fillMaxSize()) {
                val blobs = computeBlobs(size.width, size.height, motion.t.value, theme)
                for (blob in blobs) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(blob.color.copy(alpha = blob.alpha), blob.color.copy(alpha = 0f)),
                            center = blob.center,
                            radius = blob.radius
                        ),
                        radius = blob.radius,
                        center = blob.center
                    )
                }
            }
        }

        androidx.compose.runtime.CompositionLocalProvider(
            LocalLiquidMotion provides motion
        ) {
            content()
        }
    }
}

/**
 * 强 iOS 26 液态玻璃卡片（全多主题与深浅模式自适应）：
 * - 按 [level] 区分材质层次（HERO 折射大卡 / REGULAR 常规镜面卡 / SUBTLE 嵌套轻卡 / OVERLAY 弹窗浮层）
 * - 双层玻璃折射高光边（顶部锐利镜面高光 + 侧底柔和边缘）与柔和雾感，不抢文字对比度
 * - 按压物理弹簧缩放在 GPU `graphicsLayer` 阶段读取，全程 0 重组
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = MjuRadius.lgShape,
    contentPadding: PaddingValues = PaddingValues(MjuSpacing.cardHero),
    tint: Color = Color.Transparent,
    refractBlobs: Boolean = false,
    onClick: (() -> Unit)? = null,
    level: GlassSurfaceLevel = GlassSurfaceLevel.REGULAR,
    enabled: Boolean = true,
    haptic: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val effectiveRefract = refractBlobs || level == GlassSurfaceLevel.HERO
    val motion = if (effectiveRefract) LocalLiquidMotion.current else null
    val originState = if (effectiveRefract) remember { mutableStateOf(Offset.Zero) } else null

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && onClick != null && enabled) 0.974f else 1f,
        animationSpec = MjuMotion.cardPressSpec(reducedMotion),
        label = "card-press"
    )

    val cardOpacity = theme.config.cardOpacity
    val cardBgBrush = remember(theme.cardTop, theme.cardBottom, cardOpacity, dark, level) {
        val (topBase, bottomBase) = when (level) {
            GlassSurfaceLevel.HERO -> {
                val top = cardOpacity.coerceIn(0.40f, 0.94f)
                val bot = (cardOpacity - if (dark) 0.14f else 0.16f).coerceIn(0.28f, 0.90f)
                top to bot
            }
            GlassSurfaceLevel.REGULAR -> {
                val top = (cardOpacity + if (dark) 0.04f else 0.02f).coerceIn(0.42f, 0.95f)
                val bot = (cardOpacity - if (dark) 0.10f else 0.12f).coerceIn(0.32f, 0.90f)
                top to bot
            }
            GlassSurfaceLevel.SUBTLE -> {
                val top = (cardOpacity - 0.16f).coerceIn(0.24f, 0.72f)
                val bot = (cardOpacity - 0.24f).coerceIn(0.18f, 0.64f)
                top to bot
            }
            GlassSurfaceLevel.OVERLAY -> {
                val top = if (dark) 0.94f else 0.95f
                val bot = if (dark) 0.88f else 0.90f
                top to bot
            }
        }
        Brush.verticalGradient(
            listOf(
                theme.cardTop.copy(alpha = topBase),
                theme.cardBottom.copy(alpha = bottomBase)
            )
        )
    }

    val borderWidth = when (level) {
        GlassSurfaceLevel.HERO, GlassSurfaceLevel.OVERLAY -> 1.dp
        GlassSurfaceLevel.REGULAR -> 0.85.dp
        GlassSurfaceLevel.SUBTLE -> 0.65.dp
    }

    val borderBrush = remember(dark, theme.borderAlpha, level, tint) {
        val boost = when (level) {
            GlassSurfaceLevel.HERO -> if (dark) 1.35f else 1.18f
            GlassSurfaceLevel.OVERLAY -> if (dark) 1.45f else 1.22f
            GlassSurfaceLevel.REGULAR -> if (dark) 1.18f else 1.06f
            GlassSurfaceLevel.SUBTLE -> 0.72f
        }
        val topAlpha = (theme.borderAlpha * boost).coerceIn(0.14f, 0.92f)
        val midColor = if (tint != Color.Transparent) {
            lerp(Color.White, tint, 0.35f).copy(alpha = topAlpha * 0.32f)
        } else {
            Color.White.copy(alpha = topAlpha * 0.24f)
        }
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = topAlpha),
                midColor,
                Color.White.copy(alpha = topAlpha * 0.38f)
            )
        )
    }

    val specularBrush = remember(dark, cardOpacity, level) {
        val mistAlpha = when (level) {
            GlassSurfaceLevel.HERO -> if (dark) 0.11f else (0.24f + (cardOpacity - 0.5f) * 0.12f).coerceIn(0.18f, 0.36f)
            GlassSurfaceLevel.OVERLAY -> if (dark) 0.10f else 0.28f
            GlassSurfaceLevel.REGULAR -> if (dark) 0.08f else (0.18f + (cardOpacity - 0.5f) * 0.12f).coerceIn(0.14f, 0.30f)
            GlassSurfaceLevel.SUBTLE -> if (dark) 0.04f else 0.12f
        }
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = mistAlpha),
                Color.White.copy(alpha = mistAlpha * 0.28f),
                Color.Transparent
            ),
            endY = 200f
        )
    }

    val tintBrush = remember(tint, dark, level) {
        if (tint == Color.Transparent) null
        else {
            val startAlpha = when (level) {
                GlassSurfaceLevel.HERO -> if (dark) 0.20f else 0.14f
                else -> if (dark) 0.15f else 0.10f
            }
            Brush.linearGradient(
                listOf(tint.copy(alpha = startAlpha), Color.Transparent),
                start = Offset.Zero,
                end = Offset(640f, 640f)
            )
        }
    }

    Box(
        modifier
            .then(
                if (effectiveRefract && originState != null) {
                    Modifier.onGloballyPositioned {
                        val p = it.localToRoot(Offset.Zero)
                        val old = originState.value
                        if (kotlin.math.abs(old.x - p.x) > 0.5f || kotlin.math.abs(old.y - p.y) > 0.5f) {
                            originState.value = p
                        }
                    }
                } else Modifier
            )
            .then(
                if (onClick != null) {
                    Modifier.pressScaleState(scaleState)
                } else Modifier
            )
            .alpha(if (enabled) 1f else 0.55f)
            .clip(shape)
            .background(cardBgBrush)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        enabled = enabled,
                        role = Role.Button,
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        }
                    )
                } else Modifier
            )
            .drawBehind {
                if (effectiveRefract && motion != null && originState != null && theme.config.blobIntensity > 0.01f) {
                    val origin = originState.value
                    val blobs = computeBlobs(
                        motion.widthPx.floatValue,
                        motion.heightPx.floatValue,
                        motion.t.value,
                        theme
                    )
                    val refractFactor = (1.22f - cardOpacity * 0.55f).coerceIn(0.45f, 1.35f)
                    for (blob in blobs) {
                        val local = blob.center - origin
                        val r = blob.radius * 1.25f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    blob.color.copy(alpha = (blob.alpha * refractFactor).coerceAtMost(0.72f)),
                                    blob.color.copy(alpha = 0f)
                                ),
                                center = local,
                                radius = r
                            ),
                            radius = r,
                            center = local
                        )
                    }
                }
                drawRect(brush = specularBrush)
                if (effectiveRefract && theme.config.enableSheen && motion != null && motion.sheen.value >= 0f) {
                    val sheen = motion.sheen.value
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (dark) 0.07f else 0.16f),
                                Color.Transparent
                            ),
                            start = Offset(-0.4f * size.width + sheen * 1.8f * size.width, 0f),
                            end = Offset(0.2f * size.width + sheen * 1.8f * size.width, size.height)
                        )
                    )
                }
                if (tintBrush != null) {
                    drawRect(brush = tintBrush)
                }
            }
            .border(width = borderWidth, brush = borderBrush, shape = shape)
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/** 按下轻微回弹（兼容旧调用）。 */
fun Modifier.pressScale(scale: Float): Modifier =
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }

/** 零重组 GPU 按压回弹：在 `graphicsLayer` 绘制阶段读取 `State<Float>`，不触发子树重组。 */
fun Modifier.pressScaleState(scaleState: State<Float>): Modifier =
    this.graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }

/**
 * 强 iOS 26 液态玻璃胶囊按钮：
 * - 支持 5 档语义 [GlassButtonVariant]（PRIMARY / SECONDARY / TONAL / GHOST / DESTRUCTIVE）
 * - 支持常规/紧凑尺寸 [GlassButtonSize] 与内置 [loading] 防连点态
 * - 100% 兼容原有 `primary: Boolean` 调用方式
 * - GPU 零重组弹簧按压 + 触觉反馈 + 系统减少动态效果自动降级
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    variant: GlassButtonVariant? = null,
    size: GlassButtonSize = GlassButtonSize.REGULAR,
    loading: Boolean = false,
    haptic: Boolean = true
) {
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val dark = theme.isDark
    val resolvedVariant = variant ?: if (primary) GlassButtonVariant.PRIMARY else GlassButtonVariant.SECONDARY
    val interactive = enabled && !loading
    val shape = MjuRadius.pillShape

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && interactive) 0.956f else 1f,
        animationSpec = MjuMotion.pressScaleSpec(reducedMotion),
        label = "btn-press"
    )
    val motion = LocalLiquidMotion.current

    val height = when (size) {
        GlassButtonSize.REGULAR -> MjuControlSize.buttonRegularHeight
        GlassButtonSize.COMPACT -> MjuControlSize.buttonCompactHeight
    }
    val horizontalPad = when (size) {
        GlassButtonSize.REGULAR -> 16.dp
        GlassButtonSize.COMPACT -> 14.dp
    }

    val contentColor = when (resolvedVariant) {
        GlassButtonVariant.PRIMARY -> theme.onAccent
        GlassButtonVariant.SECONDARY -> MaterialTheme.colorScheme.onSurface
        GlassButtonVariant.TONAL -> theme.accent
        GlassButtonVariant.GHOST -> MaterialTheme.colorScheme.onSurfaceVariant
        GlassButtonVariant.DESTRUCTIVE -> Color.White
    }

    val btnBg = remember(
        resolvedVariant, dark, theme.accent, theme.accentSoft, theme.preset.id,
        theme.config.accentArgb, theme.cardTop, theme.cardBottom, semantic.danger
    ) {
        when (resolvedVariant) {
            GlassButtonVariant.PRIMARY -> {
                if (theme.preset.id == AppThemePresets.classicAurora.id &&
                    theme.config.accentArgb == AppThemePresets.classicAurora.defaultAccentArgb
                ) {
                    Brush.linearGradient(listOf(LiquidColors.Blue, LiquidColors.Indigo, LiquidColors.Purple))
                } else {
                    val edge = lerp(theme.accent, if (dark) Color(0xFF1A2030) else Color(0xFF222B3F), 0.20f)
                    Brush.linearGradient(listOf(theme.accent, edge))
                }
            }
            GlassButtonVariant.SECONDARY -> {
                Brush.verticalGradient(
                    listOf(
                        theme.cardTop.copy(alpha = if (dark) 0.50f else 0.88f),
                        theme.cardBottom.copy(alpha = if (dark) 0.34f else 0.72f)
                    )
                )
            }
            GlassButtonVariant.TONAL -> {
                Brush.verticalGradient(
                    listOf(
                        theme.accentSoft.copy(alpha = if (dark) 0.82f else 0.96f),
                        theme.accent.copy(alpha = if (dark) 0.22f else 0.14f)
                    )
                )
            }
            GlassButtonVariant.GHOST -> {
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) 0.06f else 0.32f),
                        Color.White.copy(alpha = if (dark) 0.03f else 0.14f)
                    )
                )
            }
            GlassButtonVariant.DESTRUCTIVE -> {
                val deepDanger = lerp(semantic.danger, Color(0xFF7A1212), 0.24f)
                Brush.linearGradient(listOf(semantic.danger, deepDanger))
            }
        }
    }

    val borderBrush = remember(resolvedVariant, dark, theme.borderAlpha, theme.accent, semantic.danger) {
        when (resolvedVariant) {
            GlassButtonVariant.PRIMARY -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.44f),
                    Color.White.copy(alpha = 0.12f)
                )
            )
            GlassButtonVariant.DESTRUCTIVE -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.42f),
                    semantic.danger.copy(alpha = 0.35f)
                )
            )
            GlassButtonVariant.TONAL -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.26f else 0.70f),
                    theme.accent.copy(alpha = if (dark) 0.32f else 0.20f)
                )
            )
            GlassButtonVariant.GHOST -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = theme.borderAlpha * 0.65f),
                    Color.White.copy(alpha = theme.borderAlpha * 0.18f)
                )
            )
            GlassButtonVariant.SECONDARY -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = (theme.borderAlpha * 1.15f).coerceAtMost(0.92f)),
                    Color.White.copy(alpha = theme.borderAlpha * 0.28f)
                )
            )
        }
    }

    val topSpecular = remember(resolvedVariant, dark) {
        val alpha = when (resolvedVariant) {
            GlassButtonVariant.PRIMARY, GlassButtonVariant.DESTRUCTIVE -> 0.22f
            GlassButtonVariant.GHOST -> if (dark) 0.05f else 0.14f
            else -> if (dark) 0.10f else 0.28f
        }
        Brush.verticalGradient(
            colors = listOf(Color.White.copy(alpha = alpha), Color.Transparent),
            endY = 72f
        )
    }

    Box(
        modifier
            .pressScaleState(scaleState)
            .alpha(if (enabled) 1f else 0.48f)
            .height(height)
            .clip(shape)
            .background(btnBg)
            .drawBehind {
                drawRect(brush = topSpecular)
                if (resolvedVariant == GlassButtonVariant.PRIMARY &&
                    theme.config.enableSheen &&
                    motion != null &&
                    motion.sheen.value >= 0f
                ) {
                    val sheen = motion.sheen.value
                    drawRect(
                        brush = Brush.linearGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.22f),
                                Color.Transparent
                            ),
                            start = Offset(-200f + sheen * 900f, 0f),
                            end = Offset(60f + sheen * 900f, 120f)
                        )
                    )
                }
            }
            .border(width = 0.85.dp, brush = borderBrush, shape = shape)
            .clickable(
                enabled = interactive,
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = {
                    if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.padding(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (size == GlassButtonSize.COMPACT) 14.dp else 16.dp),
                    strokeWidth = 2.dp,
                    color = contentColor
                )
                Spacer(Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(if (size == GlassButtonSize.COMPACT) 16.dp else 18.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text,
                color = contentColor,
                style = if (size == GlassButtonSize.COMPACT) {
                    MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp)
                } else {
                    MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp)
                },
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 液态玻璃圆形图标按钮：
 * - 外部保证 48dp 最小无障碍触控热区，内部保持 42dp 精致液态玻璃球体
 * - GPU 零重组按压缩放 + 顶部镜面高光 + 轻触觉反馈
 */
@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    contentDescription: String? = null,
    haptic: Boolean = true,
    content: @Composable () -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) 0.90f else 1f,
        animationSpec = MjuMotion.pressScaleSpec(reducedMotion),
        label = "icon-press"
    )
    val iconBg = remember(dark, theme.cardTop, theme.cardBottom, theme.config.cardOpacity, tint) {
        if (tint != Color.Unspecified) {
            Brush.verticalGradient(
                listOf(
                    tint.copy(alpha = if (dark) 0.28f else 0.18f),
                    tint.copy(alpha = if (dark) 0.16f else 0.08f)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    theme.cardTop.copy(alpha = (theme.config.cardOpacity + 0.08f).coerceIn(0.48f, 0.96f)),
                    theme.cardBottom.copy(alpha = (theme.config.cardOpacity - 0.10f).coerceIn(0.32f, 0.86f))
                )
            )
        }
    }
    val borderBrush = remember(dark, theme.borderAlpha, tint) {
        val topAlpha = (theme.borderAlpha * if (dark) 1.25f else 1.12f).coerceIn(0.18f, 0.92f)
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = topAlpha),
                if (tint != Color.Unspecified) tint.copy(alpha = 0.24f) else Color.White.copy(alpha = topAlpha * 0.28f)
            )
        )
    }

    Box(
        modifier
            .defaultMinSize(
                minWidth = MjuControlSize.minTouchTarget,
                minHeight = MjuControlSize.minTouchTarget
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else Modifier
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = {
                    if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .pressScaleState(scaleState)
                .alpha(if (enabled) 1f else 0.45f)
                .size(MjuControlSize.iconButtonVisual)
                .clip(CircleShape)
                .background(iconBg)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = if (dark) 0.12f else 0.34f), Color.Transparent),
                            endY = size.height * 0.55f
                        )
                    )
                }
                .border(0.85.dp, borderBrush, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

/**
 * 统一顶部栏：
 * - 主 Tab（[compact] = false）：iOS 26 大标题气场（`headlineLarge` 26sp）
 * - 二级页（默认 [onBack] != null 时 [compact] = true）：紧凑精致标题（`titleLarge` 19sp），不挤压右侧操作按钮
 */
@Composable
fun LiquidTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    compact: Boolean = onBack != null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(
                start = if (onBack != null) 14.dp else MjuSpacing.screenHorizontal,
                end = MjuSpacing.screenHorizontal,
                top = if (compact) 6.dp else 10.dp,
                bottom = if (compact) 8.dp else 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            GlassIconButton(onClick = onBack, contentDescription = "返回") {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                style = if (compact) {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Spacer(Modifier.height(1.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/**
 * 统一液态玻璃输入框（替代所有页面与弹窗中的裸 Material3 `OutlinedTextField`）。
 */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val dark = theme.isDark
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        placeholder = placeholder?.let {
            {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                )
            }
        },
        supportingText = supportingText?.let {
            {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isError) semantic.danger else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        isError = isError,
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        shape = MjuRadius.smShape,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = theme.cardTop.copy(alpha = if (dark) 0.42f else 0.86f),
            unfocusedContainerColor = theme.cardTop.copy(alpha = if (dark) 0.28f else 0.66f),
            disabledContainerColor = theme.cardBottom.copy(alpha = if (dark) 0.18f else 0.45f),
            focusedBorderColor = theme.accent,
            unfocusedBorderColor = Color.White.copy(alpha = (theme.borderAlpha * 1.05f).coerceAtMost(0.88f)),
            errorBorderColor = semantic.danger,
            focusedLabelColor = theme.accent,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            errorLabelColor = semantic.danger,
            cursorColor = theme.accent
        ),
        modifier = modifier
    )
}

/**
 * 液态玻璃筛选/标签胶囊：
 * - 36dp 视觉胶囊 + GPU 零重组弹簧按压 + 顶部镜面高光线 + 选中态语义
 */
@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Color.Unspecified,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val effectiveAccent = if (accent == Color.Unspecified) theme.accent else accent
    val shape = MjuRadius.pillShape

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = MjuMotion.pressScaleSpec(reducedMotion),
        label = "chip-press"
    )

    val chipBg = remember(selected, dark, effectiveAccent, theme.cardTop, theme.cardBottom) {
        if (selected) {
            val edge = lerp(effectiveAccent, if (dark) Color(0xFF141824) else Color(0xFF1E2638), 0.16f)
            Brush.horizontalGradient(listOf(effectiveAccent, edge))
        } else {
            Brush.verticalGradient(
                listOf(
                    theme.cardTop.copy(alpha = if (dark) 0.38f else 0.78f),
                    theme.cardBottom.copy(alpha = if (dark) 0.24f else 0.58f)
                )
            )
        }
    }
    val textColor = if (selected) theme.onAccent else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier
            .pressScaleState(scaleState)
            .alpha(if (enabled) 1f else 0.48f)
            .height(MjuControlSize.chipVisualHeight)
            .clip(shape)
            .background(chipBg)
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (selected) 0.22f else if (dark) 0.08f else 0.24f),
                            Color.Transparent
                        ),
                        endY = size.height * 0.55f
                    )
                )
            }
            .border(
                0.85.dp,
                if (selected) Color.White.copy(alpha = 0.44f)
                else Color.White.copy(alpha = (theme.borderAlpha * 1.05f).coerceAtMost(0.88f)),
                shape
            )
            .semantics { this.selected = selected }
            .clickable(
                enabled = enabled,
                role = Role.Tab,
                interactionSource = interaction,
                indication = null,
                onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun GlassStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.tabular(),
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/**
 * 液态玻璃文本按钮（替代原生 `TextButton`，提供更大触控热区与弹簧回弹反馈）。
 */
@Composable
fun GlassTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    enabled: Boolean = true,
    destructive: Boolean = false,
    icon: ImageVector? = null
) {
    val theme = LocalAppAppearance.current
    val semantic = LocalMjuSemanticColors.current
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val resolvedColor = when {
        color != Color.Unspecified -> color
        destructive -> semantic.danger
        else -> theme.accent
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = MjuMotion.pressScaleSpec(reducedMotion),
        label = "text-btn-press"
    )

    Box(
        modifier = modifier
            .pressScaleState(scaleState)
            .alpha(if (enabled) 1f else 0.45f)
            .defaultMinSize(minHeight = MjuControlSize.textButtonMinHeight)
            .clip(MjuRadius.pillShape)
            .background(
                if (pressed && enabled) resolvedColor.copy(alpha = 0.12f) else Color.Transparent
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = resolvedColor,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                color = resolvedColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun GlassSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
        if (trailing != null) trailing()
    }
}

@Composable
fun GlassDivider(modifier: Modifier = Modifier, alpha: Float = 0.16f) {
    Box(
        modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = alpha))
    )
}

data class LiquidTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

/**
 * 强 iOS 26 悬浮液态玻璃胶囊底栏：
 * - 支持三档可切换风格（[NavBarStyle.TRANSLUCENT] 清透悬浮 / [NavBarStyle.MINIMAL] 极简无框 / [NavBarStyle.SOLID_GLASS] 标准玻璃）
 * - 配合内容穿底滚动，底部自带柔和渐隐羽化承托，兼顾极高通透感与文字可读性
 * - 清透模式接入极光光斑实时折射 + 镜面高光 + GPU `graphicsLayer` 零重组滑块位移
 */
@Composable
fun LiquidBottomBar(
    tabs: List<LiquidTab>,
    currentRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val style = theme.config.navBarStyle
    val motion = LocalLiquidMotion.current
    val reducedMotion = LocalMjuReducedMotion.current
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val innerPadding = 4.dp
    val cellHeight = if (style == NavBarStyle.SOLID_GLASS) 48.dp else 46.dp
    val horizontalMargin = if (style == NavBarStyle.SOLID_GLASS) 18.dp else 24.dp
    val capsuleShape = MjuRadius.pillShape
    val originState = remember { mutableStateOf(Offset.Zero) }

    val edgeBaseColor = theme.bgStops.lastOrNull() ?: MaterialTheme.colorScheme.background
    val edgeScrimBrush = remember(edgeBaseColor, style, dark) {
        val peakAlpha = when (style) {
            NavBarStyle.TRANSLUCENT -> if (dark) 0.50f else 0.42f
            NavBarStyle.MINIMAL -> if (dark) 0.68f else 0.62f
            NavBarStyle.SOLID_GLASS -> if (dark) 0.34f else 0.26f
        }
        Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.34f to edgeBaseColor.copy(alpha = peakAlpha * 0.42f),
            0.72f to edgeBaseColor.copy(alpha = peakAlpha * 0.84f),
            1.00f to edgeBaseColor.copy(alpha = peakAlpha)
        )
    }

    val barBg = remember(dark, theme.navBarTop, theme.navBarBottom, theme.config.cardOpacity, style) {
        when (style) {
            NavBarStyle.TRANSLUCENT -> {
                val topAlpha = (0.28f + theme.config.cardOpacity * 0.26f).coerceIn(0.36f, 0.56f)
                val bottomAlpha = (topAlpha - 0.12f).coerceAtLeast(0.24f)
                Brush.verticalGradient(
                    listOf(
                        theme.navBarTop.copy(alpha = topAlpha),
                        theme.navBarBottom.copy(alpha = bottomAlpha)
                    )
                )
            }
            NavBarStyle.MINIMAL -> {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
            }
            NavBarStyle.SOLID_GLASS -> {
                Brush.verticalGradient(
                    listOf(
                        theme.navBarTop.copy(alpha = if (dark) 0.92f else 0.90f),
                        theme.navBarBottom.copy(alpha = if (dark) 0.86f else 0.82f)
                    )
                )
            }
        }
    }

    val barRim = remember(dark, theme.borderAlpha, style) {
        val topAlpha = when (style) {
            NavBarStyle.TRANSLUCENT -> (theme.borderAlpha * if (dark) 1.45f else 1.25f).coerceIn(0.28f, 0.94f)
            NavBarStyle.MINIMAL -> 0f
            NavBarStyle.SOLID_GLASS -> (theme.borderAlpha * if (dark) 1.35f else 1.15f).coerceIn(0.22f, 0.94f)
        }
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = topAlpha),
                Color.White.copy(alpha = topAlpha * 0.18f),
                Color.White.copy(alpha = topAlpha * 0.36f)
            )
        )
    }

    val pillBg = remember(dark, theme.accent, theme.accentSoft, theme.cardTop, style) {
        when (style) {
            NavBarStyle.MINIMAL -> {
                if (dark) {
                    Brush.verticalGradient(
                        listOf(
                            theme.accent.copy(alpha = 0.36f),
                            theme.cardTop.copy(alpha = 0.42f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(
                            theme.cardTop.copy(alpha = 0.82f),
                            theme.accentSoft.copy(alpha = 0.72f)
                        )
                    )
                }
            }
            NavBarStyle.TRANSLUCENT -> {
                if (dark) {
                    Brush.verticalGradient(
                        listOf(
                            theme.accent.copy(alpha = 0.32f),
                            Color.White.copy(alpha = 0.10f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.68f),
                            theme.accent.copy(alpha = 0.16f)
                        )
                    )
                }
            }
            NavBarStyle.SOLID_GLASS -> {
                if (dark) {
                    Brush.verticalGradient(
                        listOf(
                            theme.accent.copy(alpha = 0.28f),
                            Color.White.copy(alpha = 0.08f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(
                            theme.accentSoft.copy(alpha = 0.98f),
                            theme.accent.copy(alpha = 0.16f)
                        )
                    )
                }
            }
        }
    }

    val pillRim = remember(dark, theme.accent, style) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.40f else if (style == NavBarStyle.SOLID_GLASS) 0.78f else 0.88f),
                theme.accent.copy(alpha = if (dark) 0.30f else 0.22f)
            )
        )
    }

    val indicatorProgressState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = MjuMotion.indicatorSpec(reducedMotion),
        label = "tab-indicator-gpu"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(brush = edgeScrimBrush)
            }
            .navigationBarsPadding()
            .padding(top = 10.dp, bottom = 6.dp)
            .padding(horizontal = horizontalMargin)
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cellWidth: Dp = (maxWidth - innerPadding * 2) / tabs.size
            val cellWidthPx = with(density) { cellWidth.toPx() }

            Box(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (style == NavBarStyle.TRANSLUCENT) {
                            Modifier.onGloballyPositioned {
                                val p = it.localToRoot(Offset.Zero)
                                val old = originState.value
                                if (kotlin.math.abs(old.x - p.x) > 0.5f || kotlin.math.abs(old.y - p.y) > 0.5f) {
                                    originState.value = p
                                }
                            }
                        } else Modifier
                    )
                    .clip(capsuleShape)
                    .background(barBg)
                    .drawBehind {
                        if (style == NavBarStyle.TRANSLUCENT && motion != null && theme.config.blobIntensity > 0.01f) {
                            val origin = originState.value
                            val blobs = computeBlobs(
                                motion.widthPx.floatValue,
                                motion.heightPx.floatValue,
                                motion.t.value,
                                theme
                            )
                            for (blob in blobs) {
                                val local = blob.center - origin
                                val r = blob.radius * 1.15f
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            blob.color.copy(alpha = (blob.alpha * 0.72f).coerceAtMost(0.45f)),
                                            blob.color.copy(alpha = 0f)
                                        ),
                                        center = local,
                                        radius = r
                                    ),
                                    radius = r,
                                    center = local
                                )
                            }
                        }
                        if (style != NavBarStyle.MINIMAL) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(
                                            alpha = when {
                                                style == NavBarStyle.TRANSLUCENT && dark -> 0.14f
                                                style == NavBarStyle.TRANSLUCENT -> 0.36f
                                                dark -> 0.10f
                                                else -> 0.30f
                                            }
                                        ),
                                        Color.Transparent
                                    ),
                                    endY = size.height * 0.48f
                                )
                            )
                        }
                    }
                    .then(
                        if (style != NavBarStyle.MINIMAL) {
                            Modifier.border(0.85.dp, barRim, capsuleShape)
                        } else Modifier
                    )
            ) {
                Box(Modifier.padding(innerPadding)) {
                    Box(
                        Modifier
                            .graphicsLayer {
                                translationX = indicatorProgressState.value * cellWidthPx
                            }
                            .width(cellWidth)
                            .height(cellHeight)
                            .clip(capsuleShape)
                            .background(pillBg)
                            .drawBehind {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = if (dark) 0.16f else 0.44f),
                                            Color.Transparent
                                        ),
                                        endY = size.height * 0.50f
                                    )
                                )
                            }
                            .border(0.75.dp, pillRim, capsuleShape)
                    )

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEach { tab ->
                            val selected = tab.route == currentRoute
                            val interaction = remember { MutableInteractionSource() }
                            val pressed by interaction.collectIsPressedAsState()
                            val iconScaleState = animateFloatAsState(
                                targetValue = when {
                                    pressed -> 0.90f
                                    selected -> 1.07f
                                    else -> 1f
                                },
                                animationSpec = MjuMotion.iconScaleSpec(reducedMotion),
                                label = "tab-icon-gpu"
                            )
                            val activeTint = theme.accent
                            val inactiveTint = if (style == NavBarStyle.MINIMAL) {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.72f else 0.66f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Box(
                                Modifier
                                    .width(cellWidth)
                                    .height(cellHeight)
                                    .clip(capsuleShape)
                                    .semantics { this.selected = selected }
                                    .clickable(
                                        role = Role.Tab,
                                        interactionSource = interaction,
                                        indication = null,
                                        onClick = {
                                            if (!selected) {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            onSelect(tab.route)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.pressScaleState(iconScaleState)
                                ) {
                                    Icon(
                                        tab.icon,
                                        contentDescription = tab.label,
                                        tint = if (selected) activeTint else inactiveTint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.height(1.dp))
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) activeTint else inactiveTint,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
