package com.mju.campus.data.chaoxing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.mju.campus.data.CxQuestion
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WrongBookPdfMode(val label: String, val subtitle: String) {
    FULL_SOLUTION("完整解析版", "每题附我的答案、标准答案、官方解析与 AI 解答"),
    PRACTICE_SHEET("刷题自测版", "前半部分仅题目与答题区，答案与解析汇总到文末")
}

data class WrongBookPdfOptions(
    val title: String = "学习通错题本",
    val subtitle: String = "",
    val mode: WrongBookPdfMode = WrongBookPdfMode.FULL_SOLUTION,
    val includeMyAnswer: Boolean = true,
    val includeAiAnswer: Boolean = true,
    val includeUserNote: Boolean = true
)

/**
 * 原生离线 A4 PDF 错题导出器（基于 `android.graphics.pdf.PdfDocument`，零外部依赖，矢量中文排版）。
 */
object WrongBookPdfExporter {

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN_X = 42f
    private const val MARGIN_TOP = 48f
    private const val MARGIN_BOTTOM = 44f
    private const val CONTENT_W = (PAGE_W - MARGIN_X * 2).toInt()
    private const val BODY_BOTTOM = PAGE_H - MARGIN_BOTTOM

    /** 写入 `cacheDir/exports/` 下的 PDF 文件，可直接经 `FileProvider` 分享或打开。 */
    fun exportToCacheFile(
        context: Context,
        questions: List<CxQuestion>,
        options: WrongBookPdfOptions
    ): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        // 清理旧导出缓存（保留最近 5 份，避免占满缓存）
        dir.listFiles()
            ?.filter { it.name.startsWith("wrongbook_") && it.name.endsWith(".pdf") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(5)
            ?.forEach { runCatching { it.delete() } }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "wrongbook_$stamp.pdf")
        FileOutputStream(file).use { out ->
            exportToStream(questions, options, out)
        }
        return file
    }

    /** 将错题集合排版为标准 A4 PDF 写入任意 [OutputStream]（兼容 SAF `CreateDocument`）。 */
    fun exportToStream(
        questions: List<CxQuestion>,
        options: WrongBookPdfOptions,
        output: OutputStream
    ) {
        require(questions.isNotEmpty()) { "当前没有可导出的错题" }

        val grouped = groupQuestions(questions)
        val doc = PdfDocument()
        val ctx = PageWriter(doc, options.title)
        try {
            ctx.startFirstPage()
            drawCoverHeader(ctx, questions, options)

            // 1. 主体内容（完整解析版直接出答案；刷题自测版只出题目 + 作答留白）
            var globalSeq = 0
            val numbered = ArrayList<Pair<Int, CxQuestion>>(questions.size)
            for ((sectionTitle, items) in grouped) {
                drawSectionHeader(ctx, sectionTitle, items.size)
                for (q in items) {
                    globalSeq++
                    numbered.add(globalSeq to q)
                    drawQuestionBlock(ctx, globalSeq, q, options)
                }
            }

            // 2. 刷题自测版：文末新起一页汇总答案与解析
            if (options.mode == WrongBookPdfMode.PRACTICE_SHEET) {
                ctx.forceNewPage()
                drawAnswerKeyBanner(ctx, numbered.size)
                for ((seq, q) in numbered) {
                    drawAnswerKeyRow(ctx, seq, q, options)
                }
            }

            ctx.finishCurrentPage()
            doc.writeTo(output)
            output.flush()
        } finally {
            doc.close()
        }
    }

    internal fun groupQuestions(questions: List<CxQuestion>): List<Pair<String, List<CxQuestion>>> =
        questions
            .groupBy { q ->
                val course = q.courseName.ifBlank { "未命名课程" }
                val paper = when {
                    q.sourceTitle.isNotBlank() -> q.sourceTitle
                    q.sourceKind == "exam" -> "考试答卷"
                    q.sourceKind == "work" -> "作业答卷"
                    else -> "官方错题集"
                }
                "$course · $paper"
            }
            .toList()
            .sortedBy { it.first }
            .map { (k, list) -> k to list.sortedBy { it.num } }

    internal fun suggestedFileName(options: WrongBookPdfOptions): String {
        val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val suffix = if (options.mode == WrongBookPdfMode.PRACTICE_SHEET) "刷题卷" else "解析版"
        return "学习通错题本_${suffix}_$date.pdf"
    }

    private fun drawCoverHeader(
        w: PageWriter,
        questions: List<CxQuestion>,
        options: WrongBookPdfOptions
    ) {
        val noStdCount = questions.count { !it.hasStandardAnswer }
        val aiCount = questions.count { it.aiAnswer.isNotBlank() }
        val masteredCount = questions.count { it.mastered }
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

        val boxTop = w.y
        val boxH = if (options.subtitle.isNotBlank()) 82f else 68f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5FA") }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4DFEC")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val rect = RectF(MARGIN_X, boxTop, MARGIN_X + CONTENT_W, boxTop + boxH)
        w.canvas.drawRoundRect(rect, 10f, 10f, bgPaint)
        w.canvas.drawRoundRect(rect, 10f, 10f, strokePaint)

        // 左侧装饰竖条
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4E79A7") }
        w.canvas.drawRoundRect(
            RectF(MARGIN_X + 10f, boxTop + 12f, MARGIN_X + 14f, boxTop + boxH - 12f),
            2f, 2f, barPaint
        )

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D2633")
            textSize = 15.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#546273")
            textSize = 9.5f
        }
        var ty = boxTop + 26f
        w.canvas.drawText(
            "${options.title}（${options.mode.label}）",
            MARGIN_X + 24f,
            ty,
            titlePaint
        )
        ty += 16f
        if (options.subtitle.isNotBlank()) {
            w.canvas.drawText(options.subtitle, MARGIN_X + 24f, ty, subPaint)
            ty += 14f
        }
        val stats = "共 ${questions.size} 题  ·  未掌握 ${questions.size - masteredCount} 题  ·  无标答 $noStdCount 题  ·  AI 已解 $aiCount 题  ·  导出于 $dateText"
        w.canvas.drawText(stats, MARGIN_X + 24f, ty, subPaint)

        w.y = boxTop + boxH + 14f
    }

    private fun drawSectionHeader(w: PageWriter, sectionTitle: String, count: Int) {
        w.ensureSpace(34f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4E79A7") }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#233245")
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val countPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6A7A8C")
            textSize = 9.5f
        }
        val layout = w.layoutText(sectionTitle, textPaint, CONTENT_W - 56)
        w.ensureSpace(layout.height + 16f)

        val top = w.y + 4f
        w.canvas.drawRoundRect(
            RectF(MARGIN_X, top + 2f, MARGIN_X + 3.5f, top + layout.height - 1f),
            2f, 2f, barPaint
        )
        w.drawLayout(layout, MARGIN_X + 10f, top)
        val countLabel = "$count 题"
        val cw = countPaint.measureText(countLabel)
        w.canvas.drawText(countLabel, MARGIN_X + CONTENT_W - cw, top + 12f, countPaint)

        val lineY = top + layout.height + 5f
        val linePaint = Paint().apply {
            color = Color.parseColor("#DCE4EE")
            strokeWidth = 0.7f
        }
        w.canvas.drawLine(MARGIN_X, lineY, MARGIN_X + CONTENT_W, lineY, linePaint)
        w.y = lineY + 8f
    }

    private fun drawQuestionBlock(
        w: PageWriter,
        seq: Int,
        q: CxQuestion,
        options: WrongBookPdfOptions
    ) {
        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3B5D82")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val stemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#181D24")
            textSize = 10.5f
        }
        val optionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#394350")
            textSize = 9.8f
        }

        val badges = buildList {
            if (q.typeLabel.isNotBlank()) add(q.typeLabel)
            if (q.score.isNotBlank()) {
                if (q.earnedScore.isNotBlank()) add("得 ${q.earnedScore}/${q.score} 分")
                else add("${q.score} 分")
            }
            if (!q.hasStandardAnswer) add("无标答")
            if (q.partialCorrect) add("半对")
            if (q.mastered) add("已掌握")
        }.joinToString(" · ")
        val headerLine = "第 $seq 题" + if (badges.isNotBlank()) "  [$badges]" else ""

        // 题头 + 题干至少一起排在同页，避免孤行
        val stemLayout = w.layoutText(q.title.trim(), stemPaint, CONTENT_W)
        w.ensureSpace(minOf(stemLayout.height + 24f, 160f))
        w.canvas.drawText(headerLine, MARGIN_X, w.y + 10f, headerPaint)
        w.y += 15f
        w.drawWrappedParagraph(q.title.trim(), stemPaint, MARGIN_X, CONTENT_W, extraAfter = 5f)

        // 选项
        if (q.options.isNotEmpty()) {
            for (opt in q.options) {
                w.drawWrappedParagraph(opt.trim(), optionPaint, MARGIN_X + 12f, CONTENT_W - 12, extraAfter = 2.5f)
            }
            w.y += 3f
        }

        if (options.mode == WrongBookPdfMode.PRACTICE_SHEET) {
            // 刷题模式留出书写横线
            w.ensureSpace(26f)
            val linePaint = Paint().apply {
                color = Color.parseColor("#D5DCE6")
                strokeWidth = 0.6f
            }
            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8A96A6")
                textSize = 8.8f
            }
            w.canvas.drawText("作答：", MARGIN_X, w.y + 11f, labelPaint)
            w.canvas.drawLine(MARGIN_X + 30f, w.y + 13f, MARGIN_X + CONTENT_W, w.y + 13f, linePaint)
            w.y += 22f
        } else {
            // 完整解析模式
            if (options.includeMyAnswer) {
                drawLabeledParagraph(
                    w = w,
                    label = "我的答案：",
                    body = q.myAnswer.ifBlank { "（未作答）" },
                    labelColor = "#C46B1A",
                    bodyColor = "#7A4712"
                )
            }
            drawLabeledParagraph(
                w = w,
                label = "正确答案：",
                body = q.rightAnswer.ifBlank { "（老师未公开标准答案）" },
                labelColor = if (q.hasStandardAnswer) "#1F7A4D" else "#8A96A6",
                bodyColor = if (q.hasStandardAnswer) "#175C3A" else "#738090"
            )
            if (q.analysis.isNotBlank()) {
                drawLabeledParagraph(
                    w = w,
                    label = "官方解析：",
                    body = q.analysis,
                    labelColor = "#4B5A6B",
                    bodyColor = "#3B4654"
                )
            }
            if (options.includeAiAnswer && q.aiAnswer.isNotBlank()) {
                val modelTag = if (q.aiModel.isNotBlank()) "AI 参考解答（${q.aiModel}）：" else "AI 参考解答："
                drawAiCallout(w, modelTag, q.aiAnswer)
            }
            if (options.includeUserNote && q.userNote.isNotBlank()) {
                drawLabeledParagraph(
                    w = w,
                    label = "个人笔记：",
                    body = q.userNote,
                    labelColor = "#6A508F",
                    bodyColor = "#43345A"
                )
            }
        }

        // 题间虚隔线
        w.ensureSpace(10f)
        val sep = Paint().apply {
            color = Color.parseColor("#E6ECF2")
            strokeWidth = 0.6f
        }
        w.canvas.drawLine(MARGIN_X, w.y + 3f, MARGIN_X + CONTENT_W, w.y + 3f, sep)
        w.y += 11f
    }

    private fun drawAnswerKeyBanner(w: PageWriter, count: Int) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EEF3F9") }
        val rect = RectF(MARGIN_X, w.y, MARGIN_X + CONTENT_W, w.y + 34f)
        w.canvas.drawRoundRect(rect, 8f, 8f, bg)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#233245")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        w.canvas.drawText("参考答案与解析汇总（共 $count 题）", MARGIN_X + 14f, w.y + 21f, tp)
        w.y += 44f
    }

    private fun drawAnswerKeyRow(
        w: PageWriter,
        seq: Int,
        q: CxQuestion,
        options: WrongBookPdfOptions
    ) {
        val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2E537A")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val titleHint = q.title.lineSequence().firstOrNull().orEmpty().take(36)
        w.ensureSpace(26f)
        w.canvas.drawText("第 $seq 题 · $titleHint", MARGIN_X, w.y + 10f, headPaint)
        w.y += 14f

        drawLabeledParagraph(
            w = w,
            label = "正确答案：",
            body = q.rightAnswer.ifBlank { "（未公开标准答案）" },
            labelColor = if (q.hasStandardAnswer) "#1F7A4D" else "#8A96A6",
            bodyColor = if (q.hasStandardAnswer) "#175C3A" else "#738090"
        )
        if (options.includeMyAnswer && q.myAnswer.isNotBlank()) {
            drawLabeledParagraph(
                w = w,
                label = "历史误答：",
                body = q.myAnswer,
                labelColor = "#C46B1A",
                bodyColor = "#7A4712"
            )
        }
        if (q.analysis.isNotBlank()) {
            drawLabeledParagraph(
                w = w,
                label = "官方解析：",
                body = q.analysis,
                labelColor = "#4B5A6B",
                bodyColor = "#3B4654"
            )
        }
        if (options.includeAiAnswer && q.aiAnswer.isNotBlank()) {
            val tag = if (q.aiModel.isNotBlank()) "AI 解答（${q.aiModel}）：" else "AI 解答："
            drawAiCallout(w, tag, q.aiAnswer)
        }
        if (options.includeUserNote && q.userNote.isNotBlank()) {
            drawLabeledParagraph(
                w = w,
                label = "个人笔记：",
                body = q.userNote,
                labelColor = "#6A508F",
                bodyColor = "#43345A"
            )
        }
        w.y += 6f
    }

    private fun drawLabeledParagraph(
        w: PageWriter,
        label: String,
        body: String,
        labelColor: String,
        bodyColor: String
    ) {
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(labelColor)
            textSize = 9.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(bodyColor)
            textSize = 9.4f
        }
        val text = "$label${body.trim()}"
        val lines = text.split('\n')
        lines.forEachIndexed { idx, line ->
            val paint = if (idx == 0) labelPaint else bodyPaint
            if (idx == 0 && line.startsWith(label)) {
                val firstLayout = w.layoutText(line, bodyPaint, CONTENT_W - 8)
                w.ensureSpace(minOf(firstLayout.height.toFloat() + 4f, 120f))
                w.drawWrappedParagraph(line, bodyPaint, MARGIN_X + 4f, CONTENT_W - 8, extraAfter = 2.5f)
            } else {
                w.drawWrappedParagraph(line, paint, MARGIN_X + 4f, CONTENT_W - 8, extraAfter = 2.5f)
            }
        }
    }

    private fun drawAiCallout(w: PageWriter, title: String, content: String) {
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3B4E8A")
            textSize = 9.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A354F")
            textSize = 9.2f
        }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C6FA8") }

        w.ensureSpace(26f)
        val titleTop = w.y
        w.canvas.drawRect(MARGIN_X + 4f, titleTop + 1f, MARGIN_X + 6.5f, titleTop + 13f, barPaint)
        w.canvas.drawText(title, MARGIN_X + 12f, titleTop + 11f, titlePaint)
        w.y += 15f

        for (para in content.trim().split('\n')) {
            val clean = para.trim()
            if (clean.isEmpty()) {
                w.y += 3f
                continue
            }
            val startY = w.y
            val pageBefore = w.pageNumber
            w.drawWrappedParagraph(clean, bodyPaint, MARGIN_X + 12f, CONTENT_W - 14, extraAfter = 2.5f)
            if (w.pageNumber == pageBefore) {
                w.canvas.drawRect(MARGIN_X + 4f, startY, MARGIN_X + 6.5f, w.y - 2f, barPaint)
            }
        }
        w.y += 3f
    }

    /** 逐页流式排版器：自动维护页眉、页脚与跨页断行。 */
    private class PageWriter(
        private val doc: PdfDocument,
        private val docTitle: String
    ) {
        var pageNumber: Int = 0
            private set
        private var currentPage: PdfDocument.Page? = null
        lateinit var canvas: Canvas
            private set
        var y: Float = MARGIN_TOP

        private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8C98A8")
            textSize = 8.2f
        }
        private val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8C98A8")
            textSize = 8.2f
        }
        private val chromeLinePaint = Paint().apply {
            color = Color.parseColor("#E5EBF2")
            strokeWidth = 0.5f
        }

        fun startFirstPage() {
            openPage()
        }

        fun forceNewPage() {
            finishCurrentPage()
            openPage()
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > BODY_BOTTOM) {
                forceNewPage()
            }
        }

        fun layoutText(text: String, paint: TextPaint, widthPx: Int): StaticLayout =
            StaticLayout.Builder
                .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2.2f, 1.0f)
                .setIncludePad(false)
                .build()

        fun drawLayout(layout: StaticLayout, x: Float, top: Float) {
            canvas.save()
            canvas.translate(x, top)
            layout.draw(canvas)
            canvas.restore()
        }

        /** 自动跨页绘制长段落，避免超长题干或 AI 解析在页底被截断。 */
        fun drawWrappedParagraph(
            text: String,
            paint: TextPaint,
            x: Float,
            widthPx: Int,
            extraAfter: Float
        ) {
            if (text.isBlank()) return
            val fullLayout = layoutText(text, paint, widthPx)
            if (y + fullLayout.height <= BODY_BOTTOM) {
                drawLayout(fullLayout, x, y)
                y += fullLayout.height + extraAfter
                return
            }
            // 按视觉行拆分跨页绘制，绝不吞字
            var lineIdx = 0
            val totalLines = fullLayout.lineCount
            while (lineIdx < totalLines) {
                val lineH = (fullLayout.getLineBottom(lineIdx) - fullLayout.getLineTop(lineIdx)).toFloat()
                if (y + lineH > BODY_BOTTOM) {
                    forceNewPage()
                }
                val start = fullLayout.getLineStart(lineIdx)
                val end = fullLayout.getLineEnd(lineIdx)
                val slice = text.substring(start, end).trimEnd('\n')
                val single = layoutText(slice, paint, widthPx)
                drawLayout(single, x, y)
                y += single.height
                lineIdx++
            }
            y += extraAfter
        }

        private fun openPage() {
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
            val page = doc.startPage(info)
            currentPage = page
            canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            if (pageNumber > 1) {
                canvas.drawText(docTitle, MARGIN_X, 26f, headerPaint)
                canvas.drawLine(MARGIN_X, 32f, MARGIN_X + CONTENT_W, 32f, chromeLinePaint)
            }
            y = MARGIN_TOP
        }

        fun finishCurrentPage() {
            val page = currentPage ?: return
            canvas.drawLine(MARGIN_X, PAGE_H - 30f, MARGIN_X + CONTENT_W, PAGE_H - 30f, chromeLinePaint)
            val footer = "第 $pageNumber 页  ·  由闽江校园通生成"
            val fw = footerPaint.measureText(footer)
            canvas.drawText(footer, (PAGE_W - fw) / 2f, PAGE_H - 16f, footerPaint)
            doc.finishPage(page)
            currentPage = null
        }
    }
}
