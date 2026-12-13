package com.example.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.CommitteeRulesData
import java.io.File

object CommitteeRulesPdfGenerator {

    fun generateAndShareRulesPdf(context: Context, isUrdu: Boolean): File? {
        val result = generateRulesPdfFile(context = context, isUrdu = isUrdu)
        val file = result.file ?: return null
        val subject = if (isUrdu) {
            "Amanah Circle - Committee Rules (Urdu)"
        } else {
            "Amanah Circle - Committee Rules & Regulations"
        }
        PdfReportGenerator.sharePdfFile(
            context = context,
            file = file,
            subject = subject,
            chooserTitle = "Share Committee Rules PDF"
        )
        return file
    }

    fun generateRulesPdfFile(
        context: Context,
        isUrdu: Boolean,
        backend: PdfCanvasBackend = AndroidPdfCanvasBackend()
    ): PdfGenerationResult {
        val pageWidth = PdfReportGenerator.PAGE_WIDTH
        val pageHeight = PdfReportGenerator.PAGE_HEIGHT
        val margin = PdfReportGenerator.PAGE_MARGIN
        val contentWidth = pageWidth - (margin * 2f)
        val footerSafeBottom = pageHeight - 44f
        val spans = mutableListOf<PdfDrawnSpan>()

        val baseTypeface = if (isUrdu) {
            runCatching { ResourcesCompat.getFont(context, R.font.noto_naskh_arabic) }
                .getOrNull() ?: Typeface.DEFAULT
        } else {
            Typeface.DEFAULT
        }

        val paint = Paint().apply {
            isAntiAlias = true
            typeface = baseTypeface
        }
        val textPaint = TextPaint(paint).apply {
            typeface = baseTypeface
        }

        var pageNumber = 1
        var canvas: Canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)

        fun buildStaticLayout(text: String, widthPx: Int, fontSize: Float, bold: Boolean, color: Int): StaticLayout {
            textPaint.color = color
            textPaint.textSize = fontSize
            textPaint.isFakeBoldText = bold
            textPaint.typeface = baseTypeface
            val dir = if (isUrdu) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
            return StaticLayout.Builder.obtain(text, 0, text.length, textPaint, widthPx.coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(dir)
                .setLineSpacing(2.5f, 1.08f)
                .setIncludePad(false)
                .build()
        }

        fun drawStaticLayoutBlock(
            text: String,
            x: Float,
            yTop: Float,
            width: Float,
            fontSize: Float,
            bold: Boolean,
            color: Int
        ): Float {
            val layout = buildStaticLayout(text, width.toInt(), fontSize, bold, color)
            canvas.save()
            canvas.translate(x, yTop)
            layout.draw(canvas)
            canvas.restore()

            for (lineIdx in 0 until layout.lineCount) {
                val start = layout.getLineStart(lineIdx)
                val end = layout.getLineEnd(lineIdx)
                val lineStr = text.substring(start, end).trimEnd('\n')
                val left = (x + layout.getLineLeft(lineIdx)).coerceAtLeast(margin)
                val right = (x + layout.getLineRight(lineIdx)).coerceAtMost(pageWidth - margin)
                val baseline = yTop + layout.getLineBaseline(lineIdx)
                if (lineStr.isNotEmpty()) {
                    spans.add(PdfDrawnSpan(pageNumber, lineStr, left, right, baseline))
                }
            }
            return layout.height.toFloat()
        }

        fun drawTextTracked(text: String, x: Float, y: Float) {
            val width = paint.measureText(text)
            canvas.drawText(text, x, y, paint)
            spans.add(PdfDrawnSpan(pageNumber, text, x, x + width, y))
        }

        fun drawHeader(isFirstPage: Boolean): Float {
            paint.color = Color.parseColor("#006C4C")
            val barHeight = if (isFirstPage) 78f else 46f
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), barHeight, paint)

            val title = if (isUrdu) CommitteeRulesData.URDU_MAIN_TITLE else CommitteeRulesData.ENGLISH_MAIN_TITLE
            val subtitle = if (isUrdu) CommitteeRulesData.URDU_SUBTITLE else CommitteeRulesData.ENGLISH_SUBTITLE

            if (isFirstPage) {
                drawStaticLayoutBlock(title, margin, 14f, contentWidth, 16f, true, Color.WHITE)
                drawStaticLayoutBlock(subtitle, margin, 42f, contentWidth, 10.5f, false, Color.WHITE)
                return 96f
            } else {
                paint.color = Color.WHITE
                paint.textSize = 10f
                paint.isFakeBoldText = false
                drawStaticLayoutBlock("$title — Page $pageNumber", margin, 14f, contentWidth, 11f, true, Color.WHITE)
                return 64f
            }
        }

        fun drawFooter() {
            paint.color = Color.parseColor("#888888")
            paint.textSize = 8f
            paint.isFakeBoldText = false
            val footer = if (isUrdu) {
                "${CommitteeRulesData.URDU_CLOSING_SLOGAN}  |  Page $pageNumber"
            } else {
                "${CommitteeRulesData.ENGLISH_CLOSING_SLOGAN}  |  Page $pageNumber"
            }
            drawStaticLayoutBlock(footer, margin, pageHeight - 30f, contentWidth, 8.5f, false, Color.parseColor("#666666"))
        }

        fun ensureSpace(neededHeight: Float, currentY: Float): Float {
            if (currentY + neededHeight <= footerSafeBottom) return currentY
            drawFooter()
            backend.endPage()
            pageNumber++
            canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)
            return drawHeader(isFirstPage = false)
        }

        var y = drawHeader(isFirstPage = true)

        for (section in CommitteeRulesData.sections) {
            val heading = if (isUrdu) {
                if (section.number != null) "${section.number}. ${section.urduTitle}" else section.urduTitle
            } else {
                if (section.number != null) "${section.number}. ${section.englishTitle}" else section.englishTitle
            }
            val headingLayout = buildStaticLayout(heading, contentWidth.toInt(), 12.2f, true, Color.parseColor("#006C4C"))
            y = ensureSpace(headingLayout.height + 14f, y)

            y += 6f
            drawStaticLayoutBlock(heading, margin, y, contentWidth, 12.2f, true, Color.parseColor("#006C4C"))
            y += headingLayout.height + 4f

            paint.color = Color.parseColor("#D5E3DC")
            paint.strokeWidth = 0.8f
            canvas.drawLine(margin, y, pageWidth - margin, y, paint)
            y += 8f

            val paragraphs = if (isUrdu) section.urduParagraphs else section.englishParagraphs
            for (para in paragraphs) {
                val horizontalPad = if (para.isHighlight) 10f else 0f
                val blockWidth = (contentWidth - horizontalPad * 2f).coerceAtLeast(80f)
                val paraColor = Color.parseColor("#222222")
                val paraSize = if (isUrdu) 10.5f else 9.6f
                val paraLayout = buildStaticLayout(para.text, blockWidth.toInt(), paraSize, para.isHighlight, paraColor)
                val blockHeight = paraLayout.height + if (para.isHighlight) 14f else 0f

                y = ensureSpace(blockHeight + 6f, y)

                if (para.isHighlight) {
                    paint.color = Color.parseColor("#EEF6F2")
                    canvas.drawRect(margin, y, pageWidth - margin, y + blockHeight, paint)
                    paint.color = Color.parseColor("#006C4C")
                    paint.strokeWidth = 1.2f
                    val accentX = if (isUrdu) pageWidth - margin else margin
                    canvas.drawLine(accentX, y, accentX, y + blockHeight, paint)
                    drawStaticLayoutBlock(para.text, margin + horizontalPad, y + 7f, blockWidth, paraSize, false, paraColor)
                    y += blockHeight + 6f
                } else {
                    drawStaticLayoutBlock(para.text, margin, y, blockWidth, paraSize, false, paraColor)
                    y += paraLayout.height + 5f
                }
            }
            y += 6f
        }

        // Closing tagline banner
        val closingText = if (isUrdu) CommitteeRulesData.URDU_CLOSING_SLOGAN else CommitteeRulesData.ENGLISH_CLOSING_SLOGAN
        y = ensureSpace(36f, y)
        y += 6f
        paint.color = Color.parseColor("#006C4C")
        paint.strokeWidth = 0.8f
        canvas.drawLine(margin, y, pageWidth - margin, y, paint)
        y += 8f
        drawStaticLayoutBlock(closingText, margin, y, contentWidth, 11f, true, Color.parseColor("#006C4C"))

        drawFooter()
        backend.endPage()

        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { if (!exists()) mkdirs() }
            val langTag = if (isUrdu) "ur" else "en"
            val file = File(reportsDir, "amanah_circle_rules_${langTag}_${System.currentTimeMillis()}.pdf")
            backend.writeTo(file)
            backend.close()
            PdfGenerationResult(
                file = file,
                pageCount = pageNumber,
                drawnSpans = spans,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                margin = margin
            )
        } catch (_: Exception) {
            backend.close()
            PdfGenerationResult(
                file = null,
                pageCount = pageNumber,
                drawnSpans = spans,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                margin = margin
            )
        }
    }
}
