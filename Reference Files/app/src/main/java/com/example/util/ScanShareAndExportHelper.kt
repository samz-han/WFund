package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.LoanEntity
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import java.io.File
import java.io.FileInputStream
import kotlin.math.min

object ScanShareAndExportHelper {

    private fun sanitizeFileToken(raw: String, fallback: String): String {
        val cleaned = raw.trim().replace("[^a-zA-Z0-9]+".toRegex(), "_").trim('_')
        return cleaned.ifBlank { fallback }
    }

    fun buildMemberScanExportFileName(member: MemberEntity): String {
        val safeName = sanitizeFileToken(member.fullName, "Member_${member.id}")
        return "AmanahCircle_JoiningForm_${safeName}_${member.id}.jpg"
    }

    fun buildLoanScanExportFileName(loan: LoanEntity, member: MemberEntity?): String {
        val safeName = sanitizeFileToken(member?.fullName ?: "Member_${loan.memberId}", "Member_${loan.memberId}")
        return "AmanahCircle_LoanForm_${loan.id}_${safeName}.jpg"
    }

    /**
     * Saves a JPEG scan file to the public Downloads/AmanahCircle folder on Android 10+ (API 29+)
     * with zero storage permissions. Returns user-friendly path on success.
     */
    fun saveScanToDownloads(
        context: Context,
        sourcePath: String,
        displayName: String
    ): Result<String> {
        val sourceFile = File(sourcePath)
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return Result.failure(IllegalStateException("Scanned image file not found on device."))
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AmanahCircle")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("Could not create file in Downloads."))
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                    } ?: return Result.failure(IllegalStateException("Could not open Downloads output stream."))
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                } catch (writeErr: Exception) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    return Result.failure(writeErr)
                }
                Result.success("Downloads/AmanahCircle/$displayName")
            } else {
                Result.failure(IllegalStateException("Use document saver on Android 9 and below."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun writeScanToUri(context: Context, sourcePath: String, destUri: Uri): Result<Unit> {
        val sourceFile = File(sourcePath)
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return Result.failure(IllegalStateException("Scanned image file not found on device."))
        }
        return try {
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            } ?: return Result.failure(IllegalStateException("Could not open selected destination."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildMemberDetailsCaption(
        member: MemberEntity,
        currentRate: Long,
        totalContributions: Long,
        outstandingLoan: Long
    ): String {
        val startMonthLabel = member.dueFromMonth
            ?.takeIf { it.isNotBlank() }
            ?.let { DateUtils.formatYearMonth(it) }
            ?: DateUtils.formatYearMonth(DateUtils.getNextMonth(DateUtils.toYearMonth(member.joiningDate)))
        val statusText = if (member.isActive) "Active" else "Exited (${member.exitDate?.let { DateUtils.formatDate(it) } ?: "N/A"})"
        return buildString {
            appendLine("Amanah Circle — Member Joining Document")
            appendLine()
            appendLine("Name: ${member.fullName}")
            appendLine("Phone: ${member.phoneNumber}")
            if (!member.cnic.isNullOrBlank()) appendLine("CNIC: ${member.cnic}")
            appendLine("Joining Date: ${DateUtils.formatDate(member.joiningDate)}")
            appendLine("First Contribution Month: $startMonthLabel")
            appendLine("Monthly Contribution: ${CurrencyFormatter.formatPkr(currentRate)}")
            appendLine("Total Paid Contributions: ${CurrencyFormatter.formatPkr(totalContributions)}")
            appendLine("Outstanding Loan: ${CurrencyFormatter.formatPkr(outstandingLoan)}")
            appendLine("Status: $statusText")
            appendLine()
            append("Amanah Circle — Interest-Free Loans and Committee Fund")
        }
    }

    fun buildLoanDetailsCaption(
        loan: LoanEntity,
        member: MemberEntity?
    ): String {
        val memberName = member?.fullName?.takeIf { it.isNotBlank() } ?: "Member #${loan.memberId}"
        val phone = member?.phoneNumber?.takeIf { it.isNotBlank() } ?: "N/A"
        val cnic = member?.cnic?.takeIf { it.isNotBlank() }
        val methodDisplay = PaymentMethod.entries.find { it.name == loan.paymentMethod }?.displayName ?: loan.paymentMethod
        return buildString {
            appendLine("Amanah Circle — Signed Loan Agreement (#${loan.id})")
            appendLine()
            appendLine("Borrower: $memberName")
            appendLine("Phone: $phone")
            if (!cnic.isNullOrBlank()) appendLine("CNIC: $cnic")
            appendLine("Disbursement Date: ${DateUtils.formatDate(loan.loanDate)}")
            appendLine("Loan Amount: ${CurrencyFormatter.formatPkr(loan.loanAmount)} (${CurrencyFormatter.amountToEnglishWords(loan.loanAmount)})")
            appendLine("Monthly Installment: ${CurrencyFormatter.formatPkr(loan.monthlyInstallment)} (${loan.repaymentDurationMonths} months)")
            appendLine("Total Repaid: ${CurrencyFormatter.formatPkr(loan.totalRepaid)}")
            appendLine("Outstanding Balance: ${CurrencyFormatter.formatPkr(loan.outstandingBalance)}")
            appendLine("Payment Method: $methodDisplay")
            if (!loan.loanReason.isNullOrBlank()) appendLine("Purpose: ${loan.loanReason}")
            appendLine("Status: ${loan.status}")
            appendLine()
            append("Amanah Circle — Interest-Free Loans and Committee Fund")
        }
    }

    fun shareScanImageWithDetails(
        context: Context,
        scanPath: String,
        subject: String,
        caption: String,
        chooserTitle: String = "Share Document & Details"
    ): Boolean {
        val scanFile = File(scanPath)
        if (!scanFile.exists() || scanFile.length() == 0L) return false
        val uri = FileProvider.getUriForFile(
            context,
            "com.amanahcircle.app.fileprovider",
            scanFile
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return true
    }

    fun generateMemberScanPdfFile(
        context: Context,
        member: MemberEntity,
        currentRate: Long,
        totalContributions: Long,
        outstandingLoan: Long,
        scanPath: String,
        backend: PdfCanvasBackend = AndroidPdfCanvasBackend()
    ): PdfGenerationResult {
        val startMonthLabel = member.dueFromMonth
            ?.takeIf { it.isNotBlank() }
            ?.let { DateUtils.formatYearMonth(it) }
            ?: DateUtils.formatYearMonth(DateUtils.getNextMonth(DateUtils.toYearMonth(member.joiningDate)))
        val statusText = if (member.isActive) "Active" else "Exited on ${DateUtils.formatDate(member.exitDate ?: member.joiningDate)}"

        val fields = buildList {
            add("Full Name:" to member.fullName)
            add("Phone Number:" to member.phoneNumber)
            add("CNIC Number:" to (member.cnic ?: "N/A"))
            add("Joining Date:" to DateUtils.formatDate(member.joiningDate))
            add("First Contribution:" to startMonthLabel)
            add("Monthly Contribution:" to CurrencyFormatter.formatPkr(currentRate))
            add("Paid Contributions:" to CurrencyFormatter.formatPkr(totalContributions))
            add("Outstanding Loan:" to CurrencyFormatter.formatPkr(outstandingLoan))
            add("Member Status:" to statusText)
            if (!member.remarks.isNullOrBlank()) {
                add("Remarks:" to member.remarks)
            }
        }
        val safeToken = sanitizeFileToken(member.fullName, "member_${member.id}").lowercase()
        return generateDetailsWithScanPdfFile(
            context = context,
            documentSubtitle = "Member Profile & Signed Joining Agreement Scan",
            sectionHeading = "MEMBER DETAILS",
            fields = fields,
            scanHeading = "ATTACHED SIGNED JOINING FORM SCAN",
            scanPath = scanPath,
            outputFilePrefix = "member_scan_${member.id}_$safeToken",
            backend = backend
        )
    }

    fun generateLoanScanPdfFile(
        context: Context,
        loan: LoanEntity,
        member: MemberEntity?,
        scanPath: String,
        backend: PdfCanvasBackend = AndroidPdfCanvasBackend()
    ): PdfGenerationResult {
        val memberName = member?.fullName?.takeIf { it.isNotBlank() } ?: "Member #${loan.memberId}"
        val methodDisplay = PaymentMethod.entries.find { it.name == loan.paymentMethod }?.displayName ?: loan.paymentMethod
        val firstInstallment = DateUtils.formatYearMonth(DateUtils.getNextMonth(DateUtils.toYearMonth(loan.loanDate)))

        val fields = buildList {
            add("Loan Number:" to "#${loan.id}")
            add("Borrower Name:" to memberName)
            add("Phone Number:" to (member?.phoneNumber?.takeIf { it.isNotBlank() } ?: "N/A"))
            add("CNIC Number:" to (member?.cnic?.takeIf { it.isNotBlank() } ?: "N/A"))
            add("Disbursement Date:" to DateUtils.formatDate(loan.loanDate))
            add("Loan Amount (Figures):" to CurrencyFormatter.formatPkr(loan.loanAmount))
            add("Loan Amount (Words):" to CurrencyFormatter.amountToEnglishWords(loan.loanAmount))
            add("Purpose:" to (loan.loanReason?.takeIf { it.isNotBlank() } ?: "N/A"))
            add("Duration / Installment:" to "${loan.repaymentDurationMonths} months • ${CurrencyFormatter.formatPkr(loan.monthlyInstallment)}/mo")
            add("First Installment Month:" to firstInstallment)
            add("Total Repaid:" to CurrencyFormatter.formatPkr(loan.totalRepaid))
            add("Outstanding Balance:" to CurrencyFormatter.formatPkr(loan.outstandingBalance))
            add("Payment Method:" to methodDisplay)
            add("Loan Status:" to loan.status)
        }
        val safeToken = sanitizeFileToken(memberName, "member_${loan.memberId}").lowercase()
        return generateDetailsWithScanPdfFile(
            context = context,
            documentSubtitle = "Interest-Free Loan Details & Signed Agreement Scan",
            sectionHeading = "LOAN & BORROWER DETAILS",
            fields = fields,
            scanHeading = "ATTACHED SIGNED LOAN FORM SCAN",
            scanPath = scanPath,
            outputFilePrefix = "loan_scan_${loan.id}_$safeToken",
            backend = backend
        )
    }

    fun generateDetailsWithScanPdfFile(
        context: Context,
        documentSubtitle: String,
        sectionHeading: String,
        fields: List<Pair<String, String>>,
        scanHeading: String,
        scanPath: String,
        outputFilePrefix: String,
        backend: PdfCanvasBackend = AndroidPdfCanvasBackend()
    ): PdfGenerationResult {
        val pageWidth = PdfReportGenerator.PAGE_WIDTH
        val pageHeight = PdfReportGenerator.PAGE_HEIGHT
        val margin = PdfReportGenerator.PAGE_MARGIN
        val contentWidth = pageWidth - (margin * 2f)
        val footerSafeBottom = pageHeight - 40f
        val paint = Paint().apply { isAntiAlias = true }
        val spans = mutableListOf<PdfDrawnSpan>()

        var pageNumber = 1
        var canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)

        fun drawTextTracked(text: String, x: Float, y: Float) {
            val width = paint.measureText(text)
            canvas.drawText(text, x, y, paint)
            spans.add(PdfDrawnSpan(pageNumber, text, x, x + width, y))
        }

        fun drawHeader(): Float {
            paint.color = Color.parseColor("#006C4C")
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 68f, paint)

            paint.color = Color.WHITE
            paint.textSize = 15f
            paint.isFakeBoldText = true
            drawTextTracked(JoiningFormGenerator.COMMITTEE_NAME_HEADER, margin, 31f)

            paint.textSize = 10f
            paint.isFakeBoldText = false
            drawTextTracked(documentSubtitle, margin, 50f)
            return 94f
        }

        fun drawFooter() {
            paint.color = Color.parseColor("#888888")
            paint.textSize = 8.2f
            paint.isFakeBoldText = false
            val lines = PdfReportGenerator.wrapTextToLines(
                "Generated on ${DateUtils.formatDate(System.currentTimeMillis())} • Amanah Circle — Interest-Free Loans and Committee Fund",
                paint,
                contentWidth
            )
            var fy = pageHeight - 22f
            lines.forEach { line ->
                drawTextTracked(line, margin, fy)
                fy += 10f
            }
        }

        fun startNewPage(): Float {
            drawFooter()
            backend.endPage()
            pageNumber++
            canvas = backend.beginPage(pageWidth, pageHeight, pageNumber)
            return drawHeader()
        }

        var y = drawHeader()

        paint.color = Color.parseColor("#191C1A")
        paint.textSize = 12.5f
        paint.isFakeBoldText = true
        drawTextTracked(sectionHeading, margin, y)
        y += 18f

        val labelColWidth = 148f
        val valueX = margin + labelColWidth
        val valueMaxWidth = (pageWidth - margin - valueX).coerceAtLeast(80f)

        fields.forEach { (label, rawValue) ->
            paint.textSize = 9.8f
            paint.isFakeBoldText = false
            val wrappedValues = PdfReportGenerator.wrapTextToLines(rawValue.ifBlank { "N/A" }, paint, valueMaxWidth)
            val needed = wrappedValues.size * 13f + 6f
            if (y + needed > footerSafeBottom) {
                y = startNewPage()
            }
            paint.isFakeBoldText = true
            paint.color = Color.parseColor("#333333")
            drawTextTracked(label, margin, y)

            paint.isFakeBoldText = false
            paint.color = Color.parseColor("#111111")
            wrappedValues.forEachIndexed { idx, line ->
                drawTextTracked(line, valueX, y + idx * 13f)
            }
            y += wrappedValues.size * 13f + 5.5f
        }

        y += 10f
        if (y + 240f > footerSafeBottom) {
            y = startNewPage()
        }

        paint.color = Color.parseColor("#006C4C")
        paint.textSize = 11.5f
        paint.isFakeBoldText = true
        drawTextTracked(scanHeading, margin, y)
        y += 14f

        val scanBitmap = decodeBitmapForPdf(scanPath, maxEdgePx = 1800)
        if (scanBitmap != null) {
            val availableWidth = contentWidth
            val availableHeight = (footerSafeBottom - y - 8f).coerceAtLeast(120f)
            val scale = min(
                availableWidth / scanBitmap.width.toFloat(),
                availableHeight / scanBitmap.height.toFloat()
            )
            val drawW = scanBitmap.width * scale
            val drawH = scanBitmap.height * scale
            val left = margin + (availableWidth - drawW) / 2f
            val destRect = RectF(left, y, left + drawW, y + drawH)

            paint.color = Color.parseColor("#CCCCCC")
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawRect(destRect, paint)
            paint.style = Paint.Style.FILL
            canvas.drawBitmap(scanBitmap, null, destRect, paint)
            scanBitmap.recycle()
        } else {
            paint.color = Color.parseColor("#666666")
            paint.textSize = 9.5f
            paint.isFakeBoldText = false
            val missingLines = PdfReportGenerator.wrapTextToLines(
                "Attached scan image could not be decoded from device storage.",
                paint,
                contentWidth
            )
            missingLines.forEach { line ->
                drawTextTracked(line, margin, y + 12f)
                y += 13f
            }
        }

        drawFooter()
        backend.endPage()

        return try {
            val formsDir = File(context.cacheDir, "forms").apply { if (!exists()) mkdirs() }
            val file = File(formsDir, "${outputFilePrefix}_${System.currentTimeMillis()}.pdf")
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

    private fun decodeBitmapForPdf(path: String, maxEdgePx: Int): Bitmap? {
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while ((bounds.outWidth / (sample * 2)) >= maxEdgePx || (bounds.outHeight / (sample * 2)) >= maxEdgePx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Exception) {
            null
        }
    }
}
