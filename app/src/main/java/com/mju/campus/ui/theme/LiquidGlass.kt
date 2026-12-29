package com.mju.campus.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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

/** 背景光斑：卡片用它做“折射”，让玻璃后面真的是同一片背景。 */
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
    val needDrift = theme.config.enableDrift && theme.config.blobIntensity > 0.01f
    val needSheen = theme.config.enableSheen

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
 * 玻璃卡片：卡片内部按屏幕坐标在 Draw 阶段重绘背景光斑（带偏移/缩放），
 * 再叠一层白雾与高光描边，视觉上就是“背景被磨砂玻璃折射”，且不触发 Composition 重组。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    contentPadding: PaddingValues = PaddingValues(20.dp),
    tint: Color = Color.Transparent,
    refractBlobs: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val motion = if (refractBlobs) LocalLiquidMotion.current else null
    val originState = if (refractBlobs) remember { mutableStateOf(Offset.Zero) } else null

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 仅在 graphicsLayer 阶段读值，避免按压回弹触发卡片子树重组
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.972f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "card-press"
    )

    val cardOpacity = theme.config.cardOpacity
    val cardBgBrush = remember(theme.cardTop, theme.cardBottom, cardOpacity, dark) {
        val topAlpha = cardOpacity.coerceIn(0.32f, 0.96f)
        val bottomAlpha = (cardOpacity - if (dark) 0.14f else 0.18f).coerceIn(0.24f, 0.92f)
        Brush.verticalGradient(
            listOf(
                theme.cardTop.copy(alpha = topAlpha),
                theme.cardBottom.copy(alpha = bottomAlpha)
            )
        )
    }
    val borderBrush = remember(dark, theme.borderAlpha) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = theme.borderAlpha),
                Color.White.copy(alpha = theme.borderAlpha * 0.22f),
                Color.White.copy(alpha = theme.borderAlpha * 0.28f)
            )
        )
    }
    val mistBrush = remember(dark, cardOpacity) {
        val mistAlpha = if (dark) 0.06f else (0.14f + (cardOpacity - 0.5f) * 0.14f).coerceIn(0.10f, 0.28f)
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = mistAlpha),
                Color.Transparent
            ),
            endY = 180f
        )
    }
    val tintBrush = remember(tint, dark) {
        if (tint == Color.Transparent) null
        else Brush.linearGradient(
            listOf(tint.copy(alpha = if (dark) 0.15f else 0.11f), Color.Transparent),
            start = Offset.Zero,
            end = Offset(600f, 600f)
        )
    }

    Box(
        modifier
            .then(
                if (refractBlobs && originState != null) {
                    Modifier.onGloballyPositioned {
                        val p = it.localToRoot(Offset.Zero)
                        val old = originState.value
                        if (kotlin.math.abs(old.x - p.x) > 0.5f || kotlin.math.abs(old.y - p.y) > 0.5f) {
                            originState.value = p
                        }
                    }
                } else Modifier
            )
            .clip(shape)
            .background(cardBgBrush)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick
                    )
                } else Modifier
            )
            .then(
                if (onClick != null) {
                    Modifier.graphicsLayer {
                        val s = scaleState.value
                        scaleX = s
                        scaleY = s
                    }
                } else Modifier
            )
            .drawBehind {
                if (refractBlobs && motion != null && originState != null && theme.config.blobIntensity > 0.01f) {
                    val origin = originState.value
                    val blobs = computeBlobs(
                        motion.widthPx.floatValue,
                        motion.heightPx.floatValue,
                        motion.t.value,
                        theme
                    )
                    // 卡片内部光斑不再夸张放大到 0.85，按卡片雾感自然衰减，彻底杜绝刺眼霓虹反光
                    val refractFactor = ((1.22f - cardOpacity * 0.55f).coerceIn(0.45f, 1.35f))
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
                drawRect(brush = mistBrush)
                if (refractBlobs && theme.config.enableSheen && motion != null && motion.sheen.value >= 0f) {
                    val sheen = motion.sheen.value
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (dark) 0.06f else 0.14f),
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
            .border(width = 0.75.dp, brush = borderBrush, shape = shape)
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/** 按下轻微回弹，给所有可点元素统一的“变换感”。 */
fun Modifier.pressScale(scale: Float): Modifier =
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val shape = RoundedCornerShape(50)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 800f),
        label = "btn-press"
    )
    val motion = LocalLiquidMotion.current
    val btnBg = remember(primary, dark, theme.accent, theme.preset.id, theme.cardTop, theme.cardBottom) {
        if (primary) {
            if (theme.preset.id == com.mju.campus.data.AppThemePresets.classicAurora.id &&
                theme.config.accentArgb == com.mju.campus.data.AppThemePresets.classicAurora.defaultAccentArgb
            ) {
                Brush.linearGradient(listOf(LiquidColors.Blue, LiquidColors.Indigo, LiquidColors.Purple))
            } else {
                val edge = lerp(theme.accent, if (dark) Color(0xFF1E2230) else Color(0xFF283044), 0.18f)
                Brush.linearGradient(listOf(theme.accent, edge))
            }
        } else {
            Brush.verticalGradient(
                listOf(
                    theme.cardTop.copy(alpha = if (dark) 0.42f else 0.80f),
                    theme.cardBottom.copy(alpha = if (dark) 0.26f else 0.62f)
                )
            )
        }
    }

    Box(
        modifier
            .pressScale(scale)
            .alpha(if (enabled) 1f else 0.50f)
            .height(50.dp)
            .clip(shape)
            .background(btnBg)
            .drawBehind {
                if (theme.config.enableSheen && motion != null && motion.sheen.value >= 0f) {
                    val sheen = motion.sheen.value
                    drawRect(
                        brush = Brush.linearGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (primary) 0.20f else 0.24f),
                                Color.Transparent
                            ),
                            start = Offset(-200f + sheen * 900f, 0f),
                            end = Offset(60f + sheen * 900f, 120f)
                        )
                    )
                }
            }
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (primary) 0.34f else theme.borderAlpha),
                        Color.White.copy(alpha = if (primary) 0.08f else theme.borderAlpha * 0.22f)
                    )
                ),
                shape = shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (primary) theme.onAccent else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text,
                color = if (primary) theme.onAccent else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 900f),
        label = "icon-press"
    )
    val iconBg = remember(dark, theme.cardTop, theme.cardBottom, theme.config.cardOpacity) {
        Brush.verticalGradient(
            listOf(
                theme.cardTop.copy(alpha = (theme.config.cardOpacity + 0.06f).coerceIn(0.45f, 0.95f)),
                theme.cardBottom.copy(alpha = (theme.config.cardOpacity - 0.12f).coerceIn(0.30f, 0.85f))
            )
        )
    }
    Box(
        modifier
            .pressScale(scale)
            .size(44.dp)
            .clip(CircleShape)
            .background(iconBg)
            .border(0.85.dp, Color.White.copy(alpha = theme.borderAlpha), CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun LiquidTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            GlassIconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = singleLine,
        shape = RoundedCornerShape(16.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = theme.cardTop.copy(alpha = if (dark) 0.34f else 0.76f),
            unfocusedContainerColor = theme.cardTop.copy(alpha = if (dark) 0.22f else 0.56f),
            focusedBorderColor = theme.accent,
            unfocusedBorderColor = Color.White.copy(alpha = theme.borderAlpha),
            focusedLabelColor = theme.accent,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            cursorColor = theme.accent
        ),
        modifier = modifier
    )
}

@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Color.Unspecified
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val effectiveAccent = if (accent == Color.Unspecified) theme.accent else accent
    val shape = RoundedCornerShape(50)
    val chipBg = remember(selected, dark, effectiveAccent, theme.cardTop, theme.cardBottom) {
        if (selected) {
            Brush.horizontalGradient(
                listOf(effectiveAccent.copy(alpha = 0.94f), effectiveAccent.copy(alpha = 0.74f))
            )
        } else {
            Brush.horizontalGradient(
                listOf(
                    theme.cardTop.copy(alpha = if (dark) 0.30f else 0.70f),
                    theme.cardBottom.copy(alpha = if (dark) 0.18f else 0.48f)
                )
            )
        }
    }
    Box(
        modifier
            .height(34.dp)
            .clip(shape)
            .background(chipBg)
            .border(
                0.85.dp,
                if (selected) Color.White.copy(alpha = 0.40f)
                else Color.White.copy(alpha = theme.borderAlpha),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) theme.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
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
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = valueColor)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun GlassTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified
) {
    val resolvedColor = if (color == Color.Unspecified) LocalAppAppearance.current.accent else color
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = resolvedColor,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
fun GlassSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium
    )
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

@Composable
fun LiquidBottomBar(
    tabs: List<LiquidTab>,
    currentRoute: String?,
    onSelect: (String) -> Unit
) {
    val theme = LocalAppAppearance.current
    val dark = theme.isDark
    val density = LocalDensity.current
    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val innerPadding = 4.dp
    val capsuleShape = RoundedCornerShape(50)

    val barBg = remember(dark, theme.navBarTop, theme.navBarBottom) {
        Brush.verticalGradient(
            listOf(
                theme.navBarTop.copy(alpha = if (dark) 0.90f else 0.88f),
                theme.navBarBottom.copy(alpha = if (dark) 0.84f else 0.78f)
            )
        )
    }
    val barRim = remember(dark, theme.borderAlpha) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = theme.borderAlpha * 0.85f),
                Color.Transparent,
                Color.White.copy(alpha = theme.borderAlpha * 0.20f)
            )
        )
    }
    val pillBg = remember(dark, theme.accent, theme.accentSoft) {
        if (dark) {
            Brush.verticalGradient(
                listOf(
                    theme.accent.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.08f)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    theme.accentSoft.copy(alpha = 0.95f),
                    theme.accent.copy(alpha = 0.14f)
                )
            )
        }
    }
    val pillRim = remember(dark, theme.borderAlpha) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.22f else 0.58f),
                Color.Transparent
            )
        )
    }

    // 关键性能修复：滑块索引动画只在 GPU graphicsLayer 阶段读值，60~120fps 滑动全程 0 次重组
    val indicatorProgressState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f),
        label = "tab-indicator-gpu"
    )

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 6.dp)
    ) {
        val cellWidth: Dp = (maxWidth - innerPadding * 2) / tabs.size
        val cellWidthPx = with(density) { cellWidth.toPx() }

        Box(
            Modifier
                .fillMaxWidth()
                .clip(capsuleShape)
                .background(barBg)
                .border(0.65.dp, barRim, capsuleShape)
        ) {
            Box(Modifier.padding(innerPadding)) {
                // 零重组 GPU 滑块胶囊：暗色下带柔和蓝光折射与顶部高光线，丝滑不掉帧
                Box(
                    Modifier
                        .graphicsLayer {
                            translationX = indicatorProgressState.value * cellWidthPx
                        }
                        .width(cellWidth)
                        .height(48.dp)
                        .clip(capsuleShape)
                        .background(pillBg)
                        .border(0.55.dp, pillRim, capsuleShape)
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
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 560f),
                            label = "tab-icon-gpu"
                        )
                        val activeTint = theme.accent
                        val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant
                        Box(
                            Modifier
                                .width(cellWidth)
                                .height(48.dp)
                                .clip(capsuleShape)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClick = { onSelect(tab.route) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.graphicsLayer {
                                    val s = iconScaleState.value
                                    scaleX = s
                                    scaleY = s
                                }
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
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = if (selected) activeTint else inactiveTint,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
