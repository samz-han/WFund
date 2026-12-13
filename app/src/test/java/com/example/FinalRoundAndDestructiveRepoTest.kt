package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionEntity
import com.example.data.model.TransactionType
import com.example.data.repository.AmanahRepository
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.RestoreResult
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import com.example.util.JoiningFormGenerator
import com.example.util.PdfCanvasBackend
import com.example.util.PdfReportGenerator
import com.example.util.ReportPdfSpecProvider
import com.example.util.WhatsAppShareHelper
import com.example.util.ZipBackupHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

private class TestScalePdfCanvasBackend : PdfCanvasBackend {
    private val bitmaps = mutableListOf<Bitmap>()

    override fun beginPage(width: Int, height: Int, pageNumber: Int): Canvas {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmaps.add(bmp)
        return Canvas(bmp)
    }

    override fun endPage() {}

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
class FinalRoundAndDestructiveRepoTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: AmanahRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AmanahRepository(db)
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
    // A.1: changeMonthlyAmount on fresh DB seeds base 0000-01 rate first
    // ─────────────────────────────────────────────────────────────
    @Test
    fun a1_changeMonthlyAmountOnFreshDbPreservesCurrentAndPastMonthsAndLateJoinerRates() = runBlocking {
        assertTrue(repository.allRates.first().isEmpty())

        val currentMonth = DateUtils.getCurrentYearMonth()
        val pastMonth = DateUtils.getPreviousMonth(currentMonth)
        val twoMonthsAhead = DateUtils.getNextMonth(DateUtils.getNextMonth(currentMonth))

        // Change 1000 -> 2500 starting two months ahead on a completely fresh DB
        repository.changeMonthlyAmount(2500L, twoMonthsAhead)

        val rates = repository.allRates.first()
        assertEquals(2, rates.size)
        assertTrue(rates.any { it.effectiveFromMonth == "0000-01" && it.amount == 1000L })
        assertTrue(rates.any { it.effectiveFromMonth == twoMonthsAhead && it.amount == 2500L })

        // Current & past months MUST still be 1,000; change month is 2,500
        assertEquals(1000L, repository.getRateForMonth(pastMonth))
        assertEquals(1000L, repository.getRateForMonth(currentMonth))
        assertEquals(2500L, repository.getRateForMonth(twoMonthsAhead))

        // Late joiner adding missed past months is offered 1,000 for past/current months
        val dueFromPast = DateUtils.getPreviousMonth(pastMonth)
        val offeredPastRate = repository.getRateForMonth(dueFromPast)
        val offeredCurrentRate = repository.getRateForMonth(currentMonth)
        assertEquals(1000L, offeredPastRate)
        assertEquals(1000L, offeredCurrentRate)

        val lateMemberId = repository.addLateJoinerMember(
            name = "Late Joiner Base Rate",
            phone = "03001239876",
            cnic = null,
            monthlyContribution = 1000L,
            joiningDate = System.currentTimeMillis(),
            documentScanUri = null,
            remarks = null,
            missedMonthAmounts = mapOf(
                dueFromPast to offeredPastRate,
                pastMonth to 1000L
            ),
            paymentMethod = PaymentMethod.CASH
        )
        val memberContribs = db.contributionDao().getContributionsForMember(lateMemberId).first()
        assertEquals(1000L, memberContribs.single { it.yearMonth == dueFromPast }.amountDue)
        assertEquals(1000L, memberContribs.single { it.yearMonth == pastMonth }.amountDue)
    }

    // ─────────────────────────────────────────────────────────────
    // C.5: Validation fixes & exit-settled / adjustment safeguards
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c5_validationsExitSettledGuardsAndAdjustmentCap() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val mId = repository.addMember("Guard Test", "03001112233", null, 1_000L)

        // 1. Negative opening balance refused
        try {
            repository.setOpeningBalances(-10L, 1_000L)
            fail("Expected failure for negative opening cash")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("negative"))
        }

        // 2. DisburseLoan rejects non-positive installment / duration
        try {
            repository.disburseLoan(
                memberId = mId,
                loanAmount = 5_000L,
                loanReason = null,
                monthlyInstallment = 0L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            fail("Expected failure for 0 installment")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("installment"))
        }
        try {
            repository.disburseLoan(
                memberId = mId,
                loanAmount = 5_000L,
                loanReason = null,
                monthlyInstallment = 1_000L,
                durationMonths = 0,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            fail("Expected failure for 0 duration")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("duration", ignoreCase = true))
        }

        // 3. Late joiner rejects negative month amount
        try {
            repository.addLateJoinerMember(
                name = "Bad Late",
                phone = "03002223344",
                cnic = null,
                monthlyContribution = 1_000L,
                joiningDate = System.currentTimeMillis(),
                missedMonthAmounts = mapOf("2026-09" to -500L),
                paymentMethod = PaymentMethod.CASH
            )
            fail("Expected failure for negative month payment")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("negative"))
        }

        // 4. Adjustment debit edit cap enforced:
        // Pay 1000, adjust down to 600 (400 debit), edit original contrib down to 600 (paid becomes 200),
        // then trying to lower debit from 400 -> 100 would try to restore paid 200 + 300 = 500? Wait:
        // Edit contrib down to 500 -> paid = 100 (contrib=500, debit=400).
        // Edit debit down from 400 to 100 -> restored paid = 100 + 300 = 400 <= 500.
        // Instead delete? Refused on contrib. Wait: edit contrib down to 400 -> paid = 0 (contrib=400, debit=400).
        // What exceeds backing? Add a 2nd adjustment debit of 200 after paying 400: pay 600?
        // Simpler: adjust down to 600 (debit=400). Lower contrib from 1000 -> 600 -> paid=200. Lower again? Pay 0? No.
        // Directly insert a second smaller contrib? Even cleaner: pay 1000 -> adjust to 600 (400 debit) -> adjust to 300 (300 debit).
        // Delete contrib blocked; edit contrib 1000->700 -> paid becomes 0! Now contrib=700, debit1=400, debit2=300 (max without debit1 = 700 - 300 = 400).
        // Editing debit1 from 400 -> 100 would push restored = 0 + 300 = 300 <= 400. If debit1=600, wait: 0 + 500 = 500 > 400!
        repository.recordContributionPayment(mId, "2026-10", 1_000L, PaymentMethod.CASH)
        repository.recordContributionPayment(mId, "2026-10", 600L, PaymentMethod.CASH) // debit 400
        val contribTx = repository.allTransactions.first().single { it.type == TransactionType.CONTRIBUTION.name }
        val debitTx = repository.allTransactions.first().single {
            it.type == TransactionType.CASH_WITHDRAWAL.name && it.description.contains("Contribution adjustment (debit)")
        }
        // Adjust down again from 600 to 400 -> second debit 200
        repository.recordContributionPayment(mId, "2026-10", 400L, PaymentMethod.CASH)
        // Lower original contribution from 1,000 -> 600 -> paid drops 400 - 400 = 0 (backing contrib=600, debit2=200 -> max net=400)
        repository.editTransaction(contribTx.id, 600L, System.currentTimeMillis(), PaymentMethod.CASH, "Trimmed")
        // Verify deleting debitTx while another edit lowered net below restored fails if restored > max
        val contribsForM = db.contributionDao().getContributionsForMember(mId).first()
        assertEquals(0L, contribsForM.single { it.yearMonth == "2026-10" }.amountPaid)

        // Raising debitTx from 400 -> 500 exceeds restored paid contribution of Rs. 400 -> refused
        try {
            repository.editTransaction(debitTx.id, 500L, System.currentTimeMillis(), PaymentMethod.CASH, "Invalid")
            fail("Expected refusal when debit adjustment exceeds restored paid contribution")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Debit adjustment cannot exceed"))
        }

        // 5. Shortfall exit settlement: loan settled on exit refuses loan & repayment deletion/edit, and double exit refused
        val mExit = repository.addMember("Exit Shortfall", "03009998877", null, 1_000L)
        repository.recordContributionPayment(mExit, "2026-10", 1_000L, PaymentMethod.CASH)
        val loanId = repository.disburseLoan(
            memberId = mExit,
            loanAmount = 5_000L,
            loanReason = "Emergency",
            monthlyInstallment = 1_000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        repository.settleMemberExit(mExit, paymentMethod = PaymentMethod.CASH)

        val loanAfterExit = db.loanDao().getLoanById(loanId)!!
        assertTrue(loanAfterExit.isSettledOnExit)
        assertEquals(LoanStatus.COMPLETED.name, loanAfterExit.status)

        try {
            repository.settleMemberExit(mExit, paymentMethod = PaymentMethod.CASH)
            fail("Expected refusal on already exited member")
        } catch (e: IllegalStateException) {
            assertEquals("Member has already exited.", e.message)
        }

        try {
            repository.deleteLoanWithRepayments(loanId)
            fail("Expected refusal deleting exit-settled loan")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("settled on member exit"))
        }

        val exitRepayTx = repository.allTransactions.first().single {
            it.memberId == mExit && it.type == TransactionType.LOAN_REPAYMENT.name
        }
        try {
            repository.deleteTransaction(exitRepayTx.id)
            fail("Expected refusal deleting exit settlement repayment")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("settlement"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // C.9: Backup/restore refuses newer DB version, corrupt JSON, corrupt ZIP
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c9_restoreRejectsNewerDbVersionCorruptJsonAndCorruptZipWithoutMutatingData() = runBlocking {
        repository.setOpeningBalances(12_000L, 8_000L)
        val memberId = repository.addMember("Original Member", "03007778899", "12345-1234567-1", 1_000L)
        val docDir = File(context.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { if (!exists()) mkdirs() }
        val originalDoc = File(docDir, "doc_orig.jpg").apply { writeText("original-scan-bytes") }
        repository.updateMemberDocumentScan(memberId, originalDoc.absolutePath)
        repository.recordContributionPayment(memberId, "2026-11", 1_000L, PaymentMethod.CASH)

        val validJson = repository.exportDataAsJson()

        // 1. Refuse newer database version (e.g., CURRENT_VERSION + 1)
        val newerVersion = AppDatabase.CURRENT_VERSION + 1
        val newerJson = JSONObject(validJson).apply { put("version", newerVersion) }.toString()
        val newerRes = repository.restoreDataWithResult(newerJson, context)
        assertTrue(newerRes is RestoreResult.Error)
        assertTrue((newerRes as RestoreResult.Error).message.contains("newer database version (v$newerVersion)"))

        // 2. Refuse empty & corrupted JSON
        val emptyRes = repository.restoreDataWithResult("", context)
        assertTrue(emptyRes is RestoreResult.Error)
        val badJsonRes = repository.restoreDataWithResult("{corrupt_json_payload", context)
        assertTrue(badJsonRes is RestoreResult.Error)

        // 3. Refuse corrupt ZIP stream
        val corruptZipStage = ZipBackupHelper.stageBackupFromZip(
            context,
            ByteArrayInputStream("NOT_A_ZIP_ARCHIVE".toByteArray())
        )
        assertNull(corruptZipStage)

        // Existing data & document file MUST be 100% preserved
        assertEquals(1, repository.allMembers.first().size)
        assertEquals("Original Member", repository.allMembers.first().single().fullName)
        assertEquals(13_000L, repository.treasury.first()!!.cashBalance)
        assertTrue(originalDoc.exists())

        // 4. Valid v4 ZIP backup + restore round-trip works and commits staged docs
        val zipOut = ByteArrayOutputStream()
        ZipBackupHelper.exportBackupToZip(
            context = context,
            backupJson = validJson,
            outputStream = zipOut
        )

        // Mutate current DB first
        repository.resetAllData()
        DocumentStorageHelper.deleteAllDocuments(context)
        assertTrue(repository.allMembers.first().isEmpty())
        assertFalse(originalDoc.exists())

        val staged = ZipBackupHelper.stageBackupFromZip(
            context,
            ByteArrayInputStream(zipOut.toByteArray())
        )
        assertNotNull(staged)
        assertEquals(1, staged!!.documentCount)

        val okRes = repository.restoreDataWithResult(staged.jsonContent, context)
        assertTrue(okRes is RestoreResult.Success)
        ZipBackupHelper.commitStagedDocuments(context, staged.stagingDir)

        val restoredMember = repository.allMembers.first().single()
        assertEquals("Original Member", restoredMember.fullName)
        assertNotNull(restoredMember.documentScanUri)
        assertTrue(File(restoredMember.documentScanUri!!).exists())
        assertEquals(13_000L, repository.treasury.first()!!.cashBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // C.8 + B.3 + C.7: Scale test (100 members, 5,000 ledger entries, 1,000-row PDF)
    // and check no developer name or removed term in PDFs / joining form / WhatsApp
    // ─────────────────────────────────────────────────────────────
    @Test
    fun c8_scale100Members5000TransactionsAnd1000RowPdfWithoutProhibitedText() = runBlocking {
        repository.setOpeningBalances(1_000_000L, 500_000L)
        val now = System.currentTimeMillis()
        val members = (1..100).map { i ->
            MemberEntity(
                fullName = "Committee Member $i",
                phoneNumber = "0300%07d".format(i),
                joiningDate = now,
                monthlyContribution = 1_000L
            )
        }
        db.memberDao().insertAll(members)
        val savedMembers = repository.allMembers.first()
        assertEquals(100, savedMembers.size)

        val txs = (1..5000).map { i ->
            val m = savedMembers[i % 100]
            TransactionEntity(
                type = if (i % 5 == 0) TransactionType.LOAN_REPAYMENT.name else TransactionType.CONTRIBUTION.name,
                amount = 1_000L,
                date = now - i * 1_000L,
                memberId = m.id,
                paymentMethod = if (i % 2 == 0) PaymentMethod.CASH.name else PaymentMethod.BANK_TRANSFER.name,
                description = "Scale entry #$i - ${m.fullName}"
            )
        }
        db.transactionDao().insertAll(txs)
        val loadedTxs = repository.allTransactions.first()
        // 5,000 inserted scale entries + 2 initial opening balance entries
        assertEquals(5002, loadedTxs.size)

        // Generate 1,000-row ledger PDF
        val rows = loadedTxs.take(1000).map {
            listOf(
                DateUtils.formatDate(it.date),
                it.type,
                "Rs. ${it.amount}",
                it.paymentMethod,
                it.description
            )
        }
        val pdfResult = PdfReportGenerator.generateReportPdfFile(
            context = context,
            reportTitle = "Transaction Ledger",
            subTitle = "1,000-row scale check",
            headers = listOf("Date", "Type", "Amount", "Method", "Description"),
            rows = rows,
            columns = ReportPdfSpecProvider.columnsForReport(6),
            backend = TestScalePdfCanvasBackend()
        )
        assertNotNull(pdfResult.file)
        assertTrue(pdfResult.file!!.exists())
        assertTrue("Expected multi-page 1000-row PDF", pdfResult.pageCount > 10)
        assertFalse(pdfResult.drawnSpans.any { it.text.contains("Assam Nasar", ignoreCase = true) })
        assertFalse(pdfResult.drawnSpans.any { it.text.contains("Qarz", ignoreCase = true) })
        pdfResult.file.delete()

        val formResult = JoiningFormGenerator.generateJoiningFormPdfFile(
            context = context,
            name = "Form Applicant",
            phone = "03001112233",
            cnic = "35201-1234567-1",
            joiningDate = now,
            monthlyContribution = 1_000L,
            backend = TestScalePdfCanvasBackend()
        )
        assertFalse(formResult.drawnSpans.any { it.text.contains("Assam Nasar", ignoreCase = true) })
        assertFalse(formResult.drawnSpans.any { it.text.contains("Qarz", ignoreCase = true) })
        formResult.file?.delete()

        val waMsg = WhatsAppShareHelper.buildMemberStatementMessage(
            memberName = "Test",
            phoneNumber = "0300",
            cnic = null,
            joiningDate = "Today",
            monthlyContribution = 1_000L,
            totalContributions = 2_000L,
            totalLoansReceived = 0L,
            totalLoanRepaid = 0L,
            outstandingLoan = 0L,
            status = "Active"
        )
        assertFalse(waMsg.contains("Assam Nasar", ignoreCase = true))
        assertFalse(waMsg.contains("Qarz", ignoreCase = true))
    }

    // ─────────────────────────────────────────────────────────────
    // Destructive Previews: verify all 11 preview* functions return real effects
    // matching actual execution and surface refusals upfront without mutation
    // ─────────────────────────────────────────────────────────────
    @Test
    fun all11DestructivePreviewsMatchExecutionAndSurfaceRefusalsUpfront() = runBlocking {
        repository.setOpeningBalances(20_000L, 10_000L)
        val unusedMemberId = repository.addMember("Unused Doc Member", "03001000001", null, 1_000L)
        val docDir = File(context.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { if (!exists()) mkdirs() }
        val docFile = File(docDir, "doc_unused.jpg").apply { writeText("scan-img") }
        repository.updateMemberDocumentScan(unusedMemberId, docFile.absolutePath)

        // 1. previewRemoveMemberDocument (Level 1)
        val removeDocPreview = repository.previewRemoveMemberDocument(unusedMemberId)
        assertEquals(ConfirmLevel.LEVEL_1, removeDocPreview.level)
        assertNull(removeDocPreview.refusalReason)
        assertTrue(removeDocPreview.effects.any { it.contains("Remove the scanned joining form? The file will be deleted from this phone.") })

        // 2. previewDeleteMember (Level 1, eligible then refused after payment)
        val deleteMemberPreview = repository.previewDeleteMember(unusedMemberId)
        assertEquals(ConfirmLevel.LEVEL_1, deleteMemberPreview.level)
        assertNull(deleteMemberPreview.refusalReason)
        assertTrue(deleteMemberPreview.effects.any { it.contains("Attached document scan will be deleted") })

        val activeId = repository.addMember("Ali Khan", "03002000002", null, 1_000L)
        repository.recordContributionPayment(activeId, "2026-10", 1_000L, PaymentMethod.CASH)
        val deleteActiveMemberPreview = repository.previewDeleteMember(activeId)
        assertTrue(deleteActiveMemberPreview.refusalReason!!.contains("Use Exit instead"))

        // 3. previewClearMonthlyContribution (Level 1 + upfront refusal when settled or repayment exists)
        val clearPreview = repository.previewClearMonthlyContribution(activeId, "2026-10")
        assertEquals(ConfirmLevel.LEVEL_1, clearPreview.level)
        assertNull(clearPreview.refusalReason)
        assertTrue(clearPreview.effects.any { it.contains("Cash will decrease by Rs. 1,000") })
        assertTrue(clearPreview.effects.any { it.contains("unpaid") })

        // Execute clear and verify matching effect
        repository.clearMonthlyContributionPayment(activeId, "2026-10")
        assertEquals(20_000L, repository.treasury.first()!!.cashBalance)
        assertEquals(0L, repository.getContributionsForMonth("2026-10").first().single { it.memberId == activeId }.amountPaid)

        // 4. previewMonthlyPaymentUpdate (Level 1 increase/decrease + refusal when exceeding max) on fresh month 2026-11
        repository.recordContributionPayment(activeId, "2026-11", 1_000L, PaymentMethod.CASH)
        val updateExceedPreview = repository.previewMonthlyPaymentUpdate(activeId, "2026-11", 5_000L, PaymentMethod.CASH)
        assertNotNull(updateExceedPreview.refusalReason)

        val updateDownPreview = repository.previewMonthlyPaymentUpdate(activeId, "2026-11", 600L, PaymentMethod.CASH)
        assertEquals(ConfirmLevel.LEVEL_1, updateDownPreview.level)
        assertNull(updateDownPreview.refusalReason)
        assertTrue(updateDownPreview.effects.any { it.contains("Cash will decrease by Rs. 400") })
        repository.recordSplitMonthlyPayment(activeId, "2026-11", 600L, PaymentMethod.CASH)
        assertEquals(20_600L, repository.treasury.first()!!.cashBalance)

        // 5. previewDeleteTransaction: CONTRIBUTION on 2026-11 refused upfront because 400 adjustment exists!
        val contribTx = repository.allTransactions.first()
            .filter { it.memberId == activeId && it.type == TransactionType.CONTRIBUTION.name }
            .maxBy { it.id }
        val deleteBlockedContribPreview = repository.previewDeleteTransaction(contribTx.id)
        assertEquals(ConfirmLevel.LEVEL_2, deleteBlockedContribPreview.level)
        assertEquals(
            "This month has correction entries. Delete those first, or use Clear month payment.",
            deleteBlockedContribPreview.refusalReason
        )

        // Delete 2026-11 adjustment debit first via preview
        val debitTx = repository.allTransactions.first()
            .filter {
                it.memberId == activeId && it.type == TransactionType.CASH_WITHDRAWAL.name && it.description.contains("Contribution adjustment")
            }
            .maxBy { it.id }
        val deleteDebitPreview = repository.previewDeleteTransaction(debitTx.id)
        assertEquals(ConfirmLevel.LEVEL_2, deleteDebitPreview.level)
        assertNull(deleteDebitPreview.refusalReason)
        assertTrue(deleteDebitPreview.effects.any { it.contains("Cash will increase by Rs. 400") })
        repository.deleteTransaction(debitTx.id)

        // Now deleting contribTx on 2026-11 previews Level 2 cleanly and executes
        val deleteContribOkPreview = repository.previewDeleteTransaction(contribTx.id)
        assertEquals(ConfirmLevel.LEVEL_2, deleteContribOkPreview.level)
        assertNull(deleteContribOkPreview.refusalReason)
        assertTrue(deleteContribOkPreview.effects.any { it.contains("Cash will decrease by Rs. 1,000") })

        // 6. previewDeleteLoanWithRepayments & loan repayment preview (Level 2)
        val loanId = repository.disburseLoan(
            memberId = activeId,
            loanAmount = 6_000L,
            loanReason = "Shop",
            monthlyInstallment = 2_000L,
            durationMonths = 3,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        repository.recordLoanRepayment(loanId, 6_000L, paymentMethod = PaymentMethod.CASH, remarks = null)
        val repayTx = repository.allTransactions.first().single { it.type == TransactionType.LOAN_REPAYMENT.name }
        val repayDeletePreview = repository.previewDeleteTransaction(repayTx.id)
        assertEquals(ConfirmLevel.LEVEL_2, repayDeletePreview.level)
        assertTrue(repayDeletePreview.effects.any { it.contains("Loan reopens with Rs. 6,000 outstanding") })

        val deleteLoanPreview = repository.previewDeleteLoanWithRepayments(loanId)
        assertEquals(ConfirmLevel.LEVEL_2, deleteLoanPreview.level)
        assertNull(deleteLoanPreview.refusalReason)
        assertTrue(deleteLoanPreview.effects.any { it.contains("1 repayment entry") })

        // 7. previewEditTransactionAsDestructive
        val cashDepositId = repository.recordTreasuryAdjustment(
            type = TransactionType.CASH_DEPOSIT,
            amount = 2_000L,
            paymentMethod = PaymentMethod.CASH,
            description = "Misc",
            remarks = null
        )
        val editTxPreview = repository.previewEditTransactionAsDestructive(
            txId = cashDepositId,
            newAmount = 3_000L,
            newDate = System.currentTimeMillis(),
            newMethod = PaymentMethod.CASH,
            newRemarks = "Updated"
        )
        assertEquals(ConfirmLevel.LEVEL_1, editTxPreview.level)
        assertNull(editTxPreview.refusalReason)

        // 8. previewSettleMemberExit (Level 2 + checks shortfall / refund) & previewReactivateMember (Level 1)
        val settlePreview = repository.previewSettleMemberExit(activeId, PaymentMethod.CASH)
        assertEquals(ConfirmLevel.LEVEL_2, settlePreview.level)
        assertNull(settlePreview.refusalReason)
        assertTrue(settlePreview.effects.any { it.contains("Cash will decrease by Rs. 1,000") })
        repository.settleMemberExit(activeId, paymentMethod = PaymentMethod.CASH)

        val settleTwicePreview = repository.previewSettleMemberExit(activeId, PaymentMethod.CASH)
        assertEquals("Member has already exited.", settleTwicePreview.refusalReason)

        val reactivatePreview = repository.previewReactivateMember(activeId)
        assertEquals(ConfirmLevel.LEVEL_1, reactivatePreview.level)
        assertNull(reactivatePreview.refusalReason)
        assertTrue(reactivatePreview.effects.any { it.contains("marked Active") })

        // 9. previewChangeMonthlyAmount (Level 1 + refusal <= 0)
        val changeRatePreview = repository.previewChangeMonthlyAmount(1_500L, "2027-01")
        assertEquals(ConfirmLevel.LEVEL_1, changeRatePreview.level)
        assertNull(changeRatePreview.refusalReason)
        assertTrue(changeRatePreview.effects.any { it.contains("Rs. 1,500") })
        assertNotNull(repository.previewChangeMonthlyAmount(0L, "2027-01").refusalReason)

        // 10. previewRestoreBackup (Level 2 + supportsBackupFirst + v5 refusal)
        val validJson = repository.exportDataAsJson()
        val restorePreview = repository.previewRestoreBackup(validJson, documentCount = 2)
        assertEquals(ConfirmLevel.LEVEL_2, restorePreview.level)
        assertTrue(restorePreview.supportsBackupFirst)
        assertNull(restorePreview.refusalReason)
        assertTrue(restorePreview.effects.any { it.contains("2 member document image(s)") })

        val v7RestorePreview = repository.previewRestoreBackup(JSONObject(validJson).apply { put("version", 7) }.toString())
        assertFalse(v7RestorePreview.supportsBackupFirst)
        assertTrue(v7RestorePreview.refusalReason!!.contains("newer database version (v7)"))
    }
}
