package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.ContributionEntity
import com.example.data.model.LoanEntity
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.TransactionEntity
import com.example.data.remote.AdminEntryFs
import com.example.data.remote.CloudAuthState
import com.example.data.remote.CloudSyncStatus
import com.example.data.remote.FirestoreConstants
import com.example.data.remote.FirestoreMappers
import com.example.data.remote.GoogleAuthRepository
import com.example.data.remote.MigrationSafetyGate
import com.example.data.remote.MigrationStateFs
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.DocumentStorageHelper
import com.google.firebase.firestore.FieldValue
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
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiAdminCloudSyncTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
        DocumentStorageHelper.deleteAllDocuments(app)
    }

    @After
    fun tearDown() {
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
        DocumentStorageHelper.deleteAllDocuments(app)
    }

    @Test
    fun unauthorizedUserSeesAccessRestrictedScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Unauthorized(
                        uid = "uid_stranger",
                        email = "stranger@gmail.com",
                        displayName = "Stranger",
                        reason = "Not invited to committee."
                    )
                )
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("access_restricted_screen").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Access Restricted").assertIsDisplayed()
            composeRule.onNodeWithText("stranger@gmail.com").assertIsDisplayed()
            composeRule.onNodeWithTag("restricted_sign_out_btn").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun superAdminSeesManageAdminsDialogAndResetAllData() {
        val seedVm = AmanahViewModel(app)
        runBlocking { seedVm.repository.setOpeningBalances(25_000L, 15_000L) }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_super",
                        email = FirestoreConstants.SUPER_ADMIN_EMAIL,
                        displayName = "Assam",
                        isSuperAdmin = true
                    )
                )
                vm.setSyncStatusForTesting(CloudSyncStatus.Synced(System.currentTimeMillis()))
                vm.setCoAdminsForTesting(
                    listOf(
                        AdminEntryFs(
                            id = "treasurer@gmail.com",
                            email = "treasurer@gmail.com",
                            displayName = "Treasurer",
                            active = true
                        )
                    )
                )
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("dashboard_sync_pill").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Super Admin", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("dashboard_security_btn").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("settings_manage_admins").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_reset_all_data").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("settings_manage_admins").performScrollTo().performClick()

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("admin_row_treasurer@gmail.com").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("invite_admin_email_input").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("treasurer@gmail.com").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun coAdminCannotManageAdminsOrResetAllData() {
        val vm = AmanahViewModel(app)
        runBlocking { vm.repository.setOpeningBalances(20_000L, 10_000L) }

        // Direct ViewModel guard test for Reset All Data
        var resetError = ""
        vm.setCloudAuthStateForTesting(
            CloudAuthState.Authorized(
                uid = "uid_coadmin",
                email = "coadmin@gmail.com",
                displayName = "Co-Admin",
                isSuperAdmin = false
            )
        )
        vm.resetAllData(
            context = app,
            pin = null,
            requirePinCheck = false,
            alsoResetLogin = false,
            onError = { resetError = it }
        )
        assertTrue(resetError.contains("Only Super Admin"))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            scenario.onActivity { activity ->
                val actVm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                actVm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_coadmin",
                        email = "coadmin@gmail.com",
                        displayName = "Co-Admin",
                        isSuperAdmin = false
                    )
                )
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("dashboard_sync_pill").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Committee Co-Admin", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("dashboard_security_btn").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("settings_co_admin_restriction_note").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("settings_co_admin_restriction_note").performScrollTo().assertIsDisplayed()
            assertTrue(composeRule.onAllNodesWithTag("settings_manage_admins").fetchSemanticsNodes().isEmpty())
            assertTrue(composeRule.onAllNodesWithTag("settings_reset_all_data").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun optionalQuickPinEnableLockWrongAttemptUnlockAndDisable() {
        val seedVm = AmanahViewModel(app)
        runBlocking { seedVm.repository.setOpeningBalances(15_000L, 5_000L) }
        assertTrue(seedVm.enableQuickPin("4321").isSuccess)
        seedVm.lockQuickPin()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_super",
                        email = FirestoreConstants.SUPER_ADMIN_EMAIL,
                        displayName = "Super Admin",
                        isSuperAdmin = true
                    )
                )
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("quick_pin_unlock_screen").fetchSemanticsNodes().isNotEmpty()
            }

            // Wrong PIN shows error
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("quick_pin_error").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("quick_pin_error").assertIsDisplayed()

            // Correct PIN unlocks to Dashboard
            composeRule.onNodeWithTag("keypad_4").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_3").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_2").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("bottom_nav_bar").fetchSemanticsNodes().isNotEmpty()
            }

            // Disable Quick PIN cleanly
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                assertTrue(vm.setQuickPinEnabled(false).isSuccess)
                assertFalse(vm.quickPinEnabled.value)
                assertTrue(vm.isQuickPinUnlocked.value)
            }
        }
    }

    @Test
    fun documentStorageCompressionAndMaterializationRoundtripAndPathTraversalSafe() {
        val docDir = File(app.filesDir, DocumentStorageHelper.DOCUMENTS_DIR).apply { if (!exists()) mkdirs() }
        val bitmapFile = File(docDir, "sample_id_card.jpg")
        val bmp = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        FileOutputStream(bitmapFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        bmp.recycle()

        val payload = DocumentStorageHelper.compressFileForCloudSync(bitmapFile.absolutePath)
        assertNotNull(payload)
        assertTrue(payload!!.byteSize in 1L..FirestoreConstants.MAX_SCAN_RAW_BYTES.toLong())
        assertTrue(payload.jpegBase64.length <= FirestoreConstants.MAX_SCAN_BASE64_LENGTH)
        assertEquals("sample_id_card.jpg", payload.fileName)

        // Materialize to a fresh filename on disk
        val restoredPath = DocumentStorageHelper.materializeCloudScanToDisk(
            context = app,
            entityType = "member",
            scanKey = "member_42",
            fileName = "restored_member_42.jpg",
            jpegBase64 = payload.jpegBase64
        )
        assertNotNull(restoredPath)
        val restoredFile = File(restoredPath!!)
        assertTrue(restoredFile.exists())
        assertTrue(restoredFile.length() > 0L)

        // Path traversal filenames fall back safely inside app filesDir
        val traversalPath = DocumentStorageHelper.materializeCloudScanToDisk(
            context = app,
            entityType = "loan",
            scanKey = "loan_99",
            fileName = "../../evil.jpg",
            jpegBase64 = payload.jpegBase64
        )
        assertNotNull(traversalPath)
        val traversalFile = File(traversalPath!!)
        assertTrue(traversalFile.parentFile?.name == DocumentStorageHelper.LOAN_DOCUMENTS_DIR)
        assertEquals("cloud_loan_99.jpg", traversalFile.name)

        // Blank base64 returns null
        assertNull(
            DocumentStorageHelper.materializeCloudScanToDisk(
                context = app,
                entityType = "member",
                scanKey = "member_99",
                fileName = "empty.jpg",
                jpegBase64 = ""
            )
        )
    }

    @Test
    fun firestoreMappersOmitIdNormalizeEmailsAndDeleteClearedOptionalFields() {
        val normalized = FirestoreMappers.normalizeAuthorizedEmails(
            listOf("  CoAdmin@Gmail.com ", FirestoreConstants.SUPER_ADMIN_EMAIL.uppercase(), "another@gmail.com")
        )
        assertEquals(
            listOf(FirestoreConstants.SUPER_ADMIN_EMAIL, "coadmin@gmail.com", "another@gmail.com"),
            normalized
        )

        val member = MemberEntity(
            id = 7L,
            fullName = "Hamza Ali",
            phoneNumber = "03001112233",
            cnic = null,
            joiningDate = 1730000000000L,
            monthlyContribution = 2_000L,
            isActive = true,
            documentScanUri = null,
            remarks = null,
            exitDate = null,
            dueFromMonth = null
        )
        val createMap = FirestoreMappers.memberToCreateMap(
            member = member,
            hasScan = false,
            scanKey = null,
            authorizedEmails = normalized,
            updatedByEmail = "COADMIN@GMAIL.COM"
        )
        assertFalse(createMap.containsKey("id"))
        assertEquals(7L, createMap["roomId"])
        assertEquals("coadmin@gmail.com", createMap["updatedByEmail"])
        assertEquals(normalized, createMap["authorizedEmails"])

        val updateMap = FirestoreMappers.memberToUpdateMap(
            member = member,
            hasScan = false,
            scanKey = null,
            authorizedEmails = normalized,
            updatedByEmail = "COADMIN@GMAIL.COM"
        )
        assertFalse(updateMap.containsKey("id"))
        assertFalse(updateMap.containsKey("createdAt"))
        assertEquals(FieldValue.delete(), updateMap["cnic"])
        assertEquals(FieldValue.delete(), updateMap["scanKey"])
        assertEquals(FieldValue.delete(), updateMap["remarks"])
        assertEquals(FieldValue.delete(), updateMap["exitDateMillis"])

        val loan = LoanEntity(
            id = 3L,
            memberId = 7L,
            loanAmount = 10_000L,
            loanDate = 1730000000000L,
            loanReason = null,
            monthlyInstallment = 2_000L,
            repaymentDurationMonths = 5,
            paymentMethod = PaymentMethod.BANK_TRANSFER.name,
            totalRepaid = 2_000L,
            status = LoanStatus.ACTIVE.name,
            remarks = null,
            isSettledOnExit = false,
            documentScanUri = "/tmp/doc.jpg"
        )
        val loanCreate = FirestoreMappers.loanToCreateMap(
            loan = loan,
            hasScan = true,
            scanKey = FirestoreMappers.loanScanKey(3L),
            authorizedEmails = normalized,
            updatedByEmail = FirestoreConstants.SUPER_ADMIN_EMAIL
        )
        assertFalse(loanCreate.containsKey("id"))
        assertEquals("loan_3", loanCreate["scanKey"])

        val contrib = ContributionEntity(
            id = 9L,
            memberId = 7L,
            yearMonth = "2026-12",
            amountDue = 2_000L,
            amountPaid = 0L,
            paymentDate = null,
            paymentMethod = PaymentMethod.CASH.name,
            status = PaymentStatus.UNPAID.name,
            remarks = null,
            isSettled = false
        )
        val contribUpdate = FirestoreMappers.contributionToUpdateMap(
            c = contrib,
            authorizedEmails = normalized,
            updatedByEmail = FirestoreConstants.SUPER_ADMIN_EMAIL
        )
        assertEquals(FieldValue.delete(), contribUpdate["paymentDateMillis"])
        assertEquals(FieldValue.delete(), contribUpdate["remarks"])

        val tx = TransactionEntity(
            id = 12L,
            type = "OTHER_INCOME",
            amount = 500L,
            date = 1730000000000L,
            memberId = null,
            paymentMethod = PaymentMethod.CASH.name,
            description = "Donation",
            remarks = null,
            referenceId = null,
            linkedContributionIds = null
        )
        val txCreate = FirestoreMappers.transactionToCreateMap(
            tx = tx,
            authorizedEmails = normalized,
            updatedByEmail = FirestoreConstants.SUPER_ADMIN_EMAIL
        )
        assertFalse(txCreate.containsKey("id"))
        assertEquals(500L, txCreate["amount"])
    }

    @Test
    fun superAdminEmailIsUpdatedAndMigrationSafetyGateEvaluatesFailClosed() {
        assertEquals("wfund66@gmail.com", FirestoreConstants.SUPER_ADMIN_EMAIL)

        // Null state must lock sync
        val missingDecision = MigrationSafetyGate.evaluateServerState(null)
        assertFalse(missingDecision.isApproved)

        // Unapproved flag must lock sync
        val unapproved = MigrationSafetyGate.evaluateServerState(
            MigrationStateFs(
                id = "migration_state",
                migrationApproved = false,
                approvedByEmail = "wfund66@gmail.com",
                expectedSuperAdminEmail = "wfund66@gmail.com",
                schemaVersion = 1
            )
        )
        assertFalse(unapproved.isApproved)

        // Previous owner email must NOT satisfy the new Super Admin gate
        val oldOwner = MigrationSafetyGate.evaluateServerState(
            MigrationStateFs(
                id = "migration_state",
                migrationApproved = true,
                approvedByEmail = "kahnsam34@gmail.com",
                expectedSuperAdminEmail = "wfund66@gmail.com",
                schemaVersion = 1
            )
        )
        assertFalse(oldOwner.isApproved)

        // Mismatched expectedSuperAdminEmail must lock sync
        val wrongTarget = MigrationSafetyGate.evaluateServerState(
            MigrationStateFs(
                id = "migration_state",
                migrationApproved = true,
                approvedByEmail = "wfund66@gmail.com",
                expectedSuperAdminEmail = "other@gmail.com",
                schemaVersion = 1
            )
        )
        assertFalse(wrongTarget.isApproved)

        // Valid wfund66@gmail.com verification passes
        val valid = MigrationSafetyGate.evaluateServerState(
            MigrationStateFs(
                id = "migration_state",
                migrationApproved = true,
                approvedByEmail = "WFUND66@GMAIL.COM",
                approvalSource = "CLI_VERIFIED_MIGRATION",
                expectedSuperAdminEmail = "wfund66@gmail.com",
                schemaVersion = 1,
                reconciledAtMillis = 1733000000000L
            )
        )
        assertTrue(valid.isApproved)
        assertEquals("wfund66@gmail.com", valid.approvedByEmail)
        assertEquals("CLI_VERIFIED_MIGRATION", valid.approvalSource)
    }

    @Test
    fun dashboardDisplaysMigrationPendingBannerAndReviewDialogForSuperAdminOnly() {
        val seedVm = AmanahViewModel(app)
        runBlocking { seedVm.repository.setOpeningBalances(12_000L, 8_000L) }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            // Super Admin sees migration gate banner + review button + approval dialog
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_super",
                        email = FirestoreConstants.SUPER_ADMIN_EMAIL,
                        displayName = "Super Admin",
                        isSuperAdmin = true
                    )
                )
                vm.setSyncStatusForTesting(
                    CloudSyncStatus.MigrationPending(
                        message = "Cloud sync paused: migration verification not yet recorded on server.",
                        cloudHasData = false,
                        canSuperAdminApprove = true
                    )
                )
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("migration_gate_banner").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("migration_gate_banner").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("migration_gate_review_btn").performScrollTo().performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("confirm_migration_gate_btn").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("confirm_migration_gate_btn").assertIsDisplayed()
            composeRule.onNodeWithText("Keep Locked").performClick()

            // Co-Admin sees locked banner but cannot open Super Admin approval
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_co",
                        email = "coadmin@gmail.com",
                        displayName = "Co Admin",
                        isSuperAdmin = false
                    )
                )
                vm.setSyncStatusForTesting(
                    CloudSyncStatus.MigrationPending(
                        message = "Cloud sync locked until Super Admin verifies migration.",
                        cloudHasData = false,
                        canSuperAdminApprove = false
                    )
                )
            }
            composeRule.waitForIdle()
            assertTrue(composeRule.onAllNodesWithTag("migration_gate_review_btn").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun googleAuthRepositoryResolvesDefaultWebClientIdDynamically() {
        val repo = GoogleAuthRepository(app, auth = null, firestore = null)
        val resId = app.resources.getIdentifier("default_web_client_id", "string", app.packageName)
        val resolved = repo.resolveDefaultWebClientId()
        if (resId != 0) {
            assertEquals(app.getString(resId).trim(), resolved)
        } else {
            assertNull(resolved)
        }

        // Missing package resource resolves safely to null rather than crashing or failing build
        val missingPkgContext = object : android.content.ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.example.missing.resources"
        }
        val missingRepo = GoogleAuthRepository(missingPkgContext, auth = null, firestore = null)
        assertNull(missingRepo.resolveDefaultWebClientId())
    }
}
