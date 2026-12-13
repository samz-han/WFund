package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.LoanStatus
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.TransactionType
import com.example.data.repository.AmanahRepository
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.AdminAuthManager
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import com.example.util.JoiningFormGenerator
import com.example.util.PdfCanvasBackend
import com.example.util.PdfReportGenerator
import com.example.util.ReportPdfSpecProvider
import com.example.util.SecurityCryptoHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private class RobolectricPdfCanvasBackend : PdfCanvasBackend {
    private val bitmaps = mutableListOf<Bitmap>()

    override fun beginPage(width: Int, height: Int, pageNumber: Int): Canvas {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmaps.add(bmp)
        return Canvas(bmp)
    }

    override fun endPage() {
        // No-op on in-memory Canvas
    }

    override fun writeTo(file: File) {
        file.writeBytes("%PDF-1.4\n%pages=${bitmaps.size}\n".toByteArray())
    }

    override fun close() {
        bitmaps.forEach { it.recycle() }
        bitmaps.clear()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndPdfTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: AmanahRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AmanahRepository(db)
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("test_auth_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        DocumentStorageHelper.deleteAllDocuments(context)
    }

    @After
    fun tearDown() {
        db.close()
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
        DocumentStorageHelper.deleteAllDocuments(context)
    }

    // ─────────────────────────────────────────────────────────────
    // A.5: PDF Alignment & Wrapping — 120 rows + very long strings
    // ─────────────────────────────────────────────────────────────
    @Test
    fun pdf_120RowsAndLongTextStayWithinMarginsAndNeverTruncateWithDots() {
        val headers = listOf("Date", "Type", "Amount", "Method", "Description")
        val longName = "Muhammad Abdul Rehman Siddiqui Al-Qureshi Bin Tariq Mahmood Chaudhry"
        val unbrokenToken = "REF99887766554433221100AABBCCDDEEFFGGHHIIJJKKLLMMNNOOPPQQRRSSTTUUVVWWXXYYZZ"
        val rows = (1..120).map { idx ->
            listOf(
                "22 Nov 2026",
                if (idx % 3 == 0) "LOAN_DISBURSEMENT" else "CONTRIBUTION",
                "Rs. ${idx * 1_500}",
                if (idx % 2 == 0) "BANK_TRANSFER" else "EASYPAISA",
                "Monthly entry #$idx for $longName — note $unbrokenToken and additional extended administrative commentary"
            )
        }
        val totals = listOf(
            "Total Ledger Volume Across All Recorded Entries For Committee Cycle" to "Rs. 10,890,000",
            "Active Records Verified" to "120 transactions"
        )

        val result = PdfReportGenerator.generateReportPdfFile(
            context = context,
            reportTitle = "Transaction Ledger — Comprehensive Extended Audit With Long Title Wrapping Across Margins",
            subTitle = "Verification run for $longName covering 120 variable-height rows",
            headers = headers,
            rows = rows,
            totalsSummary = totals,
            columns = ReportPdfSpecProvider.columnsForReport(6),
            backend = RobolectricPdfCanvasBackend()
        )

        val outFile = result.file
        assertNotNull(outFile)
        assertTrue(outFile!!.exists())
        assertTrue(outFile.length() > 0L)
        assertTrue("Expected multi-page report for 120 rows, got ${result.pageCount}", result.pageCount > 1)

        // Never truncate with ".."
        val truncatedSpans = result.drawnSpans.filter { it.text.contains("..") }
        assertTrue("Found '..' truncation in PDF spans: ${truncatedSpans.take(3)}", truncatedSpans.isEmpty())

        // Every drawn span must remain strictly inside page margins
        val leftBound = result.margin - 0.5f
        val rightBound = result.pageWidth - result.margin + 0.5f
        val outOfBounds = result.drawnSpans.filter { it.left < leftBound || it.right > rightBound }
        assertTrue(
            "Found spans outside margins [$leftBound, $rightBound]: ${outOfBounds.take(5)}",
            outOfBounds.isEmpty()
        )

        // Verify Amount column header & cells right-align at column 2 right edge
        val tableWidth = result.pageWidth - (result.margin * 2f)
        // Ledger weights: 0.14, 0.20, 0.16 (right-aligned)
        val amountRightAnchor = result.margin + tableWidth * (0.14f + 0.20f + 0.16f) - PdfReportGenerator.CELL_HORIZONTAL_PADDING
        val amountHeaderSpan = result.drawnSpans.first { it.text == "Amount" }
        assertEquals(amountRightAnchor, amountHeaderSpan.right, 1.0f)

        val amountValueSpan = result.drawnSpans.first { it.text == "Rs. 1500" || it.text == "Rs. 1,500" }
        assertEquals(amountRightAnchor, amountValueSpan.right, 1.0f)

        // Verify totals values right-align to table edge - 10f
        val totalsValueAnchor = result.pageWidth - result.margin - 10f
        val totalsValueSpan = result.drawnSpans.first { it.text == "Rs. 10,890,000" }
        assertEquals(totalsValueAnchor, totalsValueSpan.right, 1.0f)

        outFile.delete()
    }

    @Test
    fun pdf_joiningFormAndMemberStatementStayWithinMarginsAndAlignSignatures() {
        val longName = "Haji Muhammad Zulqarnain Akram Khan Niazi Of Rawalpindi District Committee"
        val formResult = JoiningFormGenerator.generateJoiningFormPdfFile(
            context = context,
            name = longName,
            phone = "+92-300-1234567-ext-99887766",
            cnic = "35201-1234567-1-VERIFICATION-EXTENDED-RECORD-001",
            joiningDate = System.currentTimeMillis(),
            monthlyContribution = 5_000L,
            backend = RobolectricPdfCanvasBackend()
        )

        val formFile = formResult.file
        assertNotNull(formFile)
        assertTrue(formFile!!.exists())
        val leftBound = formResult.margin - 0.5f
        val rightBound = formResult.pageWidth - formResult.margin + 0.5f
        val outOfBounds = formResult.drawnSpans.filter { it.left < leftBound || it.right > rightBound }
        assertTrue("Joining form spans exceeded margins: ${outOfBounds.take(5)}", outOfBounds.isEmpty())
        assertTrue(formResult.drawnSpans.none { it.text.contains("..") })

        val memberSig = formResult.drawnSpans.first { it.text == "Member's Signature" }
        val thumbSig = formResult.drawnSpans.first { it.text == "Thumb Impression" }
        assertEquals(memberSig.baselineY, thumbSig.baselineY, 0.01f)
        assertEquals(formResult.margin, memberSig.left, 0.5f)

        formFile.delete()

        // Member Statement PDF margin test
        val stmtHeaders = listOf("Date", "Type", "Description", "Method", "Amount", "Balance")
        val stmtRows = (1..30).map { idx ->
            listOf(
                "22 Nov 2026",
                "LOAN_REPAYMENT",
                "Installment #$idx for $longName with extended audit remarks",
                "JAZZCASH",
                "+ Rs. 2,500",
                "Contrib: Rs. 25,000\nLoan: Rs. 15,000"
            )
        }
        val stmtResult = PdfReportGenerator.generateReportPdfFile(
            context = context,
            reportTitle = "Member Statement — $longName",
            subTitle = "Phone: 03001234567 | CNIC: 35201-1234567-1 | Status: Active",
            headers = stmtHeaders,
            rows = stmtRows,
            totalsSummary = listOf("Net Settlement Balance" to "Rs. 10,000"),
            columns = ReportPdfSpecProvider.memberStatementColumns,
            backend = RobolectricPdfCanvasBackend()
        )
        assertNotNull(stmtResult.file)
        assertTrue(stmtResult.drawnSpans.none { it.text.contains("..") })
        assertTrue(stmtResult.drawnSpans.all {
            it.left >= stmtResult.margin - 0.5f && it.right <= stmtResult.pageWidth - stmtResult.margin + 0.5f
        })
        stmtResult.file?.delete()
    }

    // ─────────────────────────────────────────────────────────────
    // B.7: Reset All Data deletes every table + saved document images
    // ─────────────────────────────────────────────────────────────
    @Test
    fun b7_resetAllDataWipesAllTablesAndDocumentImages() = runBlocking {
        repository.setOpeningBalances(50_000L, 40_000L)
        repository.changeMonthlyAmount(2_000L, "2026-01")
        val memberId = repository.addMember("Reset Target", "03001112233", null, 2_000L)
        val docDir = File(context.filesDir, "member_documents").apply { if (!exists()) mkdirs() }
        val docFile = File(docDir, "doc_member_${memberId}_test.jpg").apply { writeText("scan-bytes") }
        repository.updateMemberDocumentScan(memberId, docFile.absolutePath)

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = "Medical",
            monthlyInstallment = 2_000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        repository.recordSplitMonthlyPayment(memberId, "2026-11", 4_000L, PaymentMethod.CASH)
        assertTrue(docFile.exists())
        assertTrue(repository.allTransactions.first().isNotEmpty())
        assertTrue(repository.allRepayments.first().isNotEmpty())
        assertTrue(repository.allLoans.first().any { it.id == loanId })

        repository.resetAllData()
        DocumentStorageHelper.deleteAllDocuments(context)

        assertNull(repository.treasury.first())
        assertTrue(repository.allMembers.first().isEmpty())
        assertTrue(repository.allLoans.first().isEmpty())
        assertTrue(repository.allRepayments.first().isEmpty())
        assertTrue(repository.allTransactions.first().isEmpty())
        assertTrue(repository.allRates.first().isEmpty())
        assertTrue(repository.getContributionsForMonth("2026-11").first().isEmpty())
        assertFalse(docFile.exists())
        assertTrue(docDir.listFiles().isNullOrEmpty())
    }

    // ─────────────────────────────────────────────────────────────
    // C.8: Ledger Edit Transaction with atomic reversal & safeguards
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c8_ledgerEditReversesOldAndAppliesNewWithRemarksAndGuards() = runBlocking {
        repository.setOpeningBalances(100_000L, 50_000L)
        val memberId = repository.addMember("Ledger Edit", "03002223344", null, 2_000L)
        repository.recordContributionPayment(memberId, "2026-10", 2_000L, PaymentMethod.CASH, remarks = "Initial")

        val contribTx = repository.allTransactions.first().single { it.type == TransactionType.CONTRIBUTION.name }
        val newDate = 1_763_000_000_000L

        val preview = repository.previewEditTransaction(contribTx.id, 3_000L, newDate, PaymentMethod.BANK_TRANSFER, "Corrected")
        assertTrue(preview.contains("Cash"))
        assertTrue(preview.contains("Bank"))

        repository.editTransaction(contribTx.id, 3_000L, newDate, PaymentMethod.BANK_TRANSFER, "Corrected")

        // Cash back to 100,000; Bank became 50,000 + 3,000 = 53,000
        val treasuryAfterContribEdit = repository.treasury.first()!!
        assertEquals(100_000L, treasuryAfterContribEdit.cashBalance)
        assertEquals(53_000L, treasuryAfterContribEdit.bankBalance)

        val editedContribTx = repository.allTransactions.first().single { it.id == contribTx.id }
        assertEquals(3_000L, editedContribTx.amount)
        assertEquals(PaymentMethod.BANK_TRANSFER.name, editedContribTx.paymentMethod)
        assertEquals(newDate, editedContribTx.date)
        val expectedTag = "[Edited ${DateUtils.formatSlashDate(System.currentTimeMillis())}]"
        val remarksText = editedContribTx.remarks ?: ""
        assertTrue(remarksText.contains("Corrected"))
        assertTrue(remarksText.contains(expectedTag))

        val contribRow = repository.getContributionsForMonth("2026-10").first().single { it.memberId == memberId }
        assertEquals(3_000L, contribRow.amountPaid)
        assertEquals(PaymentMethod.BANK_TRANSFER.name, contribRow.paymentMethod)

        // Loan disbursement + repayment edit tests
        val loanId = repository.disburseLoan(memberId, 10_000L, loanReason = "Work", monthlyInstallment = 2_000L, durationMonths = 5, paymentMethod = PaymentMethod.CASH, remarks = null)
        // Edit loan disbursement before any repayments (10,000 -> 12,000)
        val disbTx = repository.allTransactions.first().single { it.type == TransactionType.LOAN_DISBURSEMENT.name }
        repository.editTransaction(disbTx.id, 12_000L, newDate, PaymentMethod.CASH, "Adjusted principal")
        assertEquals(88_000L, repository.treasury.first()!!.cashBalance)
        assertEquals(12_000L, repository.allLoans.first().single { it.id == loanId }.loanAmount)

        // Add repayment of 4,000 and edit it to 12,000 (completes loan), then refuse 13,000
        repository.recordLoanRepayment(loanId, 4_000L, paymentMethod = PaymentMethod.CASH, remarks = null)
        val repayTx = repository.allTransactions.first().single { it.type == TransactionType.LOAN_REPAYMENT.name }

        try {
            repository.editTransaction(repayTx.id, 13_000L, newDate, PaymentMethod.CASH, null)
            fail("Expected failure when repayment exceeds loan balance")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("exceed loan balance"))
        }

        // Changing disbursement amount once repayments exist must fail
        try {
            repository.editTransaction(disbTx.id, 15_000L, newDate, PaymentMethod.CASH, null)
            fail("Expected failure changing loan disbursement amount after repayments")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("repayments"))
        }

        // Complete loan by editing repayment to 12,000 via Easypaisa (bank pool)
        repository.editTransaction(repayTx.id, 12_000L, newDate, PaymentMethod.EASYPAISA, "Final settle")
        val loanCompleted = repository.allLoans.first().single { it.id == loanId }
        assertEquals(12_000L, loanCompleted.totalRepaid)
        assertEquals(LoanStatus.COMPLETED.name, loanCompleted.status)
        assertEquals(88_000L, repository.treasury.first()!!.cashBalance)
        assertEquals(65_000L, repository.treasury.first()!!.bankBalance)

        // Refuse negative cash balance on withdrawal edit
        try {
            repository.recordTreasuryAdjustment(TransactionType.CASH_WITHDRAWAL, 10_000L, PaymentMethod.CASH, description = "Withdraw", remarks = null)
            val wTx = repository.allTransactions.first().first { it.type == TransactionType.CASH_WITHDRAWAL.name }
            repository.editTransaction(wTx.id, 200_000L, newDate, PaymentMethod.CASH, null)
            fail("Expected failure for negative Cash balance")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("negative"))
        }

        // Refuse editing exit settlement transactions
        val m2 = repository.addMember("Exit Protected", "03009998811", null, 5_000L)
        repository.recordContributionPayment(m2, "2026-10", 5_000L, PaymentMethod.CASH)
        repository.settleMemberExit(m2, paymentMethod = PaymentMethod.CASH)
        val refundTx = repository.allTransactions.first().single { it.type == TransactionType.MEMBER_REFUND.name }
        try {
            repository.editTransaction(refundTx.id, 4_000L, newDate, PaymentMethod.CASH, null)
            fail("Expected failure editing exit refund")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("settled on exit"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // C.9: Edit past month date/method & Clear monthly contribution
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c9_contributionsEditDateMethodAndClearMonthPayment() = runBlocking {
        repository.setOpeningBalances(20_000L, 10_000L)
        repository.changeMonthlyAmount(2_000L, "2026-01")
        val memberId = repository.addMember("Contrib Member", "03003334455", null, 2_000L)

        val date1 = 1_760_000_000_000L
        val date2 = 1_761_000_000_000L
        repository.recordSplitMonthlyPayment(memberId, "2026-09", 2_000L, PaymentMethod.CASH, date1, "Initial")
        assertEquals(22_000L, repository.treasury.first()!!.cashBalance)

        // Edit payment date & method with same totalPaid (delta == 0L)
        repository.recordSplitMonthlyPayment(memberId, "2026-09", 2_000L, PaymentMethod.JAZZCASH, date2, "Updated method")
        assertEquals(20_000L, repository.treasury.first()!!.cashBalance)
        assertEquals(12_000L, repository.treasury.first()!!.bankBalance)

        val updatedContrib = repository.getContributionsForMonth("2026-09").first().single { it.memberId == memberId }
        assertEquals(date2, updatedContrib.paymentDate)
        assertEquals(PaymentMethod.JAZZCASH.name, updatedContrib.paymentMethod)
        assertEquals("Updated method", updatedContrib.remarks)

        // Clear month payment
        repository.clearMonthlyContributionPayment(memberId, "2026-09")
        val cleared = repository.getContributionsForMonth("2026-09").first().single { it.memberId == memberId }
        assertEquals(0L, cleared.amountPaid)
        assertEquals(PaymentStatus.UNPAID.name, cleared.status)
        assertNull(cleared.paymentDate)
        assertEquals(10_000L, repository.treasury.first()!!.bankBalance)

        // Clearing when a loan repayment is recorded in that month must fail
        val loanId = repository.disburseLoan(memberId, 6_000L, loanReason = null, monthlyInstallment = 1_500L, durationMonths = 4, paymentMethod = PaymentMethod.CASH, remarks = null)
        repository.recordSplitMonthlyPayment(memberId, "2026-10", 3_500L, PaymentMethod.CASH)
        try {
            repository.clearMonthlyContributionPayment(memberId, "2026-10")
            fail("Expected failure clearing month that includes a loan repayment")
        } catch (e: IllegalArgumentException) {
            fail("Unexpected IllegalArgumentException: ${e.message}")
        } catch (e: IllegalStateException) {
            assertEquals("Reverse the loan repayment from the ledger first", e.message)
        }
        assertTrue(repository.allLoans.first().any { it.id == loanId })
    }

    // ─────────────────────────────────────────────────────────────
    // C.10: Edit loan details & Delete loan with its N repayments
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c10_loanEditAndDeleteLoanWithRepayments() = runBlocking {
        repository.setOpeningBalances(80_000L, 20_000L)
        val memberId = repository.addMember("Loan Edit Member", "03004445566", null, 1_000L)

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 20_000L,
            loanReason = "Shop",
            monthlyInstallment = 4_000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Original"
        )
        assertEquals(60_000L, repository.treasury.first()!!.cashBalance)

        // With 0 repayments: editing amount updates treasury and disbursement tx
        repository.updateLoanDetails(
            loanId = loanId,
            newLoanAmount = 25_000L,
            newReason = "Expanded Shop",
            newInstallment = 5_000L,
            newDurationMonths = 5,
            newRemarks = "Increased"
        )
        assertEquals(55_000L, repository.treasury.first()!!.cashBalance)
        val updatedLoan = repository.allLoans.first().single { it.id == loanId }
        assertEquals(25_000L, updatedLoan.loanAmount)
        assertEquals("Expanded Shop", updatedLoan.loanReason)
        assertEquals(5_000L, updatedLoan.monthlyInstallment)

        // Record 2 repayments
        repository.recordLoanRepayment(loanId, 5_000L, paymentMethod = PaymentMethod.CASH, remarks = "R1")
        repository.recordLoanRepayment(loanId, 5_000L, paymentMethod = PaymentMethod.BANK_TRANSFER, remarks = "R2")
        assertEquals(60_000L, repository.treasury.first()!!.cashBalance)
        assertEquals(25_000L, repository.treasury.first()!!.bankBalance)

        // Changing amount once repayments > 0 must be refused
        try {
            repository.updateLoanDetails(loanId, 30_000L, "Shop", 5_000L, 6, "Should fail")
            fail("Expected failure changing loan amount after repayments")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("once repayments"))
        }

        // Metadata/installment/duration edit still allowed
        repository.updateLoanDetails(loanId, 25_000L, "Renovation", 3_000L, 9, "Extended")
        assertEquals(9, repository.allLoans.first().single { it.id == loanId }.repaymentDurationMonths)

        // Delete loan and its 2 repayments atomically
        repository.deleteLoanWithRepayments(loanId)
        assertTrue(repository.allLoans.first().isEmpty())
        assertTrue(repository.allRepayments.first().isEmpty())
        assertTrue(repository.allTransactions.first().none { it.memberId == memberId })
        assertEquals(80_000L, repository.treasury.first()!!.cashBalance)
        assertEquals(20_000L, repository.treasury.first()!!.bankBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // C.11: Delete member only when no payments or loans exist
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c11_deleteMemberOnlyAllowedWhenNoPaymentsOrLoans() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val unusedMemberId = repository.addMember("Unused Member", "03005551111", null, 1_000L)
        val activeMemberId = repository.addMember("Active Member", "03005552222", null, 1_000L)

        // Ensure an unpaid row exists for unusedMemberId — still has 0 payments/loans so deletable
        repository.ensureMonthlyContributionsExist("2026-12")
        assertTrue(repository.canDeleteMember(unusedMemberId))
        repository.deleteMemberIfUnused(unusedMemberId)
        assertNull(repository.getMember(unusedMemberId))

        // Active member with a contribution payment cannot be deleted
        repository.recordContributionPayment(activeMemberId, "2026-12", 1_000L, PaymentMethod.CASH)
        assertFalse(repository.canDeleteMember(activeMemberId))
        try {
            repository.deleteMemberIfUnused(activeMemberId)
            fail("Expected refusal to delete member with payment records")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Use Exit instead"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // D.12–16: PBKDF2 Hashing, SHA-256 Migration, Recovery Code, Forgot Lockout
    // ─────────────────────────────────────────────────────────────
    @Test
    fun d12_to_16_pbkdf2MigrationRecoveryCodeAndSharedLockout() {
        val prefs = context.getSharedPreferences("test_auth_prefs", Context.MODE_PRIVATE)
        val auth = AdminAuthManager(prefs)

        // 1. Verify PBKDF2 hashing format & uniqueness
        val h1 = SecurityCryptoHelper.hashPbkdf2("1234")
        val h2 = SecurityCryptoHelper.hashPbkdf2("1234")
        assertTrue(h1.startsWith("pbkdf2\$10000\$"))
        assertNotEquals(h1, h2) // unique random salt per hash
        assertTrue(SecurityCryptoHelper.verifyPbkdf2("1234", h1))
        assertFalse(SecurityCryptoHelper.verifyPbkdf2("4321", h1))

        // 2. Legacy SHA-256 credentials migrate silently on login & issue 12-char recovery code
        val legacySalt = "legacy_test_salt_v1"
        prefs.edit()
            .putString(AdminAuthManager.KEY_LEGACY_SALT, legacySalt)
            .putString(AdminAuthManager.KEY_EMAIL, "admin@amanah.org")
            .putString(AdminAuthManager.KEY_PASSWORD_HASH, SecurityCryptoHelper.hashLegacySha256("oldpass", legacySalt))
            .putString(AdminAuthManager.KEY_PIN_HASH, SecurityCryptoHelper.hashLegacySha256("1122", legacySalt))
            .putBoolean(AdminAuthManager.KEY_CREDENTIALS_SET, true)
            .remove(AdminAuthManager.KEY_RECOVERY_HASH)
            .remove(AdminAuthManager.KEY_RECOVERY_CONFIRMED)
            .commit()
        val legacyAuth = AdminAuthManager(prefs)
        assertTrue(legacyAuth.unlockWithPin("1122").isSuccess)
        val upgradedPinHash = prefs.getString(AdminAuthManager.KEY_PIN_HASH, null)
        assertTrue("PIN hash should upgrade to PBKDF2", SecurityCryptoHelper.isPbkdf2Hash(upgradedPinHash))

        val firstRecoveryCode = legacyAuth.pendingRecoveryCode.value
        assertNotNull("Existing install should receive a recovery code once", firstRecoveryCode)
        assertEquals(12, firstRecoveryCode!!.length)
        legacyAuth.confirmRecoveryCodeSaved()
        assertNull(legacyAuth.pendingRecoveryCode.value)

        // Email + password login upgrades password hash too and preserves existing recovery code
        legacyAuth.lockApp()
        assertTrue(legacyAuth.loginWithEmailPassword("admin@amanah.org", "oldpass").isSuccess)
        val upgradedPassHash = prefs.getString(AdminAuthManager.KEY_PASSWORD_HASH, null)
        assertTrue("Password hash should upgrade to PBKDF2", SecurityCryptoHelper.isPbkdf2Hash(upgradedPassHash))
        assertNull(legacyAuth.pendingRecoveryCode.value)

        // 3. Change PIN & password requiring current PIN
        assertTrue(legacyAuth.changePinWithCurrentPin("9999", "3344").isFailure)
        assertTrue(legacyAuth.changePinWithCurrentPin("1122", "3344").isSuccess)
        assertTrue(legacyAuth.verifyPin("3344"))

        assertTrue(legacyAuth.changePasswordWithCurrentPin("9999", "newpass1").isFailure)
        assertTrue(legacyAuth.changePasswordWithCurrentPin("3344", "newpass1").isSuccess)

        // 4. Regenerate recovery code invalidates old code
        val regeneratedResult = legacyAuth.regenerateRecoveryCodeWithPin("3344")
        assertTrue(regeneratedResult.isSuccess)
        val secondCode = regeneratedResult.getOrThrow()
        assertNotEquals(firstRecoveryCode, secondCode)

        // Using old recovery code fails
        assertTrue(legacyAuth.resetCredentialsWithRecoveryCode(firstRecoveryCode, "5566", "resetpass").isFailure)

        // Reset with valid formatted code (dashes/lowercase tolerated) succeeds and issues NEW code
        val resetRes = legacyAuth.resetCredentialsWithRecoveryCode(
            SecurityCryptoHelper.formatRecoveryCodeForDisplay(secondCode).lowercase(),
            "5566",
            "resetpass"
        )
        assertTrue(resetRes.isSuccess)
        val thirdCode = resetRes.getOrThrow()
        assertNotEquals(secondCode, thirdCode)
        assertTrue(legacyAuth.verifyPin("5566"))
        assertTrue(legacyAuth.loginWithEmailPassword("admin@amanah.org", "resetpass").isSuccess)

        // Old secondCode cannot be reused
        assertTrue(legacyAuth.resetCredentialsWithRecoveryCode(secondCode, "7788", "anotherpass").isFailure)

        // 5. Shared 5-attempt lockout on recovery / login
        val freshPrefs = context.getSharedPreferences("lockout_test_prefs", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }
        val lockoutAuth = AdminAuthManager(freshPrefs)
        lockoutAuth.setupInitialCredentials("lock@amanah.org", "pass99", "4455")
        lockoutAuth.confirmRecoveryCodeSaved()
        lockoutAuth.lockApp()

        repeat(4) {
            assertTrue(lockoutAuth.resetCredentialsWithRecoveryCode("WRONG0000000", "1111", "pass11").isFailure)
            assertFalse(lockoutAuth.isCurrentlyLockedOut())
        }
        // 5th failed attempt triggers shared 60s lockout
        assertTrue(lockoutAuth.resetCredentialsWithRecoveryCode("WRONG0000000", "1111", "pass11").isFailure)
        assertTrue(lockoutAuth.isCurrentlyLockedOut())
        assertTrue(lockoutAuth.getRemainingLockoutSeconds() in 1..60)
        // PIN unlock is also locked out because lockout is shared
        val blockedPin = lockoutAuth.unlockWithPin("4455")
        assertTrue(blockedPin.isFailure)
        assertTrue(blockedPin.exceptionOrNull()!!.message!!.contains("Locked out"))
    }

    // ─────────────────────────────────────────────────────────────
    // E.18 & E.19: ViewModel remembers last payment method & updates lastExport only on real export
    // ─────────────────────────────────────────────────────────────
    @Test
    fun e18_e19_viewModelRemembersPaymentMethodAndOnlyUpdatesExportOnRealZip() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = AmanahViewModel(app)

        assertEquals(PaymentMethod.CASH, vm.lastPaymentMethod.value)
        assertEquals(0L, vm.lastExportTimestamp.value)

        vm.setLastPaymentMethod(PaymentMethod.JAZZCASH)
        assertEquals(PaymentMethod.JAZZCASH, vm.lastPaymentMethod.value)

        // New ViewModel instance reads persisted choice from SharedPreferences
        val vmReloaded = AmanahViewModel(app)
        assertEquals(PaymentMethod.JAZZCASH, vmReloaded.lastPaymentMethod.value)
        assertEquals(0L, vmReloaded.lastExportTimestamp.value)

        // Real ZIP export callback records export timestamp
        vmReloaded.recordExportDone()
        assertTrue(vmReloaded.lastExportTimestamp.value > 0L)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 2 (Round 10): Recovery code confirmed flag — unconfirmed code regenerates on next unlock
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round10_fix2_recoveryCodeConfirmedFlagAndRegenerationOnLostCode() {
        val prefs = context.getSharedPreferences("recovery_flag_test_prefs", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }
        val auth1 = AdminAuthManager(prefs)
        val initialCode = auth1.setupInitialCredentials("admin@amanah.org", "pass1234", "1234").getOrThrow()
        assertFalse(auth1.isRecoveryCodeConfirmed())
        assertEquals(initialCode, auth1.pendingRecoveryCode.value)

        // Simulate app close / lock without tapping "I have saved it"
        val authAfterRestart = AdminAuthManager(prefs)
        assertTrue(authAfterRestart.unlockWithPin("1234").isSuccess)

        val secondCode = authAfterRestart.pendingRecoveryCode.value
        assertNotNull("Next unlock must generate & show a new recovery code if unconfirmed", secondCode)
        assertNotEquals("Unconfirmed recovery code must not be reused", initialCode, secondCode)
        assertFalse(authAfterRestart.isRecoveryCodeConfirmed())

        // Old unconfirmed code no longer works; email+password unlock while still unconfirmed generates a fresh code
        val authAfterSecondRestart = AdminAuthManager(prefs)
        assertTrue(authAfterSecondRestart.loginWithEmailPassword("admin@amanah.org", "pass1234").isSuccess)
        val thirdCode = authAfterSecondRestart.pendingRecoveryCode.value
        assertNotNull(thirdCode)
        assertNotEquals(secondCode, thirdCode)

        // User confirms saving ("I have saved it")
        authAfterSecondRestart.confirmRecoveryCodeSaved()
        assertTrue(authAfterSecondRestart.isRecoveryCodeConfirmed())
        assertNull(authAfterSecondRestart.pendingRecoveryCode.value)

        // Next unlock does NOT regenerate or show recovery gate again
        val authConfirmedRestart = AdminAuthManager(prefs)
        assertTrue(authConfirmedRestart.unlockWithPin("1234").isSuccess)
        assertNull(authConfirmedRestart.pendingRecoveryCode.value)

        // Regenerating from Settings resets confirmed flag to false until confirmed
        val regenerated = authConfirmedRestart.regenerateRecoveryCodeWithPin("1234").getOrThrow()
        assertNotEquals(thirdCode, regenerated)
        assertFalse(authConfirmedRestart.isRecoveryCodeConfirmed())
        authConfirmedRestart.confirmRecoveryCodeSaved()
        assertTrue(authConfirmedRestart.isRecoveryCodeConfirmed())
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 3 (Round 10): verifyPin shares 5-attempt / 60-second lockout across Settings actions
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round10_fix3_verifyPinCountsAttemptsAndTriggers60sLockout() {
        val prefs = context.getSharedPreferences("verify_pin_lockout_test", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }
        val auth = AdminAuthManager(prefs)
        auth.setupInitialCredentials("admin@amanah.org", "pass1234", "1234")
        auth.confirmRecoveryCodeSaved()

        // 4 wrong attempts across verifyPin & PIN-gated Settings methods
        assertFalse(auth.verifyPin("0000"))
        assertEquals(1, auth.failedAttempts.value)
        assertFalse(auth.isCurrentlyLockedOut())

        val changePinFail = auth.changePinWithCurrentPin("0001", "5678")
        assertTrue(changePinFail.isFailure)
        assertTrue(changePinFail.exceptionOrNull()!!.message!!.contains("3 attempt(s) remaining"))

        val changePassFail = auth.changePasswordWithCurrentPin("0002", "newpass1")
        assertTrue(changePassFail.isFailure)
        assertTrue(changePassFail.exceptionOrNull()!!.message!!.contains("2 attempt(s) remaining"))

        val regenFail = auth.regenerateRecoveryCodeWithPin("0003")
        assertTrue(regenFail.isFailure)
        assertTrue(regenFail.exceptionOrNull()!!.message!!.contains("1 attempt(s) remaining"))

        // 5th wrong attempt via verifyPin triggers 60-second lockout
        val fifthAttempt = auth.verifyPinWithResult("0004")
        assertTrue(fifthAttempt.isFailure)
        assertTrue(fifthAttempt.exceptionOrNull()!!.message!!.contains("locked for 60 seconds"))
        assertTrue(auth.isCurrentlyLockedOut())
        assertTrue(auth.getRemainingLockoutSeconds() in 1..60)

        // Even with correct PIN, verifyPin & Settings actions are blocked during lockout
        assertFalse(auth.verifyPin("1234"))
        val blockedChangePin = auth.changePinWithCurrentPin("1234", "5678")
        assertTrue(blockedChangePin.isFailure)
        assertTrue(blockedChangePin.exceptionOrNull()!!.message!!.contains("Locked out"))

        // Also shared with ViewModel login/unlock lockout
        val blockedUnlock = auth.unlockWithPin("1234")
        assertTrue(blockedUnlock.isFailure)
        assertTrue(blockedUnlock.exceptionOrNull()!!.message!!.contains("Locked out"))
    }
}
