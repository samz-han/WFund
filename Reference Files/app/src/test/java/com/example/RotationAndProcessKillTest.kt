package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.remote.CloudAuthState
import com.example.data.remote.FirestoreConstants
import com.example.ui.viewmodel.AmanahViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RotationAndProcessKillTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
    }

    @Test
    fun c10_rotationPreservesAddMemberInputAndFreshVmIsLockedAfterProcessKill() {
        val seedVm = AmanahViewModel(app)
        seedVm.enableQuickPin("1234")
        seedVm.lockQuickPin()
        seedVm.markNotificationPermissionPrompted()
        runBlocking { seedVm.repository.setOpeningBalances(10_000L, 10_000L) }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_super_admin",
                        email = FirestoreConstants.SUPER_ADMIN_EMAIL,
                        displayName = "Super Admin",
                        isSuperAdmin = true
                    )
                )
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("quick_pin_unlock_screen").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_2").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_3").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_4").performScrollTo().performClick()

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Dashboard").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("nav_members").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("No Members Yet").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("add_member_fab").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Add New Member").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("member_name_input").performScrollTo().performTextInput("Ali Rotation Test")

            // Simulate orientation/configuration change (ViewModelStore preserves test auth + Quick PIN unlock)
            scenario.recreate()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Ali Rotation Test").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Ali Rotation Test").assertIsDisplayed()
        }

        // Simulate process death: brand new ViewModel instance with Quick PIN enabled starts locked
        val postKillVm = AmanahViewModel(app)
        assertTrue(postKillVm.quickPinEnabled.value)
        assertFalse(postKillVm.isQuickPinUnlocked.value)
        assertFalse(postKillVm.cloudAuthState.value is CloudAuthState.Authorized)
    }
}
