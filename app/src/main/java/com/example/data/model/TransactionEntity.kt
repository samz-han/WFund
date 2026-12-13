package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, // from TransactionType
    val amount: Long,
    val date: Long = System.currentTimeMillis(),
    val memberId: Long? = null,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val description: String,
    val remarks: String? = null,
    val referenceId: Long? = null, // Optional link to contribution or loan ID
    val linkedContributionIds: String? = null, // Comma-separated contribution IDs for lump payments
    val createdByEmail: String? = null,
    val updatedByEmail: String? = null,
    val updatedAtMillis: Long? = null
)
