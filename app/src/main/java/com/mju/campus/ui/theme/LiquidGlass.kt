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

private fun computeBlobs(w: Float, h: Float, t: Float, dark: Boolean): List<AmbientBlob> {
    if (w <= 0f || h <= 0f) return emptyList()
    val drift = (t - 0.5f) * w * 0.20f
    return listOf(
        AmbientBlob(
            Offset(w * 0.08f + drift, h * 0.10f),
            w * 0.62f, LiquidColors.Teal,
            if (dark) 0.34f else 0.62f
        ),
        AmbientBlob(
            Offset(w * 0.94f - drift, h * 0.20f),
            w * 0.68f, LiquidColors.Purple,
            if (dark) 0.30f else 0.58f
        ),
        AmbientBlob(
            Offset(w * 0.18f, h * 0.60f - drift * 0.6f),
            w * 0.72f, LiquidColors.Blue,
            if (dark) 0.24f else 0.44f
        ),
        AmbientBlob(
            Offset(w * 0.96f, h * 0.84f + drift * 0.5f),
            w * 0.62f, LiquidColors.Pink,
            if (dark) 0.22f else 0.40f
        )
    )
}

@Composable
fun LiquidBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val transition = rememberInfiniteTransition(label = "liquid-bg")
    val tState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "liquid-t"
    )
    val sheenState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "liquid-sheen"
    )
    val widthPx = remember { mutableFloatStateOf(0f) }
    val heightPx = remember { mutableFloatStateOf(0f) }
    val motion = remember(tState, sheenState) {
        LiquidMotionState(tState, sheenState, widthPx, heightPx)
    }
    val bgBrush = remember(dark) {
        if (dark) {
            Brush.verticalGradient(listOf(Color(0xFF04060B), Color(0xFF0A0E1A), Color(0xFF120D18)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFFE6F0FF), Color(0xFFF1ECFF), Color(0xFFFFEFF4)))
        }
    }

    Box(
        modifier
            .background(bgBrush)
            .onSizeChanged {
                widthPx.floatValue = it.width.toFloat()
                heightPx.floatValue = it.height.toFloat()
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val blobs = computeBlobs(size.width, size.height, motion.t.value, dark)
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
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val motion = LocalLiquidMotion.current
    val originState = remember { mutableStateOf(Offset.Zero) }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 仅在 graphicsLayer 阶段读值，避免按压回弹触发卡片子树重组
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.972f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "card-press"
    )

    val cardBgBrush = remember(dark) {
        Brush.verticalGradient(
            listOf(
                if (dark) Color(0xFF232733).copy(alpha = 0.58f) else Color.White.copy(alpha = 0.50f),
                if (dark) Color(0xFF12151E).copy(alpha = 0.42f) else Color.White.copy(alpha = 0.26f)
            )
        )
    }
    val borderBrush = remember(dark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.24f else 0.70f),
                Color.White.copy(alpha = if (dark) 0.05f else 0.14f),
                Color.White.copy(alpha = if (dark) 0.08f else 0.18f)
            )
        )
    }
    val mistBrush = remember(dark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = if (dark) 0.10f else 0.34f),
                Color.Transparent
            ),
            endY = 180f
        )
    }
    val tintBrush = remember(tint) {
        if (tint == Color.Transparent) null
        else Brush.linearGradient(
            listOf(tint.copy(alpha = 0.16f), Color.Transparent),
            start = Offset.Zero,
            end = Offset(600f, 600f)
        )
    }

    Box(
        modifier
            .onGloballyPositioned {
                val p = it.localToRoot(Offset.Zero)
                val old = originState.value
                if (kotlin.math.abs(old.x - p.x) > 0.5f || kotlin.math.abs(old.y - p.y) > 0.5f) {
                    originState.value = p
                }
            }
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
                if (motion != null) {
                    val origin = originState.value
                    val blobs = computeBlobs(
                        motion.widthPx.floatValue,
                        motion.heightPx.floatValue,
                        motion.t.value,
                        dark
                    )
                    for (blob in blobs) {
                        val local = blob.center - origin
                        val r = blob.radius * 1.25f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    blob.color.copy(alpha = (blob.alpha * 1.55f).coerceAtMost(0.85f)),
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
                val sheen = motion?.sheen?.value ?: 0f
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
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val shape = RoundedCornerShape(50)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 800f),
        label = "btn-press"
    )
    val motion = LocalLiquidMotion.current
    val btnBg = remember(primary, dark) {
        if (primary) {
            Brush.linearGradient(listOf(LiquidColors.Blue, LiquidColors.Indigo, LiquidColors.Purple))
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.20f else 0.70f),
                    Color.White.copy(alpha = if (dark) 0.08f else 0.38f)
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
                val sheen = motion?.sheen?.value ?: 0f
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = if (primary) 0.22f else 0.30f), Color.Transparent),
                        start = Offset(-200f + sheen * 900f, 0f),
                        end = Offset(60f + sheen * 900f, 120f)
                    )
                )
            }
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (primary) 0.42f else if (dark) 0.20f else 0.62f),
                        Color.White.copy(alpha = if (primary) 0.10f else if (dark) 0.04f else 0.12f)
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
                    tint = if (primary) Color.White else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text,
                color = if (primary) Color.White else MaterialTheme.colorScheme.onSurface,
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
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 900f),
        label = "icon-press"
    )
    val iconBg = remember(dark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.18f else 0.70f),
                Color.White.copy(alpha = if (dark) 0.08f else 0.40f)
            )
        )
    }
    Box(
        modifier
            .pressScale(scale)
            .size(44.dp)
            .clip(CircleShape)
            .background(iconBg)
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.22f else 0.9f), CircleShape)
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
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = singleLine,
        shape = RoundedCornerShape(16.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White.copy(alpha = if (dark) 0.12f else 0.52f),
            unfocusedContainerColor = Color.White.copy(alpha = if (dark) 0.08f else 0.34f),
            focusedBorderColor = LiquidColors.Blue,
            unfocusedBorderColor = Color.White.copy(alpha = if (dark) 0.18f else 0.70f),
            focusedLabelColor = LiquidColors.Blue,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            cursorColor = LiquidColors.Blue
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
    accent: Color = LiquidColors.Blue
) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val shape = RoundedCornerShape(50)
    val chipBg = remember(selected, dark, accent) {
        if (selected) {
            Brush.horizontalGradient(listOf(accent.copy(alpha = 0.92f), accent.copy(alpha = 0.62f)))
        } else {
            Brush.horizontalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.12f else 0.52f),
                    Color.White.copy(alpha = if (dark) 0.06f else 0.30f)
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
                1.dp,
                if (selected) Color.White.copy(alpha = 0.55f)
                else Color.White.copy(alpha = if (dark) 0.16f else 0.72f),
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
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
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
    color: Color = LiquidColors.Blue
) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = color,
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
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val density = LocalDensity.current
    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val innerPadding = 4.dp
    val capsuleShape = RoundedCornerShape(50)

    val barBg = remember(dark) {
        Brush.verticalGradient(
            listOf(
                if (dark) Color(0xFF1A1F2E).copy(alpha = 0.86f) else Color.White.copy(alpha = 0.72f),
                if (dark) Color(0xFF10131D).copy(alpha = 0.78f) else Color.White.copy(alpha = 0.58f)
            )
        )
    }
    val barRim = remember(dark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.22f else 0.52f),
                Color.Transparent,
                Color.White.copy(alpha = if (dark) 0.06f else 0.10f)
            )
        )
    }
    val pillBg = remember(dark) {
        if (dark) {
            Brush.verticalGradient(
                listOf(
                    LiquidColors.Blue.copy(alpha = 0.26f),
                    Color.White.copy(alpha = 0.10f)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(0xFFEAF3FF).copy(alpha = 0.90f),
                    Color(0xFFDCEBFF).copy(alpha = 0.74f)
                )
            )
        }
    }
    val pillRim = remember(dark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.24f else 0.65f),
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
                        val activeTint = if (dark) Color(0xFF5EB0FF) else LiquidColors.Blue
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

