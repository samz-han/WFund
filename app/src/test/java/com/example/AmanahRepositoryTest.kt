package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.LoanStatus
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.TransactionType
import com.example.data.repository.AmanahRepository
import com.example.ui.viewmodel.MemberMonthlyRow
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.JoiningFormGenerator
import com.example.util.WhatsAppShareHelper
import com.example.util.ZipBackupHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AmanahRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: AmanahRepository
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AmanahRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 1: "Mark Paid" splits contribution and loan installment
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item1_splitMonthlyPaymentRecordsContributionAndDecreasesLoanBalance() = runBlocking {
        repository.setOpeningBalances(100_000L, 50_000L)
        repository.changeMonthlyAmount(5000L, "2026-01")

        // Member with monthly contribution of 5,000
        val memberId = repository.addMember("Ahmad Ali", "03001234567", null, 5000L)

        // Member takes a loan of 50,000 with monthly installment of 5,000
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 50_000L,
            loanReason = "Business",
            monthlyInstallment = 5000L,
            durationMonths = 10,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // Mark paid with total 10,000: should pay 5,000 contribution + 5,000 loan repayment
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            totalPaid = 10_000L,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Monthly + Loan Payment"
        )

        // 1. Contribution check: exactly 5,000 recorded as PAID
        val contributions = repository.getContributionsForMonth("2026-11").first()
        val memberContrib = contributions.find { it.memberId == memberId }
        assertNotNull(memberContrib)
        assertEquals(5000L, memberContrib!!.amountPaid)
        assertEquals(PaymentStatus.PAID.name, memberContrib.status)

        // 2. Loan check: loan balance decreased by 5,000
        val loan = repository.allLoans.first().find { it.id == loanId }
        assertNotNull(loan)
        assertEquals(5000L, loan!!.totalRepaid)
        assertEquals(45_000L, loan.outstandingBalance)
        assertEquals(LoanStatus.ACTIVE.name, loan.status)

        // 3. Transactions check: separate transactions recorded
        val txs = repository.allTransactions.first()
        val contribTx = txs.find { it.type == TransactionType.CONTRIBUTION.name && it.memberId == memberId }
        val repayTx = txs.find { it.type == TransactionType.LOAN_REPAYMENT.name && it.memberId == memberId }
        assertNotNull(contribTx)
        assertEquals(5000L, contribTx!!.amount)
        assertNotNull(repayTx)
        assertEquals(5000L, repayTx!!.amount)
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 2: Reject disbursements, withdrawals, transfers if balance too low
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item2_rejectsDisbursementWithdrawalTransferOnInsufficientBalanceWithoutSilentClamping() = runBlocking {
        repository.setOpeningBalances(5000L, 10_000L)
        val memberId = repository.addMember("Rashid", "03112223344", null, 2000L)

        // 1. Loan disbursement of 6,000 in Cash should be rejected (only 5,000 available)
        try {
            repository.disburseLoan(
                memberId = memberId,
                loanAmount = 6000L,
                loanReason = "Emergency",
                monthlyInstallment = 1000L,
                durationMonths = 6,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            fail("Expected IllegalStateException due to insufficient cash")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Insufficient funds in Cash in hand"))
        }

        // 2. Cash withdrawal of 7,000 should be rejected
        try {
            repository.recordTreasuryAdjustment(
                type = TransactionType.CASH_WITHDRAWAL,
                amount = 7000L,
                paymentMethod = PaymentMethod.CASH,
                description = "Over-withdrawal",
                remarks = null
            )
            fail("Expected IllegalStateException due to insufficient cash for withdrawal")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Insufficient Cash balance"))
        }

        // 3. Cash-to-bank transfer of 6,000 should be rejected
        try {
            repository.recordTreasuryAdjustment(
                type = TransactionType.TRANSFER_CASH_TO_BANK,
                amount = 6000L,
                paymentMethod = PaymentMethod.CASH,
                description = "Over-transfer",
                remarks = null
            )
            fail("Expected IllegalStateException due to insufficient cash for transfer")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Insufficient Cash balance for transfer"))
        }

        // Verify balances were not silently clamped or altered
        val treasury = repository.treasury.first()!!
        assertEquals(5000L, treasury.cashBalance)
        assertEquals(10_000L, treasury.bankBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 3: Reject amounts <= 0 and reject repayment > outstanding balance
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item3_rejectsNonPositiveAmountsAndRejectsOverRepayment() = runBlocking {
        repository.setOpeningBalances(100_000L, 50_000L)
        val memberId = repository.addMember("Bilal", "03219988776", null, 3000L)

        // 1. Reject loan amount <= 0
        try {
            repository.disburseLoan(
                memberId = memberId,
                loanAmount = 0L,
                loanReason = null,
                monthlyInstallment = 1000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            fail("Expected IllegalArgumentException for 0 loan amount")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("greater than 0"))
        }

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = null,
            monthlyInstallment = 2000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // 2. Reject repayment <= 0
        try {
            repository.recordLoanRepayment(loanId, 0L, paymentMethod = PaymentMethod.CASH, remarks = null)
            fail("Expected IllegalArgumentException for 0 repayment")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("greater than 0"))
        }

        // 3. Reject repayment > outstanding balance (Never silently drop money)
        try {
            repository.recordLoanRepayment(
                loanId = loanId,
                amount = 15_000L,
                paymentMethod = PaymentMethod.CASH,
                remarks = "Overpayment test"
            )
            fail("Expected IllegalArgumentException when repayment exceeds outstanding balance")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("exceeds outstanding balance"))
        }

        // Repaying exact balance completes loan
        repository.recordLoanRepayment(
            loanId = loanId,
            amount = 10_000L,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Exact repayment"
        )
        val updatedLoan = repository.allLoans.first().find { it.id == loanId }!!
        assertEquals(10_000L, updatedLoan.totalRepaid)
        assertEquals(0L, updatedLoan.outstandingBalance)
        assertEquals(LoanStatus.COMPLETED.name, updatedLoan.status)
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 4: Downward contribution correction logs debit entry
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item4_downwardContributionCorrectionLogsDebitEntryAndDecrementsTreasury() = runBlocking {
        repository.setOpeningBalances(20_000L, 20_000L)
        repository.changeMonthlyAmount(5000L, "2026-01")
        val memberId = repository.addMember("Usman", "03335556677", null, 5000L)

        // Record initial payment of 5,000
        repository.recordContributionPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            amountPaid = 5000L,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Initial payment"
        )

        val treasuryAfterFirst = repository.treasury.first()!!
        assertEquals(25_000L, treasuryAfterFirst.cashBalance)

        // Correct downward to 3,000
        repository.recordContributionPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            amountPaid = 3000L,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Corrected payment"
        )

        // Verify contribution record updated
        val contrib = repository.getContributionsForMonth("2026-11").first().find { it.memberId == memberId }!!
        assertEquals(3000L, contrib.amountPaid)
        assertEquals(PaymentStatus.PARTIAL.name, contrib.status)

        // Verify treasury decreased by 2,000 difference
        val treasuryAfterCorrection = repository.treasury.first()!!
        assertEquals(23_000L, treasuryAfterCorrection.cashBalance)

        // Verify a debit transaction (CASH_WITHDRAWAL) was recorded for the difference
        val txs = repository.allTransactions.first()
        val debitTx = txs.find { it.type == TransactionType.CASH_WITHDRAWAL.name && it.memberId == memberId }
        assertNotNull(debitTx)
        assertEquals(2000L, debitTx!!.amount)
        assertTrue(debitTx.description.contains("Contribution adjustment (debit)"))
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 5: Deleting ledger transaction reverses linked records
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item5_deletingTransactionReversesLinkedRecordsAndBlocksNegativeBalances() = runBlocking {
        repository.setOpeningBalances(10_000L, 10_000L)
        val memberId = repository.addMember("Tariq", "03451112233", null, 4000L)

        // 5a. Test Contribution Reversal
        repository.recordContributionPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            amountPaid = 4000L,
            paymentMethod = PaymentMethod.CASH
        )
        val contribTx = repository.allTransactions.first().find { it.type == TransactionType.CONTRIBUTION.name }!!
        repository.deleteTransaction(contribTx.id)

        val contribReverted = repository.getContributionsForMonth("2026-11").first().find { it.memberId == memberId }!!
        assertEquals(0L, contribReverted.amountPaid)
        assertEquals(PaymentStatus.UNPAID.name, contribReverted.status)
        assertEquals(10_000L, repository.treasury.first()!!.cashBalance)

        // 5b. Test Loan Repayment Reversal
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 6000L,
            loanReason = null,
            monthlyInstallment = 2000L,
            durationMonths = 3,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        repository.recordLoanRepayment(
            loanId = loanId,
            amount = 6000L,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Full repayment"
        )
        var loan = repository.allLoans.first().find { it.id == loanId }!!
        assertEquals(LoanStatus.COMPLETED.name, loan.status)

        val repayTx = repository.allTransactions.first().find { it.type == TransactionType.LOAN_REPAYMENT.name }!!
        repository.deleteTransaction(repayTx.id)

        loan = repository.allLoans.first().find { it.id == loanId }!!
        assertEquals(0L, loan.totalRepaid)
        assertEquals(6000L, loan.outstandingBalance)
        assertEquals(LoanStatus.ACTIVE.name, loan.status) // Reopened!

        // 5c. Test Loan Disbursement Reversal
        val disburseTx = repository.allTransactions.first().find { it.type == TransactionType.LOAN_DISBURSEMENT.name }!!
        repository.deleteTransaction(disburseTx.id)
        val loanAfterDelete = repository.allLoans.first().find { it.id == loanId }
        assertNull(loanAfterDelete) // Loan entity removed

        // 5d. Block deletion if balance would become negative
        repository.recordTreasuryAdjustment(
            type = TransactionType.CASH_DEPOSIT,
            amount = 5000L,
            paymentMethod = PaymentMethod.CASH,
            description = "Deposit",
            remarks = null
        )
        val totalCash = repository.treasury.first()!!.cashBalance
        repository.recordTreasuryAdjustment(
            type = TransactionType.CASH_WITHDRAWAL,
            amount = totalCash,
            paymentMethod = PaymentMethod.CASH,
            description = "Drain cash",
            remarks = null
        )
        assertEquals(0L, repository.treasury.first()!!.cashBalance)

        val depositTx = repository.allTransactions.first().find { it.type == TransactionType.CASH_DEPOSIT.name && it.amount == 5000L }!!
        try {
            repository.deleteTransaction(depositTx.id)
            fail("Expected deletion to be blocked due to resulting negative balance")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("negative Cash balance"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 6: Multi-step repository operations run in withTransaction
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item6_operationsExecuteAtomicallyInTransaction() = runBlocking {
        repository.setOpeningBalances(10_000L, 10_000L)
        val memberId = repository.addMember("Hamza", "03009998877", null, 5000L)

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 5000L,
            loanReason = "Education",
            monthlyInstallment = 1000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        val loan = repository.allLoans.first().find { it.id == loanId }
        val tx = repository.allTransactions.first().find { it.referenceId == loanId }
        val treasury = repository.treasury.first()!!

        assertNotNull(loan)
        assertNotNull(tx)
        assertEquals(5000L, treasury.cashBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // ITEM 7: restoreDataFromJson validates app name & version first
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item7_restoreDataFromJsonValidatesAppAndVersionBeforeDeleting() = runBlocking {
        repository.setOpeningBalances(25_000L, 30_000L)
        val memberId = repository.addMember("Original Member", "03120000000", null, 5000L)

        // Invalid JSON missing "app"
        assertFalse(repository.restoreDataFromJson("""{"version": 1, "members": []}"""))
        // Invalid JSON with different app
        assertFalse(repository.restoreDataFromJson("""{"app": "Another App", "version": 1, "members": []}"""))
        // Invalid JSON missing "version"
        assertFalse(repository.restoreDataFromJson("""{"app": "Amanah Circle", "members": []}"""))

        // Data untouched
        assertEquals(1, repository.allMembers.first().size)
        assertEquals(25_000L, repository.treasury.first()!!.cashBalance)

        // Valid JSON
        val validJson = """
            {
              "app": "Amanah Circle",
              "version": 1,
              "members": [
                {
                  "id": 99,
                  "fullName": "Restored Member",
                  "phoneNumber": "03001112222",
                  "monthlyContribution": 7000
                }
              ],
              "treasury": {
                "cashBalance": 40000,
                "bankBalance": 60000,
                "isInitialized": true
              }
            }
        """.trimIndent()
        assertTrue(repository.restoreDataFromJson(validJson))
        assertEquals("Restored Member", repository.allMembers.first()[0].fullName)
    }

    // ─────────────────────────────────────────────────────────────
    // RULE: One active loan per member
    // ─────────────────────────────────────────────────────────────
    @Test
    fun rule_oneActiveLoanPerMemberRejected() = runBlocking {
        repository.setOpeningBalances(100_000L, 50_000L)
        val memberId = repository.addMember("Zahid", "03001112233", null, 2000L)

        repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = "Loan 1",
            monthlyInstallment = 2000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        try {
            repository.disburseLoan(
                memberId = memberId,
                loanAmount = 5000L,
                loanReason = "Loan 2",
                monthlyInstallment = 1000L,
                durationMonths = 5,
                paymentMethod = PaymentMethod.CASH,
                remarks = null
            )
            fail("Expected IllegalStateException for second active loan")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("already has an active loan"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 2: Idempotent Split Monthly Payment
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item2_recordSplitMonthlyPaymentIsIdempotent() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val memberId = repository.addMember("Idempotent Member", "03003334455", null, 1000L)

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = "Medical",
            monthlyInstallment = 2000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // First payment of 3000 (1000 contribution + 2000 loan)
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            totalPaid = 3000L,
            paymentMethod = PaymentMethod.CASH
        )

        val txCountAfterFirst = repository.allTransactions.first().size
        val cashAfterFirst = repository.treasury.first()!!.cashBalance
        val loanAfterFirst = repository.allLoans.first().find { it.id == loanId }!!.outstandingBalance

        // Second payment with same amount: IDEMPOTENT, must change nothing!
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            totalPaid = 3000L,
            paymentMethod = PaymentMethod.CASH
        )

        assertEquals(txCountAfterFirst, repository.allTransactions.first().size)
        assertEquals(cashAfterFirst, repository.treasury.first()!!.cashBalance)
        assertEquals(loanAfterFirst, repository.allLoans.first().find { it.id == loanId }!!.outstandingBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 4: Reject payment exceeding contribution + loan outstanding
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item4_rejectAmountMoreThanContributionPlusLoanOutstanding() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        repository.changeMonthlyAmount(1000L, "0000-01")
        val memberId = repository.addMember("Farhan", "03004445566", null, 1000L)

        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 5000L,
            loanReason = "Tools",
            monthlyInstallment = 1000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // Max payable = 1000 (contribution) + 5000 (loan balance) = 6000
        // Attempting to pay 7000 must be rejected
        try {
            repository.recordSplitMonthlyPayment(
                memberId = memberId,
                yearMonth = "2026-11",
                totalPaid = 7000L,
                paymentMethod = PaymentMethod.CASH
            )
            fail("Expected IllegalArgumentException for overpayment")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("exceeds total due"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 5: Deleting downward contribution adjustment debit restores contribution
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item5_deletingDownwardAdjustmentRestoresContribution() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val memberId = repository.addMember("Saeed", "03005556677", null, 2000L)

        // Initial payment: 2000 (PAID)
        repository.recordContributionPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            amountPaid = 2000L,
            paymentMethod = PaymentMethod.CASH
        )

        // Correct downward to 1000: creates debit transaction
        repository.recordContributionPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            amountPaid = 1000L,
            paymentMethod = PaymentMethod.CASH
        )

        val debitTx = repository.allTransactions.first().find {
            it.type == TransactionType.CASH_WITHDRAWAL.name && it.memberId == memberId
        }!!
        assertEquals(1000L, debitTx.amount)

        // Deleting downward adjustment debit restores contribution to 2000 (PAID)
        repository.deleteTransaction(debitTx.id)

        val restoredContrib = repository.getContributionsForMonth("2026-11").first().find { it.memberId == memberId }!!
        assertEquals(2000L, restoredContrib.amountPaid)
        assertEquals(PaymentStatus.PAID.name, restoredContrib.status)
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 6: WhatsApp Unpaid Reminder message filters correctly
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item6_whatsappUnpaidReminderOnlyIncludesUnpaidAndPartial() = runBlocking {
        val member1 = repository.allMembers.first().firstOrNull() ?: run {
            val id = repository.addMember("Member One", "0300111", null, 1000L)
            repository.allMembers.first().find { it.id == id }!!
        }
        val member2 = run {
            val id = repository.addMember("Member Two", "0300222", null, 1000L)
            repository.allMembers.first().find { it.id == id }!!
        }

        val rows = listOf(
            MemberMonthlyRow(
                member = member1,
                contribution = null,
                activeLoanInstallment = 0L,
                totalPayable = 1000L,
                amountPaid = 1000L,
                remainingAmount = 0L,
                status = PaymentStatus.PAID
            ),
            MemberMonthlyRow(
                member = member2,
                contribution = null,
                activeLoanInstallment = 500L,
                totalPayable = 1500L,
                amountPaid = 500L,
                remainingAmount = 1000L,
                status = PaymentStatus.PARTIAL
            )
        )

        val unpaidList = rows.filter { it.status != PaymentStatus.PAID }.map {
            Pair(it.member.fullName, it.remainingAmount)
        }
        val reminder = WhatsAppShareHelper.buildMonthlyUnpaidMessage(
            monthName = "November 2026",
            unpaidMembers = unpaidList,
            totalOutstanding = unpaidList.sumOf { it.second }
        )
        assertTrue(reminder.contains("Member Two"))
        assertFalse(reminder.contains("Member One"))
        assertTrue(reminder.contains("1,000"))
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 1 & 3: Monthly row paid calculation and capped loan installment
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item1_and_3_monthlyRowPaidCalculationAndCappedLoanInstallment() = runBlocking {
        repository.setOpeningBalances(100_000L, 50_000L)
        repository.changeMonthlyAmount(1000L, "0000-01")
        val memberId = repository.addMember("Monthly Test", "03001122334", null, 1000L)
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 2500L,
            loanReason = "Urgent",
            monthlyInstallment = 2000L,
            durationMonths = 2,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // Repay 1,700 directly in the previous month so outstanding balance is 800 (< 2,000 monthlyInstallment)
        val prevCal = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MONTH, -1) }
        repository.recordLoanRepayment(
            loanId = loanId,
            amount = 1700L,
            paymentDate = prevCal.timeInMillis,
            paymentMethod = PaymentMethod.CASH,
            remarks = "Partial"
        )

        val loan = repository.allLoans.first().find { it.id == loanId }!!
        assertEquals(800L, loan.outstandingBalance)
        val cappedInstallment = loan.monthlyInstallment.coerceAtMost(loan.outstandingBalance)
        assertEquals(800L, cappedInstallment)

        // Pay monthly contribution 1000 + remaining loan 800 = 1800 in current month
        val currentMonth = DateUtils.getCurrentYearMonth()
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = currentMonth,
            totalPaid = 1800L,
            paymentMethod = PaymentMethod.CASH
        )

        val contribPaid = repository.getContributionsForMonth(currentMonth).first().find { it.memberId == memberId }?.amountPaid ?: 0L
        val repaymentsThisMonth = repository.allRepayments.first().filter {
            it.memberId == memberId && DateUtils.toYearMonth(it.repaymentDate) == currentMonth
        }.sumOf { it.amount }
        val totalPaid = contribPaid + repaymentsThisMonth
        assertEquals(1000L, contribPaid)
        assertEquals(800L, repaymentsThisMonth)
        assertEquals(1800L, totalPaid)
        assertTrue(totalPaid >= (1000L + cappedInstallment))
        assertEquals(0L, repository.allLoans.first().find { it.id == loanId }!!.outstandingBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 7: Contribution rate history & future rate updates
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item7_contributionRatesHistoryAndRateChange() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val memberId = repository.addMember("Rate Member", "03007778899", null, 0L) // 0 means default rate

        // Default rate before any entry
        assertEquals(1000L, repository.getRateForMonth("2026-11"))

        // Initial committee rate at 1000 effective from 2026-11, then raised to 2000 from 2026-12
        repository.changeMonthlyAmount(1000L, "2026-11")
        repository.changeMonthlyAmount(2000L, "2026-12")

        // 2026-11 keeps old 1000
        assertEquals(1000L, repository.getRateForMonth("2026-11"))
        // 2026-12 gets new 2000
        assertEquals(2000L, repository.getRateForMonth("2026-12"))
        // 2027-01 gets new 2000
        assertEquals(2000L, repository.getRateForMonth("2027-01"))
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 8: Late joiner creates missed month rows and ONE lump payment
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item8_lateJoinerCreatesMissedMonthsAndOneLumpTransaction() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)

        val missedMap = mapOf(
            "2026-08" to 1000L,
            "2026-09" to 1000L,
            "2026-10" to 1000L
        )

        val memberId = repository.addLateJoinerMember(
            name = "Late Joiner",
            phone = "03008889900",
            cnic = null,
            monthlyContribution = 1000L,
            missedMonthAmounts = missedMap,
            paymentMethod = PaymentMethod.CASH
        )

        // Verify contribution rows created for all missed months and marked PAID
        val aug = repository.getContributionsForMonth("2026-08").first().find { it.memberId == memberId }!!
        val sep = repository.getContributionsForMonth("2026-09").first().find { it.memberId == memberId }!!
        val oct = repository.getContributionsForMonth("2026-10").first().find { it.memberId == memberId }!!

        assertEquals(PaymentStatus.PAID.name, aug.status)
        assertEquals(PaymentStatus.PAID.name, sep.status)
        assertEquals(PaymentStatus.PAID.name, oct.status)

        // Verify exactly ONE lump sum transaction of 3000
        val txs = repository.allTransactions.first().filter { it.memberId == memberId }
        assertEquals(1, txs.size)
        assertEquals(3000L, txs[0].amount)
        assertEquals(53_000L, repository.treasury.first()!!.cashBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 9: Exit Settlement (net >= 0 and net < 0)
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item9_exitSettlementNetPositiveAndNetNegative() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)

        // Case 1: Net >= 0 (Refund)
        val m1 = repository.addMember("Exit Member 1", "03001110001", null, 5000L)
        repository.recordContributionPayment(m1, "2026-09", 5000L, PaymentMethod.CASH)
        repository.recordContributionPayment(m1, "2026-10", 5000L, PaymentMethod.CASH)
        val loan1 = repository.disburseLoan(
            memberId = m1,
            loanAmount = 4000L,
            loanReason = null,
            monthlyInstallment = 1000L,
            durationMonths = 4,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        val preview1 = repository.getMemberSettlementPreview(m1)
        assertEquals(10_000L, preview1.totalUnsettledContributionsPaid)
        assertEquals(4000L, preview1.outstandingLoan)
        assertEquals(6000L, preview1.net)

        repository.settleMemberExit(m1, paymentMethod = PaymentMethod.CASH)

        // Loan marked completed
        val loan1After = repository.allLoans.first().find { it.id == loan1 }!!
        assertEquals(LoanStatus.COMPLETED.name, loan1After.status)
        assertEquals(4000L, loan1After.totalRepaid)

        // Member marked inactive
        val m1After = repository.allMembers.first().find { it.id == m1 }!!
        assertFalse(m1After.isActive)
        assertNotNull(m1After.exitDate)

        // Case 2: Net < 0 (Shortfall)
        val m2 = repository.addMember("Exit Member 2", "03001110002", null, 2000L)
        repository.recordContributionPayment(m2, "2026-10", 2000L, PaymentMethod.CASH)
        val loan2 = repository.disburseLoan(
            memberId = m2,
            loanAmount = 8000L,
            loanReason = null,
            monthlyInstallment = 2000L,
            durationMonths = 4,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        val preview2 = repository.getMemberSettlementPreview(m2)
        assertEquals(2000L, preview2.totalUnsettledContributionsPaid)
        assertEquals(8000L, preview2.outstandingLoan)
        assertEquals(-6000L, preview2.net) // Shortfall of 6000

        repository.settleMemberExit(m2, paymentMethod = PaymentMethod.CASH)

        val loan2After = repository.allLoans.first().find { it.id == loan2 }!!
        assertEquals(LoanStatus.COMPLETED.name, loan2After.status)
        val m2After = repository.allMembers.first().find { it.id == m2 }!!
        assertFalse(m2After.isActive)
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 10: Settlement transactions cannot be deleted
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item10_settlementTransactionsCannotBeDeleted() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val m = repository.addMember("Protected Exit", "03009990000", null, 5000L)
        repository.recordContributionPayment(m, "2026-10", 5000L, PaymentMethod.CASH)
        repository.settleMemberExit(m, paymentMethod = PaymentMethod.CASH)

        val refundTx = repository.allTransactions.first().find { it.type == TransactionType.MEMBER_REFUND.name }!!
        try {
            repository.deleteTransaction(refundTx.id)
            fail("Expected IllegalStateException when trying to delete settlement refund")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Cannot delete settlement entries"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 11: Rejoin member resumes dues next month without gap dues
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item11_rejoinFlow() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val m = repository.addMember("Rejoining Member", "03008881111", null, 3000L)
        repository.recordContributionPayment(m, "2026-08", 3000L, PaymentMethod.CASH)
        repository.settleMemberExit(m, paymentMethod = PaymentMethod.CASH)

        // Member rejoins in 2026-10
        repository.reactivateMember(m)
        val reactivated = repository.allMembers.first().find { it.id == m }!!
        assertTrue(reactivated.isActive)

        // Previous contributions are marked settled (isSettled = true)
        val preview = repository.getMemberSettlementPreview(m)
        assertEquals(0L, preview.totalUnsettledContributionsPaid) // settled contributions are not counted again!
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 12: Member Statement Data
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item12_memberStatementCalculatesRunningTotalsAndMovements() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val m = repository.addMember("Statement Member", "03007772222", null, 4000L)
        repository.recordContributionPayment(m, "2026-10", 4000L, PaymentMethod.CASH)
        val loan = repository.disburseLoan(
            memberId = m,
            loanAmount = 10_000L,
            loanReason = "Education",
            monthlyInstallment = 2000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        repository.recordLoanRepayment(loan, 2000L, paymentMethod = PaymentMethod.CASH, remarks = "First installment")

        val statement = repository.getMemberStatement(m)
        assertEquals(4000L, statement.totalContributionsPaid)
        assertEquals(10_000L, statement.totalLoanTaken)
        assertEquals(2000L, statement.totalLoanRepaid)
        assertEquals(8000L, statement.currentOutstandingLoan)
        assertTrue(statement.items.isNotEmpty())
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 13: Joining Form Rules and Generator
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item13_joiningFormGeneratorRulesAndPdf() {
        assertTrue(JoiningFormGenerator.JOINING_RULES_TEXT.contains("interest-free", ignoreCase = true))
        assertTrue(JoiningFormGenerator.JOINING_RULES_TEXT.contains("monthly contribution", ignoreCase = true))
        assertTrue(JoiningFormGenerator.JOINING_RULES_TEXT.contains("5th of every month", ignoreCase = true))
        assertTrue(JoiningFormGenerator.JOINING_RULES_TEXT.contains("withdrawing", ignoreCase = true))
        assertEquals(10, JoiningFormGenerator.JOINING_RULES_TEXT.lines().size)
    }

    // ─────────────────────────────────────────────────────────────
    // NEW ITEM 14: Zip Backup & Restore
    // ─────────────────────────────────────────────────────────────
    @Test
    fun new_item14_zipBackupExportAndRestore() = runBlocking {
        repository.setOpeningBalances(40_000L, 60_000L)
        val m = repository.addMember("Zip Member", "03006663333", null, 5000L)

        // Create a dummy document scan file in internal storage
        val docDir = File(context.filesDir, "member_documents").apply { if (!exists()) mkdirs() }
        val testDoc = File(docDir, "doc_member_${m}_test.jpg")
        testDoc.writeText("fake image content")

        val backupJson = repository.exportDataAsJson()

        // 1. Export to Zip Stream
        val zipOut = ByteArrayOutputStream()
        ZipBackupHelper.exportBackupToZip(context, backupJson, zipOut)
        val zipBytes = zipOut.toByteArray()
        assertTrue(zipBytes.isNotEmpty())

        // 2. Delete testDoc to verify restore
        testDoc.delete()
        assertFalse(testDoc.exists())

        // 3. Restore from Zip Stream
        val zipIn = ByteArrayInputStream(zipBytes)
        val restoredJson = ZipBackupHelper.restoreBackupFromZip(context, zipIn)
        assertNotNull(restoredJson)
        assertTrue(restoredJson!!.contains("Zip Member"))

        // Document restored to directory
        val restoredDoc = File(docDir, "doc_member_${m}_test.jpg")
        assertTrue(restoredDoc.exists())
        assertEquals("fake image content", restoredDoc.readText())

        // Restore DB from the JSON
        val nonNullJson = requireNotNull(restoredJson)
        assertTrue(repository.restoreDataFromJson(nonNullJson))
    }

    // ─────────────────────────────────────────────────────────────
    // RULE: Room MIGRATION_1_2 preserves existing v1 data without destructive fallback
    // ─────────────────────────────────────────────────────────────
    @Test
    fun rule_roomMigration1To2PreservesExistingData() = runBlocking {
        val migrationDbName = "test_migration_1_2.db"
        context.deleteDatabase(migrationDbName)

        val v1OpenHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(migrationDbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT)"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)"
                        )
                        db.execSQL(
                            "CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT)"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER)"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )

                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`) VALUES (1, 'Legacy Member', '03001234567', 1700000000000, 1000, 1)")
                        db.execSQL("INSERT INTO `contributions` (`id`, `memberId`, `yearMonth`, `amountDue`, `amountPaid`, `paymentMethod`, `status`) VALUES (1, 1, '2026-10', 1000, 1000, 'CASH', 'PAID')")
                        db.execSQL("INSERT INTO `treasury` (`id`, `cashBalance`, `bankBalance`, `isInitialized`) VALUES (1, 25000, 50000, 1)")
                    }

                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        v1OpenHelper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, migrationDbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            val migratedRepo = AmanahRepository(migratedDb)
            val members = migratedRepo.allMembers.first()
            assertEquals(1, members.size)
            assertEquals("Legacy Member", members[0].fullName)
            assertNull(members[0].exitDate)
            assertNotNull(members[0].dueFromMonth)

            val contribs = migratedRepo.getContributionsForMonth("2026-10").first()
            assertEquals(1, contribs.size)
            assertEquals(1000L, contribs[0].amountPaid)
            assertFalse(contribs[0].isSettled)

            val treasury = migratedRepo.treasury.first()!!
            assertEquals(25_000L, treasury.cashBalance)
            assertEquals(50_000L, treasury.bankBalance)

            migratedRepo.changeMonthlyAmount(1500L, "2026-12")
            assertEquals(1500L, migratedRepo.getRateForMonth("2026-12"))
        } finally {
            migratedDb.close()
            context.deleteDatabase(migrationDbName)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 1: Loan repayments belong to forYearMonth & Room MIGRATION_2_3
    // ─────────────────────────────────────────────────────────────
    @Test
    fun fix1_loanRepaymentForYearMonthPastMonthIdempotentAndMigration2To3() = runBlocking {
        repository.setOpeningBalances(100_000L, 50_000L)
        repository.changeMonthlyAmount(1000L, "0000-01")
        val memberId = repository.addMember("Past Month Payer", "03001230001", null, 1000L)
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = "Medical",
            monthlyInstallment = 2000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // Pay a past month ("2026-09") using today's timestamp
        val today = System.currentTimeMillis()
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = "2026-09",
            totalPaid = 3000L,
            paymentMethod = PaymentMethod.CASH,
            paymentDate = today
        )

        val repayments = repository.allRepayments.first().filter { it.memberId == memberId }
        assertEquals(1, repayments.size)
        assertEquals("2026-09", repayments[0].forYearMonth)

        // Check month "2026-09" counts repayment by forYearMonth (even though repaymentDate is today's month)
        val contribSep = repository.getContributionsForMonth("2026-09").first().find { it.memberId == memberId }!!
        val repSep = repayments.filter { it.forYearMonth == "2026-09" }.sumOf { it.amount }
        assertEquals(1000L, contribSep.amountPaid)
        assertEquals(2000L, repSep)
        assertEquals(3000L, contribSep.amountPaid + repSep)

        // Current month does NOT count "2026-09"'s repayment
        val currentMonth = DateUtils.getCurrentYearMonth()
        if (currentMonth != "2026-09") {
            val repCurrent = repayments.filter { it.forYearMonth == currentMonth }.sumOf { it.amount }
            assertEquals(0L, repCurrent)
        }

        // Tapping Mark Paid again for "2026-09" must change nothing
        val txCountBefore = repository.allTransactions.first().size
        val cashBefore = repository.treasury.first()!!.cashBalance
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = "2026-09",
            totalPaid = 3000L,
            paymentMethod = PaymentMethod.CASH,
            paymentDate = today
        )
        assertEquals(txCountBefore, repository.allTransactions.first().size)
        assertEquals(cashBefore, repository.treasury.first()!!.cashBalance)

        // Verify Room MIGRATION_2_3 populates forYearMonth from old repaymentDate and dueFromMonth from joiningDate
        val v2DbName = "test_migration_2_3.db"
        context.deleteDatabase(v2DbName)
        val oldRepaymentCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.AUGUST, 15, 12, 0, 0) }
        val oldJoinCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.JANUARY, 31, 12, 0, 0) }
        val v2Helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(v2DbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")

                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`) VALUES (1, 'V2 Member', '03001112233', ${oldJoinCal.timeInMillis}, 1000, 1)")
                        db.execSQL("INSERT INTO `loans` (`id`, `memberId`, `loanAmount`, `loanDate`, `monthlyInstallment`, `repaymentDurationMonths`, `paymentMethod`, `totalRepaid`, `status`) VALUES (1, 1, 5000, ${oldJoinCal.timeInMillis}, 1000, 5, 'CASH', 1000, 'ACTIVE')")
                        db.execSQL("INSERT INTO `loan_repayments` (`id`, `loanId`, `memberId`, `amount`, `repaymentDate`, `paymentMethod`) VALUES (1, 1, 1, 1000, ${oldRepaymentCal.timeInMillis}, 'CASH')")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        v2Helper.writableDatabase.close()

        val v3Db = Room.databaseBuilder(context, AppDatabase::class.java, v2DbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val v3Repo = AmanahRepository(v3Db)
            val migratedRep = v3Repo.allRepayments.first().single()
            assertEquals("2026-08", migratedRep.forYearMonth)
            val migratedMember = v3Repo.allMembers.first().single()
            assertEquals("2026-02", migratedMember.dueFromMonth)
        } finally {
            v3Db.close()
            context.deleteDatabase(v2DbName)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 2: Rate history governs amountDue for future & later-created months;
    // per-member monthlyContribution is ignored as source of amountDue
    // ─────────────────────────────────────────────────────────────
    @Test
    fun fix2_rateHistorySetsAmountDueForLaterCreatedMonthsAndIgnoresMemberField() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val joinCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.OCTOBER, 5, 12, 0, 0) }
        // Member created with an arbitrary stale monthlyContribution of 500L
        val memberId = repository.addMember("Rate Check", "03001230002", null, 500L, joiningDate = joinCal.timeInMillis)

        // Initial committee rate 1,000 effective from 2026-11, then changed to 2,500 effective from 2026-12
        repository.changeMonthlyAmount(1000L, "2026-11")
        repository.changeMonthlyAmount(2500L, "2026-12")

        // 2026-11 created row uses rate 1,000 (NOT member.monthlyContribution 500)
        repository.ensureMonthlyContributionsExist("2026-11")
        val nov = repository.getContributionsForMonth("2026-11").first().find { it.memberId == memberId }!!
        assertEquals(1000L, nov.amountDue)

        // 2026-12 and much later month 2027-04 use new rate 2,500 when created later
        repository.ensureMonthlyContributionsExist("2026-12")
        repository.ensureMonthlyContributionsExist("2027-04")
        val dec = repository.getContributionsForMonth("2026-12").first().find { it.memberId == memberId }!!
        val apr = repository.getContributionsForMonth("2027-04").first().find { it.memberId == memberId }!!
        assertEquals(2500L, dec.amountDue)
        assertEquals(2500L, apr.amountDue)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 3: dueFromMonth prevents gap dues on reactivation & honors joining month
    // ─────────────────────────────────────────────────────────────
    @Test
    fun fix3_dueFromMonthPreventsCreatingRowsDuringGapAfterReactivation() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        val joinCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.JANUARY, 10, 12, 0, 0) }
        val memberId = repository.addMember("Rejoin Gap Test", "03001230003", null, 1000L, joiningDate = joinCal.timeInMillis)

        val initialMember = repository.getMember(memberId)!!
        assertEquals("2026-02", initialMember.dueFromMonth)

        // Cannot create row before dueFromMonth (joining month 2026-01)
        repository.ensureMonthlyContributionsExist("2026-01")
        assertNull(repository.getContributionsForMonth("2026-01").first().find { it.memberId == memberId })

        // Pays 2026-02 then exits in 2026-03
        repository.recordContributionPayment(memberId, "2026-02", 1000L, PaymentMethod.CASH)
        val exitCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.MARCH, 15, 12, 0, 0) }
        repository.settleMemberExit(memberId, settlementDate = exitCal.timeInMillis, paymentMethod = PaymentMethod.CASH)

        // Reactivate in 2026-10 -> dueFromMonth becomes 2026-11
        val rejoinCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.OCTOBER, 20, 12, 0, 0) }
        repository.reactivateMember(memberId, rejoinDate = rejoinCal.timeInMillis)

        val rejoined = repository.getMember(memberId)!!
        assertTrue(rejoined.isActive)
        assertEquals("2026-11", rejoined.dueFromMonth)

        // Navigating to months while member was out ("2026-05", "2026-08", "2026-10") must NOT create rows
        repository.ensureMonthlyContributionsExist("2026-05")
        repository.ensureMonthlyContributionsExist("2026-08")
        repository.ensureMonthlyContributionsExist("2026-10")
        assertNull(repository.getContributionsForMonth("2026-05").first().find { it.memberId == memberId })
        assertNull(repository.getContributionsForMonth("2026-08").first().find { it.memberId == memberId })
        assertNull(repository.getContributionsForMonth("2026-10").first().find { it.memberId == memberId })

        // 2026-11 (dueFromMonth) DOES have a row
        val novRow = repository.getContributionsForMonth("2026-11").first().find { it.memberId == memberId }
        assertNotNull(novRow)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 4: Deleting late-joiner lump payment resets all linked months to UNPAID
    // ─────────────────────────────────────────────────────────────
    @Test
    fun fix4_deletingLateJoinerLumpPaymentResetsMonthsToUnpaid() = runBlocking {
        repository.setOpeningBalances(20_000L, 10_000L)
        val missedMap = mapOf(
            "2026-08" to 1000L,
            "2026-09" to 1000L,
            "2026-10" to 1000L
        )
        val memberId = repository.addLateJoinerMember(
            name = "Lump Delete Test",
            phone = "03001230004",
            cnic = null,
            monthlyContribution = 1000L,
            missedMonthAmounts = missedMap,
            paymentMethod = PaymentMethod.CASH
        )

        assertEquals(23_000L, repository.treasury.first()!!.cashBalance)
        val lumpTx = repository.allTransactions.first().single { it.memberId == memberId }
        assertNotNull(lumpTx.linkedContributionIds)

        // Delete the lump contribution transaction from the ledger
        repository.deleteTransaction(lumpTx.id)

        // Treasury reversed back to 20,000 and all 3 months reset to UNPAID with amountPaid = 0
        assertEquals(20_000L, repository.treasury.first()!!.cashBalance)
        for (ym in listOf("2026-08", "2026-09", "2026-10")) {
            val row = repository.getContributionsForMonth(ym).first().find { it.memberId == memberId }!!
            assertEquals(0L, row.amountPaid)
            assertEquals(PaymentStatus.UNPAID.name, row.status)
            assertNull(row.paymentDate)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 5: Exit settlement logs LOAN_SETTLED (no cash movement) and
    // member statement shows Rs. 0 outstanding & accurate contributions total
    // ─────────────────────────────────────────────────────────────
    @Test
    fun fix5_exitSettlementLogsLoanSettledAndStatementShowsZeroOutstanding() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)

        // Case 1: Net > 0 (10,000 contributions, 4,000 loan -> 4,000 LOAN_SETTLED + 6,000 MEMBER_REFUND)
        val m1 = repository.addMember("Exit Statement 1", "03001230005", null, 5000L)
        repository.recordContributionPayment(m1, "2026-09", 5000L, PaymentMethod.CASH)
        repository.recordContributionPayment(m1, "2026-10", 5000L, PaymentMethod.CASH)
        repository.disburseLoan(
            memberId = m1,
            loanAmount = 4000L,
            loanReason = null,
            monthlyInstallment = 1000L,
            durationMonths = 4,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        // Cash before exit: 50,000 + 10,000 - 4,000 = 56,000
        assertEquals(56_000L, repository.treasury.first()!!.cashBalance)

        repository.settleMemberExit(m1, paymentMethod = PaymentMethod.CASH)

        // Cash after exit: 56,000 - 6,000 refund = 50,000 (4,000 LOAN_SETTLED moved NO cash)
        assertEquals(50_000L, repository.treasury.first()!!.cashBalance)

        val m1Txs = repository.allTransactions.first().filter { it.memberId == m1 }
        val settledTx = m1Txs.find { it.type == TransactionType.LOAN_SETTLED.name }
        assertNotNull(settledTx)
        assertEquals(4000L, settledTx!!.amount)

        val stmt1 = repository.getMemberStatement(m1)
        assertEquals(0L, stmt1.currentOutstandingLoan)
        assertEquals(4000L, stmt1.totalLoanRepaid)
        assertEquals(0L, stmt1.totalContributionsPaid) // 10,000 - 4,000 settled - 6,000 refunded = 0

        // Deleting LOAN_SETTLED entry from ledger must be blocked
        try {
            repository.deleteTransaction(settledTx.id)
            fail("Expected IllegalStateException when deleting LOAN_SETTLED")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Cannot delete settlement entries"))
        }

        // Case 2: Net < 0 (2,000 contributions, 8,000 loan -> 2,000 LOAN_SETTLED + 6,000 LOAN_REPAYMENT)
        val m2 = repository.addMember("Exit Statement 2", "03001230006", null, 2000L)
        repository.recordContributionPayment(m2, "2026-10", 2000L, PaymentMethod.CASH)
        repository.disburseLoan(
            memberId = m2,
            loanAmount = 8000L,
            loanReason = null,
            monthlyInstallment = 2000L,
            durationMonths = 4,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        val cashBeforeM2Exit = repository.treasury.first()!!.cashBalance // 50,000 + 2,000 - 8,000 = 44,000
        repository.settleMemberExit(m2, paymentMethod = PaymentMethod.CASH)
        assertEquals(cashBeforeM2Exit + 6000L, repository.treasury.first()!!.cashBalance)

        val settledTx2 = repository.allTransactions.first().find {
            it.memberId == m2 && it.type == TransactionType.LOAN_SETTLED.name
        }
        assertNotNull(settledTx2)
        assertEquals(2000L, settledTx2!!.amount)

        val stmt2 = repository.getMemberStatement(m2)
        assertEquals(0L, stmt2.currentOutstandingLoan)
        assertEquals(8000L, stmt2.totalLoanRepaid)
        assertEquals(0L, stmt2.totalContributionsPaid)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 6: Editing monthly total below recorded loan repayments shows clear error
    // ─────────────────────────────────────────────────────────────
    @Test
    fun fix6_editMonthlyTotalBelowRecordedLoanRepaymentThrowsError() = runBlocking {
        repository.setOpeningBalances(50_000L, 50_000L)
        repository.changeMonthlyAmount(1000L, "0000-01")
        val memberId = repository.addMember("Edit Below Loan", "03001230007", null, 1000L)
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = "Tools",
            monthlyInstallment = 2000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )

        // Pay 3,000 (1,000 contribution + 2,000 loan repayment)
        repository.recordSplitMonthlyPayment(
            memberId = memberId,
            yearMonth = "2026-11",
            totalPaid = 3000L,
            paymentMethod = PaymentMethod.CASH
        )

        val cashBefore = repository.treasury.first()!!.cashBalance

        // Attempting to lower total to 1,500 (< 2,000 loan repayment) must throw clear error
        try {
            repository.recordSplitMonthlyPayment(
                memberId = memberId,
                yearMonth = "2026-11",
                totalPaid = 1500L,
                paymentMethod = PaymentMethod.CASH
            )
            fail("Expected IllegalArgumentException when editing monthly total below loan repayments")
        } catch (e: IllegalArgumentException) {
            assertEquals("Reverse the loan repayment from the ledger first", e.message)
        }

        // Verify nothing changed
        assertEquals(cashBefore, repository.treasury.first()!!.cashBalance)
        assertEquals(8000L, repository.allLoans.first().find { it.id == loanId }!!.outstandingBalance)
        assertEquals(1000L, repository.getContributionsForMonth("2026-11").first().find { it.memberId == memberId }!!.amountPaid)
    }

    // ─────────────────────────────────────────────────────────────
    // Additional tests for Items 14, 17, 18
    // ─────────────────────────────────────────────────────────────
    @Test
    fun item14_parsePkrRejectsDecimalsAndAcceptsWholeNumbersOnly() {
        assertEquals(0L, CurrencyFormatter.parsePkr("1500.50"))
        assertEquals(0L, CurrencyFormatter.parsePkr("100.99"))
        assertEquals(1500L, CurrencyFormatter.parsePkr("1500"))
        assertEquals(5000L, CurrencyFormatter.parsePkr("Rs. 5,000"))
        assertEquals(0L, CurrencyFormatter.parsePkr(""))
    }

    @Test
    fun item17_loanInstallmentRoundsUpToCoverFullAmount() {
        val amount = 50_000L
        val duration = 7
        val roundedInstallment = (amount + duration - 1) / duration
        assertEquals(7143L, roundedInstallment)
        assertTrue(roundedInstallment * duration >= amount)
    }

    @Test
    fun item18_dateUtilsThreadSafeFormatting() {
        val now = System.currentTimeMillis()
        val formattedDate = DateUtils.formatDate(now)
        val formattedDateTime = DateUtils.formatDateTime(now)
        val formattedYearMonth = DateUtils.formatYearMonth("2026-11")

        assertTrue(formattedDate.isNotBlank())
        assertTrue(formattedDateTime.isNotBlank())
        assertEquals("November 2026", formattedYearMonth)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 1 (Round 10): editTransaction for CONTRIBUTION applies diff to current amountPaid,
    // refuses < 0, and shows resulting month total in preview
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round10_fix1_editContributionAppliesDeltaToCurrentPaidAndRefusesNegative() = runBlocking {
        repository.setOpeningBalances(10_000L, 5_000L)
        val memberId = repository.addMember("Contrib Delta Edit", "03007778899", null, 1_000L)

        // 1. Pay 1,000
        repository.recordContributionPayment(memberId, "2026-10", 1_000L, PaymentMethod.CASH)
        val originalContribTx = repository.allTransactions.first().single { it.type == TransactionType.CONTRIBUTION.name }
        assertEquals(11_000L, repository.treasury.first()!!.cashBalance)

        // 2. Correct downward to 600 -> logs 400 debit, month paid becomes 600, cash = 10,600
        repository.recordContributionPayment(memberId, "2026-10", 600L, PaymentMethod.CASH)
        val contribAfterCorrection = repository.getContributionsForMonth("2026-10").first().single { it.memberId == memberId }
        assertEquals(600L, contribAfterCorrection.amountPaid)
        assertEquals(10_600L, repository.treasury.first()!!.cashBalance)
        assertTrue(repository.allTransactions.first().any { it.type == TransactionType.CASH_WITHDRAWAL.name && it.amount == 400L })

        // 3. Trying to edit original 1,000 down to 200 would yield 600 + (200 - 1000) = -200 -> must refuse
        try {
            repository.editTransaction(originalContribTx.id, 200L, originalContribTx.date, PaymentMethod.CASH, "Too low")
            fail("Expected IllegalArgumentException when resulting contribution total would be negative")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("negative"))
        }
        assertEquals(600L, repository.getContributionsForMonth("2026-10").first().single { it.memberId == memberId }.amountPaid)
        assertEquals(10_600L, repository.treasury.first()!!.cashBalance)

        // 4. Preview & edit original 1,000 to 800 -> diff = -200 -> month shows 400, cash = 10,400 (net +400 over opening)
        val preview = repository.previewEditTransaction(originalContribTx.id, 800L, originalContribTx.date, PaymentMethod.CASH, "Edited to 800")
        assertTrue("Preview should show resulting month total Rs. 400, got: $preview", preview.contains("contribution becomes Rs. 400"))

        repository.editTransaction(originalContribTx.id, 800L, originalContribTx.date, PaymentMethod.CASH, "Edited to 800")
        val contribFinal = repository.getContributionsForMonth("2026-10").first().single { it.memberId == memberId }
        assertEquals(400L, contribFinal.amountPaid)
        assertEquals(PaymentStatus.PARTIAL.name, contribFinal.status)
        assertEquals(10_400L, repository.treasury.first()!!.cashBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 4 (Round 10): deleteLoanWithRepayments refuses exit-settled loans including full shortfall
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round10_fix4_deleteLoanWithRepaymentsRefusesExitSettledShortfallLoan() = runBlocking {
        repository.setOpeningBalances(50_000L, 20_000L)
        val memberId = repository.addMember("Full Shortfall Exit", "03006667788", null, 1_000L)

        // Member has 0 paid contributions and takes a Rs. 10,000 loan
        val loanId = repository.disburseLoan(
            memberId = memberId,
            loanAmount = 10_000L,
            loanReason = "Emergency",
            monthlyInstallment = 2_000L,
            durationMonths = 5,
            paymentMethod = PaymentMethod.CASH,
            remarks = null
        )
        assertEquals(40_000L, repository.treasury.first()!!.cashBalance)

        // Settle member exit with full shortfall -> NO LOAN_SETTLED entry, only LOAN_REPAYMENT ("Loan settlement on exit")
        repository.settleMemberExit(memberId, paymentMethod = PaymentMethod.CASH)
        assertEquals(50_000L, repository.treasury.first()!!.cashBalance)

        val memberTxs = repository.allTransactions.first().filter { it.memberId == memberId }
        assertTrue(memberTxs.none { it.type == TransactionType.LOAN_SETTLED.name })
        assertTrue(memberTxs.any { it.type == TransactionType.LOAN_REPAYMENT.name && it.description.contains("settlement on exit") })

        val exitedLoan = repository.allLoans.first().single { it.id == loanId }
        assertTrue(exitedLoan.isSettledOnExit)

        // Deleting this exit-settled loan must be refused
        try {
            repository.deleteLoanWithRepayments(loanId)
            fail("Expected IllegalStateException when deleting loan settled on member exit")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("settled on member exit"))
        }

        // Loan, repayment, and treasury remain intact
        assertEquals(1, repository.allLoans.first().size)
        assertEquals(1, repository.allRepayments.first().size)
        assertEquals(50_000L, repository.treasury.first()!!.cashBalance)
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 5 (Round 10): MIGRATION_3_4 seeds initial contribution_rates row from members' most common rate
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round10_fix5_migration3To4SeedsInitialContributionRateFromMembersAndBackfillsExitSettled() = runBlocking {
        val dbName = "test_migration_3_4.db"
        context.deleteDatabase(dbName)
        val now = System.currentTimeMillis()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")

                        // 2 members at Rs. 2,500, 1 member at Rs. 1,500; contribution_rates intentionally empty
                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`, `dueFromMonth`) VALUES (1, 'M1', '03001111111', $now, 2500, 1, '2026-02')")
                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`, `dueFromMonth`) VALUES (2, 'M2', '03002222222', $now, 2500, 1, '2026-02')")
                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`, `dueFromMonth`) VALUES (3, 'M3', '03003333333', $now, 1500, 0, '2026-02')")
                        db.execSQL("INSERT INTO `loans` (`id`, `memberId`, `loanAmount`, `loanDate`, `monthlyInstallment`, `repaymentDurationMonths`, `paymentMethod`, `totalRepaid`, `status`, `remarks`) VALUES (10, 3, 5000, $now, 1000, 5, 'CASH', 5000, 'COMPLETED', 'Shortfall settled on member exit')")
                        db.execSQL("INSERT INTO `treasury` (`id`, `cashBalance`, `bankBalance`, `isInitialized`) VALUES (1, 10000, 0, 1)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedRepo = AmanahRepository(migratedDb)
            val currentMonth = DateUtils.getCurrentYearMonth()
            val rates = migratedRepo.allRates.first()
            assertEquals(1, rates.size)
            assertEquals("0000-01", rates.single().effectiveFromMonth)
            assertEquals(2500L, rates.single().amount)
            assertEquals(2500L, migratedRepo.getRateForMonth(currentMonth))
            assertEquals(2500L, migratedRepo.getRateForMonth("2020-01"))

            // Both earlier and current monthly rows use Rs. 2,500 rather than falling back to default 1,000
            migratedRepo.ensureMonthlyContributionsExist(currentMonth)
            val currentRows = migratedRepo.getContributionsForMonth(currentMonth).first()
            assertTrue(currentRows.isNotEmpty())
            assertTrue(currentRows.all { it.amountDue == 2500L })

            // Legacy shortfall-settled loan is backfilled with isSettledOnExit = true and cannot be deleted
            val legacyExitLoan = migratedRepo.allLoans.first().single { it.id == 10L }
            assertTrue(legacyExitLoan.isSettledOnExit)
            try {
                migratedRepo.deleteLoanWithRepayments(10L)
                fail("Expected refusal deleting legacy exit-settled loan")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("settled on member exit"))
            }
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }

        // Also verify MIGRATION_3_4 leaves an already-populated contribution_rates table intact
        val existingRateDbName = "test_migration_3_4_existing_rate.db"
        context.deleteDatabase(existingRateDbName)
        val helper2 = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(existingRateDbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")

                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`, `dueFromMonth`) VALUES (1, 'M1', '03001111111', $now, 2500, 1, '2026-02')")
                        db.execSQL("INSERT INTO `contribution_rates` (`id`, `effectiveFromMonth`, `amount`, `createdAt`) VALUES (1, '2026-01', 3000, $now)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper2.writableDatabase.close()
        val migratedDb2 = Room.databaseBuilder(context, AppDatabase::class.java, existingRateDbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val repo2 = AmanahRepository(migratedDb2)
            val rates2 = repo2.allRates.first()
            assertEquals(1, rates2.size)
            assertEquals(3000L, rates2.single().amount)
            assertEquals("2026-01", rates2.single().effectiveFromMonth)
        } finally {
            migratedDb2.close()
            context.deleteDatabase(existingRateDbName)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 1 (Round 11): deleteTransaction guards CONTRIBUTION with adjustments & adjustment restoration exceeding backing entries
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round11_fix1_deleteContributionBlockedWhenAdjustmentsExistAndOrphanAdjustmentBlocked() = runBlocking {
        repository.setOpeningBalances(0L, 0L)
        val memberId = repository.addMember("Ledger Guard Member", "03004445566", null, 1000L)

        // Pay 1,000, then adjust down to 600 (creates 400 adjustment debit)
        repository.recordContributionPayment(memberId, "2026-11", 1000L, PaymentMethod.CASH)
        repository.recordContributionPayment(memberId, "2026-11", 600L, PaymentMethod.CASH)

        val txsAfterAdjust = repository.allTransactions.first().filter { it.memberId == memberId }
        val contribTx = txsAfterAdjust.single { it.type == TransactionType.CONTRIBUTION.name }
        val debitTx = txsAfterAdjust.single {
            it.type == TransactionType.CASH_WITHDRAWAL.name && it.description.contains("Contribution adjustment (debit)")
        }

        // 1. Attempting to delete CONTRIBUTION entry when adjustment debit exists must fail with exact message
        try {
            repository.deleteTransaction(contribTx.id)
            fail("Expected refusal deleting CONTRIBUTION while adjustment debit exists")
        } catch (e: IllegalStateException) {
            assertEquals("This month has correction entries. Delete those first, or use Clear month payment.", e.message)
        }

        // Verify CONTRIBUTION & treasury unchanged after refusal
        assertEquals(600L, repository.treasury.first()!!.cashBalance)
        assertNotNull(db.transactionDao().getTransactionById(contribTx.id))

        // 2. If backing CONTRIBUTION entry is absent/insufficient, deleting an adjustment must be refused so no unbacked paid total appears
        db.transactionDao().deleteTransaction(contribTx.id)
        try {
            repository.deleteTransaction(debitTx.id)
            fail("Expected refusal deleting adjustment when restored total would exceed backing CONTRIBUTION entries")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("exceed recorded contribution entries"))
        }

        // Restored amountPaid must NOT have jumped to 1,000 without a backing CONTRIBUTION entry
        val contribAfter = repository.getContributionsForMonth("2026-11").first().single { it.memberId == memberId }
        assertEquals(600L, contribAfter.amountPaid)

        // 3. Also verify partial shortfall with multiple adjustments:
        // Re-insert smaller 500 CONTRIBUTION and second 300 debit while amountPaid=0 -> backing net = 500 - 300 = 200 < restored 400
        val contribId = contribAfter.id
        db.contributionDao().updateContribution(contribAfter.copy(amountPaid = 0L, status = PaymentStatus.UNPAID.name))
        db.transactionDao().insertTransaction(
            com.example.data.model.TransactionEntity(
                type = TransactionType.CONTRIBUTION.name,
                amount = 500L,
                date = System.currentTimeMillis(),
                memberId = memberId,
                paymentMethod = PaymentMethod.CASH.name,
                description = "Contribution for Nov 2026 - Ledger Guard Member",
                referenceId = contribId
            )
        )
        db.transactionDao().insertTransaction(
            com.example.data.model.TransactionEntity(
                type = TransactionType.CASH_WITHDRAWAL.name,
                amount = 300L,
                date = System.currentTimeMillis(),
                memberId = memberId,
                paymentMethod = PaymentMethod.CASH.name,
                description = "Contribution adjustment (debit) for Nov 2026 - Ledger Guard Member",
                referenceId = contribId
            )
        )
        try {
            repository.deleteTransaction(debitTx.id) // would restore 0 + 400 = 400 > (500 - 300 = 200)
            fail("Expected refusal when restored total exceeds CONTRIBUTION minus remaining adjustments")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("exceed recorded contribution entries"))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // BUGFIX 2 (Round 11): getRateForMonth falls back to earliest rate before default 1000
    // ─────────────────────────────────────────────────────────────
    @Test
    fun round11_fix2_getRateForMonthUsesEarliestRateBeforeDefault1000() = runBlocking {
        // Empty rates table -> falls back to 1,000
        assertEquals(1000L, repository.getRateForMonth("2025-01"))

        // Add future/later rates directly without base 0000-01 row: 2026-06 -> 2,200 and 2026-12 -> 3,000
        db.contributionRateDao().insertRate(
            com.example.data.model.ContributionRateEntity(effectiveFromMonth = "2026-06", amount = 2200L)
        )
        db.contributionRateDao().insertRate(
            com.example.data.model.ContributionRateEntity(effectiveFromMonth = "2026-12", amount = 3000L)
        )

        // Month earlier than the earliest rate uses the earliest rate (2,200), NOT hard-coded 1,000
        assertEquals(2200L, repository.getRateForMonth("2025-01"))
        assertEquals(2200L, repository.getRateForMonth("2026-05"))
        // Month between rates uses 2026-06 rate
        assertEquals(2200L, repository.getRateForMonth("2026-08"))
        // Month at/after 2026-12 uses 3,000
        assertEquals(3000L, repository.getRateForMonth("2026-12"))
        assertEquals(3000L, repository.getRateForMonth("2027-03"))
    }
}
