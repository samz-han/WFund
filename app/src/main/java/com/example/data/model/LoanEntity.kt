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
    val documentScanUri: String? = null,
    val committeeApprovalStatus: String? = null,
    val approvedByCommittee: String? = null
) {
    val outstandingBalance: Long
        get() = (loanAmount - totalRepaid).coerceAtLeast(0)

    companion object {
        const val APPROVAL_APPROVED = "APPROVED"
        const val APPROVAL_REJECTED = "REJECTED"

        fun formatCommitteeApprovers(member1: String, member2: String, member3: String): String? {
            return listOf(member1, member2, member3)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" | ")
                .ifEmpty { null }
        }

        fun parseCommitteeApprovers(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            val parts = when {
                raw.contains("|") -> raw.split("|")
                raw.contains("\n") -> raw.split("\n")
                else -> raw.split(",")
            }
            return parts.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
        }
    }
}
