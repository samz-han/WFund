package com.example.data.model

enum class PaymentMethod(val displayName: String) {
    CASH("Cash"),
    BANK_TRANSFER("Bank Transfer"),
    EASYPAISA("Easypaisa"),
    JAZZCASH("JazzCash"),
    OTHER("Other")
}

enum class PaymentStatus(val displayName: String) {
    PAID("Paid"),
    PARTIAL("Partial"),
    UNPAID("Unpaid")
}

enum class LoanStatus(val displayName: String) {
    ACTIVE("Active"),
    COMPLETED("Completed")
}

enum class TransactionType(val displayName: String, val isCredit: Boolean) {
    CONTRIBUTION("Monthly Contribution", true),
    LOAN_DISBURSEMENT("Loan Disbursement", false),
    LOAN_REPAYMENT("Loan Repayment", true),
    CASH_DEPOSIT("Cash Deposit", true),
    BANK_DEPOSIT("Bank Deposit", true),
    CASH_WITHDRAWAL("Cash Withdrawal", false),
    BANK_WITHDRAWAL("Bank Withdrawal", false),
    TRANSFER_CASH_TO_BANK("Transfer: Cash to Bank", false), // Internal transfer
    TRANSFER_BANK_TO_CASH("Transfer: Bank to Cash", false), // Internal transfer
    OTHER_INCOME("Other Income", true),
    MEMBER_REFUND("Member Exit Refund", false),
    LOAN_SETTLED("Loan Settled", false)
}
