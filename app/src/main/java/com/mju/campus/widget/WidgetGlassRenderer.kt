package com.mju.campus.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.SizeF
import com.mju.campus.data.ResolvedWidgetPalette
import com.mju.campus.data.WidgetPaletteResolver
import com.mju.campus.data.WidgetStyleConfig
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 桌面小组件「液态玻璃」动态底图渲染器。
 *
 * 与 App 内的 `LiquidGlass.kt` 保持同一套视觉语言：
 * 圆角裁切 -> 可选相册模糊底图 -> 双段半透玻璃底色 -> 极光径向光斑 ->
 * 顶部白雾 + 斜向高光扫光 -> 左上到右下的高光玻璃描边。
 *
 * 产物 Bitmap 按像素预算自适应分辨率（严格控制在 ~750KB 内），安全避开 RemoteViews 的 Binder 1MB 限制，
 * 且同时供桌面 RemoteViews 与 App 内装扮工坊实时预览复用，确保「所见即所得」。
 */
object WidgetGlassRenderer {

    /**
     * 按总像素预算自适应分辨率：宽条组件（如 4×1 / 4×2）长边可达 ~640px，
     * 方形组件（4×4）约 430×430px，单张 ARGB_8888 严格控制在 ~750KB 内，
     * 既确保桌面高分屏圆角与玻璃描边丝滑清晰，又绝不触碰 Binder 1MB IPC 上限。
     */
    private const val MAX_PIXEL_BUDGET = 190_000.0
    private const val MAX_LONG_EDGE_PX = 680
    private const val MIN_EDGE_PX = 120

    data class RenderedGlassBackdrop(
        val bitmap: Bitmap,
        val palette: ResolvedWidgetPalette
    )

    fun isSystemNight(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    /** 读取启动器上报的小组件尺寸（dp），优先读取 Android 12+ 精确尺寸列表，失败时回退到默认尺寸。 */
    @Suppress("DEPRECATION")
    fun resolveWidgetSizeDp(
        mgr: AppWidgetManager,
        widgetId: Int,
        defaultWidthDp: Int,
        defaultHeightDp: Int
    ): Pair<Int, Int> {
        val opts = runCatching { mgr.getAppWidgetOptions(widgetId) }.getOrNull()
        if (opts != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sizes: ArrayList<SizeF>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                opts.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            } else {
                opts.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            }
            val exact = sizes?.firstOrNull { it.width >= 48f && it.height >= 40f }
            if (exact != null) {
                return exact.width.roundToInt() to exact.height.roundToInt()
            }
        }
        val w = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val h = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        val safeW = if (w >= 48) w else defaultWidthDp
        val safeH = if (h >= 40) h else defaultHeightDp
        return safeW to safeH
    }

    fun renderBackdrop(
        context: Context,
        rawStyle: WidgetStyleConfig,
        widthDp: Int,
        heightDp: Int,
        isSystemNight: Boolean = isSystemNight(context),
        maxPixelBudget: Double = MAX_PIXEL_BUDGET
    ): RenderedGlassBackdrop {
        val style = rawStyle.normalized()
        val safeWdp = widthDp.coerceIn(72, 600)
        val safeHdp = heightDp.coerceIn(56, 600)

        val aspect = safeWdp.toDouble() / safeHdp.toDouble()
        val budget = maxPixelBudget.coerceIn(24_000.0, MAX_PIXEL_BUDGET)
        val idealW = kotlin.math.sqrt(budget * aspect)
        val idealH = idealW / aspect
        val clampScale = min(1.0, MAX_LONG_EDGE_PX.toDouble() / max(idealW, idealH))
        val bmpW = (idealW * clampScale).roundToInt().coerceIn(MIN_EDGE_PX, MAX_LONG_EDGE_PX)
        val bmpH = (idealH * clampScale).roundToInt().coerceIn(MIN_EDGE_PX, MAX_LONG_EDGE_PX)
        val pxPerDp = bmpW.toFloat() / safeWdp.toFloat()

        // 读取可选自定义相册图并计算亮度，供 AUTO 文字反色判断
        val loadedPhoto = if (style.customPhotoPath.isNotBlank()) {
            WidgetPhotoManager.loadPhoto(style.customPhotoPath, maxSide = 320)
        } else {
            null
        }
        val photoLuminance = loadedPhoto?.let { WidgetPhotoManager.computeAverageLuminance(it) }
        val palette = WidgetPaletteResolver.resolve(
            rawStyle = style,
            isSystemNight = isSystemNight,
            photoLuminance = photoLuminance
        )

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = bmpW.toFloat()
        val h = bmpH.toFloat()
        val rect = RectF(0f, 0f, w, h)
        val radiusPx = (style.cornerRadiusDp * pxPerDp).coerceAtMost(min(w, h) * 0.48f)

        val clipPath = Path().apply {
            addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
        }

        canvas.save()
        canvas.clipPath(clipPath)

        // 1) 自定义相册背景 + 离线 StackBlur + 压暗/调色蒙版
        if (loadedPhoto != null) {
            drawPhotoBackdrop(canvas, loadedPhoto, w, h, style, palette)
            loadedPhoto.recycle()
        }

        // 2) 基础液态玻璃双段渐变底色（有相册底图时适度降低覆盖浓度，让模糊照片透出来）
        val effectiveBaseOpacity = if (loadedPhoto != null) {
            (style.bgOpacity * 0.42f).coerceIn(0f, 0.72f)
        } else {
            style.bgOpacity
        }
        if (effectiveBaseOpacity > 0.005f) {
            val topColor = WidgetPaletteResolver.withAlpha(palette.effectiveBgRgb, effectiveBaseOpacity)
            val bottomColor = WidgetPaletteResolver.withAlpha(
                palette.effectiveBgRgb,
                effectiveBaseOpacity * 0.80f
            )
            val basePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = LinearGradient(0f, 0f, 0f, h, topColor, bottomColor, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(rect, basePaint)
        }

        // 3) 液态极光折射光斑（复刻 LiquidGlass.kt 的 Teal / Purple / Accent / Pink 氛围光）
        if (style.ambientGlow > 0.01f) {
            drawAmbientBlobs(canvas, w, h, style, palette)
        }

        // 4) 顶部白雾 + 斜向玻璃扫光高光
        if (style.glassSheen > 0.01f) {
            drawGlassSheen(canvas, rect, w, h, style.glassSheen, palette.isDarkSurface)
        }

        canvas.restore()

        // 5) 玻璃高光描边（左上亮白 -> 中段通透 -> 右下柔光，与 GlassCard 一致）
        if (style.borderOpacity > 0.01f) {
            val strokePx = (1.35f * pxPerDp).coerceIn(1.5f, 3.5f)
            val inset = strokePx / 2f
            val borderRect = RectF(inset, inset, w - inset, h - inset)
            val borderRadius = (radiusPx - inset).coerceAtLeast(0f)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = strokePx
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(palette.borderTopArgb, palette.borderMidArgb, palette.borderBottomArgb),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(borderRect, borderRadius, borderRadius, borderPaint)
        }

        return RenderedGlassBackdrop(bitmap = bitmap, palette = palette)
    }

    private fun drawPhotoBackdrop(
        canvas: Canvas,
        photo: Bitmap,
        w: Float,
        h: Float,
        style: WidgetStyleConfig,
        palette: ResolvedWidgetPalette
    ) {
        val toDraw = if (style.photoBlurRadius > 0) {
            // 先缩放到 ~160px 再跑 StackBlur，速度极快且高半径下更柔滑
            val blurLong = 160
            val scale = blurLong.toFloat() / max(photo.width, photo.height).coerceAtLeast(1)
            val small = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    photo,
                    max(2, (photo.width * scale).roundToInt()),
                    max(2, (photo.height * scale).roundToInt()),
                    true
                )
            } else {
                photo
            }
            val blurred = WidgetPhotoManager.stackBlur(small, style.photoBlurRadius)
            if (small !== photo) small.recycle()
            blurred
        } else {
            photo
        }

        // Center-Crop 贴满圆角画布
        val srcW = toDraw.width.toFloat()
        val srcH = toDraw.height.toFloat()
        val targetAspect = w / h
        val srcAspect = srcW / srcH
        val srcRect = if (srcAspect > targetAspect) {
            val cropW = (srcH * targetAspect).roundToInt().coerceAtMost(toDraw.width)
            val left = (toDraw.width - cropW) / 2
            Rect(left, 0, left + cropW, toDraw.height)
        } else {
            val cropH = (srcW / targetAspect).roundToInt().coerceAtMost(toDraw.height)
            val top = (toDraw.height - cropH) / 2
            Rect(0, top, toDraw.width, top + cropH)
        }
        val dstRect = RectF(0f, 0f, w, h)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(toDraw, srcRect, dstRect, bmpPaint)
        if (toDraw !== photo) toDraw.recycle()

        // 压暗 / 调色蒙版，保证任意照片上文字都清晰
        if (style.photoScrimOpacity > 0.005f) {
            val scrimColor = WidgetPaletteResolver.withAlpha(
                palette.effectiveBgRgb,
                style.photoScrimOpacity
            )
            canvas.drawColor(scrimColor)
        }
    }

    private fun drawAmbientBlobs(
        canvas: Canvas,
        w: Float,
        h: Float,
        style: WidgetStyleConfig,
        palette: ResolvedWidgetPalette
    ) {
        val intensity = style.ambientGlow
        val dark = palette.isDarkSurface
        val baseScale = if (dark) 0.28f else 0.34f
        val maxDim = max(w, h)

        data class Blob(val cx: Float, val cy: Float, val r: Float, val rgb: Int, val weight: Float)

        val blobs = listOf(
            Blob(w * 0.10f, h * 0.12f, maxDim * 0.62f, 0xFF64D2FF.toInt(), 1.0f),
            Blob(w * 0.92f, h * 0.18f, maxDim * 0.64f, 0xFFBF5AF2.toInt(), 0.92f),
            Blob(w * 0.22f, h * 0.88f, maxDim * 0.66f, style.accentColorArgb, 0.85f),
            Blob(w * 0.94f, h * 0.90f, maxDim * 0.56f, 0xFFFF375F.toInt(), 0.72f)
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (blob in blobs) {
            val alpha = (baseScale * blob.weight * intensity).coerceIn(0f, 0.52f)
            if (alpha <= 0.005f) continue
            paint.shader = RadialGradient(
                blob.cx,
                blob.cy,
                blob.r.coerceAtLeast(1f),
                WidgetPaletteResolver.withAlpha(blob.rgb, alpha),
                WidgetPaletteResolver.withAlpha(blob.rgb, 0f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(blob.cx, blob.cy, blob.r, paint)
        }
    }

    private fun drawGlassSheen(
        canvas: Canvas,
        rect: RectF,
        w: Float,
        h: Float,
        sheen: Float,
        dark: Boolean
    ) {
        // 顶部柔和白雾
        val mistAlpha = (if (dark) 0.14f else 0.38f) * sheen
        val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.48f,
                WidgetPaletteResolver.withAlpha(Color.WHITE, mistAlpha),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, mistPaint)

        // 斜向镜面扫光
        val streakAlpha = (if (dark) 0.10f else 0.22f) * sheen
        val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                w * 0.05f, 0f, w * 0.75f, h,
                intArrayOf(
                    Color.TRANSPARENT,
                    WidgetPaletteResolver.withAlpha(Color.WHITE, streakAlpha),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.22f, 0.48f, 0.74f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, streakPaint)
    }
}
