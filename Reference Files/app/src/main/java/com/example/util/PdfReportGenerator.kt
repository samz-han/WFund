package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

data class PdfColumnSpec(
    val weight: Float,
    val alignRight: Boolean = false
)

data class PdfDrawnSpan(
    val page: Int,
    val text: String,
    val left: Float,
    val right: Float,
    val baselineY: Float
)

data class PdfGenerationResult(
    val file: File?,
    val pageCount: Int,
    val drawnSpans: List<PdfDrawnSpan>,
    val pageWidth: Int,
    val pageHeight: Int,
    val margin: Float
)

interface PdfCanvasBackend {
    fun beginPage(width: Int, height: Int, pageNumber: Int): Canvas
    fun endPage()
    fun writeTo(file: File)
    fun close()
}

class AndroidPdfCanvasBackend : PdfCanvasBackend {
    private val document = PdfDocument()
    private var currentPage: PdfDocument.Page? = null

    override fun beginPage(width: Int, height: Int, pageNumber: Int): Canvas {
        val pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNumber).create()
        val page = document.startPage(pageInfo)
        currentPage = page
        return page.canvas
    }

    override fun endPage() {
        currentPage?.let { document.finishPage(it) }
        currentPage = null
    }

    override fun writeTo(file: File) {
        FileOutputStream(file).use { out ->
            document.writeTo(out)
        }
    }

    override fun close() {
        document.close()
    }
}

object PdfReportGenerator {

    const val PAGE_WIDTH = 595 // A4 width at 72 dpi
    const val PAGE_HEIGHT = 842 // A4 height at 72 dpi
    const val PAGE_MARGIN = 36f
    const val CELL_HORIZONTAL_PADDING = 5f

    /**
     * Wraps text strictly using [Paint.measureText] and [Paint.breakText] so every returned
     * line fits within [maxWidth]. Never truncates with "..".
     */
    fun wrapTextToLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int? = null
    ): List<String> {
        val safeMaxWidth = maxWidth.coerceAtLeast(12f)
        val rawText = text.ifEmpty { "" }
        if (rawText.isEmpty()) return listOf("")

        val result = mutableListOf<String>()
        val paragraphs = rawText.split("\n")

        for (para in paragraphs) {
            if (para.isEmpty()) {
                result.add("")
                continue
            }
            val words = para.trim().split(Regex("\\s+"))
            var currentLine = ""

            for (word in words) {
                if (word.isEmpty()) continue
                val candidate = if (currentLine.isEmpty()) word else "$currentLine $word"
                if (paint.measureText(candidate) <= safeMaxWidth) {
                    currentLine = candidate
                } else {
                    if (currentLine.isNotEmpty()) {
                        result.add(currentLine)
                        currentLine = ""
                    }
                    // If single word is wider than maxWidth, break it at exact measured boundaries
                    var remaining = word
                    while (remaining.isNotEmpty() && paint.measureText(remaining) > safeMaxWidth) {
                        val count = paint.breakText(remaining, true, safeMaxWidth, null).coerceAtLeast(1)
                        result.add(remaining.substring(0, count))
                        remaining = remaining.substring(count)
                    }
                    currentLine = remaining
                }
            }
            if (currentLine.isNotEmpty()) {
                result.add(currentLine)
            }
        }

        val nonEmpty = if (result.isEmpty()) listOf("") else result
        return if (maxLines != null && nonEmpty.size > maxLines) {
            nonEmpty.take(maxLines)
        } else {
            nonEmpty
        }
    }

    fun generateAndSharePdf(
        context: Context,
        reportTitle: String,
        subTitle: String,
        headers: List<String>,
        rows: List<List<String>>,
        totalsSummary: List<Pair<String, String>> = emptyList(),
        columns: List<PdfColumnSpec>? = null
    ): File? {
        val res = generateReportPdfFile(
            context = context,
            reportTitle = reportTitle,
            subTitle = subTitle,
            headers = headers,
            rows = rows,
            totalsSummary = totalsSummary,
            columns = columns
        )
        val file = res.file ?: return null
        sharePdfFile(context, file, reportTitle, "Share PDF Report")
        return file
    }

    fun sharePdfFile(context: Context, file: File, subject: String, chooserTitle: String) {
        val fileUri = FileProvider.getUriForFile(
            context,
            "com.amanahcircle.app.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, fileUri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun generateReportPdfFile(
        context: Context,
        reportTitle: String,
        subTitle: String,
        headers: List<String>,
        rows: List<List<String>>,
        totalsSummary: List<Pair<String, String>> = emptyList(),
        columns: List<PdfColumnSpec>? = null,
        backend: PdfCanvasBackend = AndroidPdfCanvasBackend()
    ): PdfGenerationResult {
        val paint = Paint().apply { isAntiAlias = true }
        val spans = mutableListOf<PdfDrawnSpan>()

        val tableMargin = PAGE_MARGIN
        val tableWidth = PAGE_WIDTH - (tableMargin * 2f)
        val numCols = headers.size.coerceAtLeast(1)

        val resolvedCols: List<PdfColumnSpec> = if (columns != null && columns.size == numCols) {
            val sumWeights = columns.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.01f)
            columns.map { it.copy(weight = it.weight / sumWeights) }
        } else {
            List(numCols) { PdfColumnSpec(1f / numCols, false) }
        }

        val colWidths = resolvedCols.map { it.weight * tableWidth }
        val colLefts = FloatArray(numCols)
        var runningX = tableMargin
        for (i in 0 until numCols) {
            colLefts[i] = runningX
            runningX += colWidths[i]
        }

        val footerSafeBottom = PAGE_HEIGHT - 44f
        var pageNumber = 1
        var canvas: Canvas = backend.beginPage(PAGE_WIDTH, PAGE_HEIGHT, pageNumber)

        fun drawTextTracked(
            text: String,
            x: Float,
            y: Float,
            alignRight: Boolean = false
        ) {
            val width = paint.measureText(text)
            if (alignRight) {
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText(text, x, y, paint)
                paint.textAlign = Paint.Align.LEFT
                spans.add(PdfDrawnSpan(pageNumber, text, x - width, x, y))
            } else {
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(text, x, y, paint)
                spans.add(PdfDrawnSpan(pageNumber, text, x, x + width, y))
            }
        }

        fun drawPageFooter() {
            paint.color = Color.parseColor("#888888")
            paint.textSize = 8f
            paint.isFakeBoldText = false
            paint.textAlign = Paint.Align.LEFT
            val footerLines = wrapTextToLines(
                "Confidential — For Amanah Circle Interest-Free Loans and Committee Fund administration only.",
                paint,
                tableWidth,
                maxLines = 1
            )
            drawTextTracked(footerLines.first(), tableMargin, PAGE_HEIGHT - 20f)
        }

        fun drawPageHeader(isFirstPage: Boolean): Float {
            paint.color = Color.parseColor("#006C4C")
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 70f, paint)

            paint.color = Color.WHITE
            paint.textSize = 15.5f
            paint.isFakeBoldText = true
            drawTextTracked("AMANAH CIRCLE — INTEREST-FREE LOANS & COMMITTEE FUND", tableMargin, 34f)

            paint.textSize = 8.5f
            paint.isFakeBoldText = false
            val metaText = "Private Administrator Register  |  Generated: ${DateUtils.formatDateTime(System.currentTimeMillis())}  |  Page $pageNumber"
            val metaLines = wrapTextToLines(metaText, paint, tableWidth, maxLines = 1)
            drawTextTracked(metaLines.first(), tableMargin, 54f)

            var y = 94f
            if (isFirstPage) {
                paint.color = Color.parseColor("#191C1A")
                paint.textSize = 13.5f
                paint.isFakeBoldText = true
                val titleLines = wrapTextToLines(reportTitle.uppercase(), paint, tableWidth, maxLines = 3)
                for (line in titleLines) {
                    drawTextTracked(line, tableMargin, y)
                    y += 16f
                }

                if (subTitle.isNotBlank()) {
                    paint.color = Color.parseColor("#555555")
                    paint.textSize = 9.5f
                    paint.isFakeBoldText = false
                    val subLines = wrapTextToLines(subTitle, paint, tableWidth, maxLines = 3)
                    for (line in subLines) {
                        drawTextTracked(line, tableMargin, y)
                        y += 13f
                    }
                    y += 4f
                } else {
                    y += 4f
                }
            }

            // Table Header Bar (supports wrapping headers up to 2 lines cleanly)
            paint.textSize = 9f
            paint.isFakeBoldText = true
            val headerCellLines = headers.mapIndexed { i, h ->
                val innerWidth = (colWidths[i] - CELL_HORIZONTAL_PADDING * 2f).coerceAtLeast(10f)
                wrapTextToLines(h, paint, innerWidth, maxLines = 2)
            }
            val maxHeaderLines = headerCellLines.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val headerHeight = 8f + maxHeaderLines * 11.5f + 6f

            paint.color = Color.parseColor("#E8F5E9")
            canvas.drawRect(tableMargin, y, PAGE_WIDTH - tableMargin, y + headerHeight, paint)

            paint.color = Color.parseColor("#006C4C")
            headerCellLines.forEachIndexed { i, lines ->
                val isRight = resolvedCols[i].alignRight
                val anchorX = if (isRight) {
                    colLefts[i] + colWidths[i] - CELL_HORIZONTAL_PADDING
                } else {
                    colLefts[i] + CELL_HORIZONTAL_PADDING
                }
                lines.forEachIndexed { lineIdx, lineText ->
                    val baselineY = y + 14f + (lineIdx * 11.5f)
                    drawTextTracked(lineText, anchorX, baselineY, alignRight = isRight)
                }
            }
            y += headerHeight
            return y
        }

        var currentY = drawPageHeader(isFirstPage = true)

        val cellTextSize = 8.5f
        val lineHeight = 11f
        val cellTopPad = 5f
        val cellBottomPad = 5f

        rows.forEachIndexed { index, row ->
            paint.textSize = cellTextSize
            paint.isFakeBoldText = false

            val cellWrappedLines = List(numCols) { colIdx ->
                val raw = row.getOrNull(colIdx) ?: ""
                val innerWidth = (colWidths[colIdx] - CELL_HORIZONTAL_PADDING * 2f).coerceAtLeast(10f)
                wrapTextToLines(raw, paint, innerWidth, maxLines = 2)
            }
            val maxLinesInRow = cellWrappedLines.maxOf { it.size }.coerceAtLeast(1)
            val rowHeight = cellTopPad + (maxLinesInRow * lineHeight) + cellBottomPad

            if (currentY + rowHeight > footerSafeBottom) {
                drawPageFooter()
                backend.endPage()
                pageNumber++
                canvas = backend.beginPage(PAGE_WIDTH, PAGE_HEIGHT, pageNumber)
                currentY = drawPageHeader(isFirstPage = false)
            }

            paint.color = if (index % 2 == 0) Color.WHITE else Color.parseColor("#F9FAF9")
            canvas.drawRect(tableMargin, currentY, PAGE_WIDTH - tableMargin, currentY + rowHeight, paint)

            paint.color = Color.parseColor("#222222")
            paint.textSize = cellTextSize
            paint.isFakeBoldText = false

            cellWrappedLines.forEachIndexed { colIdx, lines ->
                val isRight = resolvedCols[colIdx].alignRight
                val anchorX = if (isRight) {
                    colLefts[colIdx] + colWidths[colIdx] - CELL_HORIZONTAL_PADDING
                } else {
                    colLefts[colIdx] + CELL_HORIZONTAL_PADDING
                }
                lines.forEachIndexed { lineIdx, lineText ->
                    val baselineY = currentY + cellTopPad + 8.5f + (lineIdx * lineHeight)
                    drawTextTracked(lineText, anchorX, baselineY, alignRight = isRight)
                }
            }

            paint.color = Color.parseColor("#E0E0E0")
            paint.strokeWidth = 0.5f
            canvas.drawLine(tableMargin, currentY + rowHeight, PAGE_WIDTH - tableMargin, currentY + rowHeight, paint)
            currentY += rowHeight
        }

        // Totals / Summary Box: labels on left, values right-aligned to the table edge
        if (totalsSummary.isNotEmpty()) {
            val summaryBoxPadding = 10f
            val summaryRowStep = 17f
            val summaryHeight = (totalsSummary.size * summaryRowStep) + 14f

            if (currentY + 12f + summaryHeight > footerSafeBottom) {
                drawPageFooter()
                backend.endPage()
                pageNumber++
                canvas = backend.beginPage(PAGE_WIDTH, PAGE_HEIGHT, pageNumber)
                currentY = drawPageHeader(isFirstPage = false)
            }

            currentY += 12f
            paint.color = Color.parseColor("#F0F4F1")
            canvas.drawRect(tableMargin, currentY, PAGE_WIDTH - tableMargin, currentY + summaryHeight, paint)

            var summaryY = currentY + 18f
            val labelLeftX = tableMargin + summaryBoxPadding
            val valueRightX = PAGE_WIDTH - tableMargin - summaryBoxPadding

            totalsSummary.forEach { (label, value) ->
                paint.color = Color.parseColor("#006C4C")
                paint.textSize = 9.5f

                paint.isFakeBoldText = false
                val valueLines = wrapTextToLines(value, paint, tableWidth * 0.45f, maxLines = 1)
                val valueWidth = paint.measureText(valueLines.first())

                paint.isFakeBoldText = true
                val maxLabelWidth = (valueRightX - valueWidth - 12f - labelLeftX).coerceAtLeast(40f)
                val labelLines = wrapTextToLines(label, paint, maxLabelWidth, maxLines = 1)
                drawTextTracked(labelLines.first(), labelLeftX, summaryY, alignRight = false)

                paint.isFakeBoldText = false
                drawTextTracked(valueLines.first(), valueRightX, summaryY, alignRight = true)
                summaryY += summaryRowStep
            }
        }

        drawPageFooter()
        backend.endPage()

        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { if (!exists()) mkdirs() }
            val cleanTitle = reportTitle.replace("[^a-zA-Z0-9]".toRegex(), "_").lowercase()
            val file = File(reportsDir, "${cleanTitle}_${System.currentTimeMillis()}.pdf")
            backend.writeTo(file)
            backend.close()
            PdfGenerationResult(
                file = file,
                pageCount = pageNumber,
                drawnSpans = spans,
                pageWidth = PAGE_WIDTH,
                pageHeight = PAGE_HEIGHT,
                margin = tableMargin
            )
        } catch (_: Exception) {
            backend.close()
            PdfGenerationResult(
                file = null,
                pageCount = pageNumber,
                drawnSpans = spans,
                pageWidth = PAGE_WIDTH,
                pageHeight = PAGE_HEIGHT,
                margin = tableMargin
            )
        }
    }
}
