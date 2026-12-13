package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "members")
data class MemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fullName: String,
    val phoneNumber: String,
    val cnic: String? = null,
    val joiningDate: Long = System.currentTimeMillis(),
    val monthlyContribution: Long, // PKR integer
    val isActive: Boolean = true,
    val documentScanUri: String? = null, // Path to scanned joining form
    val remarks: String? = null,
    val exitDate: Long? = null,
    val dueFromMonth: String? = null
)
