package com.example.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "contributions",
    indices = [Index(value = ["memberId", "yearMonth"], unique = true)]
)
data class ContributionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long,
    val yearMonth: String, // "YYYY-MM", e.g. "2026-11"
    val amountDue: Long,
    val amountPaid: Long = 0,
    val paymentDate: Long? = null,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val status: String = PaymentStatus.UNPAID.name,
    val remarks: String? = null,
    val isSettled: Boolean = false
)
