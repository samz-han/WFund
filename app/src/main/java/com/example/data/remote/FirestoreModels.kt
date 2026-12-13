package com.example.data.remote

import androidx.annotation.Keep
import com.example.data.model.ContributionEntity
import com.example.data.model.ContributionRateEntity
import com.example.data.model.LoanEntity
import com.example.data.model.LoanRepaymentEntity
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.TransactionEntity
import com.example.data.model.TreasuryEntity
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

object FirestoreConstants {
    const val SUPER_ADMIN_EMAIL = "wfund66@gmail.com"
    const val MAIN_FUND_ID = "main_committee"
    const val MAIN_FUND_NAME = "Welfare Fund"
    const val MIGRATION_STATE_DOC_ID = "migration_state"
    const val MIGRATION_SCHEMA_VERSION = 1
    const val MAX_SCAN_RAW_BYTES = 480 * 1024
    const val MAX_SCAN_BASE64_LENGTH = 750_000
    const val MAX_BATCH_WRITES = 450
}

@Keep
@IgnoreExtraProperties
data class MigrationStateFs(
    @DocumentId val id: String = "",
    val migrationApproved: Boolean = false,
    val approvedByEmail: String = "",
    val approvalSource: String = "",
    val expectedSuperAdminEmail: String = FirestoreConstants.SUPER_ADMIN_EMAIL,
    val schemaVersion: Int = FirestoreConstants.MIGRATION_SCHEMA_VERSION,
    val reconciledAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserProfileFs(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminEntryFs(
    @DocumentId val id: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "admin",
    val active: Boolean = true,
    val addedByEmail: String = FirestoreConstants.SUPER_ADMIN_EMAIL,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundMetadataFs(
    @DocumentId val id: String = "",
    val name: String = FirestoreConstants.MAIN_FUND_NAME,
    val superAdminEmail: String = FirestoreConstants.SUPER_ADMIN_EMAIL,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val localSeedCompleted: Boolean = false,
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundTreasuryFs(
    @DocumentId val id: String = "",
    val cashBalance: Long = 0L,
    val bankBalance: Long = 0L,
    val initialized: Boolean = false,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundMemberFs(
    @DocumentId val id: String = "",
    val roomId: Long = 0L,
    val fullName: String = "",
    val phoneNumber: String = "",
    val cnic: String? = null,
    val joiningDateMillis: Long = 0L,
    val monthlyContribution: Long = 0L,
    val active: Boolean = true,
    val hasDocumentScan: Boolean = false,
    val scanKey: String? = null,
    val remarks: String? = null,
    val exitDateMillis: Long? = null,
    val dueFromMonth: String? = null,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundContributionRateFs(
    @DocumentId val id: String = "",
    val roomId: Long = 0L,
    val effectiveFromMonth: String = "",
    val amount: Long = 0L,
    val rateCreatedAtMillis: Long = 0L,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundContributionFs(
    @DocumentId val id: String = "",
    val roomId: Long = 0L,
    val memberId: Long = 0L,
    val yearMonth: String = "",
    val amountDue: Long = 0L,
    val amountPaid: Long = 0L,
    val paymentDateMillis: Long? = null,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val status: String = PaymentStatus.UNPAID.name,
    val remarks: String? = null,
    val settled: Boolean = false,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundLoanFs(
    @DocumentId val id: String = "",
    val roomId: Long = 0L,
    val memberId: Long = 0L,
    val loanAmount: Long = 0L,
    val loanDateMillis: Long = 0L,
    val loanReason: String? = null,
    val monthlyInstallment: Long = 0L,
    val repaymentDurationMonths: Int = 1,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val totalRepaid: Long = 0L,
    val status: String = LoanStatus.ACTIVE.name,
    val remarks: String? = null,
    val settledOnExit: Boolean = false,
    val hasDocumentScan: Boolean = false,
    val scanKey: String? = null,
    val committeeApprovalStatus: String? = null,
    val approvedByCommittee: String? = null,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundLoanRepaymentFs(
    @DocumentId val id: String = "",
    val roomId: Long = 0L,
    val loanId: Long = 0L,
    val memberId: Long = 0L,
    val amount: Long = 0L,
    val repaymentDateMillis: Long = 0L,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val remarks: String? = null,
    val forYearMonth: String = "",
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundTransactionFs(
    @DocumentId val id: String = "",
    val roomId: Long = 0L,
    val type: String = "",
    val amount: Long = 0L,
    val dateMillis: Long = 0L,
    val memberId: Long? = null,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val description: String = "",
    val remarks: String? = null,
    val referenceId: Long? = null,
    val linkedContributionIds: String? = null,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val createdByEmail: String? = null,
    val updatedByEmail: String = "",
    val updatedAtMillis: Long? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FundScanFs(
    @DocumentId val id: String = "",
    val scanKey: String = "",
    val entityType: String = "member",
    val entityId: Long = 0L,
    val fileName: String = "",
    val jpegBase64: String = "",
    val byteSize: Long = 0L,
    val authorizedEmails: List<String> = listOf(FirestoreConstants.SUPER_ADMIN_EMAIL),
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

object FirestoreMappers {

    fun memberScanKey(memberId: Long): String = "member_$memberId"
    fun loanScanKey(loanId: Long): String = "loan_$loanId"

    fun normalizeAuthorizedEmails(emails: Collection<String>): List<String> {
        val list = linkedSetOf(FirestoreConstants.SUPER_ADMIN_EMAIL)
        emails.forEach { raw ->
            val clean = raw.trim().lowercase()
            if (clean.isNotEmpty() && clean != FirestoreConstants.SUPER_ADMIN_EMAIL) {
                list.add(clean)
            }
        }
        return list.take(25)
    }

    fun treasuryToCreateMap(
        treasury: TreasuryEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = mapOf(
        "cashBalance" to treasury.cashBalance.coerceAtLeast(0L),
        "bankBalance" to treasury.bankBalance.coerceAtLeast(0L),
        "initialized" to treasury.isInitialized,
        "authorizedEmails" to normalizeAuthorizedEmails(authorizedEmails),
        "updatedByEmail" to updatedByEmail.trim().lowercase(),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun migrationStateToMap(
        approvedByEmail: String,
        approvalSource: String,
        reconciledAtMillis: Long,
        includeCreatedAt: Boolean
    ): Map<String, Any> = buildMap {
        put("migrationApproved", true)
        put("approvedByEmail", approvedByEmail.trim().lowercase())
        put("approvalSource", approvalSource.trim().take(64).ifEmpty { "SUPER_ADMIN_EXPLICIT_APPROVAL" })
        put("expectedSuperAdminEmail", FirestoreConstants.SUPER_ADMIN_EMAIL)
        put("schemaVersion", FirestoreConstants.MIGRATION_SCHEMA_VERSION)
        put("reconciledAtMillis", reconciledAtMillis)
        if (includeCreatedAt) {
            put("createdAt", FieldValue.serverTimestamp())
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun treasuryToUpdateMap(
        treasury: TreasuryEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("cashBalance", treasury.cashBalance.coerceAtLeast(0L))
        put("bankBalance", treasury.bankBalance.coerceAtLeast(0L))
        put("initialized", treasury.isInitialized)
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundTreasuryFs.toRoomEntity(): TreasuryEntity = TreasuryEntity(
        id = 1,
        cashBalance = cashBalance.coerceAtLeast(0L),
        bankBalance = bankBalance.coerceAtLeast(0L),
        isInitialized = initialized
    )

    fun memberToCreateMap(
        member: MemberEntity,
        hasScan: Boolean,
        scanKey: String?,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = buildMap<String, Any?> {
        put("roomId", member.id)
        put("fullName", member.fullName.trim().take(120).ifEmpty { "Member" })
        put("phoneNumber", member.phoneNumber.trim().take(40))
        put("cnic", member.cnic?.trim()?.take(40)?.takeIf { it.isNotEmpty() })
        put("joiningDateMillis", member.joiningDate)
        put("monthlyContribution", member.monthlyContribution.coerceAtLeast(0L))
        put("active", member.isActive)
        put("hasDocumentScan", hasScan)
        put("scanKey", scanKey?.take(80)?.takeIf { it.isNotBlank() })
        put("remarks", member.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
        put("exitDateMillis", member.exitDate)
        put("dueFromMonth", member.dueFromMonth?.trim()?.take(16)?.takeIf { it.isNotEmpty() })
        put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun memberToUpdateMap(
        member: MemberEntity,
        hasScan: Boolean,
        scanKey: String?,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("fullName", member.fullName.trim().take(120).ifEmpty { "Member" })
        put("phoneNumber", member.phoneNumber.trim().take(40))
        put("cnic", member.cnic?.trim()?.take(40)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("joiningDateMillis", member.joiningDate)
        put("monthlyContribution", member.monthlyContribution.coerceAtLeast(0L))
        put("active", member.isActive)
        put("hasDocumentScan", hasScan)
        put("scanKey", scanKey?.take(80)?.takeIf { it.isNotBlank() } ?: FieldValue.delete())
        put("remarks", member.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("exitDateMillis", member.exitDate ?: FieldValue.delete())
        put("dueFromMonth", member.dueFromMonth?.trim()?.take(16)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundMemberFs.toRoomEntity(localScanPath: String?): MemberEntity? {
        val resolvedId = roomId.takeIf { it > 0L } ?: id.toLongOrNull()?.takeIf { it > 0L } ?: return null
        return MemberEntity(
            id = resolvedId,
            fullName = fullName,
            phoneNumber = phoneNumber,
            cnic = cnic,
            joiningDate = joiningDateMillis,
            monthlyContribution = monthlyContribution,
            isActive = active,
            documentScanUri = if (hasDocumentScan) localScanPath else null,
            remarks = remarks,
            exitDate = exitDateMillis,
            dueFromMonth = dueFromMonth
        )
    }

    fun rateToCreateMap(
        rate: ContributionRateEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = mapOf(
        "roomId" to rate.id,
        "effectiveFromMonth" to rate.effectiveFromMonth.trim().take(16),
        "amount" to rate.amount.coerceAtLeast(0L),
        "rateCreatedAtMillis" to rate.createdAt,
        "authorizedEmails" to normalizeAuthorizedEmails(authorizedEmails),
        "updatedByEmail" to updatedByEmail.trim().lowercase(),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun rateToUpdateMap(
        rate: ContributionRateEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("effectiveFromMonth", rate.effectiveFromMonth.trim().take(16))
        put("amount", rate.amount.coerceAtLeast(0L))
        put("rateCreatedAtMillis", rate.createdAt)
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundContributionRateFs.toRoomEntity(): ContributionRateEntity? {
        val resolvedId = roomId.takeIf { it > 0L } ?: id.toLongOrNull()?.takeIf { it > 0L } ?: return null
        return ContributionRateEntity(
            id = resolvedId,
            effectiveFromMonth = effectiveFromMonth,
            amount = amount,
            createdAt = rateCreatedAtMillis
        )
    }

    fun contributionToCreateMap(
        c: ContributionEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = buildMap<String, Any?> {
        put("roomId", c.id)
        put("memberId", c.memberId)
        put("yearMonth", c.yearMonth.trim().take(16))
        put("amountDue", c.amountDue.coerceAtLeast(0L))
        put("amountPaid", c.amountPaid.coerceAtLeast(0L))
        put("paymentDateMillis", c.paymentDate)
        put("paymentMethod", c.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("status", c.status.trim().take(32).ifEmpty { PaymentStatus.UNPAID.name })
        put("remarks", c.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
        put("settled", c.isSettled)
        put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun contributionToUpdateMap(
        c: ContributionEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("memberId", c.memberId)
        put("yearMonth", c.yearMonth.trim().take(16))
        put("amountDue", c.amountDue.coerceAtLeast(0L))
        put("amountPaid", c.amountPaid.coerceAtLeast(0L))
        put("paymentDateMillis", c.paymentDate ?: FieldValue.delete())
        put("paymentMethod", c.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("status", c.status.trim().take(32).ifEmpty { PaymentStatus.UNPAID.name })
        put("remarks", c.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("settled", c.isSettled)
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundContributionFs.toRoomEntity(): ContributionEntity? {
        val resolvedId = roomId.takeIf { it > 0L } ?: id.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val safeMethod = enumValues<PaymentMethod>().firstOrNull { it.name == paymentMethod }?.name ?: PaymentMethod.CASH.name
        val safeStatus = enumValues<PaymentStatus>().firstOrNull { it.name == status }?.name ?: PaymentStatus.UNPAID.name
        return ContributionEntity(
            id = resolvedId,
            memberId = memberId,
            yearMonth = yearMonth,
            amountDue = amountDue,
            amountPaid = amountPaid,
            paymentDate = paymentDateMillis,
            paymentMethod = safeMethod,
            status = safeStatus,
            remarks = remarks,
            isSettled = settled
        )
    }

    fun loanToCreateMap(
        loan: LoanEntity,
        hasScan: Boolean,
        scanKey: String?,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = buildMap<String, Any?> {
        put("roomId", loan.id)
        put("memberId", loan.memberId)
        put("loanAmount", loan.loanAmount.coerceAtLeast(0L))
        put("loanDateMillis", loan.loanDate)
        put("loanReason", loan.loanReason?.trim()?.take(300)?.takeIf { it.isNotEmpty() })
        put("monthlyInstallment", loan.monthlyInstallment.coerceAtLeast(0L))
        put("repaymentDurationMonths", loan.repaymentDurationMonths.coerceAtLeast(0))
        put("paymentMethod", loan.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("totalRepaid", loan.totalRepaid.coerceAtLeast(0L))
        put("status", loan.status.trim().take(32).ifEmpty { LoanStatus.ACTIVE.name })
        put("remarks", loan.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
        put("settledOnExit", loan.isSettledOnExit)
        put("hasDocumentScan", hasScan)
        put("scanKey", scanKey?.take(80)?.takeIf { it.isNotBlank() })
        put("committeeApprovalStatus", loan.committeeApprovalStatus?.trim()?.take(32)?.takeIf { it.isNotEmpty() })
        put("approvedByCommittee", loan.approvedByCommittee?.trim()?.take(300)?.takeIf { it.isNotEmpty() })
        put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun loanToUpdateMap(
        loan: LoanEntity,
        hasScan: Boolean,
        scanKey: String?,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("memberId", loan.memberId)
        put("loanAmount", loan.loanAmount.coerceAtLeast(0L))
        put("loanDateMillis", loan.loanDate)
        put("loanReason", loan.loanReason?.trim()?.take(300)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("monthlyInstallment", loan.monthlyInstallment.coerceAtLeast(0L))
        put("repaymentDurationMonths", loan.repaymentDurationMonths.coerceAtLeast(0))
        put("paymentMethod", loan.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("totalRepaid", loan.totalRepaid.coerceAtLeast(0L))
        put("status", loan.status.trim().take(32).ifEmpty { LoanStatus.ACTIVE.name })
        put("remarks", loan.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("settledOnExit", loan.isSettledOnExit)
        put("hasDocumentScan", hasScan)
        put("scanKey", scanKey?.take(80)?.takeIf { it.isNotBlank() } ?: FieldValue.delete())
        put("committeeApprovalStatus", loan.committeeApprovalStatus?.trim()?.take(32)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("approvedByCommittee", loan.approvedByCommittee?.trim()?.take(300)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundLoanFs.toRoomEntity(localScanPath: String?): LoanEntity? {
        val resolvedId = roomId.takeIf { it > 0L } ?: id.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val safeMethod = enumValues<PaymentMethod>().firstOrNull { it.name == paymentMethod }?.name ?: PaymentMethod.CASH.name
        val safeStatus = enumValues<LoanStatus>().firstOrNull { it.name == status }?.name ?: LoanStatus.ACTIVE.name
        return LoanEntity(
            id = resolvedId,
            memberId = memberId,
            loanAmount = loanAmount,
            loanDate = loanDateMillis,
            loanReason = loanReason,
            monthlyInstallment = monthlyInstallment,
            repaymentDurationMonths = repaymentDurationMonths,
            paymentMethod = safeMethod,
            totalRepaid = totalRepaid,
            status = safeStatus,
            remarks = remarks,
            isSettledOnExit = settledOnExit,
            documentScanUri = if (hasDocumentScan) localScanPath else null,
            committeeApprovalStatus = committeeApprovalStatus,
            approvedByCommittee = approvedByCommittee
        )
    }

    fun repaymentToCreateMap(
        rep: LoanRepaymentEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = buildMap<String, Any?> {
        put("roomId", rep.id)
        put("loanId", rep.loanId)
        put("memberId", rep.memberId)
        put("amount", rep.amount.coerceAtLeast(0L))
        put("repaymentDateMillis", rep.repaymentDate)
        put("paymentMethod", rep.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("remarks", rep.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
        put("forYearMonth", rep.forYearMonth.trim().take(16))
        put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun repaymentToUpdateMap(
        rep: LoanRepaymentEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("loanId", rep.loanId)
        put("memberId", rep.memberId)
        put("amount", rep.amount.coerceAtLeast(0L))
        put("repaymentDateMillis", rep.repaymentDate)
        put("paymentMethod", rep.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("remarks", rep.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("forYearMonth", rep.forYearMonth.trim().take(16))
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundLoanRepaymentFs.toRoomEntity(): LoanRepaymentEntity? {
        val resolvedId = roomId.takeIf { it > 0L } ?: id.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val safeMethod = enumValues<PaymentMethod>().firstOrNull { it.name == paymentMethod }?.name ?: PaymentMethod.CASH.name
        return LoanRepaymentEntity(
            id = resolvedId,
            loanId = loanId,
            memberId = memberId,
            amount = amount,
            repaymentDate = repaymentDateMillis,
            paymentMethod = safeMethod,
            remarks = remarks,
            forYearMonth = forYearMonth
        )
    }

    fun transactionToCreateMap(
        tx: TransactionEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = buildMap<String, Any?> {
        put("roomId", tx.id)
        put("type", tx.type.trim().take(48).ifEmpty { "OTHER_INCOME" })
        put("amount", tx.amount)
        put("dateMillis", tx.date)
        put("memberId", tx.memberId)
        put("paymentMethod", tx.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("description", tx.description.take(500))
        put("remarks", tx.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
        put("referenceId", tx.referenceId)
        put("linkedContributionIds", tx.linkedContributionIds?.take(1000)?.takeIf { it.isNotEmpty() })
        put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        put("createdByEmail", tx.createdByEmail?.trim()?.lowercase()?.take(160)?.takeIf { it.isNotEmpty() })
        put("updatedByEmail", (tx.updatedByEmail ?: updatedByEmail).trim().lowercase())
        put("updatedAtMillis", tx.updatedAtMillis)
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun transactionToUpdateMap(
        tx: TransactionEntity,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("type", tx.type.trim().take(48).ifEmpty { "OTHER_INCOME" })
        put("amount", tx.amount)
        put("dateMillis", tx.date)
        put("memberId", tx.memberId ?: FieldValue.delete())
        put("paymentMethod", tx.paymentMethod.trim().take(32).ifEmpty { PaymentMethod.CASH.name })
        put("description", tx.description.take(500))
        put("remarks", tx.remarks?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        put("referenceId", tx.referenceId ?: FieldValue.delete())
        put("linkedContributionIds", tx.linkedContributionIds?.take(1000)?.takeIf { it.isNotEmpty() } ?: FieldValue.delete())
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", (tx.updatedByEmail ?: updatedByEmail).trim().lowercase())
        tx.updatedAtMillis?.let { put("updatedAtMillis", it) }
        put("updatedAt", FieldValue.serverTimestamp())
    }

    fun FundTransactionFs.toRoomEntity(): TransactionEntity? {
        val resolvedId = roomId.takeIf { it > 0L } ?: id.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val explicitEditMillis = updatedAtMillis?.takeIf { it > 0L }
        val resolvedUpdatedBy = updatedByEmail.trim().lowercase().takeIf { it.isNotEmpty() }
        val resolvedCreatedBy = createdByEmail?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return TransactionEntity(
            id = resolvedId,
            type = type,
            amount = amount,
            date = dateMillis,
            memberId = memberId,
            paymentMethod = paymentMethod,
            description = description,
            remarks = remarks,
            referenceId = referenceId,
            linkedContributionIds = linkedContributionIds,
            createdByEmail = resolvedCreatedBy,
            updatedByEmail = if (explicitEditMillis != null) resolvedUpdatedBy else null,
            updatedAtMillis = explicitEditMillis
        )
    }

    fun scanToCreateMap(
        scanKey: String,
        entityType: String,
        entityId: Long,
        fileName: String,
        jpegBase64: String,
        byteSize: Long,
        authorizedEmails: List<String>,
        updatedByEmail: String
    ): Map<String, Any> = mapOf(
        "scanKey" to scanKey.take(80),
        "entityType" to entityType,
        "entityId" to entityId,
        "fileName" to fileName.take(160),
        "jpegBase64" to jpegBase64,
        "byteSize" to byteSize,
        "authorizedEmails" to normalizeAuthorizedEmails(authorizedEmails),
        "updatedByEmail" to updatedByEmail.trim().lowercase(),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun scanToUpdateMap(
        entityType: String,
        entityId: Long,
        fileName: String,
        jpegBase64: String,
        byteSize: Long,
        authorizedEmails: List<String>,
        updatedByEmail: String,
        includeAuthorizedEmails: Boolean = true
    ): Map<String, Any> = buildMap {
        put("entityType", entityType)
        put("entityId", entityId)
        put("fileName", fileName.take(160))
        put("jpegBase64", jpegBase64)
        put("byteSize", byteSize)
        if (includeAuthorizedEmails) {
            put("authorizedEmails", normalizeAuthorizedEmails(authorizedEmails))
        }
        put("updatedByEmail", updatedByEmail.trim().lowercase())
        put("updatedAt", FieldValue.serverTimestamp())
    }
}
