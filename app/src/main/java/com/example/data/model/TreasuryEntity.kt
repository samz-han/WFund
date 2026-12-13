package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "treasury")
data class TreasuryEntity(
    @PrimaryKey val id: Int = 1,
    val cashBalance: Long = 0,
    val bankBalance: Long = 0,
    val isInitialized: Boolean = false
) {
    val totalBalance: Long
        get() = cashBalance + bankBalance
}
