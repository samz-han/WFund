package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.CommitteeRulesData
import com.example.data.model.LoanEntity
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.remote.CloudAuthState
import com.example.data.remote.FirestoreConstants
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.AmanahRepository
import com.example.data.repository.RestoreResult
import com.example.ui.loans.LoanCardItem
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DateUtils
import com.example.util.DriveBackupFile
import com.example.util.GoogleDriveBackupManager
import com.example.util.JoiningFormGenerator
import com.example.util.LoanFormGenerator
import com.example.util.PdfCanvasBackend
import com.example.util.ScanShareAndExportHelper
import com.example.util.WhatsAppShareHelper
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar

private class HardeningPdfBackend : PdfCanvasBackend {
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
class WelfareFundMigrationAndHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: AmanahRepository
    private lateinit var vmStore: ViewModelStore

    private fun createVm(): AmanahViewModel = ViewModelProvider(
        vmStore,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AmanahViewModel(app) as T
        }
    )[AmanahViewModel::class.java]

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        vmStore = ViewModelStore()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
        app.deleteDatabase("migration_v5_v6_test.db")
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = AmanahRepository(db)
    }

    @After
    fun tearDown() {
        vmStore.clear()
        db.close()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
        app.deleteDatabase("migration_v5_v6_test.db")
    }

    @Test
    fun migration5To6_preservesV5RowsWithNullAuditAndApprovalFields() = runBlocking {
        val now = System.currentTimeMillis()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(app)
                .name("migration_v5_v6_test.db")
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(sDb: SupportSQLiteDatabase) {
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        sDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettledOnExit` INTEGER NOT NULL DEFAULT 0, `documentScanUri` TEXT)")
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL DEFAULT '')")
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        sDb.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")

                        sDb.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`) VALUES (1, 'Tariq Mehmood', '03001112233', $now, 1000, 1)")
                        sDb.execSQL("INSERT INTO `loans` (`id`, `memberId`, `loanAmount`, `loanDate`, `loanReason`, `monthlyInstallment`, `repaymentDurationMonths`, `paymentMethod`, `totalRepaid`, `status`, `remarks`) VALUES (1, 1, 20000, $now, 'Medical', 2000, 10, 'CASH', 0, 'ACTIVE', 'Legacy v5 loan')")
                        sDb.execSQL("INSERT INTO `transactions` (`id`, `type`, `amount`, `date`, `memberId`, `paymentMethod`, `description`, `remarks`, `referenceId`) VALUES (1, 'LOAN_DISBURSEMENT', 20000, $now, 1, 'CASH', 'Legacy disbursement', 'Old remark', 1)")
                    }

                    override fun onUpgrade(sDb: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(app, AppDatabase::class.java, "migration_v5_v6_test.db")
            .addMigrations(AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val loan = migratedDb.loanDao().getLoanById(1L)
            assertNotNull(loan)
            assertEquals(20000L, loan!!.loanAmount)
            assertNull(loan.committeeApprovalStatus)
            assertNull(loan.approvedByCommittee)

            val tx = migratedDb.transactionDao().getTransactionById(1L)
            assertNotNull(tx)
            assertEquals("Legacy disbursement", tx!!.description)
            assertNull(tx.createdByEmail)
            assertNull(tx.updatedByEmail)
            assertNull(tx.updatedAtMillis)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun recordContributionPayment_crossPoolSwitchMaintainsExactCashAndBankTotals() = runBlocking {
        repo.setOpeningBalances(cashBalance = 5000L, bankBalance = 5000L)
        val memberId = repo.addMember("Ali Raza", "03001234567", null, System.currentTimeMillis(), 1000L)

        // 1. Initial Cash payment of 1,000
        repo.recordContributionPayment(memberId, "2026-09", 1000L, PaymentMethod.CASH)
        var treasury = db.treasuryDao().getTreasurySync()!!
        assertEquals(6000L, treasury.cashBalance)
        assertEquals(5000L, treasury.bankBalance)

        // 2. Switch Cash -> Bank Transfer with delta == 0 (still 1,000)
        repo.recordContributionPayment(memberId, "2026-09", 1000L, PaymentMethod.BANK_TRANSFER)
        treasury = db.treasuryDao().getTreasurySync()!!
        assertEquals(5000L, treasury.cashBalance)
        assertEquals(6000L, treasury.bankBalance)

        // 3. Switch Bank Transfer -> Cash with delta > 0 (1,000 -> 1,500)
        repo.recordContributionPayment(memberId, "2026-09", 1500L, PaymentMethod.CASH)
        treasury = db.treasuryDao().getTreasurySync()!!
        assertEquals(6500L, treasury.cashBalance)
        assertEquals(5000L, treasury.bankBalance)

        // 4. Switch Cash -> EasyPaisa (Bank pool) with delta < 0 (1,500 -> 800)
        repo.recordContributionPayment(memberId, "2026-09", 800L, PaymentMethod.EASYPAISA)
        treasury = db.treasuryDao().getTreasurySync()!!
        assertEquals(5000L, treasury.cashBalance)
        assertEquals(5800L, treasury.bankBalance)
    }

    @Test
    fun recordSplitMonthlyPayment_crossPoolSwitchRecomputesCashAndBankAccuratelyAndGuardsNegativePool() = runBlocking {
        repo.setOpeningBalances(cashBalance = 25000L, bankBalance = 1000L)
        val memberId = repo.addMember("Bilal Ahmed", "03011112222", null, System.currentTimeMillis(), 1000L)
        repo.disburseLoan(memberId, 10000L, loanReason = "Emergency", monthlyInstallment = 1000L, durationMonths = 10, paymentMethod = PaymentMethod.CASH, remarks = null)
        // Treasury now: cash = 15,000, bank = 1,000

        // Record split payment in Bank: 1,000 contribution + 1,000 loan = 2,000
        repo.recordSplitMonthlyPayment(memberId, "2026-09", 2000L, PaymentMethod.BANK_TRANSFER)
        var treasury = db.treasuryDao().getTreasurySync()!!
        assertEquals(15000L, treasury.cashBalance)
        assertEquals(3000L, treasury.bankBalance)

        // Switch same month's contribution to Cash with delta == 0 (1,000 contribution moves Bank -> Cash; 1,000 loan repayment keeps its own ledger entry in Bank)
        repo.recordSplitMonthlyPayment(memberId, "2026-09", 2000L, PaymentMethod.CASH)
        treasury = db.treasuryDao().getTreasurySync()!!
        assertEquals(16000L, treasury.cashBalance)
        assertEquals(2000L, treasury.bankBalance)

        // Drain Cash via adjustment so Cash = 500 (< 1,000 paid in Cash), then attempt switching Cash -> Bank: must refuse cleanly
        repo.recordTreasuryAdjustment(
            type = TransactionType.CASH_WITHDRAWAL,
            amount = 15500L,
            paymentMethod = PaymentMethod.CASH,
            description = "Test drain",
            remarks = null
        )
        try {
            repo.recordSplitMonthlyPayment(memberId, "2026-09", 2000L, PaymentMethod.BANK_TRANSFER)
            fail("Expected refusal when switching out of an account with insufficient balance")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("Insufficient funds", ignoreCase = true))
        }
    }

    @Test
    fun editTransaction_preservesCreatedByEmailRejoinRemarkAndLoanRemarks() = runBlocking {
        repo.setOpeningBalances(cashBalance = 50000L, bankBalance = 0L)
        repo.setCurrentActorEmail(FirestoreConstants.SUPER_ADMIN_EMAIL)

        val joinTime = Calendar.getInstance().apply { set(2026, Calendar.JANUARY, 10, 12, 0, 0) }.timeInMillis
        val mId = repo.addMember("Usman", "03009998877", null, joinTime, 1000L)
        repo.settleMemberExit(mId, System.currentTimeMillis(), PaymentMethod.CASH)
        repo.reactivateMemberWithBackPayment(
            memberId = mId,
            missedMonthAmounts = mapOf("2026-02" to 1000L, "2026-03" to 1000L),
            paymentDate = System.currentTimeMillis(),
            paymentMethod = PaymentMethod.CASH
        )

        val txsBefore = repo.allTransactions.first()
        val rejoinTx = txsBefore.first { it.type == TransactionType.CONTRIBUTION.name }
        assertEquals(FirestoreConstants.SUPER_ADMIN_EMAIL, rejoinTx.createdByEmail)

        // Now Co-Admin edits the rejoin transaction's remarks
        repo.setCurrentActorEmail("coadmin@example.com")
        repo.editTransaction(rejoinTx.id, rejoinTx.amount, rejoinTx.date, PaymentMethod.BANK_TRANSFER, "Updated audit note")

        val editedTx = db.transactionDao().getTransactionById(rejoinTx.id)!!
        assertEquals(FirestoreConstants.SUPER_ADMIN_EMAIL, editedTx.createdByEmail)
        assertEquals("coadmin@example.com", editedTx.updatedByEmail)
        assertNotNull(editedTx.updatedAtMillis)

        // Linked rejoin contributions keep REJOIN_BACK_PAYMENT_REMARK prefix (resume month row remains UNPAID with null remarks)
        val linkedContribs = repo.getContributionsForMember(mId).first()
            .filter { it.yearMonth == "2026-02" || it.yearMonth == "2026-03" }
        assertEquals(2, linkedContribs.size)
        linkedContribs.forEach { c ->
            assertTrue(c.remarks!!.startsWith(AmanahRepository.REJOIN_BACK_PAYMENT_REMARK))
        }

        // Disburse loan with original loan remark, then edit disbursement transaction remark -> loan.remarks must remain intact
        repo.setCurrentActorEmail(FirestoreConstants.SUPER_ADMIN_EMAIL)
        val loanId = repo.disburseLoan(
            memberId = mId,
            loanAmount = 5000L,
            loanReason = "Medical",
            monthlyInstallment = 1000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Original loan committee note"
        )
        val loanTx = repo.allTransactions.first().first { it.type == TransactionType.LOAN_DISBURSEMENT.name && it.referenceId == loanId }
        repo.setCurrentActorEmail("coadmin@example.com")
        repo.editTransaction(loanTx.id, 5000L, loanTx.date, PaymentMethod.CASH, "Edited tx ledger note")
        val updatedLoan = db.loanDao().getLoanById(loanId)!!
        assertEquals("Original loan committee note", updatedLoan.remarks)
    }

    @Test
    fun coAdminCannotRestoreBackup_superAdminCan() {
        val vm = createVm()

        vm.setCloudAuthStateForTesting(
            CloudAuthState.Authorized(
                uid = "co-uid",
                email = "coadmin@example.com",
                displayName = "Co Admin",
                isSuperAdmin = false
            )
        )
        assertTrue(vm.isAuthorizedCoAdmin())
        assertFalse(vm.canRestoreBackup())

        var blockedError: String? = null
        vm.restoreBackupWithResult(
            context = app,
            jsonString = "{}",
            onResult = { res ->
                if (res is RestoreResult.Error) blockedError = res.message
            }
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(blockedError)
        assertTrue(blockedError!!.contains("Super Admin", ignoreCase = true))

        var driveBlockedError: String? = null
        vm.prepareDriveBackupRestore(
            context = app,
            driveFile = DriveBackupFile("dummy-id", "backup.zip", 0L, 100L),
            onNeedsResolution = { fail("Co-admin should not reach onNeedsResolution") },
            onReadyForConfirm = { _, _, _ -> fail("Co-admin should not reach onReadyForConfirm") },
            onError = { driveBlockedError = it }
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(driveBlockedError)
        assertTrue(driveBlockedError!!.contains("Super Admin", ignoreCase = true))

        vm.setCloudAuthStateForTesting(
            CloudAuthState.Authorized(
                uid = "sa-uid",
                email = FirestoreConstants.SUPER_ADMIN_EMAIL,
                displayName = "Super Admin",
                isSuperAdmin = true
            )
        )
        assertFalse(vm.isAuthorizedCoAdmin())
        assertTrue(vm.canRestoreBackup())
    }

    @Test
    fun committeeLoanApproval_persistsRendersInLoanFormPdfAndLoanCard() = runBlocking {
        repo.setOpeningBalances(cashBalance = 50000L, bankBalance = 0L)
        val mId = repo.addMember("Zainab Bibi", "03005556677", "35202-1234567-2", System.currentTimeMillis(), 1000L)
        val approvers = LoanEntity.formatCommitteeApprovers("Admin A", "Admin B", "Admin C")
        val loanId = repo.disburseLoan(
            memberId = mId,
            loanAmount = 15000L,
            loanReason = "Education",
            monthlyInstallment = 1500L,
            durationMonths = 10,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Approved unanimously",
            committeeApprovalStatus = LoanEntity.APPROVAL_APPROVED,
            approvedByCommittee = approvers
        )

        val loan = db.loanDao().getLoanById(loanId)!!
        assertEquals(LoanEntity.APPROVAL_APPROVED, loan.committeeApprovalStatus)
        assertEquals("Admin A | Admin B | Admin C", loan.approvedByCommittee)

        val member = db.memberDao().getMemberById(mId)!!
        val pdfResult = LoanFormGenerator.generateLoanFormPdfFile(app, loan, member, HardeningPdfBackend())
        val drawn = pdfResult.drawnSpans.joinToString("\n") { it.text }
        assertTrue(drawn.contains("Admin A"))
        assertTrue(drawn.contains("Admin B"))
        assertTrue(drawn.contains("Admin C"))
        assertTrue(drawn.contains("WELFARE FUND — INTEREST-FREE LOANS & COMMITTEE FUND"))
        pdfResult.file?.delete()

        composeRule.setContent {
            AmanahTheme {
                LoanCardItem(
                    loan = loan,
                    member = member,
                    onRepay = {},
                    onViewHistory = {},
                    onEdit = {},
                    onDelete = {}
                )
            }
        }
        composeRule.onNodeWithTag("loan_committee_approval_${loan.id}").assertIsDisplayed()
        composeRule.onNodeWithText("Committee: Approved (Admin A, Admin B, Admin C)", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("loan_due_schedule_${loan.id}").assertIsDisplayed()
        Unit
    }

    @Test
    fun offlineSyncGuards_preventCachedOrEmptyRemoteOverwrites() {
        assertFalse(FirestoreSyncRepository.canApplyRemoteSnapshot(remoteIsFromCache = true, remoteHasPendingWrites = false, hasPendingOfflineSync = false, networkConnected = true))
        assertFalse(FirestoreSyncRepository.canApplyRemoteSnapshot(remoteIsFromCache = false, remoteHasPendingWrites = true, hasPendingOfflineSync = false, networkConnected = true))
        assertFalse(FirestoreSyncRepository.canApplyRemoteSnapshot(remoteIsFromCache = false, remoteHasPendingWrites = false, hasPendingOfflineSync = true, networkConnected = true))
        assertFalse(FirestoreSyncRepository.canApplyRemoteSnapshot(remoteIsFromCache = false, remoteHasPendingWrites = false, hasPendingOfflineSync = false, networkConnected = false))
        assertTrue(FirestoreSyncRepository.canApplyRemoteSnapshot(remoteIsFromCache = false, remoteHasPendingWrites = false, hasPendingOfflineSync = false, networkConnected = true))

        assertFalse(FirestoreSyncRepository.canClearLocalOnEmptyRemote(remoteIsFromCache = false, remoteHasPendingWrites = false, hasPendingOfflineSync = false, networkConnected = true, isSuperAdmin = true))
        assertFalse(FirestoreSyncRepository.canClearLocalOnEmptyRemote(remoteIsFromCache = true, remoteHasPendingWrites = false, hasPendingOfflineSync = false, networkConnected = true, isSuperAdmin = false))
        assertFalse(FirestoreSyncRepository.canClearLocalOnEmptyRemote(remoteIsFromCache = false, remoteHasPendingWrites = false, hasPendingOfflineSync = true, networkConnected = true, isSuperAdmin = false))
        assertTrue(FirestoreSyncRepository.canClearLocalOnEmptyRemote(remoteIsFromCache = false, remoteHasPendingWrites = false, hasPendingOfflineSync = false, networkConnected = true, isSuperAdmin = false))
    }

    @Test
    fun dueDatesAndWelfareFundRebrand_andLegacyRestoreCompatibility() = runBlocking {
        // 1. Fifth-of-month contribution due date helpers
        val sepDueMillis = DateUtils.getMonthlyDueDateMillis("2026-09")
        assertEquals("05 Sep 2026", DateUtils.formatDate(sepDueMillis))

        val sep5Evening = Calendar.getInstance().apply { set(2026, Calendar.SEPTEMBER, 5, 18, 0, 0) }.timeInMillis
        val sep6Morning = Calendar.getInstance().apply { set(2026, Calendar.SEPTEMBER, 6, 8, 0, 0) }.timeInMillis
        assertFalse(DateUtils.isContributionOverdue("2026-09", isPaid = false, nowMillis = sep5Evening))
        assertTrue(DateUtils.isContributionOverdue("2026-09", isPaid = false, nowMillis = sep6Morning))
        assertFalse(DateUtils.isContributionOverdue("2026-09", isPaid = true, nowMillis = sep6Morning))

        // 2. Rebrand checks across PDFs, Drive, Scans, WhatsApp, Rules, and Backup JSON
        assertEquals("Welfare Fund Backups", GoogleDriveBackupManager.DRIVE_FOLDER_NAME)
        assertTrue(GoogleDriveBackupManager.buildDatedBackupFileName().startsWith("welfare_fund_backup_"))
        val member = MemberEntity(id = 7L, fullName = "Hassan Ali", phoneNumber = "03001112233", joiningDate = System.currentTimeMillis(), monthlyContribution = 1000L)
        assertEquals("WelfareFund_JoiningForm_Hassan_Ali_7.jpg", ScanShareAndExportHelper.buildMemberScanExportFileName(member))
        assertTrue(JoiningFormGenerator.COMMITTEE_NAME_HEADER.startsWith("WELFARE FUND"))
        assertTrue(LoanFormGenerator.FOOTER_TAGLINE.startsWith("Welfare Fund"))
        assertTrue(CommitteeRulesData.ENGLISH_MAIN_TITLE == "Welfare Fund")
        assertTrue(WhatsAppShareHelper.buildMonthlySummaryMessage("September 2026", 1, 1, 0, 0, 1000L, 0L, 1000L, 0L, 0L).startsWith("Welfare Fund"))

        // 3. Export emits "Welfare Fund" and restore still accepts both "Welfare Fund" and legacy "Amanah Circle"
        repo.setOpeningBalances(cashBalance = 10000L, bankBalance = 0L)
        repo.addMember("Sample Member", "03002223344", null, System.currentTimeMillis(), 1000L)
        val exportedJson = repo.exportDataAsJson()
        val exportedRoot = JSONObject(exportedJson)
        assertEquals("Welfare Fund", exportedRoot.getString("app"))
        assertEquals(6, exportedRoot.getInt("version"))

        val legacyJson = JSONObject(exportedJson).apply { put("app", "Amanah Circle") }.toString()
        assertTrue(repo.restoreDataFromJson(legacyJson))
        assertTrue(repo.restoreDataFromJson(exportedJson))
    }
}
