package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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
import com.example.ui.loans.LoansScreen
import com.example.ui.members.AddEditMemberDialog
import com.example.ui.members.MemberDetailDialog
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScanAndStartDateUiTest {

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
    fun addEditMemberDialog_defaultsRate1000_showsJoiningDateAndAllowsSameMonthStart() {
        val vm = createVm()
        var savedContribution: Long? = null
        var savedJoiningDate: Long? = null
        var savedDueFromMonth: String? = null

        composeRule.setContent {
            AmanahTheme {
                AddEditMemberDialog(
                    initialMember = null,
                    viewModel = vm,
                    onDismiss = {},
                    onSave = { name, phone, cnic, contribution, joiningDate, dueFromMonth, scanPath, remarks ->
                        savedContribution = contribution
                        savedJoiningDate = joiningDate
                        savedDueFromMonth = dueFromMonth
                        vm.addMember(name, phone, cnic, contribution, joiningDate, dueFromMonth, scanPath, remarks)
                    }
                )
            }
        }

        // Default monthly contribution field should be pre-filled with 1000
        composeRule.onNodeWithTag("member_contribution_input").performScrollTo().assertTextContains("1000")
        composeRule.onNodeWithTag("member_joining_date_field").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("member_start_month_text").performScrollTo().assertIsDisplayed()

        // Tap "Same Month" button to start contributions in the joining month
        composeRule.onNodeWithTag("member_start_same_month_btn").performScrollTo().performClick()
        val expectedYm = DateUtils.getCurrentYearMonth()
        composeRule.onNodeWithTag("member_start_month_text").assertTextContains(DateUtils.formatYearMonth(expectedYm))

        // Enter required fields & save
        composeRule.onNodeWithTag("member_name_input").performScrollTo().performTextInput("Imran Qureshi")
        composeRule.onNodeWithTag("member_phone_input").performScrollTo().performTextInput("03005554433")
        composeRule.onNodeWithTag("save_member_btn").performClick()

        composeRule.waitUntil(5_000) {
            idleBriefly()
            savedDueFromMonth != null
        }
        assertEquals(1000L, savedContribution)
        assertNotNull(savedJoiningDate)
        assertEquals(expectedYm, savedDueFromMonth)
    }

    @Test
    fun memberDetailDialog_showsDownloadShareAndZoomableViewerForMemberScan() {
        val vm = createVm()
        val member = runBlocking {
            vm.repository.setOpeningBalances(50_000L, 20_000L)
            val mId = vm.repository.addMember("Ayesha Siddiqui", "03007771122", "35201-0001122-3", 2_000L)
            val docDir = File(app.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { mkdirs() }
            val scanFile = File(docDir, "doc_member_${mId}_ui.jpg")
            val bmp = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            FileOutputStream(scanFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bmp.recycle()
            vm.repository.updateMemberDocumentScan(mId, scanFile.absolutePath)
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

        composeRule.onNodeWithTag("member_download_scan_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("member_share_scan_btn").performScrollTo().assertIsDisplayed()

        // Tap Share Scan -> shows ShareScanOptionsDialog with PDF and Image+Details options
        composeRule.onNodeWithTag("member_share_scan_btn").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("share_scan_pdf_option_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("share_scan_pdf_option_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("share_scan_image_option_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("share_scan_cancel_btn").performClick()

        // Tap scan thumbnail -> opens ZoomableDocumentViewerDialog
        composeRule.onNodeWithTag("member_scan_thumbnail").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("zoomable_document_viewer_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("viewer_download_scan_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("viewer_share_scan_btn").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun loansScreen_showsDownloadShareAndZoomViewerForSignedLoanScan() {
        val vm = createVm()
        val loanId = runBlocking {
            vm.repository.setOpeningBalances(80_000L, 20_000L)
            val mId = vm.repository.addMember("Tariq Mahmood", "03009998811", "35201-5556677-8", 2_000L)
            val lId = vm.repository.disburseLoan(
                memberId = mId,
                loanAmount = 10_000L,
                loanReason = "Workshop tools",
                monthlyInstallment = 2_000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            val dir = File(app.filesDir, DocumentStorageHelper.LOAN_DOCUMENTS_DIR).apply { mkdirs() }
            val scanFile = File(dir, "doc_loan_${lId}_ui.jpg")
            val bmp = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
            FileOutputStream(scanFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bmp.recycle()
            vm.repository.updateLoanDocumentScan(lId, scanFile.absolutePath)
            lId
        }

        composeRule.setContent {
            AmanahTheme {
                LoansScreen(viewModel = vm)
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("loan_download_scan_btn_$loanId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("loan_download_scan_btn_$loanId").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("loan_share_scan_btn_$loanId").performScrollTo().assertIsDisplayed()

        // Tap Share Scan -> shows Combined PDF & JPEG Image + Details options
        composeRule.onNodeWithTag("loan_share_scan_btn_$loanId").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("share_scan_pdf_option_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("share_scan_pdf_option_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("share_scan_image_option_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("share_scan_cancel_btn").performClick()

        // Tap View -> opens ZoomableDocumentViewerDialog
        composeRule.onNodeWithTag("loan_view_scan_btn_$loanId").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("zoomable_document_viewer_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("viewer_download_scan_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("viewer_share_scan_btn").assertIsDisplayed()
    }
}
