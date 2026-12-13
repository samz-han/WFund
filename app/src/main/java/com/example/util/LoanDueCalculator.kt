package com.example.util

import com.example.data.model.LoanEntity
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import java.util.Calendar
import kotlin.math.roundToInt

data class LoanDueAlert(
    val loanId: Long,
    val memberId: Long,
    val memberName: String,
    val installmentAmount: Long,
    val outstandingBalance: Long,
    val installmentNumber: Int,
    val totalInstallments: Int,
    val dueDateMillis: Long,
    val dueYearMonth: String,
    val daysUntilDue: Int
)

object LoanDueCalculator {

    const val DEFAULT_LEAD_DAYS = 3
    private const val MILLIS_PER_DAY = 86_400_000.0

    fun startOfDayMillis(timeMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun epochDayKey(timeMillis: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMillis }
        val year = cal.get(Calendar.YEAR)
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        return (year * 1000L) + dayOfYear
    }

    fun addCalendarMonths(startDateMillis: Long, months: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = startDateMillis
            add(Calendar.MONTH, months)
        }
        return cal.timeInMillis
    }

    fun calendarDaysBetween(fromMillis: Long, toMillis: Long): Int {
        val fromStart = startOfDayMillis(fromMillis)
        val toStart = startOfDayMillis(toMillis)
        return ((toStart - fromStart) / MILLIS_PER_DAY).roundToInt()
    }

    fun computeAlertForLoan(
        loan: LoanEntity,
        memberName: String,
        nowMillis: Long = System.currentTimeMillis(),
        leadDays: Int = DEFAULT_LEAD_DAYS
    ): LoanDueAlert? {
        if (loan.status != LoanStatus.ACTIVE.name) return null
        val outstanding = loan.outstandingBalance
        if (outstanding <= 0L || loan.monthlyInstallment <= 0L) return null

        val totalInstallments = loan.repaymentDurationMonths.coerceAtLeast(1)
        val coveredInstallments = (loan.totalRepaid / loan.monthlyInstallment).toInt()
        val nextInstallmentNumber = (coveredInstallments + 1).coerceAtMost(totalInstallments)

        val dueDateMillis = addCalendarMonths(loan.loanDate, nextInstallmentNumber)
        val daysUntilDue = calendarDaysBetween(nowMillis, dueDateMillis)

        if (daysUntilDue > leadDays) return null

        val partialInCurrentCycle = if (coveredInstallments >= totalInstallments) {
            0L
        } else {
            loan.totalRepaid % loan.monthlyInstallment
        }
        val installmentDue = if (coveredInstallments >= totalInstallments) {
            outstanding
        } else {
            (loan.monthlyInstallment - partialInCurrentCycle)
                .coerceAtLeast(1L)
                .coerceAtMost(outstanding)
        }

        return LoanDueAlert(
            loanId = loan.id,
            memberId = loan.memberId,
            memberName = memberName,
            installmentAmount = installmentDue,
            outstandingBalance = outstanding,
            installmentNumber = nextInstallmentNumber,
            totalInstallments = totalInstallments,
            dueDateMillis = dueDateMillis,
            dueYearMonth = DateUtils.toYearMonth(dueDateMillis),
            daysUntilDue = daysUntilDue
        )
    }

    fun computeUpcomingAlerts(
        loans: List<LoanEntity>,
        members: List<MemberEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        leadDays: Int = DEFAULT_LEAD_DAYS
    ): List<LoanDueAlert> {
        val memberMap = members.associateBy { it.id }
        return loans
            .mapNotNull { loan ->
                val memberName = memberMap[loan.memberId]?.fullName ?: "Member #${loan.memberId}"
                computeAlertForLoan(loan, memberName, nowMillis, leadDays)
            }
            .sortedWith(compareBy({ it.daysUntilDue }, { it.memberName }))
    }

    fun formatDueStatusLabel(daysUntilDue: Int): String = when {
        daysUntilDue < -1 -> "Overdue by ${-daysUntilDue} days"
        daysUntilDue == -1 -> "Overdue by 1 day"
        daysUntilDue == 0 -> "Due today"
        daysUntilDue == 1 -> "Due tomorrow"
        else -> "Due in $daysUntilDue days"
    }
}
