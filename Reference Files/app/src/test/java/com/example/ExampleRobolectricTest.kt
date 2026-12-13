package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.LoanEntity
import com.example.data.model.LoanStatus
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.WhatsAppShareHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Amanah Circle", appName)
    }

    @Test
    fun `currency formatter formats PKR cleanly`() {
        assertEquals("Rs. 5,000", CurrencyFormatter.formatPkr(5000L))
        assertEquals("Rs. 1,000,000", CurrencyFormatter.formatPkr(1000000L))
        assertEquals(5000L, CurrencyFormatter.parsePkr("Rs. 5,000"))
        assertEquals(25000L, CurrencyFormatter.parsePkr("25000"))
    }

    @Test
    fun `loan entity calculates outstanding balance correctly`() {
        val loan = LoanEntity(
            id = 1L,
            memberId = 1L,
            loanAmount = 100000L,
            monthlyInstallment = 10000L,
            repaymentDurationMonths = 10,
            totalRepaid = 40000L,
            status = LoanStatus.ACTIVE.name
        )
        assertEquals(60000L, loan.outstandingBalance)
    }

    @Test
    fun `whatsapp share message generates correct formatted reminder`() {
        val unpaid = listOf(
            Pair("Ahmad Khan", 5000L),
            Pair("Ali Shah", 3000L)
        )
        val msg = WhatsAppShareHelper.buildMonthlyUnpaidMessage("November 2026", unpaid, 8000L)
        assertTrue(msg.contains("Amanah Circle — Monthly Payment Reminder"))
        assertTrue(msg.contains("Ahmad Khan — Rs. 5,000"))
        assertTrue(msg.contains("Ali Shah — Rs. 3,000"))
        assertTrue(msg.contains("Total outstanding: Rs. 8,000"))
    }
}
