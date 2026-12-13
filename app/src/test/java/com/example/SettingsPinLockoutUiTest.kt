package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.ui.auth.ChangePinDialog
import com.example.ui.auth.ChangePasswordDialog
import com.example.ui.auth.ResetAllDataDialog
import com.example.ui.auth.ShowRecoveryCodeFlowDialog
import com.example.data.db.AppDatabase
import com.example.ui.theme.AmanahTheme
import com.example.ui.viewmodel.AmanahViewModel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsPinLockoutUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun changePinDialogDisplaysCountdownBannerWhenLockedOut() {
        val vm = AmanahViewModel(app)
        vm.setupInitialCredentials("admin@amanah.org", "pass1234", "1234")
        vm.confirmRecoveryCodeSaved()

        repeat(5) { vm.verifyCurrentPin("9999") }
        assertTrue(vm.isCurrentlyLockedOut())

        composeRule.setContent {
            AmanahTheme {
                ChangePinDialog(viewModel = vm, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("pin_lockout_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Too many wrong PIN attempts. Try again in", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("change_pin_current").assertIsNotEnabled()
    }

    @Test
    fun showRecoveryCodeDialogDisplaysCountdownBannerWhenLockedOut() {
        val vm = AmanahViewModel(app)
        vm.setupInitialCredentials("admin@amanah.org", "pass1234", "1234")
        vm.confirmRecoveryCodeSaved()
        repeat(5) { vm.regenerateRecoveryCodeWithPin("0000") }
        assertTrue(vm.isCurrentlyLockedOut())

        composeRule.setContent {
            AmanahTheme {
                ShowRecoveryCodeFlowDialog(viewModel = vm, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("pin_lockout_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Too many wrong PIN attempts. Try again in", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("verify_pin_recovery_input").assertIsNotEnabled()
    }

    @Test
    fun resetAllDataDialogDisplaysCountdownBannerWhenLockedOut() {
        val vm = AmanahViewModel(app)
        vm.setupInitialCredentials("admin@amanah.org", "pass1234", "1234")
        vm.confirmRecoveryCodeSaved()

        var lastError = ""
        repeat(5) {
            vm.resetAllData(
                context = app,
                pin = "0000",
                requirePinCheck = true,
                alsoResetLogin = false,
                onError = { lastError = it }
            )
        }
        assertTrue("Expected lockout message, got: $lastError", lastError.contains("locked", ignoreCase = true))
        assertTrue(vm.isCurrentlyLockedOut())

        composeRule.setContent {
            AmanahTheme {
                ResetAllDataDialog(
                    viewModel = vm,
                    requirePin = true,
                    onDismiss = {},
                    onResetComplete = {}
                )
            }
        }
        composeRule.onNodeWithTag("pin_lockout_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Too many wrong PIN attempts. Try again in", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("reset_pin_input").assertIsNotEnabled()
    }

    @Test
    fun changePasswordDialogDisplaysCountdownBannerWhenLockedOut() {
        val vm = AmanahViewModel(app)
        vm.setupInitialCredentials("admin@amanah.org", "pass1234", "1234")
        vm.confirmRecoveryCodeSaved()
        repeat(5) { vm.changePasswordWithCurrentPin("0000", "newpass1") }
        assertTrue(vm.isCurrentlyLockedOut())

        composeRule.setContent {
            AmanahTheme {
                ChangePasswordDialog(viewModel = vm, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("pin_lockout_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Too many wrong PIN attempts. Try again in", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("change_pass_current_pin").assertIsNotEnabled()
    }
}
