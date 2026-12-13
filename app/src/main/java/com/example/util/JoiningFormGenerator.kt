package com.example.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.data.model.PaymentMethod
import java.io.File

object JoiningFormGenerator {

    const val COMMITTEE_NAME_HEADER = "WELFARE FUND — INTEREST-FREE LOANS & COMMITTEE FUND"
    const val FORM_TITLE = "MEMBERSHIP REGISTRATION FORM"
    const val FORM_SUBTITLE = "Mutual Support • Financial Trust • Interest-Free Loans"
    const val FOOTER_TAGLINE = "Welfare Fund — Mutual Trust, Shared Responsibility."

    const val JOINING_RULES_TEXT =
        "1. I have read, understood, and accepted the rules and regulations of Welfare Fund.\n" +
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
        "I voluntarily agree to become a member of Welfare Fund and undertake to follow its rules, regulations, and financial obligations."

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
            subject = "Welfare Fund - Membership Registration Form (${name.ifBlank { "New Member" }})",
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
        val margin = 24f
        val contentWidth = pageWidth - (margin * 2f)
        val paint = Paint().apply { isAntiAlias = true }
        val spans = mutableListOf<PdfDrawnSpan>()

        val pageNumber = 1
        val canvas: Canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)

        fun drawTextTracked(text: String, x: Float, y: Float) {
            val width = paint.measureText(text)
            canvas.drawText(text, x, y, paint)
            spans.add(PdfDrawnSpan(pageNumber, text, x, x + width, y))
        }

        fun fittedBlankLine(maxWidth: Float): String {
            val unitW = paint.measureText("_").coerceAtLeast(1f)
            val count = (maxWidth / unitW).toInt().coerceIn(8, 72)
            return "_".repeat(count)
        }

        // Compact single-page header bar
        paint.color = Color.parseColor("#006C4C")
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 52f, paint)

        paint.color = Color.WHITE
        paint.textSize = 11.5f
        paint.isFakeBoldText = true
        drawTextTracked(COMMITTEE_NAME_HEADER, margin, 19f)

        paint.textSize = 10f
        paint.isFakeBoldText = true
        drawTextTracked(FORM_TITLE, margin, 34f)

        paint.textSize = 8f
        paint.isFakeBoldText = false
        drawTextTracked(FORM_SUBTITLE, margin, 45f)

        var y = 65f

        fun drawSectionHeader(title: String) {
            y += 4f
            paint.color = Color.parseColor("#006C4C")
            paint.textSize = 9.4f
            paint.isFakeBoldText = true
            drawTextTracked(title, margin, y)
            paint.color = Color.parseColor("#D5E3DC")
            paint.strokeWidth = 0.7f
            canvas.drawLine(margin, y + 3f, pageWidth - margin, y + 3f, paint)
            y += 13f
        }

        fun drawSingleField(label: String, value: String, labelWidth: Float = 118f) {
            paint.textSize = 8.4f
            paint.isFakeBoldText = false
            val valX = margin + labelWidth
            val valMaxW = (pageWidth - margin - valX).coerceAtLeast(60f)
            val textToDraw = if (value.isNotBlank()) value else fittedBlankLine(valMaxW)
            val wrapped = PdfReportGenerator.wrapTextToLines(textToDraw, paint, valMaxW)

            paint.isFakeBoldText = true
            paint.color = Color.parseColor("#333333")
            drawTextTracked(label, margin, y)

            paint.isFakeBoldText = false
            paint.color = if (value.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
            wrapped.forEachIndexed { idx, line ->
                drawTextTracked(line, valX, y + idx * 10.5f)
            }
            y += wrapped.size * 10.5f + 2.5f
        }

        val colGap = 14f
        val halfColWidth = (contentWidth - colGap) / 2f
        val rightColX = margin + halfColWidth + colGap

        fun drawFieldPair(
            leftLabel: String,
            leftValue: String,
            rightLabel: String,
            rightValue: String,
            leftLabelWidth: Float = 102f,
            rightLabelWidth: Float = 98f
        ) {
            paint.textSize = 8.3f
            paint.isFakeBoldText = false

            val leftValX = margin + leftLabelWidth
            val leftValMaxW = (halfColWidth - leftLabelWidth).coerceAtLeast(45f)
            val leftText = if (leftValue.isNotBlank()) leftValue else fittedBlankLine(leftValMaxW)
            val leftWrapped = PdfReportGenerator.wrapTextToLines(leftText, paint, leftValMaxW)

            val rightValX = rightColX + rightLabelWidth
            val rightValMaxW = (halfColWidth - rightLabelWidth).coerceAtLeast(45f)
            val rightText = if (rightValue.isNotBlank()) rightValue else fittedBlankLine(rightValMaxW)
            val rightWrapped = PdfReportGenerator.wrapTextToLines(rightText, paint, rightValMaxW)

            paint.isFakeBoldText = true
            paint.color = Color.parseColor("#333333")
            drawTextTracked(leftLabel, margin, y)
            drawTextTracked(rightLabel, rightColX, y)

            paint.isFakeBoldText = false
            paint.color = if (leftValue.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
            leftWrapped.forEachIndexed { idx, line ->
                drawTextTracked(line, leftValX, y + idx * 10.5f)
            }

            paint.color = if (rightValue.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
            rightWrapped.forEachIndexed { idx, line ->
                drawTextTracked(line, rightValX, y + idx * 10.5f)
            }

            val lineCount = maxOf(leftWrapped.size, rightWrapped.size)
            y += lineCount * 10.5f + 2.5f
        }

        fun drawCheckboxItem(label: String, checked: Boolean, x: Float, baselineY: Float) {
            val boxSize = 8f
            val boxTop = baselineY - boxSize + 1f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 0.9f
            paint.color = Color.parseColor("#333333")
            canvas.drawRect(x, boxTop, x + boxSize, boxTop + boxSize, paint)
            if (checked) {
                paint.color = Color.parseColor("#006C4C")
                paint.strokeWidth = 1.3f
                canvas.drawLine(x + 1.5f, boxTop + boxSize * 0.52f, x + boxSize * 0.44f, boxTop + boxSize - 1.5f, paint)
                canvas.drawLine(x + boxSize * 0.44f, boxTop + boxSize - 1.5f, x + boxSize - 1.5f, boxTop + 1.5f, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#222222")
            paint.textSize = 8.2f
            paint.isFakeBoldText = false
            drawTextTracked(label, x + boxSize + 4.5f, baselineY)
        }

        // A. PERSONAL INFORMATION
        drawSectionHeader("A. PERSONAL INFORMATION")
        drawSingleField("Full Name:", name, labelWidth = 102f)
        drawFieldPair("Father's Name:", "", "CNIC Number:", cnic ?: "", leftLabelWidth = 102f, rightLabelWidth = 72f)
        drawFieldPair("Mobile Number:", phone, "WhatsApp Number:", "", leftLabelWidth = 102f, rightLabelWidth = 86f)
        drawFieldPair("Occupation:", "", "Residential Address:", "", leftLabelWidth = 102f, rightLabelWidth = 92f)

        // B. REFERENCE INFORMATION
        drawSectionHeader("B. REFERENCE INFORMATION")
        drawFieldPair("Referring Member:", "", "Membership ID:", "", leftLabelWidth = 102f, rightLabelWidth = 78f)
        drawFieldPair("Mobile Number:", "", "Relationship:", "", leftLabelWidth = 102f, rightLabelWidth = 78f)

        // C. FINANCIAL INFORMATION
        drawSectionHeader("C. FINANCIAL INFORMATION")
        val contribText = if (monthlyContribution > 0L) CurrencyFormatter.formatPkr(monthlyContribution) else ""
        val startText = if (joiningDate > 0L) DateUtils.formatDate(joiningDate) else ""
        drawFieldPair(
            "Monthly Contribution (PKR):",
            contribText,
            "Membership Start Date:",
            startText,
            leftLabelWidth = 122f,
            rightLabelWidth = 108f
        )
        drawSingleField("Payment Due Date:", "5th of Every Month", labelWidth = 122f)

        paint.color = Color.parseColor("#333333")
        paint.textSize = 8.3f
        paint.isFakeBoldText = true
        drawTextTracked("Preferred Payment Method:", margin, y)
        val methodCols = listOf(
            "Cash" to (preferredPaymentMethod == PaymentMethod.CASH),
            "Bank Transfer" to (preferredPaymentMethod == PaymentMethod.BANK_TRANSFER),
            "EasyPaisa" to (preferredPaymentMethod == PaymentMethod.EASYPAISA),
            "JazzCash" to (preferredPaymentMethod == PaymentMethod.JAZZCASH)
        )
        val methodStartX = margin + 132f
        val methodStep = (contentWidth - 132f) / 4f
        methodCols.forEachIndexed { idx, (label, checked) ->
            drawCheckboxItem(label, checked, methodStartX + idx * methodStep, y)
        }
        y += 13f

        // D. EMERGENCY CONTACT
        drawSectionHeader("D. EMERGENCY CONTACT")
        drawFieldPair("Contact Person's Name:", "", "Relationship:", "", leftLabelWidth = 112f, rightLabelWidth = 72f)
        drawSingleField("Mobile Number:", "", labelWidth = 112f)

        // E. MEMBER'S DECLARATION AND UNDERTAKING
        drawSectionHeader("E. MEMBER'S DECLARATION AND UNDERTAKING")
        paint.color = Color.parseColor("#222222")
        paint.textSize = 8f
        paint.isFakeBoldText = false
        drawTextTracked("I hereby confirm and agree to the following terms and conditions:", margin, y)
        y += 10.5f

        val ruleParagraphs = JOINING_RULES_TEXT.split("\n")
        for (rule in ruleParagraphs) {
            paint.textSize = 7.6f
            paint.isFakeBoldText = false
            paint.color = Color.parseColor("#222222")
            val wrapped = PdfReportGenerator.wrapTextToLines(rule, paint, contentWidth - 6f)
            wrapped.forEach { line ->
                drawTextTracked(line, margin + 4f, y)
                y += 9.5f
            }
            y += 1.5f
        }

        // MEMBER'S ACCEPTANCE
        y += 3f
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 8.8f
        paint.isFakeBoldText = true
        drawTextTracked("MEMBER'S ACCEPTANCE", margin, y)
        y += 10.5f

        paint.color = Color.parseColor("#222222")
        paint.textSize = 8f
        paint.isFakeBoldText = false
        val accLines = PdfReportGenerator.wrapTextToLines(ACCEPTANCE_TEXT, paint, contentWidth)
        accLines.forEach { line ->
            drawTextTracked(line, margin, y)
            y += 10f
        }

        y += 16f
        val sigLineWidth = 180f
        val leftSigStart = margin
        val leftSigEnd = margin + sigLineWidth
        val rightSigEnd = pageWidth - margin
        val rightSigStart = rightSigEnd - sigLineWidth

        paint.color = Color.parseColor("#444444")
        paint.strokeWidth = 0.9f
        canvas.drawLine(leftSigStart, y, leftSigEnd, y, paint)
        canvas.drawLine(rightSigStart, y, rightSigEnd, y, paint)

        paint.textSize = 8.3f
        paint.isFakeBoldText = true
        drawTextTracked("Member's Signature", leftSigStart, y + 10.5f)
        drawTextTracked("Thumb Impression", rightSigStart, y + 10.5f)
        y += 22f
        paint.isFakeBoldText = false
        drawSingleField("Date:", "", labelWidth = 42f)

        // F. COMMITTEE APPROVAL (OFFICE USE ONLY)
        drawSectionHeader("F. COMMITTEE APPROVAL (OFFICE USE ONLY)")
        val memberIdText = if (memberId != null && memberId > 0L) "#$memberId" else ""
        paint.textSize = 8.3f
        paint.isFakeBoldText = true
        paint.color = Color.parseColor("#333333")
        drawTextTracked("Membership ID:", margin, y)
        paint.isFakeBoldText = false
        paint.color = if (memberIdText.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
        drawTextTracked(memberIdText.ifBlank { "_____________" }, margin + 78f, y)

        paint.isFakeBoldText = true
        paint.color = Color.parseColor("#333333")
        drawTextTracked("Application Status:", rightColX, y)
        drawCheckboxItem("Approved", memberId != null && memberId > 0L, rightColX + 94f, y)
        drawCheckboxItem("Rejected", false, rightColX + 168f, y)
        y += 13f

        for (idx in 1..3) {
            paint.color = Color.parseColor("#222222")
            paint.textSize = 8.1f
            paint.isFakeBoldText = true
            drawTextTracked("Committee Member $idx:", margin, y)
            paint.color = Color.parseColor("#333333")
            paint.isFakeBoldText = false
            val linePart = "______________________"
            drawTextTracked("Name: $linePart", margin + 105f, y)
            drawTextTracked("Signature: $linePart", rightColX + 20f, y)
            y += 12.5f
        }

        // REQUIRED DOCUMENTS (single horizontal row)
        y += 3f
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 8.8f
        paint.isFakeBoldText = true
        drawTextTracked("REQUIRED DOCUMENTS", margin, y)
        y += 12f

        drawCheckboxItem("Copy of CNIC", !cnic.isNullOrBlank(), margin, y)
        drawCheckboxItem("Member's Photograph (if required)", false, margin + 112f, y)
        drawCheckboxItem("Signed Membership Registration Form", false, margin + 305f, y)
        y += 12f

        paint.color = Color.parseColor("#888888")
        paint.strokeWidth = 0.7f
        canvas.drawLine(margin, y, pageWidth - margin, y, paint)
        y += 11f
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 8.4f
        paint.isFakeBoldText = true
        drawTextTracked(FOOTER_TAGLINE, margin, y)

        // Footer safely anchored near bottom of single page
        val footerY = maxOf(y + 12f, pageHeight - 20f).coerceAtMost(pageHeight - 10f)
        paint.color = Color.parseColor("#888888")
        paint.textSize = 7.4f
        paint.isFakeBoldText = false
        drawTextTracked(
            "Please sign this form and attach the scanned copy to the member profile for official record verification.",
            margin,
            footerY
        )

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
