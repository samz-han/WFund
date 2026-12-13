package com.example

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.repository.AmanahRepository
import com.example.data.repository.RestoreResult
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DocumentStorageHelper
import com.example.util.JoiningFormGenerator
import com.example.util.LoanFormGenerator
import com.example.util.PdfCanvasBackend
import com.example.util.ZipBackupHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.util.Calendar

private class LoanFormTestPdfCanvasBackend : PdfCanvasBackend {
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
class RejoinAndLoanFormTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: AmanahRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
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
        context.deleteDatabase("migration_v4_test.db")
        DocumentStorageHelper.deleteAllDocuments(context)
    }

    private fun millisFor(year: Int, monthZeroBased: Int, day: Int = 15): Long =
        Calendar.getInstance().apply {
            set(year, monthZeroBased, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // ─────────────────────────────────────────────────────────────
    // Room Migration 4 -> 5 preserves existing loans with null documentScanUri
    // ─────────────────────────────────────────────────────────────
    @Test
    fun roomMigration4To5_preservesExistingLoansAndAddsNullableDocumentScanUri() = runBlocking {
        val dbName = "migration_v4_test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettledOnExit` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '81ac5f5ebbb5ad0c541def3c2dd052f9')")

        rawDb.execSQL("INSERT INTO members (id, fullName, phoneNumber, joiningDate, monthlyContribution, isActive) VALUES (1, 'Tariq Mahmood', '03001112233', 1700000000000, 1000, 1)")
        rawDb.execSQL("INSERT INTO loans (id, memberId, loanAmount, loanDate, loanReason, monthlyInstallment, repaymentDurationMonths, paymentMethod, totalRepaid, status, remarks, isSettledOnExit) VALUES (7, 1, 15000, 1700000000000, 'Medical', 1500, 10, 'CASH', 3000, 'ACTIVE', 'Legacy v4 loan', 0)")
        rawDb.execSQL("PRAGMA user_version = 4")
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        try {
            val migratedRepo = AmanahRepository(migratedDb)
            val loan = migratedRepo.allLoans.first().single()
            assertEquals(7L, loan.id)
            assertEquals(15_000L, loan.loanAmount)
            assertEquals("Medical", loan.loanReason)
            assertNull(loan.documentScanUri)

            migratedRepo.updateLoanDocumentScan(7L, "/data/user/0/com.amanahcircle.app/files/loan_documents/doc_loan_7.jpg")
            val updated = migratedDb.loanDao().getLoanById(7L)!!
            assertEquals("/data/user/0/com.amanahcircle.app/files/loan_documents/doc_loan_7.jpg", updated.documentScanUri)
        } finally {
            migratedDb.close()
        }
    }

    // ─────────────────────────────────────────────────────────────
    // CurrencyFormatter: amountToEnglishWords
    // ─────────────────────────────────────────────────────────────
    @Test
    fun amountToEnglishWords_formatsExpectedValues() {
        assertEquals("Zero Rupees Only", CurrencyFormatter.amountToEnglishWords(0L))
        assertEquals("One Thousand Rupees Only", CurrencyFormatter.amountToEnglishWords(1_000L))
        assertEquals("Ten Thousand Rupees Only", CurrencyFormatter.amountToEnglishWords(10_000L))
        assertEquals("Twelve Thousand Three Hundred Forty-Five Rupees Only", CurrencyFormatter.amountToEnglishWords(12_345L))
        assertEquals("One Million Five Hundred Thousand Rupees Only", CurrencyFormatter.amountToEnglishWords(1_500_000L))
    }

    // ─────────────────────────────────────────────────────────────
    // Loan Form PDF: single-page official Loan Application & Agreement, 5th-of-month schedule, aligned signatures, within margins
    // ─────────────────────────────────────────────────────────────
    @Test
    fun loanFormPdf_rendersOfficialSinglePageAgreementWithScheduleAndAlignedSignatures() {
        val longName = "Haji Muhammad Zulqarnain Akram Khan Niazi Of Rawalpindi District Committee"
        val memberId = runBlocking {
            repository.setOpeningBalances(80_000L, 40_000L)
            val mId = repository.addMember(
                name = longName,
                phone = "+92-300-7654321",
                cnic = "35201-9876543-1",
                monthlyContribution = 1_000L,
                joiningDate = millisFor(2026, Calendar.JANUARY, 5)
            )
            repository.disburseLoan(
                memberId = mId,
                loanAmount = 10_000L,
                loanDate = millisFor(2026, Calendar.AUGUST, 10),
                loanReason = "Small grocery stall inventory expansion and urgent family household support",
                monthlyInstallment = 1_000L,
                durationMonths = 10,
                paymentMethod = PaymentMethod.BANK_TRANSFER,
                remarks = null
            )
            mId
        }
        val member = runBlocking { repository.getMember(memberId)!! }
        val loan = runBlocking { repository.allLoans.first().single() }

        val result = LoanFormGenerator.generateLoanFormPdfFile(
            context = context,
            loan = loan,
            member = member,
            backend = LoanFormTestPdfCanvasBackend()
        )

        val file = result.file
        assertNotNull(file)
        assertTrue(file!!.exists())
        assertEquals("Expected single-page Loan Application & Agreement PDF", 1, result.pageCount)

        val allText = result.drawnSpans.joinToString(" ") { it.text }
        assertTrue(allText.contains(JoiningFormGenerator.COMMITTEE_NAME_HEADER))
        assertTrue(allText.contains(LoanFormGenerator.FORM_TITLE))
        assertTrue(allText.contains("A. MEMBER INFORMATION"))
        assertTrue(allText.contains("B. LOAN APPLICATION"))
        assertTrue(allText.contains("C. COMMITTEE APPROVAL"))
        assertTrue(allText.contains("D. LOAN REPAYMENT AGREEMENT"))
        assertTrue(allText.contains("E. INSTALLMENT REPAYMENT SCHEDULE"))
        assertTrue(allText.contains("F. LOAN DISBURSEMENT ACKNOWLEDGMENT"))
        assertTrue(allText.contains("G. WITNESSES"))
        assertTrue(allText.contains("H. FINAL LOAN RECORD (OFFICE USE ONLY)"))
        assertTrue(allText.contains("LOAN CLEARANCE CONFIRMATION"))
        assertTrue(allText.contains("#${loan.id}"))
        assertTrue(allText.contains("Rs. 10,000"))
        assertTrue(allText.contains("Ten Thousand Rupees Only"))
        assertTrue(allText.contains("Rs. 1,000"))
        assertTrue(allText.contains("Bank Transfer"))
        assertTrue(allText.contains("05 Sep 2026")) // First installment due 5th of next month
        assertTrue(allText.contains("05 Jun 2027")) // 10th installment due 5th of 10th month
        assertTrue(allText.contains("5th of every month"))
        assertTrue(allText.contains("35201-9876543-1"))
        assertTrue(allText.contains("+92-300-7654321"))
        assertTrue(allText.contains(LoanFormGenerator.ACKNOWLEDGEMENT_LINE))
        assertTrue(allText.contains("interest-free"))
        assertFalse(allText.contains("Assam Nasar"))
        assertFalse(allText.contains("Qarz"))

        val truncated = result.drawnSpans.filter { it.text.contains("..") }
        assertTrue("Unexpected '..' truncation: $truncated", truncated.isEmpty())

        val leftBound = result.margin - 0.5f
        val rightBound = result.pageWidth - result.margin + 0.5f
        val outOfBounds = result.drawnSpans.filter { it.left < leftBound || it.right > rightBound || it.baselineY > result.pageHeight }
        assertTrue("Out of bounds spans: $outOfBounds", outOfBounds.isEmpty())

        val borrowerSig = result.drawnSpans.first { it.text == "Borrower's Signature" }
        val thumbSig = result.drawnSpans.first { it.text == "Thumb Impression" }
        assertEquals(borrowerSig.baselineY, thumbSig.baselineY, 0.5f)

        val w1Sig = result.drawnSpans.first { it.text.startsWith("Witness 1 Signature") }
        val w2Sig = result.drawnSpans.first { it.text.startsWith("Witness 2 Signature") }
        assertEquals(w1Sig.baselineY, w2Sig.baselineY, 0.5f)

        file.delete()

        // Also verify max 36-month loan renders strictly on 1 page within margins and height
        val longLoan = loan.copy(loanAmount = 36_000L, monthlyInstallment = 1_000L, repaymentDurationMonths = 36)
        val longResult = LoanFormGenerator.generateLoanFormPdfFile(
            context = context,
            loan = longLoan,
            member = member,
            backend = LoanFormTestPdfCanvasBackend()
        )
        assertNotNull(longResult.file)
        assertEquals(1, longResult.pageCount)
        val longOutOfBounds = longResult.drawnSpans.filter { it.left < leftBound || it.right > rightBound || it.baselineY > longResult.pageHeight }
        assertTrue("36-month loan out-of-bounds spans: $longOutOfBounds", longOutOfBounds.isEmpty())
        longResult.file?.delete()
    }

    @Test
    fun joiningFormPdf_rendersOfficialRegistrationSectionsWithinMargins() {
        val result = JoiningFormGenerator.generateJoiningFormPdfFile(
            context = context,
            name = "Bilal Ahmed",
            phone = "03001119988",
            cnic = "35201-0000000-1",
            joiningDate = millisFor(2026, Calendar.MARCH, 5),
            monthlyContribution = 2_000L,
            memberId = 14L,
            preferredPaymentMethod = PaymentMethod.EASYPAISA,
            backend = LoanFormTestPdfCanvasBackend()
        )

        val file = result.file
        assertNotNull(file)
        assertTrue(file!!.exists())
        assertEquals("Expected single-page Membership Registration Form PDF", 1, result.pageCount)

        val allText = result.drawnSpans.joinToString(" ") { it.text }
        assertTrue(allText.contains(JoiningFormGenerator.FORM_TITLE))
        assertTrue(allText.contains("A. PERSONAL INFORMATION"))
        assertTrue(allText.contains("B. REFERENCE INFORMATION"))
        assertTrue(allText.contains("C. FINANCIAL INFORMATION"))
        assertTrue(allText.contains("D. EMERGENCY CONTACT"))
        assertTrue(allText.contains("E. MEMBER'S DECLARATION AND UNDERTAKING"))
        assertTrue(allText.contains("F. COMMITTEE APPROVAL (OFFICE USE ONLY)"))
        assertTrue(allText.contains("REQUIRED DOCUMENTS"))
        assertTrue(allText.contains("5th of Every Month"))
        assertTrue(allText.contains("5th of every month"))
        assertTrue(allText.contains("Bilal Ahmed"))
        assertTrue(allText.contains("#14"))
        assertTrue(allText.contains("Rs. 2,000"))

        val leftBound = result.margin - 0.5f
        val rightBound = result.pageWidth - result.margin + 0.5f
        val outOfBounds = result.drawnSpans.filter { it.left < leftBound || it.right > rightBound || it.baselineY > result.pageHeight }
        assertTrue("Out of bounds spans: $outOfBounds", outOfBounds.isEmpty())
        assertTrue(result.drawnSpans.none { it.text.contains("..") })

        file.delete()
    }

    // ─────────────────────────────────────────────────────────────
    // Rejoin back-payment: rate history, skips paid, 1 lump ledger, delete lump removes rows, next exit refunds, same-month no payment
    // ─────────────────────────────────────────────────────────────
    @Test
    fun rejoinBackPayment_followsRateHistoryDeletesRowsOnLumpDeleteAndCountsOnNextExit() = runBlocking {
        repository.setOpeningBalances(50_000L, 10_000L)
        repository.changeMonthlyAmount(1_000L, "0000-01")
        repository.changeMonthlyAmount(1_500L, "2026-06")

        // Join member in March 2026
        val memberId = repository.addMember(
            name = "Bilal Ahmed",
            phone = "03001119988",
            cnic = "35201-0000000-1",
            monthlyContribution = 1_000L,
            joiningDate = millisFor(2026, Calendar.MARCH, 5)
        )
        // Pay April 2026
        repository.recordContributionPayment(
            memberId = memberId,
            yearMonth = "2026-04",
            amountPaid = 1_000L,
            paymentMethod = PaymentMethod.CASH,
            paymentDate = millisFor(2026, Calendar.APRIL, 10),
            remarks = null
        )

        // Exit & settle on May 10, 2026 (2026-05 row was unpaid -> deleted by settlement)
        repository.settleMemberExit(
            memberId = memberId,
            settlementDate = millisFor(2026, Calendar.MAY, 10),
            paymentMethod = PaymentMethod.CASH
        )
        val exited = repository.getMember(memberId)!!
        assertFalse(exited.isActive)

        // Rejoining in September 2026 -> months from exit (2026-05) up to month before rejoin (2026-08)
        val rejoinDate = millisFor(2026, Calendar.SEPTEMBER, 15)
        val months = repository.getRejoinBackPaymentMonths(memberId, rejoinDate)
        assertEquals(
            listOf(
                "2026-05" to 1_000L,
                "2026-06" to 1_500L,
                "2026-07" to 1_500L,
                "2026-08" to 1_500L
            ),
            months
        )

        // Preview lists the months and total Rs. 5,500
        val preview = repository.previewReactivateMember(memberId, paymentDate = rejoinDate, paymentMethod = PaymentMethod.EASYPAISA)
        assertNull(preview.refusalReason)
        assertTrue(preview.effects.any { it.contains("4 month(s)") && it.contains("May 2026") && it.contains("August 2026") })
        assertTrue(preview.effects.any { it.contains("Rs. 5,500") })

        val bankBefore = repository.treasury.first()!!.bankBalance

        // Confirm rejoin with edited May amount (1,200) -> total 5,700
        val editedMap = mapOf(
            "2026-05" to 1_200L,
            "2026-06" to 1_500L,
            "2026-07" to 1_500L,
            "2026-08" to 1_500L
        )
        repository.reactivateMemberWithBackPayment(
            memberId = memberId,
            missedMonthAmounts = editedMap,
            paymentDate = rejoinDate,
            paymentMethod = PaymentMethod.EASYPAISA
        )

        val reactivated = repository.getMember(memberId)!!
        assertTrue(reactivated.isActive)
        assertNull(reactivated.exitDate)
        assertEquals("2026-10", reactivated.dueFromMonth)
        assertEquals(bankBefore + 5_700L, repository.treasury.first()!!.bankBalance)

        // Check one PAID unsettled contribution row per month + ONE lump ledger entry
        val contribs = db.contributionDao().getContributionsForMember(memberId).first()
        for ((ym, amt) in editedMap) {
            val row = contribs.single { it.yearMonth == ym }
            assertEquals(PaymentStatus.PAID.name, row.status)
            assertEquals(amt, row.amountPaid)
            assertFalse(row.isSettled)
        }
        val rejoinTxs = repository.allTransactions.first().filter {
            it.memberId == memberId && it.description.startsWith(AmanahRepository.REJOIN_CONTRIBUTION_PREFIX)
        }
        assertEquals(1, rejoinTxs.size)
        val lumpTx = rejoinTxs.single()
        assertEquals(5_700L, lumpTx.amount)
        assertFalse(lumpTx.linkedContributionIds.isNullOrBlank())

        // Unsettled back-payments count towards next exit settlement preview
        val nextSettlementPreview = repository.getMemberSettlementPreview(memberId)
        assertEquals(5_700L, nextSettlementPreview.totalUnsettledContributionsPaid)

        // Delete rejoin lump entry -> must REMOVE those 4 contribution rows, not reset them to UNPAID
        val deletePreview = repository.previewDeleteTransaction(lumpTx.id)
        assertNull(deletePreview.refusalReason)
        assertTrue(deletePreview.effects.any { it.contains("removed", ignoreCase = true) })

        repository.deleteTransaction(lumpTx.id)
        for (ym in editedMap.keys) {
            assertNull("Expected $ym row removed after deleting rejoin lump", db.contributionDao().getContribution(memberId, ym))
        }
        assertEquals(bankBefore, repository.treasury.first()!!.bankBalance)

        // Same-month exit & rejoin produces empty back-payment list and reactivates with no payment
        val member2Id = repository.addMember("Sara Khan", "03004445566", null, 1_000L, millisFor(2026, Calendar.AUGUST, 1))
        val sepExit = millisFor(2026, Calendar.SEPTEMBER, 5)
        repository.settleMemberExit(member2Id, settlementDate = sepExit, paymentMethod = PaymentMethod.CASH)
        val sameMonthRejoin = millisFor(2026, Calendar.SEPTEMBER, 20)
        assertTrue(repository.getRejoinBackPaymentMonths(member2Id, sameMonthRejoin).isEmpty())

        val txCountBefore = repository.allTransactions.first().size
        repository.reactivateMemberWithBackPayment(member2Id, emptyMap(), sameMonthRejoin, PaymentMethod.CASH)
        assertTrue(repository.getMember(member2Id)!!.isActive)
        assertEquals("2026-10", repository.getMember(member2Id)!!.dueFromMonth)
        assertEquals(txCountBefore, repository.allTransactions.first().size)
    }

    // ─────────────────────────────────────────────────────────────
    // Backup & Restore ZIP round-trip with loan documentScanUri + Loan delete & reset file cleanup
    // ─────────────────────────────────────────────────────────────
    @Test
    fun backupRestoreZip_preservesLoanDocumentScanAndDeleteLoanDeletesFileAfterDbSuccess() = runBlocking {
        repository.setOpeningBalances(50_000L, 20_000L)
        val memberId = repository.addMember("Kashif Ali", "03008889900", "35201-7777777-1", 1_000L)

        val memberDocDir = File(context.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { mkdirs() }
        val memberScanFile = File(memberDocDir, "doc_member_kashif.jpg").apply { writeBytes("member-img-bytes".toByteArray()) }
        repository.updateMemberDocumentScan(memberId, memberScanFile.absolutePath)

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 8_000L,
            loanReason = "Education",
            monthlyInstallment = 1_000L,
            durationMonths = 8,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        val loanDocDir = File(context.filesDir, DocumentStorageHelper.LOAN_DOCUMENTS_DIR).apply { mkdirs() }
        val loanScanFile = File(loanDocDir, "doc_loan_${loanId}.jpg").apply { writeBytes("loan-signed-bytes".toByteArray()) }
        repository.updateLoanDocumentScan(loanId, loanScanFile.absolutePath)

        val exportedJson = repository.exportDataAsJson()
        val zipOut = ByteArrayOutputStream()
        ZipBackupHelper.exportBackupToZip(
            context = context,
            backupJson = exportedJson,
            outputStream = zipOut
        )

        // Wipe DB and files
        repository.resetAllData()
        DocumentStorageHelper.deleteAllDocuments(context)
        assertFalse(memberScanFile.exists())
        assertFalse(loanScanFile.exists())

        // Restore from ZIP
        val staged = ZipBackupHelper.stageBackupFromZip(context, ByteArrayInputStream(zipOut.toByteArray()))
        assertNotNull(staged)
        assertEquals(2, staged!!.documentCount)

        val restoreResult = repository.restoreDataWithResult(staged.jsonContent, context)
        assertTrue(restoreResult is RestoreResult.Success)
        ZipBackupHelper.commitStagedDocuments(context, staged.stagingDir)

        val restoredLoan = repository.allLoans.first().single()
        assertEquals(loanScanFile.absolutePath, restoredLoan.documentScanUri)
        val restoredScanPath = restoredLoan.documentScanUri!!
        assertTrue(File(restoredScanPath).exists())
        assertEquals("loan-signed-bytes", File(restoredScanPath).readText())

        // Normal loan deletion removes DB row & returns scan path to delete from disk
        val returnedPath = repository.deleteLoanWithRepayments(restoredLoan.id)
        assertEquals(loanScanFile.absolutePath, returnedPath)
        DocumentStorageHelper.deleteDocument(returnedPath)
        assertFalse(loanScanFile.exists())

        // If loan deletion is refused (settled on exit), loan & its scan file remain untouched
        val vmStore = ViewModelStore()
        val vm = ViewModelProvider(
            vmStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = AmanahViewModel(app) as T
            }
        )[AmanahViewModel::class.java]
        val settledLoanId = runBlocking {
            vm.repository.setOpeningBalances(50_000L, 10_000L)
            val m2 = vm.repository.addMember("Exited Borrower", "03005551122", null, 1_000L)
            val l2 = vm.repository.disburseLoan(m2, 4_000L, System.currentTimeMillis(), "Emergency", 1_000L, 4, PaymentMethod.CASH, null)
            val f2 = File(loanDocDir, "doc_loan_${l2}.jpg").apply { writeBytes("settled-loan-scan".toByteArray()) }
            vm.repository.updateLoanDocumentScan(l2, f2.absolutePath)
            vm.repository.settleMemberExit(m2, paymentMethod = PaymentMethod.CASH)
            l2
        }
        try {
            vm.repository.deleteLoanWithRepayments(settledLoanId)
            fail("Expected settled loan delete refusal")
        } catch (_: IllegalStateException) {
            // Expected
        }
        val settledLoan = vm.repository.allLoans.first().single { it.id == settledLoanId }
        assertTrue(File(settledLoan.documentScanUri!!).exists())
        vmStore.clear()
    }
}
