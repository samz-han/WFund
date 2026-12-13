package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contribution_rates")
data class ContributionRateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val effectiveFromMonth: String, // "YYYY-MM"
    val amount: Long,               // in PKR
    val createdAt: Long = System.currentTimeMillis()
)
