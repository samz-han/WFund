package com.example.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.data.model.LoanEntity
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import java.io.File

object LoanFormGenerator {

    const val FORM_TITLE = "LOAN APPLICATION & AGREEMENT"
    const val FORM_SUBTITLE = "Interest-Free Loan — Member Agreement"
    const val FOOTER_TAGLINE = "Amanah Circle — Mutual Trust, Shared Responsibility."

    const val LOAN_TERMS_TEXT =
        "1. I confirm that I am receiving the approved loan amount from Amanah Circle as an interest-free loan.\n" +
        "2. This loan is completely interest-free. No interest or additional profit will be charged on the principal amount.\n" +
        "3. I undertake to repay the entire loan amount according to the installment schedule approved by the committee.\n" +
        "4. I will pay my monthly loan installment along with my regular monthly contribution, on or before the 5th of every month.\n" +
        "5. I understand that my responsibility to repay the outstanding loan will continue even if I terminate or withdraw my membership from Amanah Circle.\n" +
        "6. If I face any genuine difficulty in making an installment payment, I will inform the committee promptly.\n" +
        "7. If I deliberately refuse or fail to repay my loan despite reasonable notice and opportunity, Amanah Circle may initiate legal proceedings in accordance with applicable law.\n" +
        "8. Termination of membership for any reason will not cancel my outstanding loan repayment obligation.\n" +
        "9. I confirm that I have understood and accepted the approved loan amount, repayment period, installment amount, and all other terms of this agreement."

    const val ACKNOWLEDGEMENT_LINE =
        "I hereby acknowledge that I have received the approved loan amount from Amanah Circle."

    const val CLEARANCE_CONFIRMATION_TEXT =
        "This is to confirm that the above-mentioned member has fully repaid the loan amount and has no outstanding balance against this loan."

    fun generateAndShareLoanForm(
        context: Context,
        loan: LoanEntity,
        member: MemberEntity?
    ): File? {
        val result = generateLoanFormPdfFile(context = context, loan = loan, member = member)
        val file = result.file ?: return null
        val memberName = member?.fullName ?: "Member #${loan.memberId}"
        PdfReportGenerator.sharePdfFile(
            context = context,
            file = file,
            subject = "Amanah Circle - Loan Agreement #${loan.id} ($memberName)",
            chooserTitle = "Share Loan Application & Agreement PDF"
        )
        return file
    }

    fun generateLoanFormPdfFile(
        context: Context,
        loan: LoanEntity,
        member: MemberEntity?,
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

        fun drawTextTracked(text: String, x: Float, y: Float, alignRight: Boolean = false) {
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

        fun fittedBlankLine(maxWidth: Float): String {
            val unitW = paint.measureText("_").coerceAtLeast(1f)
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
            drawTextTracked(JoiningFormGenerator.COMMITTEE_NAME_HEADER, margin, if (isFirstPage) 28f else 22f)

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
                drawTextTracked("$FORM_TITLE — Loan #${loan.id} — Page $pageNumber", margin, 38f)
                return 70f
            }
        }

        fun drawFooter() {
            paint.color = Color.parseColor("#888888")
            paint.textSize = 8f
            paint.isFakeBoldText = false
            val footerLines = PdfReportGenerator.wrapTextToLines(
                "Please sign this loan agreement and attach the scanned copy to the loan record for verification.",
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

        val labelColWidth = 175f
        val valueX = margin + labelColWidth
        val valueMaxWidth = (pageWidth - margin - valueX).coerceAtLeast(80f)

        fun drawField(label: String, value: String) {
            paint.textSize = 9.6f
            paint.isFakeBoldText = false
            val textToDraw = if (value.isNotBlank()) value else fittedBlankLine(valueMaxWidth)
            val wrappedValues = PdfReportGenerator.wrapTextToLines(textToDraw, paint, valueMaxWidth)
            val needed = wrappedValues.size * 13f + 6.5f
            y = ensureSpace(needed, y)

            paint.isFakeBoldText = true
            paint.color = Color.parseColor("#333333")
            drawTextTracked(label, margin, y)

            paint.isFakeBoldText = false
            paint.color = if (value.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
            wrappedValues.forEachIndexed { idx, line ->
                drawTextTracked(line, valueX, y + idx * 13f)
            }
            y += wrappedValues.size * 13f + 6f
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
            paint.textSize = 9.4f
            paint.isFakeBoldText = false
            drawTextTracked(label, x + boxSize + 6f, baselineY)
        }

        val memberName = member?.fullName?.takeIf { it.isNotBlank() } ?: "Member #${loan.memberId}"
        val phone = member?.phoneNumber?.takeIf { it.isNotBlank() } ?: ""
        val cnic = member?.cnic?.takeIf { it.isNotBlank() } ?: ""
        val amountFigures = CurrencyFormatter.formatPkr(loan.loanAmount)
        val amountWords = CurrencyFormatter.amountToEnglishWords(loan.loanAmount)
        val purpose = loan.loanReason?.takeIf { it.isNotBlank() } ?: ""
        val duration = loan.repaymentDurationMonths.coerceAtLeast(1)
        val firstDueMillis = DateUtils.getFirstInstallmentDueDateMillis(loan.loanDate)
        val finalDueMillis = DateUtils.getFinalInstallmentDueDateMillis(loan.loanDate, duration)
        val methodEnum = PaymentMethod.entries.find { it.name == loan.paymentMethod }
        val sigLineWidth = 190f
        val leftSigStart = margin
        val leftSigEnd = margin + sigLineWidth
        val rightSigEnd = pageWidth - margin
        val rightSigStart = rightSigEnd - sigLineWidth

        // A. MEMBER INFORMATION
        drawSectionHeader("A. MEMBER INFORMATION")
        drawField("Full Name:", memberName)
        drawField("Father's Name:", "")
        drawField("Membership ID:", "#${loan.memberId}")
        drawField("CNIC Number:", cnic)
        drawField("Mobile Number:", phone)
        drawField("Residential Address:", "")

        // B. LOAN APPLICATION
        drawSectionHeader("B. LOAN APPLICATION")
        drawField("Loan Reference:", "#${loan.id}")
        drawField("Requested Loan Amount (PKR):", amountFigures)
        drawField("Amount in Words:", amountWords)

        if (purpose.isNotBlank()) {
            drawField("Purpose of Loan:", purpose)
        } else {
            y = ensureSpace(62f, y)
            paint.isFakeBoldText = true
            paint.color = Color.parseColor("#333333")
            paint.textSize = 9.6f
            drawTextTracked("Purpose of Loan:", margin, y)
            y += 16f
            paint.color = Color.parseColor("#666666")
            paint.strokeWidth = 0.8f
            repeat(3) {
                canvas.drawLine(margin, y, pageWidth - margin, y, paint)
                y += 15f
            }
        }

        drawField("Requested Repayment Period:", "$duration Months")
        drawField("Application Date:", DateUtils.formatDate(loan.loanDate))
        drawField("Applicant's Signature:", "")

        // C. COMMITTEE APPROVAL
        drawSectionHeader("C. COMMITTEE APPROVAL")
        drawField("Approved Loan Amount (PKR):", amountFigures)
        drawField("Amount in Words:", amountWords)
        drawField("Approved Repayment Period:", "$duration Months")
        drawField("Monthly Installment (PKR):", CurrencyFormatter.formatPkr(loan.monthlyInstallment))
        drawField("First Installment Due Date:", DateUtils.formatDate(firstDueMillis))
        drawField("Final Installment Due Date:", DateUtils.formatDate(finalDueMillis))

        y = ensureSpace(30f, y)
        paint.color = Color.parseColor("#333333")
        paint.textSize = 9.6f
        paint.isFakeBoldText = true
        drawTextTracked("Loan Approval Status:", margin, y)
        drawCheckboxItem("Approved", true, valueX, y)
        drawCheckboxItem("Rejected", false, valueX + 100f, y)
        y += 18f

        y = ensureSpace(22f, y)
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 10.5f
        paint.isFakeBoldText = true
        drawTextTracked("COMMITTEE MEMBERS' APPROVAL", margin, y)
        y += 15f

        for (idx in 1..3) {
            y = ensureSpace(36f, y)
            paint.color = Color.parseColor("#222222")
            paint.textSize = 9.4f
            paint.isFakeBoldText = true
            drawTextTracked("Committee Member $idx:", margin, y)
            y += 14f

            paint.color = Color.parseColor("#333333")
            paint.textSize = 9.2f
            paint.isFakeBoldText = false
            val linePart = "______________________"
            drawTextTracked("Name: $linePart", leftSigStart, y)
            drawTextTracked("Signature: $linePart", rightSigStart, y)
            y += 17f
        }

        // D. LOAN REPAYMENT AGREEMENT
        drawSectionHeader("D. LOAN REPAYMENT AGREEMENT")
        y = ensureSpace(18f, y)
        paint.color = Color.parseColor("#222222")
        paint.textSize = 9.4f
        paint.isFakeBoldText = false
        drawTextTracked("I, the undersigned member, hereby acknowledge and agree to the following terms:", margin, y)
        y += 14f

        val clauses = LOAN_TERMS_TEXT.split("\n")
        for (clause in clauses) {
            paint.textSize = 9.1f
            paint.isFakeBoldText = false
            paint.color = Color.parseColor("#222222")
            val wrapped = PdfReportGenerator.wrapTextToLines(clause, paint, contentWidth - 8f)
            y = ensureSpace(wrapped.size * 12.2f + 4f, y)
            wrapped.forEach { line ->
                drawTextTracked(line, margin + 6f, y)
                y += 12.2f
            }
            y += 2.5f
        }

        // E. INSTALLMENT REPAYMENT SCHEDULE
        drawSectionHeader("E. INSTALLMENT REPAYMENT SCHEDULE")
        drawField("Total Loan Amount (PKR):", amountFigures)
        drawField("Number of Installments:", "$duration")
        drawField("Monthly Installment (PKR):", CurrencyFormatter.formatPkr(loan.monthlyInstallment))

        val colWidths = listOf(
            contentWidth * 0.16f,
            contentWidth * 0.28f,
            contentWidth * 0.24f,
            contentWidth * 0.32f
        )
        val colLefts = FloatArray(4).also { arr ->
            var cx = margin
            for (i in 0 until 4) {
                arr[i] = cx
                cx += colWidths[i]
            }
        }

        fun drawScheduleHeader() {
            y = ensureSpace(24f, y)
            paint.color = Color.parseColor("#E8F5E9")
            canvas.drawRect(margin, y, pageWidth - margin, y + 20f, paint)
            paint.color = Color.parseColor("#006C4C")
            paint.textSize = 8.8f
            paint.isFakeBoldText = true
            drawTextTracked("Installment No.", colLefts[0] + 4f, y + 13.5f)
            drawTextTracked("Due Date", colLefts[1] + 4f, y + 13.5f)
            drawTextTracked("Amount (PKR)", colLefts[2] + 4f, y + 13.5f)
            drawTextTracked("Signature / Receipt", colLefts[3] + 4f, y + 13.5f)
            y += 20f
        }

        drawScheduleHeader()
        val scheduleRowsCount = maxOf(10, duration.coerceAtMost(36))
        val rowH = 19f
        for (inst in 1..scheduleRowsCount) {
            if (y + rowH > footerSafeBottom) {
                drawFooter()
                backend.endPage()
                pageNumber++
                canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)
                y = drawHeader(isFirstPage = false)
                drawScheduleHeader()
            }
            paint.color = if (inst % 2 == 1) Color.WHITE else Color.parseColor("#F9FAF9")
            canvas.drawRect(margin, y, pageWidth - margin, y + rowH, paint)

            paint.color = Color.parseColor("#222222")
            paint.textSize = 8.6f
            paint.isFakeBoldText = false
            drawTextTracked("$inst", colLefts[0] + 6f, y + 13f)

            if (inst <= duration) {
                val dueMillis = DateUtils.getFifthOfMonthMillis(loan.loanDate, inst)
                val instAmount = if (inst < duration) {
                    loan.monthlyInstallment
                } else {
                    val priorTotal = loan.monthlyInstallment * (duration - 1)
                    (loan.loanAmount - priorTotal).coerceAtLeast(loan.monthlyInstallment)
                }
                drawTextTracked(DateUtils.formatDate(dueMillis), colLefts[1] + 4f, y + 13f)
                drawTextTracked(CurrencyFormatter.formatPkr(instAmount), colLefts[2] + 4f, y + 13f)
            } else {
                drawTextTracked("______________", colLefts[1] + 4f, y + 13f)
                drawTextTracked("____________", colLefts[2] + 4f, y + 13f)
            }
            drawTextTracked("__________________", colLefts[3] + 4f, y + 13f)

            paint.color = Color.parseColor("#E0E0E0")
            paint.strokeWidth = 0.5f
            canvas.drawLine(margin, y + rowH, pageWidth - margin, y + rowH, paint)
            y += rowH
        }

        y += 8f
        paint.textSize = 8.8f
        paint.isFakeBoldText = false
        paint.color = Color.parseColor("#555555")
        val sheetNoteLines = PdfReportGenerator.wrapTextToLines(
            "Additional installment sheets may be attached if the repayment period exceeds 10 months.",
            paint,
            contentWidth
        )
        y = ensureSpace(sheetNoteLines.size * 12f + 4f, y)
        sheetNoteLines.forEach { line ->
            drawTextTracked(line, margin, y)
            y += 12f
        }

        // F. LOAN DISBURSEMENT ACKNOWLEDGMENT
        drawSectionHeader("F. LOAN DISBURSEMENT ACKNOWLEDGMENT")
        paint.textSize = 9.5f
        paint.isFakeBoldText = true
        val ackLines = PdfReportGenerator.wrapTextToLines(ACKNOWLEDGEMENT_LINE, paint, contentWidth)
        y = ensureSpace(ackLines.size * 13f + 8f, y)
        paint.color = Color.parseColor("#111111")
        ackLines.forEach { line ->
            drawTextTracked(line, margin, y)
            y += 13f
        }
        y += 4f

        drawField("Amount Received (PKR):", amountFigures)
        drawField("Amount in Words:", amountWords)

        y = ensureSpace(42f, y)
        paint.color = Color.parseColor("#333333")
        paint.textSize = 9.6f
        paint.isFakeBoldText = true
        drawTextTracked("Payment Method:", margin, y)
        y += 15f
        val methodStep = contentWidth / 4f
        val methods = listOf(
            "Cash" to (methodEnum == PaymentMethod.CASH),
            "Bank Transfer" to (methodEnum == PaymentMethod.BANK_TRANSFER),
            "EasyPaisa" to (methodEnum == PaymentMethod.EASYPAISA),
            "JazzCash" to (methodEnum == PaymentMethod.JAZZCASH)
        )
        methods.forEachIndexed { idx, (label, checked) ->
            drawCheckboxItem(label, checked, margin + idx * methodStep, y)
        }
        y += 16f

        drawField("Transaction ID (if applicable):", "")
        drawField("Date of Receipt:", DateUtils.formatDate(loan.loanDate))

        y = ensureSpace(56f, y)
        y += 22f
        paint.color = Color.parseColor("#444444")
        paint.strokeWidth = 1f
        canvas.drawLine(leftSigStart, y, leftSigEnd, y, paint)
        canvas.drawLine(rightSigStart, y, rightSigEnd, y, paint)

        paint.textSize = 9.4f
        paint.isFakeBoldText = true
        drawTextTracked("Borrower's Signature", leftSigStart, y + 14f)
        drawTextTracked("Thumb Impression", rightSigStart, y + 14f)
        y += 28f

        // G. WITNESSES (side-by-side 2-column layout for clean comparison & alignment)
        drawSectionHeader("G. WITNESSES")
        val witnessHeight = 96f
        y = ensureSpace(witnessHeight, y)

        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 10f
        paint.isFakeBoldText = true
        drawTextTracked("Witness 1", leftSigStart, y)
        drawTextTracked("Witness 2", rightSigStart, y)
        y += 15f

        val witnessLine = "__________________"
        paint.color = Color.parseColor("#333333")
        paint.textSize = 9.2f
        paint.isFakeBoldText = false
        drawTextTracked("Full Name: $witnessLine", leftSigStart, y)
        drawTextTracked("Full Name: $witnessLine", rightSigStart, y)
        y += 15f
        drawTextTracked("CNIC Number: $witnessLine", leftSigStart, y)
        drawTextTracked("CNIC Number: $witnessLine", rightSigStart, y)
        y += 15f
        drawTextTracked("Mobile Number: $witnessLine", leftSigStart, y)
        drawTextTracked("Mobile Number: $witnessLine", rightSigStart, y)
        y += 15f
        paint.isFakeBoldText = true
        drawTextTracked("Witness 1 Signature: ___________", leftSigStart, y)
        drawTextTracked("Witness 2 Signature: ___________", rightSigStart, y)
        y += 18f

        // H. FINAL LOAN RECORD (OFFICE USE ONLY)
        drawSectionHeader("H. FINAL LOAN RECORD (OFFICE USE ONLY)")
        drawField("Total Approved Loan (PKR):", amountFigures)
        drawField("Total Amount Repaid (PKR):", CurrencyFormatter.formatPkr(loan.totalRepaid))
        drawField("Outstanding Balance (PKR):", CurrencyFormatter.formatPkr(loan.outstandingBalance))

        val isFullyRepaid = loan.status == LoanStatus.COMPLETED.name || loan.outstandingBalance == 0L
        val isActive = loan.status == LoanStatus.ACTIVE.name && loan.outstandingBalance > 0L

        y = ensureSpace(56f, y)
        paint.color = Color.parseColor("#333333")
        paint.textSize = 9.6f
        paint.isFakeBoldText = true
        drawTextTracked("Loan Status:", margin, y)
        y += 15f
        drawCheckboxItem("Active", isActive, margin, y)
        drawCheckboxItem("Fully Repaid", isFullyRepaid, margin + 125f, y)
        drawCheckboxItem("Overdue", false, margin + 260f, y)
        y += 16f
        drawCheckboxItem("Restructured (with committee approval)", false, margin, y)
        y += 18f

        y = ensureSpace(56f, y)
        paint.color = Color.parseColor("#222222")
        paint.textSize = 9.5f
        paint.isFakeBoldText = true
        drawTextTracked("Record Maintained By:", margin, y)
        y += 15f
        drawField("Committee Member's Name:", "")
        drawField("Signature:", "")
        drawField("Date:", "")

        // LOAN CLEARANCE CONFIRMATION
        drawSectionHeader("LOAN CLEARANCE CONFIRMATION")
        paint.textSize = 9.3f
        paint.isFakeBoldText = false
        val clrLines = PdfReportGenerator.wrapTextToLines(CLEARANCE_CONFIRMATION_TEXT, paint, contentWidth)
        y = ensureSpace(clrLines.size * 12.5f + 78f, y)
        paint.color = Color.parseColor("#222222")
        clrLines.forEach { line ->
            drawTextTracked(line, margin, y)
            y += 12.5f
        }
        y += 8f
        drawField("Committee Representative's Name:", "")
        drawField("Signature:", "")
        drawField("Date:", "")

        y += 10f
        y = ensureSpace(28f, y)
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
            val cleanName = memberName.replace("[^a-zA-Z0-9]".toRegex(), "_").lowercase()
            val file = File(formsDir, "loan_form_${loan.id}_${cleanName}_${System.currentTimeMillis()}.pdf")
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
