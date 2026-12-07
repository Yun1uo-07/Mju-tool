package com.mju.campus.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.mju.campus.data.ResolvedWidgetPalette
import com.mju.campus.data.Semester
import com.mju.campus.data.WidgetDayColumn
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.data.WidgetWeekItem
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 本周 / 七天课表小组件「时间网格视图」高分 Canvas 渲染器。
 *
 * 对标 App 内完整课表的视觉布局：
 * - 左侧固定节次与上下课时间轴（`1..10`，有晚课自动扩展至 `12` 节）；
 * - 右侧按周几分列，绘有柔和网格线与上午/下午/晚间分界线；
 * - 课程块严格按 `startPeriod..endPeriod` 跨节定位，无课时段直接留白，何时有空一目了然。
 *
 * 桌面 `RemoteViews` 与 App 内「装扮工坊」实时预览共用本渲染器，确保所见即所得；
 * 桌面模式下严格控制总像素预算（与玻璃底图合计 ≤ 190,000 px / ~760 KB），安全避开 Binder 1MB 上限。
 */
object WidgetWeekGridRenderer {

    const val REMOTE_GRID_PIXEL_BUDGET = 145_000.0
    const val REMOTE_BACKDROP_PIXEL_BUDGET = 45_000.0
    const val PREVIEW_GRID_PIXEL_BUDGET = 320_000.0

    private const val MAX_LONG_EDGE_PX = 760
    private const val MIN_EDGE_PX = 120

    /** 明快柔和的课表色板（参考经典时间轴课表高辨识配色，深浅玻璃底均清晰）。 */
    private val COURSE_COLORS = intArrayOf(
        0xEA6897F7.toInt(), // 晴空蓝
        0xEA16A962.toInt(), // 翡翠绿
        0xEAF5977B.toInt(), // 珊瑚橘
        0xEAD28EC7.toInt(), // 丁香紫
        0xEAF28BA3.toInt(), // 樱花粉
        0xEA77C653.toInt(), // 嫩芽绿
        0xEA5BBDF5.toInt(), // 冰川青
        0xEACD8612.toInt()  // 琥珀金
    )

    private const val CONFLICT_COLOR = 0xEBD93848.toInt()

    /**
     * 计算网格需要展示的总节数：
     * 默认展示 10 节（上午 1-4、下午 5-8、晚间 9-10），若本周有第 11-12 节晚课则自动扩展至对应节数（上限 12）。
     */
    fun resolveDisplayPeriods(
        columns: List<WidgetDayColumn>,
        periodTimes: List<Pair<String, String>> = Semester.periodTimes
    ): Int {
        val maxCourseEnd = columns.flatMap { it.items }.maxOfOrNull { it.endPeriod } ?: 0
        val maxAvailable = periodTimes.size.coerceIn(10, 12)
        return max(10, maxCourseEnd).coerceIn(10, maxAvailable)
    }

    fun renderTimeGridBitmap(
        columns: List<WidgetDayColumn>,
        periodTimes: List<Pair<String, String>>,
        palette: ResolvedWidgetPalette,
        style: WidgetStyleConfig,
        widthDp: Int,
        heightDp: Int,
        is7Day: Boolean,
        maxPixelBudget: Double = REMOTE_GRID_PIXEL_BUDGET
    ): Bitmap {
        val safeWdp = widthDp.coerceIn(120, 600)
        val safeHdp = heightDp.coerceIn(100, 600)
        val aspect = safeWdp.toDouble() / safeHdp.toDouble()
        val budget = maxPixelBudget.coerceIn(40_000.0, 420_000.0)
        val idealW = kotlin.math.sqrt(budget * aspect)
        val idealH = idealW / aspect
        val clampScale = min(1.0, MAX_LONG_EDGE_PX.toDouble() / max(idealW, idealH))
        val bmpW = (idealW * clampScale).roundToInt().coerceIn(MIN_EDGE_PX, MAX_LONG_EDGE_PX)
        val bmpH = (idealH * clampScale).roundToInt().coerceIn(MIN_EDGE_PX, MAX_LONG_EDGE_PX)
        val pxPerDp = bmpW.toFloat() / safeWdp.toFloat()

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val dayCount = if (is7Day) 7 else 5
        val activeCols = columns.take(dayCount)
        val displayPeriods = resolveDisplayPeriods(activeCols, periodTimes)

        val w = bmpW.toFloat()
        val h = bmpH.toFloat()
        val headerH = (h * 0.068f).coerceIn(15f * pxPerDp, 22f * pxPerDp)
        val timeColW = w * (if (is7Day) 0.125f else 0.155f)
        val gridW = (w - timeColW).coerceAtLeast(1f)
        val dayColW = gridW / dayCount.toFloat()
        val rowH = ((h - headerH) / displayPeriods.toFloat()).coerceAtLeast(1f)
        val textScale = style.textScale.coerceIn(0.85f, 1.20f)

        val dark = palette.isDarkSurface

        // 1) 今日列底色柔光高亮
        activeCols.forEachIndexed { idx, col ->
            if (col.isToday) {
                val left = timeColW + idx * dayColW
                val todayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.todayColBgArgb
                }
                val r = (5f * pxPerDp).coerceAtMost(dayColW * 0.25f)
                canvas.drawRoundRect(
                    RectF(left + pxPerDp * 0.5f, 0f, left + dayColW - pxPerDp * 0.5f, h),
                    r,
                    r,
                    todayPaint
                )
            }
        }

        // 2) 柔和网格线 + 午休/晚间分界线
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = max(0.8f, 0.65f * pxPerDp)
            color = if (dark) 0x26FFFFFF else 0x1D16181D
            pathEffect = DashPathEffect(floatArrayOf(3.2f * pxPerDp, 2.8f * pxPerDp), 0f)
        }
        val solidDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = max(1.0f, 0.9f * pxPerDp)
            color = if (dark) 0x3DFFFFFF else 0x2E16181D
        }

        // 顶栏下方细分隔线
        canvas.drawLine(0f, headerH, w, headerH, solidDividerPaint)

        // 纵向分列虚线
        for (c in 0 until dayCount) {
            val x = timeColW + c * dayColW
            val paint = if (c == 0) solidDividerPaint else dashPaint
            canvas.drawLine(x, if (c == 0) 0f else headerH, x, h, paint)
        }

        // 横向节次线（第 4 节、第 8 节后使用实线区分上午/下午/晚间）
        for (p in 1 until displayPeriods) {
            val y = headerH + p * rowH
            val isSessionBreak = (p == 4 || p == 8)
            val paint = if (isSessionBreak) solidDividerPaint else dashPaint
            val startX = if (isSessionBreak) 0f else timeColW
            canvas.drawLine(startX, y, w, y, paint)
        }

        // 3) 顶栏周几标签
        val shortLabels7 = listOf("一", "二", "三", "四", "五", "六", "日")
        val dayHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = (if (is7Day) 8.8f else 9.5f) * pxPerDp * min(textScale, 1.08f)
        }
        val headerFm = dayHeaderPaint.fontMetrics
        val headerBaseline = headerH / 2f - (headerFm.ascent + headerFm.descent) / 2f
        for (idx in 0 until dayCount) {
            val col = activeCols.getOrNull(idx)
            val label = if (is7Day) shortLabels7.getOrElse(idx) { "" }
            else col?.dayLabel ?: "周${shortLabels7.getOrElse(idx) { "" }}"
            dayHeaderPaint.color = if (col?.isToday == true) palette.accentText else palette.secondaryText
            val cx = timeColW + idx * dayColW + dayColW / 2f
            canvas.drawText(label, cx, headerBaseline, dayHeaderPaint)
        }

        // 4) 左侧时间轴（节次号 + 上下课时间）
        val periodNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = palette.primaryText
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = min(rowH * 0.34f, (if (is7Day) 8.4f else 9.2f) * pxPerDp * min(textScale, 1.06f))
        }
        val periodTimePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = palette.mutedText
            textSize = min(rowH * 0.22f, (if (is7Day) 5.8f else 6.4f) * pxPerDp * min(textScale, 1.05f))
        }
        val showEndTime = rowH >= periodNumPaint.textSize + periodTimePaint.textSize * 2.55f
        val showStartTime = rowH >= periodNumPaint.textSize + periodTimePaint.textSize * 1.45f
        val timeCenterX = timeColW / 2f

        for (p in 1..displayPeriods) {
            val rowTop = headerH + (p - 1) * rowH
            val times = periodTimes.getOrNull(p - 1)
            val startStr = times?.first.orEmpty()
            val endStr = times?.second.orEmpty()

            if (showEndTime && startStr.isNotBlank() && endStr.isNotBlank()) {
                val numH = periodNumPaint.textSize
                val tH = periodTimePaint.textSize
                val gap = rowH * 0.045f
                val totalBlockH = numH + gap + tH + gap * 0.7f + tH
                var cursorTop = rowTop + (rowH - totalBlockH) / 2f

                val numFm = periodNumPaint.fontMetrics
                canvas.drawText(
                    p.toString(),
                    timeCenterX,
                    cursorTop - numFm.ascent,
                    periodNumPaint
                )
                cursorTop += numH + gap

                val tFm = periodTimePaint.fontMetrics
                canvas.drawText(startStr, timeCenterX, cursorTop - tFm.ascent, periodTimePaint)
                cursorTop += tH + gap * 0.7f
                canvas.drawText(endStr, timeCenterX, cursorTop - tFm.ascent, periodTimePaint)
            } else if (showStartTime && startStr.isNotBlank()) {
                val numH = periodNumPaint.textSize
                val tH = periodTimePaint.textSize
                val gap = rowH * 0.06f
                val totalBlockH = numH + gap + tH
                var cursorTop = rowTop + (rowH - totalBlockH) / 2f

                val numFm = periodNumPaint.fontMetrics
                canvas.drawText(p.toString(), timeCenterX, cursorTop - numFm.ascent, periodNumPaint)
                cursorTop += numH + gap
                val tFm = periodTimePaint.fontMetrics
                canvas.drawText(startStr, timeCenterX, cursorTop - tFm.ascent, periodTimePaint)
            } else {
                val numFm = periodNumPaint.fontMetrics
                val base = rowTop + rowH / 2f - (numFm.ascent + numFm.descent) / 2f
                canvas.drawText(p.toString(), timeCenterX, base, periodNumPaint)
            }
        }

        // 5) 课程色块（按 startPeriod..endPeriod 精准跨节定位）
        val insetX = (if (is7Day) 1.3f else 2.0f) * pxPerDp
        val insetY = 1.4f * pxPerDp
        val cardRadius = (if (is7Day) 4.8f else 6.0f) * pxPerDp
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = max(0.75f, 0.65f * pxPerDp)
            color = 0x38FFFFFF
        }

        val baseCourseTextPx = (if (is7Day) 7.2f else 8.4f) * pxPerDp * textScale.coerceIn(0.88f, 1.12f)
        val cardTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = baseCourseTextPx
        }

        activeCols.forEachIndexed { dayIdx, col ->
            val colLeft = timeColW + dayIdx * dayColW
            col.items.forEach { item ->
                val startP = item.startPeriod.coerceIn(1, displayPeriods)
                val endP = item.endPeriod.coerceIn(startP, displayPeriods)

                val left = colLeft + insetX
                val right = colLeft + dayColW - insetX
                val top = headerH + (startP - 1) * rowH + insetY
                val bottom = headerH + endP * rowH - insetY
                if (right - left < 4f || bottom - top < 4f) return@forEach

                val rect = RectF(left, top, right, bottom)
                val fillColor = if (item.isConflict) {
                    CONFLICT_COLOR
                } else {
                    val idx = Math.floorMod(item.colorIndex, COURSE_COLORS.size)
                    COURSE_COLORS[idx]
                }
                cardPaint.color = fillColor
                canvas.drawRoundRect(rect, cardRadius, cardRadius, cardPaint)
                canvas.drawRoundRect(rect, cardRadius, cardRadius, cardStrokePaint)

                // 绘制卡片内文字（课程名加粗 + 可选 @教室）
                val padX = (if (is7Day) 2.2f else 3.2f) * pxPerDp
                val padY = (if (is7Day) 2.2f else 3.0f) * pxPerDp
                val availW = (rect.width() - padX * 2f).roundToInt().coerceAtLeast(1)
                val availH = (rect.height() - padY * 2f).coerceAtLeast(1f)

                val spanCount = (endP - startP + 1)
                cardTextPaint.textSize = when {
                    spanCount == 1 -> min(baseCourseTextPx * 0.90f, availH * 0.62f)
                    else -> baseCourseTextPx
                }.coerceAtLeast(5.5f * pxPerDp)

                val content = SpannableStringBuilder().apply {
                    val nameStart = length
                    append(item.courseName)
                    setSpan(
                        StyleSpan(Typeface.BOLD),
                        nameStart,
                        length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    if (style.showLocation && item.location.isNotBlank()) {
                        append("\n")
                        val locStart = length
                        append("@")
                        append(item.location)
                        setSpan(
                            RelativeSizeSpan(0.86f),
                            locStart,
                            length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        setSpan(
                            ForegroundColorSpan(0xEBFFFFFF.toInt()),
                            locStart,
                            length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }

                val lineH = (cardTextPaint.fontMetrics.descent - cardTextPaint.fontMetrics.ascent) * 1.12f
                val maxLines = (availH / max(1f, lineH)).toInt().coerceAtLeast(1)

                val layout = StaticLayout.Builder
                    .obtain(content, 0, content.length, cardTextPaint, availW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.08f)
                    .setIncludePad(false)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setMaxLines(maxLines)
                    .build()

                canvas.save()
                canvas.clipRect(left + padX * 0.5f, top + padY * 0.5f, right - padX * 0.5f, bottom - padY * 0.5f)
                canvas.translate(left + padX, top + padY)
                layout.draw(canvas)
                canvas.restore()
            }
        }

        return bitmap
    }

    /** 装扮工坊实时预览用的示例课表数据（清晰展现空余时段与跨节色块）。 */
    fun samplePreviewColumns(is7Day: Boolean): List<WidgetDayColumn> {
        val base = listOf(
            WidgetDayColumn(
                dayOfWeek = 1, dayLabel = "周一", isToday = false, totalBlockCount = 2,
                items = listOf(
                    WidgetWeekItem("5-6", "实用美术基础", "工B311", colorIndex = 5, isConflict = false, startPeriod = 5, endPeriod = 6),
                    WidgetWeekItem("7-8", "思想道德与法治", "3A216", colorIndex = 7, isConflict = false, startPeriod = 7, endPeriod = 8)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 2, dayLabel = "周二", isToday = false, totalBlockCount = 1,
                items = listOf(
                    WidgetWeekItem("5-6", "大学英语1", "1B201", colorIndex = 3, isConflict = false, startPeriod = 5, endPeriod = 6)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 3, dayLabel = "周三", isToday = true, totalBlockCount = 2,
                items = listOf(
                    WidgetWeekItem("1-2", "传播学概论", "3A605", colorIndex = 4, isConflict = false, startPeriod = 1, endPeriod = 2),
                    WidgetWeekItem("3-4", "大学体育(舞蹈)", "体育馆", colorIndex = 6, isConflict = false, startPeriod = 3, endPeriod = 4)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 4, dayLabel = "周四", isToday = false, totalBlockCount = 2,
                items = listOf(
                    WidgetWeekItem("1-2", "广告学概论", "2B101", colorIndex = 1, isConflict = false, startPeriod = 1, endPeriod = 2),
                    WidgetWeekItem("7-8", "思想道德与法治", "3A216", colorIndex = 7, isConflict = false, startPeriod = 7, endPeriod = 8)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 5, dayLabel = "周五", isToday = false, totalBlockCount = 3,
                items = listOf(
                    WidgetWeekItem("1-2", "大学英语1", "1B201", colorIndex = 3, isConflict = false, startPeriod = 1, endPeriod = 2),
                    WidgetWeekItem("3-4", "中国文学经典", "3A402", colorIndex = 2, isConflict = false, startPeriod = 3, endPeriod = 4),
                    WidgetWeekItem("5-7", "市场营销学", "工B509", colorIndex = 0, isConflict = false, startPeriod = 5, endPeriod = 7)
                )
            )
        )
        if (!is7Day) return base
        return base + listOf(
            WidgetDayColumn(
                dayOfWeek = 6, dayLabel = "周六", isToday = false, totalBlockCount = 1,
                items = listOf(
                    WidgetWeekItem("3-4", "创新创业选修", "2A105", colorIndex = 1, isConflict = false, startPeriod = 3, endPeriod = 4)
                )
            ),
            WidgetDayColumn(dayOfWeek = 7, dayLabel = "周日", isToday = false, totalBlockCount = 0, items = emptyList())
        )
    }
}
