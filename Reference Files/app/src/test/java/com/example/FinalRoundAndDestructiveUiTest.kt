package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.DestructivePreview
import com.example.ui.auth.AboutDialog
import com.example.ui.auth.AdminAuthScreen
import com.example.ui.auth.LoanReminderSettingsDialog
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.loans.LoansScreen
import com.example.ui.members.ChangeRateDialog
import com.example.ui.members.MemberDetailDialog
import com.example.ui.members.MemberSettlementDialog
import com.example.ui.theme.AmanahTheme
import com.example.ui.transactions.TransactionsScreen
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DocumentStorageHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FinalRoundAndDestructiveUiTest {

    @get:Rule
    val composeRule = androidx.compose.ui.test.junit4.createComposeRule()

    private lateinit var app: Application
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
        DocumentStorageHelper.deleteAllDocuments(app)
    }

    @After
    fun tearDown() {
        vmStore.clear()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
        DocumentStorageHelper.deleteAllDocuments(app)
    }

    private fun idleBriefly() {
        Thread.sleep(25)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun destructiveConfirmDialog_level1Level2RefusalBackupFirstAndSingleTapLock() {
        var confirmedCount = 0
        var dismissedCount = 0
        var exportBackupClicks = 0

        composeRule.setContent {
            AmanahTheme {
                DestructiveConfirmDialog(
                    preview = DestructivePreview(
                        level = ConfirmLevel.LEVEL_2,
                        title = "Restore Backup Data",
                        confirmLabel = "Restore backup",
                        targetSummary = "Backup from Today • 3 members",
                        effects = listOf("All current data will be replaced"),
                        supportsBackupFirst = true
                    ),
                    onDismiss = { dismissedCount++ },
                    onConfirm = { confirmedCount++ },
                    onExportBackupFirst = { exportBackupClicks++ },
                    confirmButtonTag = "test_confirm_btn",
                    cancelButtonTag = "test_cancel_btn"
                )
            }
        }

        // Displays title, summary, effects, "This cannot be undone.", Cancel, disabled confirm until checkbox ticked
        composeRule.onNodeWithTag("destructive_dialog_title").assertIsDisplayed()
        composeRule.onNodeWithTag("destructive_target_summary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("All current data will be replaced").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("This cannot be undone.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("destructive_export_backup_first_btn").performScrollTo().performClick()
        assertEquals(1, exportBackupClicks)

        // Confirm starts disabled for Level 2 until checkbox checked
        composeRule.onNodeWithTag("test_confirm_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("destructive_ack_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("test_confirm_btn").assertIsEnabled()

        // Double tap confirm only executes once
        composeRule.onNodeWithTag("test_confirm_btn").performClick()
        composeRule.onNodeWithTag("test_confirm_btn").performClick()
        assertEquals(1, confirmedCount)
        assertEquals(0, dismissedCount)
    }

    @Test
    fun destructiveConfirmDialog_refusalReasonDisablesConfirmUpfront() {
        composeRule.setContent {
            AmanahTheme {
                DestructiveConfirmDialog(
                    preview = DestructivePreview(
                        level = ConfirmLevel.LEVEL_2,
                        title = "Delete Protected Entry",
                        confirmLabel = "Delete entry",
                        targetSummary = "Contribution — Rs. 1,000",
                        effects = emptyList(),
                        refusalReason = "This month has correction entries. Delete those first, or use Clear month payment."
                    ),
                    onDismiss = {},
                    onConfirm = {},
                    confirmButtonTag = "refused_confirm_btn",
                    cancelButtonTag = "refused_cancel_btn"
                )
            }
        }

        composeRule.onNodeWithTag("destructive_refusal_reason").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("This month has correction entries.", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("refused_confirm_btn").assertIsNotEnabled()
    }

    @Test
    fun changeRateDialogShowsConfirmationAndCancelLeavesRatesUnchanged() {
        val vm = createVm()
        runBlocking {
            vm.repository.setOpeningBalances(40_000L, 10_000L)
        }

        composeRule.setContent {
            AmanahTheme {
                ChangeRateDialog(
                    currentMonth = "2026-11",
                    viewModel = vm,
                    onDismiss = {},
                    onSuccess = {}
                )
            }
        }

        composeRule.onNodeWithTag("change_rate_input").performScrollTo().performTextInput("0")
        composeRule.onNodeWithTag("review_change_rate_btn").performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithText("Change Monthly Contribution Rate").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("destructive_cancel_btn").performClick()
        runBlocking {
            assertTrue(vm.repository.allRates.first().isEmpty())
        }
    }

    @Test
    fun memberDetailDialogRemoveDocumentRequiresConfirmationAndDeletesOnConfirm() {
        val vm = createVm()
        val docFile: File
        val memberId: Long
        val member = runBlocking {
            vm.repository.setOpeningBalances(40_000L, 10_000L)
            memberId = vm.repository.addMember("Sana Tariq", "03005556677", null, 1_000L)
            val docDir = File(app.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { if (!exists()) mkdirs() }
            docFile = File(docDir, "doc_ui_test.jpg").apply { writeText("scan-data") }
            vm.repository.updateMemberDocumentScan(memberId, docFile.absolutePath)
            vm.repository.getMember(memberId)!!
        }

        composeRule.setContent {
            AmanahTheme {
                MemberDetailDialog(
                    member = member,
                    viewModel = vm,
                    onDismiss = {},
                    onEdit = {}
                )
            }
        }

        composeRule.onNodeWithTag("remove_document_btn").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithText("Remove the scanned joining form? The file will be deleted from this phone.")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("destructive_cancel_btn").performClick()
        assertTrue(docFile.exists())

        composeRule.onNodeWithTag("remove_document_btn").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithText("Remove the scanned joining form? The file will be deleted from this phone.")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_remove_document_btn").performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            !docFile.exists() && runBlocking { vm.repository.getMember(memberId)?.documentScanUri == null }
        }
        runBlocking {
            val updated = vm.repository.getMember(memberId)
            assertEquals(null, updated?.documentScanUri)
        }
        assertFalse(docFile.exists())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun loansScreenShowsDestructiveConfirmationAndCancelPreservesState() {
        val vm = createVm()
        val loanId = runBlocking {
            vm.repository.setOpeningBalances(40_000L, 10_000L)
            val memberId = vm.repository.addMember("Zainab Bilal", "03005556678", null, 1_000L)
            vm.repository.disburseLoan(
                memberId = memberId,
                loanAmount = 5_000L,
                loanReason = "Home",
                monthlyInstallment = 1_000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
        }

        composeRule.setContent {
            AmanahTheme {
                LoansScreen(viewModel = vm)
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Zainab Bilal").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("loan_delete_btn_$loanId").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("confirm_delete_loan_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("destructive_dialog_title").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_loan_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("destructive_cancel_btn").performClick()
        runBlocking {
            assertEquals(1, vm.repository.allLoans.first().size)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun transactionsScreenShowsDestructiveConfirmationAndCancelPreservesState() {
        val vm = createVm()
        val tx = runBlocking {
            vm.repository.setOpeningBalances(40_000L, 10_000L)
            val memberId = vm.repository.addMember("Zainab Bilal", "03005556678", null, 1_000L)
            vm.repository.disburseLoan(
                memberId = memberId,
                loanAmount = 5_000L,
                loanReason = "Home",
                monthlyInstallment = 1_000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            vm.repository.allTransactions.first().single { it.type == TransactionType.LOAN_DISBURSEMENT.name }
        }

        composeRule.setContent {
            AmanahTheme {
                TransactionsScreen(viewModel = vm)
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("tx_delete_btn_${tx.id}").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("tx_delete_btn_${tx.id}").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("confirm_delete_tx_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("destructive_dialog_title").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_tx_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("destructive_cancel_btn").performClick()
        runBlocking {
            assertEquals(3, vm.repository.allTransactions.first().size) // 2 opening + 1 disbursement
        }
    }

    @Test
    fun memberSettlementDialogShowsDestructiveConfirmationAndCancelPreservesState() {
        val vm = createVm()
        val memberId = runBlocking {
            vm.repository.setOpeningBalances(40_000L, 10_000L)
            val id = vm.repository.addMember("Zainab Bilal", "03005556678", null, 1_000L)
            vm.repository.disburseLoan(
                memberId = id,
                loanAmount = 5_000L,
                loanReason = "Home",
                monthlyInstallment = 1_000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            id
        }

        composeRule.setContent {
            AmanahTheme {
                MemberSettlementDialog(
                    memberId = memberId,
                    viewModel = vm,
                    onDismiss = {},
                    onSettlementComplete = {}
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("review_settlement_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("review_settlement_btn").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("confirm_settlement_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("destructive_dialog_title").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_settlement_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("destructive_cancel_btn").performClick()
        runBlocking {
            assertTrue(vm.repository.getMember(memberId)!!.isActive)
        }
    }

    @Test
    fun developerDetails_loginFooterAndAboutDialogMailtoWorkCorrectly() {
        val vm = createVm()
        var showAbout by androidx.compose.runtime.mutableStateOf(false)

        composeRule.setContent {
            AmanahTheme {
                if (!showAbout) {
                    AdminAuthScreen(viewModel = vm)
                } else {
                    AboutDialog(onDismiss = {})
                }
            }
        }

        // 1a. First-launch setup screen shows "Developed by Assam Nasar"
        composeRule.onNodeWithText("Create Administrator Credentials").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_footer_credit").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Developed by Assam Nasar").assertIsDisplayed()

        // 1b. Configure credentials, lock, and verify StandardLoginScreen subtitle + footer
        vm.setupInitialCredentials(
            email = "admin@amanah.test",
            pass = "Secret123",
            pin = "4829"
        )
        vm.confirmRecoveryCodeSaved()
        vm.lockApp()
        composeRule.waitUntil(3_000) {
            composeRule.onAllNodesWithText("Interest-Free Loans and Committee Fund — Administrator Access")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Interest-Free Loans and Committee Fund — Administrator Access").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_footer_credit").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Developed by Assam Nasar").assertIsDisplayed()

        // 2. About dialog displays app name, version 1.0.0, developer name, offline note, and launches mailto intent
        showAbout = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Amanah Circle").assertIsDisplayed()
        composeRule.onNodeWithText("Version ${BuildConfig.VERSION_NAME}").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Developed by Assam Nasar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Kahnsam34@gmail.com").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Synced securely to the private committee cloud for Super Admin (kahnsam34@gmail.com) and invited admins only.")
            .performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("about_email_btn").performScrollTo().performClick()
        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_SENDTO, startedIntent.action)
        assertEquals("mailto:Kahnsam34@gmail.com", startedIntent.dataString)
    }

    @Test
    fun c11_deniedNotificationPermissionDisplaysSettingsNoteInReminderDialog() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val vm = createVm()
        vm.markNotificationPermissionPrompted()

        composeRule.setContent {
            AmanahTheme {
                LoanReminderSettingsDialog(
                    viewModel = vm,
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("notification_permission_denied_note").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("open_notification_settings_btn").performScrollTo().assertIsDisplayed()
    }
}
