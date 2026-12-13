package com.example

import android.content.Context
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
import com.example.data.remote.CloudAuthState
import com.example.data.remote.FirestoreConstants
import com.example.ui.viewmodel.AmanahViewModel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityLaunchTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context

    @Before
    fun clearState() {
        context = ApplicationProvider.getApplicationContext()
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
    }

    @After
    fun tearDown() {
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
    }

    @Test
    fun coldLaunchGoogleSignInAndAuthorizedSuperAdminDashboardLoadCleanly() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }
            // First launch shows Google Sign-In gate with developer credit
            composeRule.onNodeWithTag("google_sign_in_btn").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("auth_footer_credit").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Developed by Assam Nasar").assertIsDisplayed()

            // Simulate completed Google Sign-In for permanent Super Admin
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

            // Dashboard loads cleanly with Super Admin sync status pill
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("bottom_nav_bar").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("dashboard_security_btn").assertIsDisplayed()
            composeRule.onNodeWithTag("dashboard_sync_pill").performScrollTo().assertIsDisplayed()

            // Navigate across all bottom tabs & open Settings sheet
            composeRule.onNodeWithTag("nav_members").performClick()
            composeRule.onNodeWithTag("nav_loans").performClick()
            composeRule.onNodeWithTag("nav_transactions").performClick()
            composeRule.onNodeWithTag("nav_reports").performClick()
            composeRule.onNodeWithTag("nav_dashboard").performClick()

            composeRule.onNodeWithTag("dashboard_security_btn").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("settings_manage_admins").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("settings_manage_admins").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("settings_quick_pin_toggle").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("settings_reset_all_data").performScrollTo().assertIsDisplayed()
        }
    }
}
