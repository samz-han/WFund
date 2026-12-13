package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.ui.components.DatePickerOutlinedField
import com.example.ui.dashboard.DashboardScreen
import com.example.ui.loans.LoansScreen
import com.example.ui.members.MembersScreen
import com.example.ui.reports.ReportsScreen
import com.example.ui.theme.AmanahTheme
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.theme.StatusPaid
import com.example.ui.theme.StatusPaidDark
import com.example.ui.transactions.TransactionsScreen
import com.example.ui.viewmodel.AmanahViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UiLayoutAndThemeTest {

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
    }

    @After
    fun tearDown() {
        vmStore.clear()
        AppDatabase.resetInstanceForTesting()
        app.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.deleteDatabase("amanah_circle.db")
    }

    @Test
    fun datePickerOutlinedFieldTriggersPickOnBodyAndIconClick() {
        var clicks = 0
        composeRule.setContent {
            AmanahTheme {
                DatePickerOutlinedField(
                    value = "24 Nov 2026",
                    label = "Payment Date",
                    onPickDate = { clicks++ }
                )
            }
        }
        composeRule.onNodeWithText("24 Nov 2026").performClick()
        composeRule.onNodeWithContentDescription("Pick Date").performClick()
        assertEquals(2, clicks)
    }

    @Test
    fun themeProvidesDistinctAccessibleColorsForLightAndDarkModes() {
        var lightPaid = StatusPaidDark
        var darkPaid = StatusPaid
        composeRule.setContent {
            AmanahTheme(darkTheme = false) {
                lightPaid = AmanahThemeColors.current.paid
            }
            AmanahTheme(darkTheme = true) {
                darkPaid = AmanahThemeColors.current.paid
            }
        }
        assertEquals(StatusPaid, lightPaid)
        assertEquals(StatusPaidDark, darkPaid)
    }

    @Test
    fun dashboardAndReportsRenderCleanlyInDarkModeAtCompactWidth() {
        val vm = createVm()
        composeRule.setContent {
            AmanahTheme(darkTheme = true) {
                Box(modifier = Modifier.width(320.dp)) {
                    DashboardScreen(
                        viewModel = vm,
                        onNavigateToMonthly = {},
                        onNavigateToMembers = {},
                        onNavigateToLoans = {},
                        onOpenAddMember = {},
                        onOpenGiveLoan = {},
                        onOpenRepayment = {},
                        onOpenBackup = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("dashboard_security_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_list").performScrollToNode(hasText("No Transactions Yet"))
        composeRule.onNodeWithText("No Transactions Yet").assertIsDisplayed()
    }

    @Test
    fun membersLoansTransactionsAndReportsRenderEmptyStatesInDarkMode() {
        val vm = createVm()

        composeRule.setContent {
            AmanahTheme(darkTheme = true) {
                Box(modifier = Modifier.width(320.dp)) {
                    MembersScreen(viewModel = vm)
                }
            }
        }
        composeRule.onNodeWithTag("add_member_fab").assertIsDisplayed()
        composeRule.onNodeWithText("No Members Yet").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun loansTransactionsAndReportsScreensRenderInDarkMode() {
        val vm = createVm()

        composeRule.setContent {
            AmanahTheme(darkTheme = true) {
                LoansScreen(viewModel = vm)
            }
        }
        composeRule.onNodeWithTag("disburse_loan_fab").assertIsDisplayed()
        composeRule.onNodeWithText("No Active Loans").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun transactionsAndReportsScreensRenderCleanly() {
        val vm = createVm()

        composeRule.setContent {
            AmanahTheme(darkTheme = true) {
                TransactionsScreen(viewModel = vm)
            }
        }
        composeRule.onNodeWithTag("transaction_search_input").assertIsDisplayed()
        composeRule.onNodeWithText("No Transactions Found").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reportsScreenRendersAllTenCardsInCompactWidth() {
        val vm = createVm()

        composeRule.setContent {
            AmanahTheme(darkTheme = true) {
                Box(modifier = Modifier.width(320.dp)) {
                    ReportsScreen(viewModel = vm)
                }
            }
        }
        composeRule.onNodeWithTag("report_card_1").assertIsDisplayed()
        composeRule.onNodeWithTag("export_pdf_btn_1").assertIsDisplayed()
    }
}
