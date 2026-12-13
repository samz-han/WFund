package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "loans")
data class LoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long,
    val loanAmount: Long,
    val loanDate: Long = System.currentTimeMillis(),
    val loanReason: String? = null,
    val monthlyInstallment: Long,
    val repaymentDurationMonths: Int,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val totalRepaid: Long = 0,
    val status: String = LoanStatus.ACTIVE.name, // ACTIVE or COMPLETED
    val remarks: String? = null,
    val isSettledOnExit: Boolean = false,
    val documentScanUri: String? = null
) {
    val outstandingBalance: Long
        get() = (loanAmount - totalRepaid).coerceAtLeast(0)
}
