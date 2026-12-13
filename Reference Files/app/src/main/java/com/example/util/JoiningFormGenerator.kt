package com.example.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.data.model.PaymentMethod
import java.io.File

object JoiningFormGenerator {

    const val COMMITTEE_NAME_HEADER = "AMANAH CIRCLE — INTEREST-FREE LOANS & COMMITTEE FUND"
    const val FORM_TITLE = "MEMBERSHIP REGISTRATION FORM"
    const val FORM_SUBTITLE = "Mutual Support • Financial Trust • Interest-Free Loans"
    const val FOOTER_TAGLINE = "Amanah Circle — Mutual Trust, Shared Responsibility."

    const val JOINING_RULES_TEXT =
        "1. I have read, understood, and accepted the rules and regulations of Amanah Circle.\n" +
        "2. I agree to pay my monthly contribution on or before the 5th of every month.\n" +
        "3. If I introduce a new member through my reference, I will take reasonable responsibility for verifying their financial ability and willingness to make regular monthly contributions. My reference does not automatically make me a guarantor for that member.\n" +
        "4. If I receive an interest-free loan, I will repay it according to the installment schedule approved by the committee.\n" +
        "5. I agree to pay my monthly contribution along with my loan installment, if applicable.\n" +
        "6. I understand that loan approval depends on the availability of funds and the committee's decision.\n" +
        "7. I understand that withdrawing my membership does not guarantee immediate repayment of my deposited funds. Refunds are subject to outstanding obligations and the availability and recovery of funds already lent to other members.\n" +
        "8. I understand that ending my membership does not cancel any outstanding loan or financial obligation.\n" +
        "9. I understand that failure to meet my financial obligations may result in membership termination and legal action in accordance with applicable law.\n" +
        "10. I confirm that all information provided in this form is true and correct."

    const val ACCEPTANCE_TEXT =
        "I voluntarily agree to become a member of Amanah Circle and undertake to follow its rules, regulations, and financial obligations."

    fun generateAndShareJoiningForm(
        context: Context,
        name: String = "",
        phone: String = "",
        cnic: String? = null,
        joiningDate: Long = System.currentTimeMillis(),
        monthlyContribution: Long = 0L,
        memberId: Long? = null,
        preferredPaymentMethod: PaymentMethod? = null
    ): File? {
        val result = generateJoiningFormPdfFile(
            context = context,
            name = name,
            phone = phone,
            cnic = cnic,
            joiningDate = joiningDate,
            monthlyContribution = monthlyContribution,
            memberId = memberId,
            preferredPaymentMethod = preferredPaymentMethod
        )
        val file = result.file ?: return null
        PdfReportGenerator.sharePdfFile(
            context = context,
            file = file,
            subject = "Amanah Circle - Membership Registration Form (${name.ifBlank { "New Member" }})",
            chooserTitle = "Share Membership Registration Form PDF"
        )
        return file
    }

    fun generateJoiningFormPdfFile(
        context: Context,
        name: String = "",
        phone: String = "",
        cnic: String? = null,
        joiningDate: Long = System.currentTimeMillis(),
        monthlyContribution: Long = 0L,
        memberId: Long? = null,
        preferredPaymentMethod: PaymentMethod? = null,
        backend: PdfCanvasBackend = AndroidPdfCanvasBackend()
    ): PdfGenerationResult {
        val pageWidth = PdfReportGenerator.PAGE_WIDTH
        val pageHeight = PdfReportGenerator.PAGE_HEIGHT
        val margin = PdfReportGenerator.PAGE_MARGIN
        val contentWidth = pageWidth - (margin * 2f)
        val footerSafeBottom = pageHeight - 46f
        val paint = Paint().apply { isAntiAlias = true }
        val spans = mutableListOf<PdfDrawnSpan>()

        var pageNumber = 1
        var canvas: Canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)

        fun drawTextTracked(text: String, x: Float, y: Float) {
            val width = paint.measureText(text)
            canvas.drawText(text, x, y, paint)
            spans.add(PdfDrawnSpan(pageNumber, text, x, x + width, y))
        }

        fun fittedBlankLine(maxWidth: Float): String {
            val unit = "_"
            val unitW = paint.measureText(unit).coerceAtLeast(1f)
            val count = (maxWidth / unitW).toInt().coerceIn(8, 72)
            return "_".repeat(count)
        }

        fun drawHeader(isFirstPage: Boolean): Float {
            paint.color = Color.parseColor("#006C4C")
            val barHeight = if (isFirstPage) 78f else 48f
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), barHeight, paint)

            paint.color = Color.WHITE
            paint.textSize = if (isFirstPage) 14.5f else 11.5f
            paint.isFakeBoldText = true
            drawTextTracked(COMMITTEE_NAME_HEADER, margin, if (isFirstPage) 28f else 22f)

            if (isFirstPage) {
                paint.textSize = 12f
                paint.isFakeBoldText = true
                drawTextTracked(FORM_TITLE, margin, 48f)

                paint.textSize = 9.5f
                paint.isFakeBoldText = false
                drawTextTracked(FORM_SUBTITLE, margin, 65f)
                return 102f
            } else {
                paint.textSize = 9f
                paint.isFakeBoldText = false
                drawTextTracked("$FORM_TITLE — Page $pageNumber", margin, 38f)
                return 70f
            }
        }

        fun drawFooter() {
            paint.color = Color.parseColor("#888888")
            paint.textSize = 8f
            paint.isFakeBoldText = false
            val footerLines = PdfReportGenerator.wrapTextToLines(
                "Please sign this form and attach the scanned copy to the member profile for official record verification.",
                paint,
                contentWidth
            )
            var fy = pageHeight - 28f
            footerLines.forEach { line ->
                drawTextTracked(line, margin, fy)
                fy += 10.5f
            }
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

        fun drawSectionHeader(title: String) {
            y += 6f
            y = ensureSpace(28f, y)
            paint.color = Color.parseColor("#006C4C")
            paint.textSize = 11.5f
            paint.isFakeBoldText = true
            drawTextTracked(title, margin, y)
            paint.color = Color.parseColor("#D5E3DC")
            paint.strokeWidth = 0.8f
            canvas.drawLine(margin, y + 4f, pageWidth - margin, y + 4f, paint)
            y += 18f
        }

        val labelColWidth = 158f
        val valueX = margin + labelColWidth
        val valueMaxWidth = (pageWidth - margin - valueX).coerceAtLeast(80f)

        fun drawField(label: String, value: String) {
            paint.textSize = 9.8f
            paint.isFakeBoldText = false
            val textToDraw = if (value.isNotBlank()) value else fittedBlankLine(valueMaxWidth)
            val wrappedValues = PdfReportGenerator.wrapTextToLines(textToDraw, paint, valueMaxWidth)
            val needed = wrappedValues.size * 13.5f + 7f
            y = ensureSpace(needed, y)

            paint.isFakeBoldText = true
            paint.color = Color.parseColor("#333333")
            drawTextTracked(label, margin, y)

            paint.isFakeBoldText = false
            paint.color = if (value.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
            wrappedValues.forEachIndexed { idx, line ->
                drawTextTracked(line, valueX, y + idx * 13.5f)
            }
            y += wrappedValues.size * 13.5f + 6.5f
        }

        fun drawCheckboxItem(label: String, checked: Boolean, x: Float, baselineY: Float) {
            val boxSize = 9.5f
            val boxTop = baselineY - boxSize + 1f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            paint.color = Color.parseColor("#333333")
            canvas.drawRect(x, boxTop, x + boxSize, boxTop + boxSize, paint)
            if (checked) {
                paint.color = Color.parseColor("#006C4C")
                paint.strokeWidth = 1.5f
                canvas.drawLine(x + 2f, boxTop + boxSize * 0.52f, x + boxSize * 0.44f, boxTop + boxSize - 2f, paint)
                canvas.drawLine(x + boxSize * 0.44f, boxTop + boxSize - 2f, x + boxSize - 1.5f, boxTop + 2f, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#222222")
            paint.textSize = 9.5f
            paint.isFakeBoldText = false
            drawTextTracked(label, x + boxSize + 6f, baselineY)
        }

        // A. PERSONAL INFORMATION
        drawSectionHeader("A. PERSONAL INFORMATION")
        drawField("Full Name:", name)
        drawField("Father's Name:", "")
        drawField("CNIC Number:", cnic ?: "")
        drawField("Mobile Number:", phone)
        drawField("WhatsApp Number:", "")
        drawField("Residential Address:", "")
        drawField("Occupation / Profession:", "")

        // B. REFERENCE INFORMATION
        drawSectionHeader("B. REFERENCE INFORMATION")
        drawField("Name of Referring Member:", "")
        drawField("Membership ID:", "")
        drawField("Mobile Number:", "")
        drawField("Relationship with Applicant:", "")

        // C. FINANCIAL INFORMATION
        drawSectionHeader("C. FINANCIAL INFORMATION")
        val contribText = if (monthlyContribution > 0L) CurrencyFormatter.formatPkr(monthlyContribution) else ""
        drawField("Monthly Contribution (PKR):", contribText)
        val startText = if (joiningDate > 0L) DateUtils.formatDate(joiningDate) else ""
        drawField("Membership Start Date:", startText)
        drawField("Payment Due Date:", "5th of Every Month")

        y = ensureSpace(44f, y)
        paint.color = Color.parseColor("#333333")
        paint.textSize = 9.8f
        paint.isFakeBoldText = true
        drawTextTracked("Preferred Payment Method:", margin, y)
        y += 15f
        val methodCols = listOf(
            "Cash" to (preferredPaymentMethod == PaymentMethod.CASH),
            "Bank Transfer" to (preferredPaymentMethod == PaymentMethod.BANK_TRANSFER),
            "EasyPaisa" to (preferredPaymentMethod == PaymentMethod.EASYPAISA),
            "JazzCash" to (preferredPaymentMethod == PaymentMethod.JAZZCASH)
        )
        val colStep = contentWidth / 4f
        methodCols.forEachIndexed { idx, (label, checked) ->
            drawCheckboxItem(label, checked, margin + idx * colStep, y)
        }
        y += 16f

        // D. EMERGENCY CONTACT
        drawSectionHeader("D. EMERGENCY CONTACT")
        drawField("Contact Person's Name:", "")
        drawField("Relationship:", "")
        drawField("Mobile Number:", "")

        // E. MEMBER'S DECLARATION AND UNDERTAKING
        drawSectionHeader("E. MEMBER'S DECLARATION AND UNDERTAKING")
        y = ensureSpace(20f, y)
        paint.color = Color.parseColor("#222222")
        paint.textSize = 9.5f
        paint.isFakeBoldText = false
        drawTextTracked("I hereby confirm and agree to the following terms and conditions:", margin, y)
        y += 15f

        val ruleParagraphs = JOINING_RULES_TEXT.split("\n")
        for (rule in ruleParagraphs) {
            paint.textSize = 9.2f
            paint.isFakeBoldText = false
            paint.color = Color.parseColor("#222222")
            val wrapped = PdfReportGenerator.wrapTextToLines(rule, paint, contentWidth - 8f)
            val needed = wrapped.size * 12.5f + 4f
            y = ensureSpace(needed, y)
            wrapped.forEach { line ->
                drawTextTracked(line, margin + 6f, y)
                y += 12.5f
            }
            y += 3f
        }

        // MEMBER'S ACCEPTANCE
        y += 6f
        paint.textSize = 9.5f
        val accLines = PdfReportGenerator.wrapTextToLines(ACCEPTANCE_TEXT, paint, contentWidth)
        y = ensureSpace(accLines.size * 13f + 78f, y)
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 10.5f
        paint.isFakeBoldText = true
        drawTextTracked("MEMBER'S ACCEPTANCE", margin, y)
        y += 15f

        paint.color = Color.parseColor("#222222")
        paint.textSize = 9.5f
        paint.isFakeBoldText = false
        accLines.forEach { line ->
            drawTextTracked(line, margin, y)
            y += 13f
        }

        y += 24f
        val sigLineWidth = 190f
        val leftSigStart = margin
        val leftSigEnd = margin + sigLineWidth
        val rightSigEnd = pageWidth - margin
        val rightSigStart = rightSigEnd - sigLineWidth

        paint.color = Color.parseColor("#444444")
        paint.strokeWidth = 1f
        canvas.drawLine(leftSigStart, y, leftSigEnd, y, paint)
        canvas.drawLine(rightSigStart, y, rightSigEnd, y, paint)

        paint.textSize = 9.5f
        paint.isFakeBoldText = true
        drawTextTracked("Member's Signature", leftSigStart, y + 14f)
        drawTextTracked("Thumb Impression", rightSigStart, y + 14f)
        y += 30f
        paint.isFakeBoldText = false
        drawField("Date:", "")

        // F. COMMITTEE APPROVAL (OFFICE USE ONLY)
        drawSectionHeader("F. COMMITTEE APPROVAL (OFFICE USE ONLY)")
        val memberIdText = if (memberId != null && memberId > 0L) "#$memberId" else ""
        drawField("Membership ID:", memberIdText)

        y = ensureSpace(38f, y)
        paint.color = Color.parseColor("#333333")
        paint.textSize = 9.8f
        paint.isFakeBoldText = true
        drawTextTracked("Application Status:", margin, y)
        drawCheckboxItem("Approved", memberId != null && memberId > 0L, margin + 158f, y)
        drawCheckboxItem("Rejected", false, margin + 265f, y)
        y += 18f

        for (idx in 1..3) {
            y = ensureSpace(38f, y)
            paint.color = Color.parseColor("#222222")
            paint.textSize = 9.5f
            paint.isFakeBoldText = true
            drawTextTracked("Committee Member $idx:", margin, y)
            y += 15f

            paint.color = Color.parseColor("#333333")
            paint.textSize = 9.2f
            paint.isFakeBoldText = false
            val linePart = "______________________"
            drawTextTracked("Name: $linePart", leftSigStart, y)
            drawTextTracked("Signature: $linePart", rightSigStart, y)
            y += 18f
        }

        // REQUIRED DOCUMENTS
        y = ensureSpace(78f, y)
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 10.5f
        paint.isFakeBoldText = true
        drawTextTracked("REQUIRED DOCUMENTS", margin, y)
        y += 16f

        drawCheckboxItem("Copy of CNIC", !cnic.isNullOrBlank(), margin, y)
        y += 16f
        drawCheckboxItem("Member's Photograph (if required)", false, margin, y)
        y += 16f
        drawCheckboxItem("Signed Membership Registration Form", false, margin, y)
        y += 20f

        paint.color = Color.parseColor("#888888")
        paint.strokeWidth = 0.8f
        canvas.drawLine(margin, y, pageWidth - margin, y, paint)
        y += 15f
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 9.5f
        paint.isFakeBoldText = true
        drawTextTracked(FOOTER_TAGLINE, margin, y)

        drawFooter()
        backend.endPage()

        return try {
            val formsDir = File(context.cacheDir, "forms").apply { if (!exists()) mkdirs() }
            val cleanName = if (name.isNotBlank()) name.replace("[^a-zA-Z0-9]".toRegex(), "_").lowercase() else "new_member"
            val file = File(formsDir, "joining_form_${cleanName}_${System.currentTimeMillis()}.pdf")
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
