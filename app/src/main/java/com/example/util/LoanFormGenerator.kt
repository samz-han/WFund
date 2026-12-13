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
    const val FOOTER_TAGLINE = "Welfare Fund — Mutual Trust, Shared Responsibility."

    const val LOAN_TERMS_TEXT =
        "1. I confirm that I am receiving the approved loan amount from Welfare Fund as an interest-free loan.\n" +
        "2. This loan is completely interest-free. No interest or additional profit will be charged on the principal amount.\n" +
        "3. I undertake to repay the entire loan amount according to the installment schedule approved by the committee.\n" +
        "4. I will pay my monthly loan installment along with my regular monthly contribution, on or before the 5th of every month.\n" +
        "5. I understand that my responsibility to repay the outstanding loan will continue even if I terminate or withdraw my membership from Welfare Fund.\n" +
        "6. If I face any genuine difficulty in making an installment payment, I will inform the committee promptly.\n" +
        "7. If I deliberately refuse or fail to repay my loan despite reasonable notice and opportunity, Welfare Fund may initiate legal proceedings in accordance with applicable law.\n" +
        "8. Termination of membership for any reason will not cancel my outstanding loan repayment obligation.\n" +
        "9. I confirm that I have understood and accepted the approved loan amount, repayment period, installment amount, and all other terms of this agreement."

    const val ACKNOWLEDGEMENT_LINE =
        "I hereby acknowledge that I have received the approved loan amount from Welfare Fund."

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
            subject = "Welfare Fund - Loan Agreement #${loan.id} ($memberName)",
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
        val margin = 22f
        val contentWidth = pageWidth - (margin * 2f)
        val paint = Paint().apply { isAntiAlias = true }
        val spans = mutableListOf<PdfDrawnSpan>()

        val pageNumber = 1
        val canvas: Canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)

        fun drawTextTracked(text: String, x: Float, y: Float) {
            val width = paint.measureText(text)
            paint.textAlign = Paint.Align.LEFT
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
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 44f, paint)

        paint.color = Color.WHITE
        paint.textSize = 11f
        paint.isFakeBoldText = true
        drawTextTracked(JoiningFormGenerator.COMMITTEE_NAME_HEADER, margin, 17f)

        paint.textSize = 9.5f
        paint.isFakeBoldText = true
        drawTextTracked(FORM_TITLE, margin, 30f)

        paint.textSize = 7.8f
        paint.isFakeBoldText = false
        drawTextTracked(FORM_SUBTITLE, margin, 40f)

        var y = 55f

        fun drawSectionHeader(title: String) {
            y += 3f
            paint.color = Color.parseColor("#006C4C")
            paint.textSize = 8.6f
            paint.isFakeBoldText = true
            drawTextTracked(title, margin, y)
            paint.color = Color.parseColor("#D5E3DC")
            paint.strokeWidth = 0.6f
            canvas.drawLine(margin, y + 2.5f, pageWidth - margin, y + 2.5f, paint)
            y += 11f
        }

        val colGap = 12f
        val halfColWidth = (contentWidth - colGap) / 2f
        val rightColX = margin + halfColWidth + colGap

        fun drawSingleField(label: String, value: String, labelWidth: Float = 108f) {
            paint.textSize = 7.8f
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
                drawTextTracked(line, valX, y + idx * 9.5f)
            }
            y += wrapped.size * 9.5f + 2f
        }

        fun drawFieldPair(
            leftLabel: String,
            leftValue: String,
            rightLabel: String,
            rightValue: String,
            leftLabelWidth: Float = 96f,
            rightLabelWidth: Float = 106f
        ) {
            paint.textSize = 7.8f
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
                drawTextTracked(line, leftValX, y + idx * 9.5f)
            }

            paint.color = if (rightValue.isNotBlank()) Color.parseColor("#111111") else Color.parseColor("#666666")
            rightWrapped.forEachIndexed { idx, line ->
                drawTextTracked(line, rightValX, y + idx * 9.5f)
            }

            y += maxOf(leftWrapped.size, rightWrapped.size) * 9.5f + 2f
        }

        fun drawCheckboxItem(label: String, checked: Boolean, x: Float, baselineY: Float) {
            val boxSize = 7.5f
            val boxTop = baselineY - boxSize + 1f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 0.85f
            paint.color = Color.parseColor("#333333")
            canvas.drawRect(x, boxTop, x + boxSize, boxTop + boxSize, paint)
            if (checked) {
                paint.color = Color.parseColor("#006C4C")
                paint.strokeWidth = 1.2f
                canvas.drawLine(x + 1.4f, boxTop + boxSize * 0.52f, x + boxSize * 0.44f, boxTop + boxSize - 1.4f, paint)
                canvas.drawLine(x + boxSize * 0.44f, boxTop + boxSize - 1.4f, x + boxSize - 1.4f, boxTop + 1.4f, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#222222")
            paint.textSize = 7.7f
            paint.isFakeBoldText = false
            drawTextTracked(label, x + boxSize + 4f, baselineY)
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
        val sigLineWidth = 180f
        val leftSigStart = margin
        val leftSigEnd = margin + sigLineWidth
        val rightSigEnd = pageWidth - margin
        val rightSigStart = rightSigEnd - sigLineWidth

        // A. MEMBER INFORMATION
        drawSectionHeader("A. MEMBER INFORMATION")
        drawFieldPair("Full Name:", memberName, "Father's Name:", "", leftLabelWidth = 86f, rightLabelWidth = 74f)
        drawFieldPair("Membership ID:", "#${loan.memberId}", "CNIC Number:", cnic, leftLabelWidth = 86f, rightLabelWidth = 74f)
        drawFieldPair("Mobile Number:", phone, "Residential Address:", "", leftLabelWidth = 86f, rightLabelWidth = 92f)

        // B. LOAN APPLICATION
        drawSectionHeader("B. LOAN APPLICATION")
        drawFieldPair("Loan Reference:", "#${loan.id}", "Requested Amount (PKR):", amountFigures, leftLabelWidth = 94f, rightLabelWidth = 112f)
        drawSingleField("Amount in Words:", amountWords, labelWidth = 94f)
        drawSingleField("Purpose of Loan:", purpose, labelWidth = 94f)
        drawFieldPair(
            "Requested Period:",
            "$duration Months",
            "Application Date:",
            DateUtils.formatDate(loan.loanDate),
            leftLabelWidth = 94f,
            rightLabelWidth = 86f
        )
        drawSingleField("Applicant's Signature:", "", labelWidth = 94f)

        // C. COMMITTEE APPROVAL
        drawSectionHeader("C. COMMITTEE APPROVAL")
        drawFieldPair("Approved Amount (PKR):", amountFigures, "Approved Period:", "$duration Months", leftLabelWidth = 110f, rightLabelWidth = 84f)
        drawFieldPair("Monthly Installment (PKR):", CurrencyFormatter.formatPkr(loan.monthlyInstallment), "First Due Date:", DateUtils.formatDate(firstDueMillis), leftLabelWidth = 110f, rightLabelWidth = 84f)
        drawFieldPair("Final Due Date:", DateUtils.formatDate(finalDueMillis), "Loan Approval Status:", "", leftLabelWidth = 110f, rightLabelWidth = 96f)
        // Draw Approved/Rejected checkboxes neatly on the Loan Approval Status row
        val statusCheckboxY = y - 11.5f
        val isCommitteeRejected = loan.committeeApprovalStatus.equals(LoanEntity.APPROVAL_REJECTED, ignoreCase = true)
        drawCheckboxItem("Approved", !isCommitteeRejected, rightColX + 98f, statusCheckboxY)
        drawCheckboxItem("Rejected", isCommitteeRejected, rightColX + 165f, statusCheckboxY)

        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 8f
        paint.isFakeBoldText = true
        drawTextTracked("COMMITTEE MEMBERS' APPROVAL", margin, y)
        y += 10.5f

        val approvers = LoanEntity.parseCommitteeApprovers(loan.approvedByCommittee)
        for (idx in 1..3) {
            paint.color = Color.parseColor("#222222")
            paint.textSize = 7.7f
            paint.isFakeBoldText = true
            drawTextTracked("Committee Member $idx:", margin, y)
            paint.color = Color.parseColor("#333333")
            paint.isFakeBoldText = false
            val linePart = "______________________"
            val approverName = approvers.getOrNull(idx - 1)
            val nameDisplay = if (!approverName.isNullOrBlank()) approverName else linePart
            drawTextTracked("Name: $nameDisplay", margin + 104f, y)
            drawTextTracked("Signature: $linePart", rightColX + 20f, y)
            y += 10.5f
        }

        // D. LOAN REPAYMENT AGREEMENT
        drawSectionHeader("D. LOAN REPAYMENT AGREEMENT")
        paint.color = Color.parseColor("#222222")
        paint.textSize = 7.4f
        paint.isFakeBoldText = false
        drawTextTracked("I, the undersigned member, hereby acknowledge and agree to the following terms:", margin, y)
        y += 9.5f

        val clauses = LOAN_TERMS_TEXT.split("\n")
        for (clause in clauses) {
            paint.textSize = 6.9f
            paint.isFakeBoldText = false
            paint.color = Color.parseColor("#222222")
            val wrapped = PdfReportGenerator.wrapTextToLines(clause, paint, contentWidth - 6f)
            wrapped.forEach { line ->
                drawTextTracked(line, margin + 4f, y)
                y += 8.4f
            }
            y += 1f
        }

        // E. INSTALLMENT REPAYMENT SCHEDULE (multi-column compact grid so full schedule fits on Page 1)
        drawSectionHeader("E. INSTALLMENT REPAYMENT SCHEDULE")
        paint.textSize = 7.6f
        paint.isFakeBoldText = true
        paint.color = Color.parseColor("#333333")
        drawTextTracked(
            "Total Loan: $amountFigures   •   Installments: $duration   •   Monthly Installment: ${CurrencyFormatter.formatPkr(loan.monthlyInstallment)}",
            margin,
            y
        )
        y += 9.5f

        val scheduleCount = maxOf(10, duration.coerceAtMost(36))
        val numCols = if (scheduleCount > 18) 3 else 2
        val gridGap = 8f
        val colTableW = (contentWidth - gridGap * (numCols - 1)) / numCols
        val rowsPerCol = (scheduleCount + numCols - 1) / numCols
        val rowH = if (rowsPerCol > 8) 9.8f else 11.2f

        for (c in 0 until numCols) {
            val tableLeft = margin + c * (colTableW + gridGap)
            paint.color = Color.parseColor("#E8F5E9")
            canvas.drawRect(tableLeft, y, tableLeft + colTableW, y + 12f, paint)
            paint.color = Color.parseColor("#006C4C")
            paint.textSize = if (numCols == 3) 6.6f else 7.2f
            paint.isFakeBoldText = true

            val c0 = tableLeft + 2f
            val c1 = tableLeft + colTableW * 0.13f
            val c2 = tableLeft + colTableW * 0.42f
            val c3 = tableLeft + colTableW * 0.69f
            drawTextTracked("#", c0, y + 8.5f)
            drawTextTracked("Due Date", c1, y + 8.5f)
            drawTextTracked("Amount", c2, y + 8.5f)
            drawTextTracked("Receipt", c3, y + 8.5f)
        }
        y += 12f

        for (r in 0 until rowsPerCol) {
            for (c in 0 until numCols) {
                val inst = c * rowsPerCol + r + 1
                if (inst > scheduleCount) continue
                val tableLeft = margin + c * (colTableW + gridGap)
                paint.color = if (r % 2 == 0) Color.WHITE else Color.parseColor("#F9FAF9")
                canvas.drawRect(tableLeft, y, tableLeft + colTableW, y + rowH, paint)

                paint.color = Color.parseColor("#222222")
                paint.textSize = if (numCols == 3) 6.4f else 7.1f
                paint.isFakeBoldText = false

                val c0 = tableLeft + 2f
                val c1 = tableLeft + colTableW * 0.13f
                val c2 = tableLeft + colTableW * 0.42f
                val c3 = tableLeft + colTableW * 0.69f
                val textY = y + rowH - 2.6f
                drawTextTracked("$inst", c0, textY)

                if (inst <= duration) {
                    val dueMillis = DateUtils.getFifthOfMonthMillis(loan.loanDate, inst)
                    val instAmount = if (inst < duration) {
                        loan.monthlyInstallment
                    } else {
                        val priorTotal = loan.monthlyInstallment * (duration - 1)
                        (loan.loanAmount - priorTotal).coerceAtLeast(loan.monthlyInstallment)
                    }
                    drawTextTracked(DateUtils.formatDate(dueMillis), c1, textY)
                    drawTextTracked(CurrencyFormatter.formatPkr(instAmount), c2, textY)
                } else {
                    drawTextTracked("___________", c1, textY)
                    drawTextTracked("_________", c2, textY)
                }
                drawTextTracked("___________", c3, textY)

                paint.color = Color.parseColor("#E0E0E0")
                paint.strokeWidth = 0.4f
                canvas.drawLine(tableLeft, y + rowH, tableLeft + colTableW, y + rowH, paint)
            }
            y += rowH
        }
        y += 3f

        // F. LOAN DISBURSEMENT ACKNOWLEDGMENT
        drawSectionHeader("F. LOAN DISBURSEMENT ACKNOWLEDGMENT")
        paint.textSize = 7.7f
        paint.isFakeBoldText = true
        paint.color = Color.parseColor("#111111")
        drawTextTracked(ACKNOWLEDGEMENT_LINE, margin, y)
        y += 10.5f

        drawFieldPair("Amount Received (PKR):", amountFigures, "Date of Receipt:", DateUtils.formatDate(loan.loanDate), leftLabelWidth = 104f, rightLabelWidth = 78f)
        drawFieldPair("Amount in Words:", amountWords, "Transaction ID:", "", leftLabelWidth = 104f, rightLabelWidth = 78f)

        paint.color = Color.parseColor("#333333")
        paint.textSize = 7.7f
        paint.isFakeBoldText = true
        drawTextTracked("Payment Method:", margin, y)
        val methodStartX = margin + 88f
        val methodStep = (contentWidth - 88f) / 4f
        val methods = listOf(
            "Cash" to (methodEnum == PaymentMethod.CASH),
            "Bank Transfer" to (methodEnum == PaymentMethod.BANK_TRANSFER),
            "EasyPaisa" to (methodEnum == PaymentMethod.EASYPAISA),
            "JazzCash" to (methodEnum == PaymentMethod.JAZZCASH)
        )
        methods.forEachIndexed { idx, (label, checked) ->
            drawCheckboxItem(label, checked, methodStartX + idx * methodStep, y)
        }
        y += 18f

        paint.color = Color.parseColor("#444444")
        paint.strokeWidth = 0.85f
        canvas.drawLine(leftSigStart, y, leftSigEnd, y, paint)
        canvas.drawLine(rightSigStart, y, rightSigEnd, y, paint)

        paint.textSize = 7.9f
        paint.isFakeBoldText = true
        drawTextTracked("Borrower's Signature", leftSigStart, y + 9.5f)
        drawTextTracked("Thumb Impression", rightSigStart, y + 9.5f)
        y += 18f

        // G. WITNESSES (side-by-side 2-column layout)
        drawSectionHeader("G. WITNESSES")
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 8f
        paint.isFakeBoldText = true
        drawTextTracked("Witness 1", leftSigStart, y)
        drawTextTracked("Witness 2", rightSigStart, y)
        y += 10.5f

        val witnessLine = "____________________"
        paint.color = Color.parseColor("#333333")
        paint.textSize = 7.6f
        paint.isFakeBoldText = false
        drawTextTracked("Full Name: $witnessLine", leftSigStart, y)
        drawTextTracked("Full Name: $witnessLine", rightSigStart, y)
        y += 10f
        drawTextTracked("CNIC Number: $witnessLine", leftSigStart, y)
        drawTextTracked("CNIC Number: $witnessLine", rightSigStart, y)
        y += 10f
        drawTextTracked("Mobile Number: $witnessLine", leftSigStart, y)
        drawTextTracked("Mobile Number: $witnessLine", rightSigStart, y)
        y += 10.5f
        paint.isFakeBoldText = true
        drawTextTracked("Witness 1 Signature: ____________", leftSigStart, y)
        drawTextTracked("Witness 2 Signature: ____________", rightSigStart, y)
        y += 11f

        // H. FINAL LOAN RECORD (OFFICE USE ONLY)
        drawSectionHeader("H. FINAL LOAN RECORD (OFFICE USE ONLY)")
        paint.textSize = 7.6f
        paint.isFakeBoldText = true
        paint.color = Color.parseColor("#333333")
        drawTextTracked(
            "Approved: $amountFigures   •   Repaid: ${CurrencyFormatter.formatPkr(loan.totalRepaid)}   •   Outstanding: ${CurrencyFormatter.formatPkr(loan.outstandingBalance)}",
            margin,
            y
        )
        y += 10.5f

        val isFullyRepaid = loan.status == LoanStatus.COMPLETED.name || loan.outstandingBalance == 0L
        val isActive = loan.status == LoanStatus.ACTIVE.name && loan.outstandingBalance > 0L

        drawTextTracked("Loan Status:", margin, y)
        drawCheckboxItem("Active", isActive, margin + 66f, y)
        drawCheckboxItem("Fully Repaid", isFullyRepaid, margin + 128f, y)
        drawCheckboxItem("Overdue", false, margin + 216f, y)
        drawCheckboxItem("Restructured (with committee approval)", false, margin + 286f, y)
        y += 11f

        paint.color = Color.parseColor("#222222")
        paint.textSize = 7.5f
        paint.isFakeBoldText = true
        drawTextTracked("Record Maintained By:", margin, y)
        paint.isFakeBoldText = false
        drawTextTracked("Name: _________________   Signature: _________________   Date: __________", margin + 104f, y)
        y += 10f

        // LOAN CLEARANCE CONFIRMATION
        drawSectionHeader("LOAN CLEARANCE CONFIRMATION")
        paint.textSize = 7.3f
        paint.isFakeBoldText = false
        paint.color = Color.parseColor("#222222")
        val clrLines = PdfReportGenerator.wrapTextToLines(CLEARANCE_CONFIRMATION_TEXT, paint, contentWidth)
        clrLines.forEach { line ->
            drawTextTracked(line, margin, y)
            y += 9f
        }
        y += 2f
        paint.textSize = 7.5f
        drawTextTracked("Representative's Name: _________________   Signature: _________________   Date: __________", margin, y)
        y += 10f

        paint.color = Color.parseColor("#888888")
        paint.strokeWidth = 0.6f
        canvas.drawLine(margin, y, pageWidth - margin, y, paint)
        y += 10f
        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 8f
        paint.isFakeBoldText = true
        drawTextTracked(FOOTER_TAGLINE, margin, y)

        val footerY = maxOf(y + 10f, pageHeight - 14f).coerceAtMost(pageHeight - 8f)
        paint.color = Color.parseColor("#888888")
        paint.textSize = 7f
        paint.isFakeBoldText = false
        drawTextTracked(
            "Please sign this loan agreement and attach the scanned copy to the loan record for verification.",
            margin,
            footerY
        )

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
