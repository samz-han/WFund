package com.example.util

import android.content.Context
import android.content.Intent

object WhatsAppShareHelper {

    fun shareText(context: Context, text: String, title: String = "Share via WhatsApp") {
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, title)
        context.startActivity(shareIntent)
    }

    fun buildMonthlyUnpaidMessage(
        monthName: String,
        unpaidMembers: List<Pair<String, Long>>,
        totalOutstanding: Long
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Amanah Circle — Monthly Payment Reminder")
        sb.appendLine()
        sb.appendLine("Month: $monthName")
        sb.appendLine("Due Date: On or before the 5th of every month")
        sb.appendLine()
        sb.appendLine("Unpaid Members:")
        if (unpaidMembers.isEmpty()) {
            sb.appendLine("All members have completed payments for this month. Alhamdulillah!")
        } else {
            unpaidMembers.forEachIndexed { index, pair ->
                sb.appendLine("${index + 1}. ${pair.first} — ${CurrencyFormatter.formatPkr(pair.second)}")
            }
        }
        sb.appendLine()
        sb.appendLine("Total outstanding: ${CurrencyFormatter.formatPkr(totalOutstanding)}")
        sb.appendLine()
        sb.append("Amanah Circle — Interest-Free Loans and Committee Fund")
        return sb.toString()
    }

    fun buildMonthlySummaryMessage(
        monthName: String,
        totalMembers: Int,
        paidCount: Int,
        unpaidCount: Int,
        partialCount: Int,
        totalCollection: Long,
        outstandingCollection: Long,
        cashBalance: Long,
        bankBalance: Long,
        outstandingLoans: Long
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Amanah Circle — Monthly Financial Summary")
        sb.appendLine()
        sb.appendLine("Month: $monthName")
        sb.appendLine()
        sb.appendLine("Total members: $totalMembers")
        sb.appendLine("Paid: $paidCount")
        sb.appendLine("Unpaid: $unpaidCount")
        sb.appendLine("Partial: $partialCount")
        sb.appendLine()
        sb.appendLine("Total collection: ${CurrencyFormatter.formatPkr(totalCollection)}")
        sb.appendLine("Outstanding collection: ${CurrencyFormatter.formatPkr(outstandingCollection)}")
        sb.appendLine()
        sb.appendLine("Cash balance: ${CurrencyFormatter.formatPkr(cashBalance)}")
        sb.appendLine("Bank balance: ${CurrencyFormatter.formatPkr(bankBalance)}")
        sb.appendLine("Outstanding loans: ${CurrencyFormatter.formatPkr(outstandingLoans)}")
        sb.appendLine()
        sb.append("Interest-Free Loans and Committee Fund")
        return sb.toString()
    }

    fun buildMemberStatementMessage(
        memberName: String,
        phoneNumber: String,
        cnic: String?,
        joiningDate: String,
        monthlyContribution: Long,
        totalContributions: Long,
        totalLoansReceived: Long,
        totalLoanRepaid: Long,
        outstandingLoan: Long,
        status: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Amanah Circle — Member Financial Statement")
        sb.appendLine()
        sb.appendLine("Member: $memberName")
        sb.appendLine("Phone: $phoneNumber")
        if (!cnic.isNullOrBlank()) {
            sb.appendLine("CNIC: $cnic")
        }
        sb.appendLine("Joining Date: $joiningDate")
        sb.appendLine("Status: $status")
        sb.appendLine("Monthly Contribution: ${CurrencyFormatter.formatPkr(monthlyContribution)}")
        sb.appendLine()
        sb.appendLine("Total Contributions: ${CurrencyFormatter.formatPkr(totalContributions)}")
        sb.appendLine("Loans Received: ${CurrencyFormatter.formatPkr(totalLoansReceived)}")
        sb.appendLine("Loan Repayments: ${CurrencyFormatter.formatPkr(totalLoanRepaid)}")
        sb.appendLine("Outstanding Loan: ${CurrencyFormatter.formatPkr(outstandingLoan)}")
        sb.appendLine()
        sb.append("Amanah Circle — Interest-Free Loans and Committee Fund")
        return sb.toString()
    }

    fun buildFullMemberStatementMessage(data: com.example.data.repository.MemberStatementData): String {
        val member = data.member
        val sb = StringBuilder()
        sb.appendLine("Amanah Circle — Member Financial Statement")
        sb.appendLine()
        sb.appendLine("Member: ${member.fullName}")
        sb.appendLine("Phone: ${member.phoneNumber}")
        if (!member.cnic.isNullOrBlank()) {
            sb.appendLine("CNIC: ${member.cnic}")
        }
        sb.appendLine("Joining Date: ${DateUtils.formatDate(member.joiningDate)}")
        sb.appendLine("Status: ${if (member.isActive) "Active" else "Exited on ${member.exitDate?.let { DateUtils.formatDate(it) } ?: "N/A"}"}")
        sb.appendLine()
        sb.appendLine("--- Summary ---")
        sb.appendLine("Total Contributions Paid: ${CurrencyFormatter.formatPkr(data.totalContributionsPaid)}")
        sb.appendLine("Total Loans Received: ${CurrencyFormatter.formatPkr(data.totalLoanTaken)}")
        sb.appendLine("Total Loans Repaid: ${CurrencyFormatter.formatPkr(data.totalLoanRepaid)}")
        sb.appendLine("Current Outstanding Loan: ${CurrencyFormatter.formatPkr(data.currentOutstandingLoan)}")
        val net = data.totalContributionsPaid - data.currentOutstandingLoan
        sb.appendLine("Net Balance: ${CurrencyFormatter.formatPkr(net)}")
        sb.appendLine()
        if (data.items.isNotEmpty()) {
            sb.appendLine("--- Transaction History (${data.items.size} entries) ---")
            data.items.takeLast(15).forEach { item ->
                val sign = if (item.isCredit) "+" else "-"
                sb.appendLine("${DateUtils.formatDate(item.date)}: $sign${CurrencyFormatter.formatPkr(item.amount)} (${item.description})")
            }
            if (data.items.size > 15) {
                sb.appendLine("... and ${data.items.size - 15} earlier transactions")
            }
            sb.appendLine()
        }
        sb.append("Amanah Circle — Interest-Free Loans and Committee Fund")
        return sb.toString()
    }
}
