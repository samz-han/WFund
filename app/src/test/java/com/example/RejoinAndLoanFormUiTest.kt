package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.PaymentMethod
import com.example.ui.loans.LoansScreen
import com.example.ui.members.MemberDetailDialog
import com.example.ui.members.RejoinMemberDialog
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RejoinAndLoanFormUiTest {

    @get:Rule
    val composeRule = createComposeRule()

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
    fun rejoinDialog_listsMissedMonthsWithRateHistoryAndRequiresSecondConfirmWhenTotalZero() {
        val vm = createVm()
        val nowYm = DateUtils.getCurrentYearMonth()
        val twoMonthsAgoYm = DateUtils.getPreviousMonth(DateUtils.getPreviousMonth(nowYm))
        val prevYm = DateUtils.getPreviousMonth(nowYm)
        val twoMonthsAgoDate = Calendar.getInstance().apply {
            add(Calendar.MONTH, -2)
            set(Calendar.DAY_OF_MONTH, 5)
            set(Calendar.HOUR_OF_DAY, 12)
        }.timeInMillis

        val member = runBlocking {
            vm.repository.setOpeningBalances(40_000L, 10_000L)
            vm.repository.changeMonthlyAmount(1_000L, "0000-01")
            vm.repository.changeMonthlyAmount(1_500L, prevYm)
            val mId = vm.repository.addMember("Usman Tariq", "03009998877", null, 1_000L, twoMonthsAgoDate)
            vm.repository.settleMemberExit(mId, settlementDate = twoMonthsAgoDate, paymentMethod = PaymentMethod.CASH)
            vm.repository.getMember(mId)!!
        }

        var reactivatedCount = 0
        composeRule.setContent {
            AmanahTheme {
                RejoinMemberDialog(
                    member = member,
                    viewModel = vm,
                    onDismiss = {},
                    onReactivated = { reactivatedCount++ }
                )
            }
        }

        // Wait until months load with rate history (2 months ago @ 1000, prev month @ 1500 = Rs. 2,500)
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithTag("rejoin_amount_$twoMonthsAgoYm").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("rejoin_total_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rs. 2,500").assertIsDisplayed()

        // Edit both amounts to 0 -> triggers Level 1 confirm -> then second confirmation "No back-payment will be recorded."
        composeRule.onNodeWithTag("rejoin_amount_$twoMonthsAgoYm").performScrollTo()
        composeRule.onNodeWithTag("rejoin_amount_$twoMonthsAgoYm").performTextClearance()
        composeRule.onNodeWithTag("rejoin_amount_$twoMonthsAgoYm").performTextInput("0")

        composeRule.onNodeWithTag("rejoin_amount_$prevYm").performScrollTo()
        composeRule.onNodeWithTag("rejoin_amount_$prevYm").performTextClearance()
        composeRule.onNodeWithTag("rejoin_amount_$prevYm").performTextInput("0")

        composeRule.onNodeWithTag("confirm_rejoin_form_btn").performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithTag("confirm_reactivate_member_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_reactivate_member_btn").performClick()

        // Second confirmation must show "No back-payment will be recorded."
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithTag("confirm_zero_backpayment_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("No back-payment will be recorded.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_zero_backpayment_btn").performClick()

        composeRule.waitUntil(5_000) {
            idleBriefly()
            reactivatedCount == 1
        }

        runBlocking {
            assertTrue(vm.repository.getMember(member.id)!!.isActive)
            // Only the 2 opening balance transactions exist (no back-payment ledger entry created)
            assertEquals(2, vm.repository.allTransactions.first().size)
        }
    }

    @Test
    fun memberDetailDialog_reactivateOpensRejoinDialogAndCollectsBackPayment() {
        val vm = createVm()
        val nowYm = DateUtils.getCurrentYearMonth()
        val prevYm = DateUtils.getPreviousMonth(nowYm)
        val exitDate = Calendar.getInstance().apply {
            add(Calendar.MONTH, -1)
            set(Calendar.DAY_OF_MONTH, 5)
            set(Calendar.HOUR_OF_DAY, 12)
        }.timeInMillis

        val member = runBlocking {
            vm.repository.setOpeningBalances(30_000L, 10_000L)
            vm.repository.changeMonthlyAmount(1_200L, "0000-01")
            val mId = vm.repository.addMember("Hamza Raza", "03007776655", null, 1_200L, exitDate)
            vm.repository.settleMemberExit(mId, settlementDate = exitDate, paymentMethod = PaymentMethod.CASH)
            vm.repository.getMember(mId)!!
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

        composeRule.onNodeWithTag("reactivate_member_btn").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithTag("rejoin_amount_$prevYm").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("rejoin_total_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_rejoin_form_btn").performClick()

        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithTag("confirm_reactivate_member_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_reactivate_member_btn").performClick()

        composeRule.waitUntil(5_000) {
            idleBriefly()
            runBlocking { vm.repository.getMember(member.id)?.isActive == true }
        }
        runBlocking {
            assertEquals(31_200L, vm.repository.treasury.first()!!.cashBalance)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun loansScreen_showsLoanFormAndScanControlsWithRemoveConfirm() {
        val vm = createVm()
        val loanIdWithScan: Long
        val scanFile: File
        runBlocking {
            vm.repository.setOpeningBalances(80_000L, 20_000L)
            val m1 = vm.repository.addMember("Nadia Bibi", "03001112200", "35201-1111111-2", 1_000L)
            loanIdWithScan = vm.repository.disburseLoan(
                memberId = m1,
                loanAmount = 5_000L,
                loanReason = "Medical",
                monthlyInstallment = 1_000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            val dir = File(app.filesDir, DocumentStorageHelper.LOAN_DOCUMENTS_DIR).apply { mkdirs() }
            scanFile = File(dir, "doc_loan_${loanIdWithScan}_test.jpg").apply { writeText("signed-scan-bytes") }
            vm.repository.updateLoanDocumentScan(loanIdWithScan, scanFile.absolutePath)
        }

        composeRule.setContent {
            AmanahTheme {
                LoansScreen(viewModel = vm)
            }
        }

        // Wait for loan card with Loan Form + Thumbnail + View + Replace + Remove
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("loan_form_pdf_btn_$loanIdWithScan").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("loan_form_pdf_btn_$loanIdWithScan").assertIsDisplayed()
        composeRule.onNodeWithTag("loan_scan_thumbnail_$loanIdWithScan").assertIsDisplayed()
        composeRule.onNodeWithTag("loan_view_scan_btn_$loanIdWithScan").assertIsDisplayed()
        composeRule.onNodeWithTag("loan_replace_scan_btn_$loanIdWithScan").assertIsDisplayed()
        composeRule.onNodeWithTag("loan_remove_scan_btn_$loanIdWithScan").assertIsDisplayed()

        // Tap Remove -> opens DestructiveConfirmDialog -> Cancel keeps scan & file -> Confirm removes scan & file
        composeRule.onNodeWithTag("loan_remove_scan_btn_$loanIdWithScan").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("confirm_remove_loan_scan_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Remove the signed loan form scan? The file will be deleted from this phone.").assertIsDisplayed()
        composeRule.onNodeWithTag("destructive_cancel_btn").performClick()
        assertTrue(scanFile.exists())

        composeRule.onNodeWithTag("loan_remove_scan_btn_$loanIdWithScan").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("confirm_remove_loan_scan_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_remove_loan_scan_btn").performClick()
        composeRule.waitUntil(5_000) {
            idleBriefly()
            !scanFile.exists() && composeRule.onAllNodesWithTag("loan_attach_scan_btn_$loanIdWithScan").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            assertNull(vm.repository.allLoans.first().single { it.id == loanIdWithScan }.documentScanUri)
        }
    }

    @Test
    fun loansScreen_disbursingNewLoanPromptsToDownloadLoanForm() {
        val vm = createVm()
        runBlocking {
            vm.repository.setOpeningBalances(80_000L, 20_000L)
            vm.repository.addMember("Saeed Anwar", "03003334400", "35201-2222222-3", 1_000L)
        }

        composeRule.setContent {
            AmanahTheme {
                LoansScreen(viewModel = vm)
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("disburse_loan_fab").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("disburse_loan_fab").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("confirm_disburse_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("disburse_amount_input").performScrollTo()
        composeRule.onNodeWithTag("disburse_amount_input").performTextClearance()
        composeRule.onNodeWithTag("disburse_amount_input").performTextInput("10000")
        composeRule.onNodeWithTag("confirm_disburse_btn").performClick()

        composeRule.waitUntil(5_000) {
            idleBriefly()
            composeRule.onAllNodesWithText("Download loan form for signature now?").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("download_new_loan_form_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("later_loan_form_btn").performClick()
        assertFalse(composeRule.onAllNodesWithText("Download loan form for signature now?").fetchSemanticsNodes().isNotEmpty())
    }
}
