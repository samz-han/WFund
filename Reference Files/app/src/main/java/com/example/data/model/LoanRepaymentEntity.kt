package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

import com.example.util.DateUtils

@Entity(tableName = "loan_repayments")
data class LoanRepaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val memberId: Long,
    val amount: Long,
    val repaymentDate: Long = System.currentTimeMillis(),
    val paymentMethod: String = PaymentMethod.CASH.name,
    val remarks: String? = null,
    val forYearMonth: String = DateUtils.toYearMonth(repaymentDate)
)
