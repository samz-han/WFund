package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.data.db.AppDatabase
import com.example.data.model.ContributionEntity
import com.example.data.model.ContributionRateEntity
import com.example.data.model.LoanEntity
import com.example.data.model.LoanRepaymentEntity
import com.example.data.model.LoanStatus
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.TransactionEntity
import com.example.data.model.TransactionType
import com.example.data.model.TreasuryEntity
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class ConfirmLevel {
    LEVEL_1,
    LEVEL_2
}

data class DestructivePreview(
    val level: ConfirmLevel,
    val title: String,
    val confirmLabel: String,
    val targetSummary: String,
    val effects: List<String>,
    val refusalReason: String? = null,
    val supportsBackupFirst: Boolean = false
)

sealed class RestoreResult {
    data class Success(
        val memberCount: Int,
        val transactionCount: Int,
        val loanCount: Int
    ) : RestoreResult()

    data class Error(val message: String) : RestoreResult()
}

data class SettlementPreview(
    val member: MemberEntity,
    val totalUnsettledContributionsPaid: Long,
    val outstandingLoan: Long,
    val activeLoan: LoanEntity?,
    val net: Long // contributions - loan
)

data class MemberStatementItem(
    val date: Long,
    val type: String,
    val description: String,
    val amount: Long,
    val isCredit: Boolean,
    val paymentMethod: String,
    val runningContribution: Long,
    val runningLoanTaken: Long,
    val runningLoanRepaid: Long,
    val runningOutstandingLoan: Long
)

data class MemberStatementData(
    val member: MemberEntity,
    val items: List<MemberStatementItem>,
    val totalContributionsPaid: Long,
    val totalLoanTaken: Long,
    val totalLoanRepaid: Long,
    val currentOutstandingLoan: Long
)

class AmanahRepository(val db: AppDatabase) {
    companion object {
        const val DEFAULT_MONTHLY_CONTRIBUTION = 1000L
        const val REJOIN_BACK_PAYMENT_REMARK = "Rejoin back-payment"
        const val REJOIN_CONTRIBUTION_PREFIX = "Rejoin contribution"
    }

    private val memberDao = db.memberDao()
    private val contributionDao = db.contributionDao()
    private val loanDao = db.loanDao()
    private val loanRepaymentDao = db.loanRepaymentDao()
    private val transactionDao = db.transactionDao()
    private val treasuryDao = db.treasuryDao()
    private val contributionRateDao = db.contributionRateDao()

    @Volatile
    var currentActorEmail: String? = null
        private set

    fun setCurrentActorEmail(email: String?) {
        currentActorEmail = email?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    private fun normalizedActorEmail(): String? =
        currentActorEmail?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    // ──────────────── Members ────────────────
    val allMembers: Flow<List<MemberEntity>> = memberDao.getAllMembers()
    val activeMembers: Flow<List<MemberEntity>> = memberDao.getActiveMembers()
    val activeMemberCount: Flow<Int> = memberDao.countActiveMembers()

    fun observeMember(id: Long): Flow<MemberEntity?> = memberDao.observeMemberById(id)
    suspend fun getMember(id: Long): MemberEntity? = memberDao.getMemberById(id)

    private suspend fun backfillUnpaidContributionsForMember(
        memberId: Long,
        dueFromMonth: String,
        upToMonth: String = DateUtils.getCurrentYearMonth()
    ) {
        if (dueFromMonth > upToMonth) return
        val existingMonths = contributionDao.getContributionsForMember(memberId).first()
            .map { it.yearMonth }
            .toSet()
        val months = DateUtils.getMonthsBetween(dueFromMonth, upToMonth)
        val toInsert = mutableListOf<ContributionEntity>()
        for (ym in months) {
            if (ym in existingMonths) continue
            toInsert.add(
                ContributionEntity(
                    memberId = memberId,
                    yearMonth = ym,
                    amountDue = getRateForMonth(ym),
                    amountPaid = 0L,
                    status = PaymentStatus.UNPAID.name,
                    isSettled = false
                )
            )
        }
        if (toInsert.isNotEmpty()) {
            contributionDao.insertAll(toInsert)
        }
    }

    suspend fun addMember(
        name: String,
        phone: String,
        cnic: String?,
        monthlyContribution: Long = 0L,
        joiningDate: Long = System.currentTimeMillis(),
        dueFromMonth: String? = null,
        documentScanUri: String? = null,
        remarks: String? = null
    ): Long = db.withTransaction {
        val currentRate = getRateForMonth(DateUtils.getCurrentYearMonth())
        val effectiveMonthly = if (monthlyContribution > 0) monthlyContribution else currentRate
        val effectiveDueFrom = dueFromMonth?.takeIf { it.isNotBlank() }
            ?: DateUtils.getNextMonth(DateUtils.toYearMonth(joiningDate))
        val member = MemberEntity(
            fullName = name.trim(),
            phoneNumber = phone.trim(),
            cnic = cnic?.trim()?.ifBlank { null },
            joiningDate = joiningDate,
            monthlyContribution = effectiveMonthly,
            isActive = true,
            documentScanUri = documentScanUri,
            remarks = remarks?.trim()?.ifBlank { null },
            exitDate = null,
            dueFromMonth = effectiveDueFrom
        )
        val memberId = memberDao.insertMember(member)
        backfillUnpaidContributionsForMember(memberId, effectiveDueFrom)
        memberId
    }

    suspend fun addLateJoinerMember(
        name: String,
        phone: String,
        cnic: String?,
        monthlyContribution: Long = 0L,
        joiningDate: Long = System.currentTimeMillis(),
        dueFromMonth: String? = null,
        documentScanUri: String? = null,
        remarks: String? = null,
        missedMonthAmounts: Map<String, Long>,
        paymentDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod = PaymentMethod.CASH
    ): Long = db.withTransaction {
        for ((_, amt) in missedMonthAmounts) {
            if (amt < 0L) {
                throw IllegalArgumentException("Missed month amount cannot be negative.")
            }
        }
        val currentRate = getRateForMonth(DateUtils.getCurrentYearMonth())
        val effectiveMonthly = if (monthlyContribution > 0) monthlyContribution else currentRate
        val effectiveDueFrom = dueFromMonth?.takeIf { it.isNotBlank() }
            ?: DateUtils.getNextMonth(DateUtils.toYearMonth(joiningDate))
        val member = MemberEntity(
            fullName = name.trim(),
            phoneNumber = phone.trim(),
            cnic = cnic?.trim()?.ifBlank { null },
            joiningDate = joiningDate,
            monthlyContribution = effectiveMonthly,
            isActive = true,
            documentScanUri = documentScanUri,
            remarks = remarks?.trim()?.ifBlank { null },
            exitDate = null,
            dueFromMonth = effectiveDueFrom
        )
        val memberId = memberDao.insertMember(member)

        var totalLumpSum = 0L
        val insertedContributionIds = mutableListOf<Long>()
        val sortedMonths = missedMonthAmounts.keys.sorted()
        for (month in sortedMonths) {
            val amount = missedMonthAmounts[month] ?: continue
            totalLumpSum += amount
            val contrib = ContributionEntity(
                memberId = memberId,
                yearMonth = month,
                amountDue = amount,
                amountPaid = amount,
                paymentDate = paymentDate,
                paymentMethod = paymentMethod.name,
                status = PaymentStatus.PAID.name,
                remarks = "Late join payment",
                isSettled = false
            )
            val contribId = contributionDao.insertContribution(contrib)
            insertedContributionIds.add(contribId)
        }

        if (totalLumpSum > 0L) {
            val firstMonth = DateUtils.formatYearMonth(sortedMonths.first())
            val lastMonth = DateUtils.formatYearMonth(sortedMonths.last())
            val tx = TransactionEntity(
                type = TransactionType.CONTRIBUTION.name,
                amount = totalLumpSum,
                date = paymentDate,
                memberId = memberId,
                paymentMethod = paymentMethod.name,
                description = "Lump contribution for ${sortedMonths.size} missed months ($firstMonth to $lastMonth) - ${member.fullName}",
                remarks = remarks,
                referenceId = insertedContributionIds.firstOrNull(),
                linkedContributionIds = insertedContributionIds.joinToString(","),
                createdByEmail = normalizedActorEmail()
            )
            transactionDao.insertTransaction(tx)
            adjustTreasury(paymentMethod, totalLumpSum)
        }

        backfillUnpaidContributionsForMember(memberId, effectiveDueFrom)
        memberId
    }

    suspend fun updateMember(member: MemberEntity) = withContext(Dispatchers.IO) {
        memberDao.updateMember(member)
    }

    suspend fun updateMemberDetails(member: MemberEntity) = db.withTransaction {
        val normalized = member.copy(
            fullName = member.fullName.trim(),
            phoneNumber = member.phoneNumber.trim(),
            cnic = member.cnic?.trim()?.ifBlank { null },
            remarks = member.remarks?.trim()?.ifBlank { null }
        )
        memberDao.updateMember(normalized)
        val effectiveDueFrom = normalized.dueFromMonth?.takeIf { it.isNotBlank() }
            ?: DateUtils.getNextMonth(DateUtils.toYearMonth(normalized.joiningDate))
        contributionDao.deleteUnpaidContributionsBeforeMonth(normalized.id, effectiveDueFrom)
        if (normalized.isActive) {
            backfillUnpaidContributionsForMember(normalized.id, effectiveDueFrom)
        }
    }

    suspend fun updateMemberDocumentScan(memberId: Long, scanPath: String?) = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId) ?: return@withContext
        memberDao.updateMember(member.copy(documentScanUri = scanPath))
    }

    suspend fun canDeleteMember(memberId: Long): Boolean = withContext(Dispatchers.IO) {
        val hasPaidContribs = contributionDao.getContributionsForMember(memberId).first().any { it.amountPaid > 0L }
        val hasLoans = loanDao.getLoansForMember(memberId).first().isNotEmpty()
        val hasTxs = transactionDao.getTransactionsForMember(memberId).first().isNotEmpty()
        !hasPaidContribs && !hasLoans && !hasTxs
    }

    suspend fun deleteMemberIfUnused(memberId: Long): String? = db.withTransaction {
        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")
        val contribs = contributionDao.getContributionsForMember(memberId).first()
        val hasPaidContribs = contribs.any { it.amountPaid > 0L }
        val hasLoans = loanDao.getLoansForMember(memberId).first().isNotEmpty()
        val hasTxs = transactionDao.getTransactionsForMember(memberId).first().isNotEmpty()
        if (hasPaidContribs || hasLoans || hasTxs) {
            throw IllegalStateException("Member has payments or loans. Use Exit instead.")
        }
        contribs.forEach { contributionDao.deleteContribution(it.id) }
        memberDao.deleteMember(memberId)
        member.documentScanUri
    }

    // ──────────────── Contribution Rates ────────────────
    val allRates: Flow<List<ContributionRateEntity>> = contributionRateDao.getAllRates()

    suspend fun getRateForMonth(yearMonth: String): Long {
        return contributionRateDao.getRateForMonth(yearMonth)?.amount
            ?: contributionRateDao.getEarliestRateSync()?.amount
            ?: DEFAULT_MONTHLY_CONTRIBUTION
    }

    suspend fun changeMonthlyAmount(newAmount: Long, effectiveFromMonth: String) = db.withTransaction {
        if (newAmount <= 0) {
            throw IllegalArgumentException("Contribution amount must be greater than 0")
        }
        // Preserve the existing effective rate for earlier/current months before inserting a future change
        if (contributionRateDao.countRates() == 0) {
            val baseAmount = getRateForMonth(DateUtils.getCurrentYearMonth())
            contributionRateDao.insertRate(
                ContributionRateEntity(
                    effectiveFromMonth = "0000-01",
                    amount = baseAmount
                )
            )
        }
        val rateEntity = ContributionRateEntity(
            effectiveFromMonth = effectiveFromMonth,
            amount = newAmount
        )
        contributionRateDao.insertRate(rateEntity)
        contributionDao.updateFutureUnpaidAmountDue(effectiveFromMonth, newAmount)
    }

    // ──────────────── Monthly Contributions ────────────────
    fun getContributionsForMonth(yearMonth: String): Flow<List<ContributionEntity>> =
        contributionDao.getContributionsByMonth(yearMonth)

    fun getContributionsForMember(memberId: Long): Flow<List<ContributionEntity>> =
        contributionDao.getContributionsForMember(memberId)

    fun getTotalContributionsForMember(memberId: Long): Flow<Long?> =
        contributionDao.getTotalContributionsForMember(memberId)

    fun getMonthTotalCollection(yearMonth: String): Flow<Long?> =
        contributionDao.getMonthTotalCollection(yearMonth)

    suspend fun ensureMonthlyContributionsExist(yearMonth: String) = withContext(Dispatchers.IO) {
        val members = memberDao.getActiveMembers().first()
        val rateForMonth = getRateForMonth(yearMonth)
        val existingMemberIds = contributionDao.getMemberIdsWithContributionForMonth(yearMonth).toSet()
        val toInsert = ArrayList<ContributionEntity>()
        for (member in members) {
            if (member.id in existingMemberIds) continue
            val effectiveDueFrom = member.dueFromMonth
                ?: DateUtils.getNextMonth(DateUtils.toYearMonth(member.joiningDate))
            if (yearMonth < effectiveDueFrom) {
                continue
            }
            toInsert.add(
                ContributionEntity(
                    memberId = member.id,
                    yearMonth = yearMonth,
                    amountDue = rateForMonth,
                    amountPaid = 0,
                    status = PaymentStatus.UNPAID.name,
                    isSettled = false
                )
            )
        }
        if (toInsert.isNotEmpty()) {
            contributionDao.insertAll(toInsert)
        }
    }

    suspend fun recordContributionPayment(
        memberId: Long,
        yearMonth: String,
        amountPaid: Long,
        paymentMethod: PaymentMethod,
        paymentDate: Long = System.currentTimeMillis(),
        remarks: String? = null
    ) = db.withTransaction {
        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")
        val existing = contributionDao.getContribution(memberId, yearMonth)

        val previousPaid = existing?.amountPaid ?: 0L
        val oldMethod = runCatching {
            PaymentMethod.valueOf(existing?.paymentMethod ?: paymentMethod.name)
        }.getOrDefault(paymentMethod)
        val oldIsCash = oldMethod == PaymentMethod.CASH
        val newIsCash = paymentMethod == PaymentMethod.CASH
        val crossPoolSwitch = existing != null && previousPaid > 0L && oldIsCash != newIsCash
        val delta = amountPaid - previousPaid
        val actor = normalizedActorEmail()

        if (crossPoolSwitch) {
            val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
            val newCash = treasury.cashBalance + (if (oldIsCash) -previousPaid else 0L) + (if (newIsCash) amountPaid else 0L)
            val newBank = treasury.bankBalance + (if (!oldIsCash) -previousPaid else 0L) + (if (!newIsCash) amountPaid else 0L)
            if (newCash < 0L || newBank < 0L) {
                val accountName = if (oldIsCash) "Cash in hand" else "Bank"
                val available = if (oldIsCash) treasury.cashBalance else treasury.bankBalance
                throw IllegalStateException("Insufficient funds in $accountName (available: $available, requested reversal: $previousPaid)")
            }
        }

        val amountDue = existing?.amountDue ?: getRateForMonth(yearMonth)
        val status = when {
            amountPaid >= amountDue -> PaymentStatus.PAID.name
            amountPaid > 0 -> PaymentStatus.PARTIAL.name
            else -> PaymentStatus.UNPAID.name
        }

        val updatedContribution = (existing ?: ContributionEntity(
            memberId = memberId,
            yearMonth = yearMonth,
            amountDue = amountDue,
            isSettled = false
        )).copy(
            amountPaid = amountPaid,
            paymentDate = if (amountPaid > 0) paymentDate else null,
            paymentMethod = paymentMethod.name,
            status = status,
            remarks = remarks
        )

        val contributionId = contributionDao.insertContribution(updatedContribution)

        if (crossPoolSwitch) {
            val transferType = if (oldIsCash) {
                TransactionType.TRANSFER_CASH_TO_BANK.name
            } else {
                TransactionType.TRANSFER_BANK_TO_CASH.name
            }
            val ymLabel = DateUtils.formatYearMonth(yearMonth)
            when {
                delta > 0L -> {
                    transactionDao.insertTransaction(
                        TransactionEntity(
                            type = transferType,
                            amount = previousPaid,
                            date = paymentDate,
                            memberId = memberId,
                            paymentMethod = paymentMethod.name,
                            description = "Method transfer (${oldMethod.displayName} → ${paymentMethod.displayName}) for $ymLabel - ${member.fullName}",
                            remarks = remarks,
                            referenceId = contributionId,
                            createdByEmail = actor
                        )
                    )
                    transactionDao.insertTransaction(
                        TransactionEntity(
                            type = TransactionType.CONTRIBUTION.name,
                            amount = delta,
                            date = paymentDate,
                            memberId = memberId,
                            paymentMethod = paymentMethod.name,
                            description = "Contribution for $ymLabel - ${member.fullName}",
                            remarks = remarks,
                            referenceId = contributionId,
                            createdByEmail = actor
                        )
                    )
                    adjustTreasury(oldMethod, -previousPaid)
                    adjustTreasury(paymentMethod, amountPaid)
                }
                delta < 0L -> {
                    val debitAmount = -delta
                    val debitType = if (oldIsCash) {
                        TransactionType.CASH_WITHDRAWAL.name
                    } else {
                        TransactionType.BANK_WITHDRAWAL.name
                    }
                    transactionDao.insertTransaction(
                        TransactionEntity(
                            type = debitType,
                            amount = debitAmount,
                            date = paymentDate,
                            memberId = memberId,
                            paymentMethod = oldMethod.name,
                            description = "Contribution adjustment (debit) for $ymLabel - ${member.fullName}",
                            remarks = remarks,
                            referenceId = contributionId,
                            createdByEmail = actor
                        )
                    )
                    if (amountPaid > 0L) {
                        transactionDao.insertTransaction(
                            TransactionEntity(
                                type = transferType,
                                amount = amountPaid,
                                date = paymentDate,
                                memberId = memberId,
                                paymentMethod = paymentMethod.name,
                                description = "Method transfer (${oldMethod.displayName} → ${paymentMethod.displayName}) for $ymLabel - ${member.fullName}",
                                remarks = remarks,
                                referenceId = contributionId,
                                createdByEmail = actor
                            )
                        )
                    }
                    adjustTreasury(oldMethod, -previousPaid)
                    if (amountPaid > 0L) {
                        adjustTreasury(paymentMethod, amountPaid)
                    }
                }
                else -> {
                    val linkedTx = transactionDao.getByReferenceAndType(contributionId, TransactionType.CONTRIBUTION.name)
                    if (linkedTx != null && linkedTx.amount == previousPaid) {
                        transactionDao.updateTransaction(
                            linkedTx.copy(
                                date = paymentDate,
                                paymentMethod = paymentMethod.name,
                                remarks = remarks,
                                updatedByEmail = actor ?: linkedTx.updatedByEmail,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                    } else {
                        transactionDao.insertTransaction(
                            TransactionEntity(
                                type = transferType,
                                amount = previousPaid,
                                date = paymentDate,
                                memberId = memberId,
                                paymentMethod = paymentMethod.name,
                                description = "Method transfer (${oldMethod.displayName} → ${paymentMethod.displayName}) for $ymLabel - ${member.fullName}",
                                remarks = remarks,
                                referenceId = contributionId,
                                createdByEmail = actor
                            )
                        )
                    }
                    adjustTreasury(oldMethod, -previousPaid)
                    adjustTreasury(paymentMethod, amountPaid)
                }
            }
        } else if (delta > 0L) {
            // Credit entry
            val tx = TransactionEntity(
                type = TransactionType.CONTRIBUTION.name,
                amount = delta,
                date = paymentDate,
                memberId = memberId,
                paymentMethod = paymentMethod.name,
                description = "Contribution for ${DateUtils.formatYearMonth(yearMonth)} - ${member.fullName}",
                remarks = remarks,
                referenceId = contributionId,
                createdByEmail = actor
            )
            transactionDao.insertTransaction(tx)
            adjustTreasury(paymentMethod, delta)
        } else if (delta < 0L) {
            // Downward correction: log a debit entry for the difference
            val debitAmount = -delta
            val debitType = if (paymentMethod == PaymentMethod.CASH) {
                TransactionType.CASH_WITHDRAWAL.name
            } else {
                TransactionType.BANK_WITHDRAWAL.name
            }
            val tx = TransactionEntity(
                type = debitType,
                amount = debitAmount,
                date = paymentDate,
                memberId = memberId,
                paymentMethod = paymentMethod.name,
                description = "Contribution adjustment (debit) for ${DateUtils.formatYearMonth(yearMonth)} - ${member.fullName}",
                remarks = remarks,
                referenceId = contributionId,
                createdByEmail = actor
            )
            transactionDao.insertTransaction(tx)
            adjustTreasury(paymentMethod, delta)
        }
    }

    suspend fun recordSplitMonthlyPayment(
        memberId: Long,
        yearMonth: String,
        totalPaid: Long,
        paymentMethod: PaymentMethod,
        paymentDate: Long = System.currentTimeMillis(),
        remarks: String? = null
    ) = db.withTransaction {
        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")
        val activeLoans = loanDao.getActiveLoansForMember(memberId).first()
        val activeLoan = activeLoans.firstOrNull()

        val existing = contributionDao.getContribution(memberId, yearMonth)
        if (existing?.isSettled == true) {
            throw IllegalStateException("Cannot modify contribution: already settled on member exit.")
        }
        val contributionDue = existing?.amountDue ?: getRateForMonth(yearMonth)
        val loanOutstanding = activeLoan?.outstandingBalance ?: 0L

        // Rule A.2 & Item 1: Count loan repayments by forYearMonth, not repaymentDate calendar month
        val alreadyPaidContrib = existing?.amountPaid ?: 0L
        val memberRepayments = loanRepaymentDao.getRepaymentsForMember(memberId).first()
        val alreadyPaidLoanThisMonth = memberRepayments
            .filter { it.forYearMonth.ifBlank { DateUtils.toYearMonth(it.repaymentDate) } == yearMonth }
            .sumOf { it.amount }
        val alreadyPaidTotal = alreadyPaidContrib + alreadyPaidLoanThisMonth

        // Item 6: Reject if edited monthly total is lower than loan repayments already recorded for that month
        if (totalPaid < alreadyPaidLoanThisMonth) {
            throw IllegalArgumentException("Reverse the loan repayment from the ledger first")
        }

        val remainingContributionDue = (contributionDue - alreadyPaidContrib).coerceAtLeast(0L)
        val maxPayable = alreadyPaidTotal + remainingContributionDue + loanOutstanding

        // Rule A.4: Reject if entered amount exceeds contribution + loan outstanding
        if (totalPaid > maxPayable) {
            throw IllegalArgumentException("Entered amount (Rs. $totalPaid) exceeds total due of Rs. $maxPayable (contribution Rs. $contributionDue + loan balance Rs. $loanOutstanding)")
        }

        val delta = totalPaid - alreadyPaidTotal
        if (delta == 0L) {
            // If amount hasn't changed, still update date/method/remarks on an existing paid contribution if changed
            if (existing != null && existing.amountPaid > 0L) {
                val oldMethod = runCatching { PaymentMethod.valueOf(existing.paymentMethod) }.getOrDefault(PaymentMethod.CASH)
                val methodChanged = oldMethod != paymentMethod
                val dateChanged = existing.paymentDate != paymentDate
                val remarksChanged = (remarks?.trim()?.ifBlank { null }) != existing.remarks
                if (methodChanged || dateChanged || remarksChanged) {
                    if (methodChanged) {
                        val oldIsCash = oldMethod == PaymentMethod.CASH
                        val newIsCash = paymentMethod == PaymentMethod.CASH
                        if (oldIsCash != newIsCash) {
                            adjustTreasury(oldMethod, -existing.amountPaid)
                            adjustTreasury(paymentMethod, existing.amountPaid)
                        }
                    }
                    contributionDao.updateContribution(
                        existing.copy(
                            paymentDate = paymentDate,
                            paymentMethod = paymentMethod.name,
                            remarks = remarks?.trim()?.ifBlank { null }
                        )
                    )
                    val linkedTx = transactionDao.getByReferenceAndType(existing.id, TransactionType.CONTRIBUTION.name)
                    if (linkedTx != null) {
                        transactionDao.updateTransaction(
                            linkedTx.copy(
                                date = paymentDate,
                                paymentMethod = paymentMethod.name,
                                remarks = remarks?.trim()?.ifBlank { null },
                                updatedByEmail = normalizedActorEmail() ?: linkedTx.updatedByEmail,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
            return@withTransaction
        }

        if (delta > 0L) {
            val contribAdd = delta.coerceAtMost(remainingContributionDue)
            val loanAdd = (delta - contribAdd).coerceAtMost(loanOutstanding)

            if (contribAdd > 0L) {
                recordContributionPayment(
                    memberId = memberId,
                    yearMonth = yearMonth,
                    amountPaid = alreadyPaidContrib + contribAdd,
                    paymentMethod = paymentMethod,
                    paymentDate = paymentDate,
                    remarks = remarks
                )
            }

            if (activeLoan != null && loanAdd > 0L) {
                recordLoanRepayment(
                    loanId = activeLoan.id,
                    amount = loanAdd,
                    paymentDate = paymentDate,
                    paymentMethod = paymentMethod,
                    remarks = "Installment via monthly payment for ${DateUtils.formatYearMonth(yearMonth)}",
                    forYearMonth = yearMonth
                )
            }
        } else {
            val newContrib = (totalPaid - alreadyPaidLoanThisMonth).coerceAtLeast(0L).coerceAtMost(contributionDue)
            if (newContrib < alreadyPaidContrib) {
                recordContributionPayment(
                    memberId = memberId,
                    yearMonth = yearMonth,
                    amountPaid = newContrib,
                    paymentMethod = paymentMethod,
                    paymentDate = paymentDate,
                    remarks = remarks
                )
            }
        }
    }

    suspend fun clearMonthlyContributionPayment(
        memberId: Long,
        yearMonth: String
    ) = db.withTransaction {
        val existing = contributionDao.getContribution(memberId, yearMonth) ?: return@withTransaction
        if (existing.isSettled) {
            throw IllegalStateException("Cannot clear contribution: already settled on member exit.")
        }
        val memberRepayments = loanRepaymentDao.getRepaymentsForMember(memberId).first()
        val paidLoanThisMonth = memberRepayments
            .filter { it.forYearMonth.ifBlank { DateUtils.toYearMonth(it.repaymentDate) } == yearMonth }
            .sumOf { it.amount }
        if (paidLoanThisMonth > 0L) {
            throw IllegalStateException("Reverse the loan repayment from the ledger first")
        }
        if (existing.amountPaid <= 0L) return@withTransaction

        val oldMethod = runCatching { PaymentMethod.valueOf(existing.paymentMethod) }.getOrDefault(PaymentMethod.CASH)
        recordContributionPayment(
            memberId = memberId,
            yearMonth = yearMonth,
            amountPaid = 0L,
            paymentMethod = oldMethod,
            paymentDate = System.currentTimeMillis(),
            remarks = "Cleared monthly payment"
        )
    }

    // ──────────────── Loans ────────────────
    val allLoans: Flow<List<LoanEntity>> = loanDao.getAllLoans()
    val activeLoans: Flow<List<LoanEntity>> = loanDao.getActiveLoans()
    val completedLoans: Flow<List<LoanEntity>> = loanDao.getCompletedLoans()
    val totalOutstandingLoans: Flow<Long?> = loanDao.getTotalOutstandingLoans()

    fun getLoansForMember(memberId: Long): Flow<List<LoanEntity>> = loanDao.getLoansForMember(memberId)
    fun getActiveLoansForMember(memberId: Long): Flow<List<LoanEntity>> = loanDao.getActiveLoansForMember(memberId)
    fun getMemberOutstandingLoan(memberId: Long): Flow<Long?> = loanDao.getMemberOutstandingLoan(memberId)

    suspend fun disburseLoan(
        memberId: Long,
        loanAmount: Long,
        loanDate: Long = System.currentTimeMillis(),
        loanReason: String?,
        monthlyInstallment: Long,
        durationMonths: Int,
        paymentMethod: PaymentMethod,
        remarks: String?,
        committeeApprovalStatus: String = LoanEntity.APPROVAL_APPROVED,
        approvedByCommittee: String? = null
    ): Long = db.withTransaction {
        if (loanAmount <= 0L) {
            throw IllegalArgumentException("Loan amount must be greater than 0")
        }
        if (monthlyInstallment <= 0L) {
            throw IllegalArgumentException("Monthly installment must be greater than 0")
        }
        if (durationMonths < 1) {
            throw IllegalArgumentException("Repayment duration must be at least 1 month")
        }

        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")

        // Rule: One active loan per member. Reject a second loan with a clear message.
        val existingActive = loanDao.getActiveLoansForMember(memberId).first()
        if (existingActive.isNotEmpty()) {
            throw IllegalStateException("Member already has an active loan. Only one active loan is allowed per member.")
        }

        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        val available = if (paymentMethod == PaymentMethod.CASH) treasury.cashBalance else treasury.bankBalance
        if (available < loanAmount) {
            val accountName = if (paymentMethod == PaymentMethod.CASH) "Cash in hand" else "Bank"
            throw IllegalStateException("Insufficient funds in $accountName: available Rs. $available, required Rs. $loanAmount")
        }

        val normalizedApprovalStatus = if (committeeApprovalStatus.equals(LoanEntity.APPROVAL_REJECTED, ignoreCase = true)) {
            LoanEntity.APPROVAL_REJECTED
        } else {
            LoanEntity.APPROVAL_APPROVED
        }
        val normalizedApprovers = approvedByCommittee?.trim()?.ifBlank { null }

        val loan = LoanEntity(
            memberId = memberId,
            loanAmount = loanAmount,
            loanDate = loanDate,
            loanReason = loanReason?.trim()?.ifBlank { null },
            monthlyInstallment = monthlyInstallment,
            repaymentDurationMonths = durationMonths,
            paymentMethod = paymentMethod.name,
            totalRepaid = 0,
            status = LoanStatus.ACTIVE.name,
            remarks = remarks?.trim()?.ifBlank { null },
            committeeApprovalStatus = normalizedApprovalStatus,
            approvedByCommittee = normalizedApprovers
        )
        val loanId = loanDao.insertLoan(loan)

        val tx = TransactionEntity(
            type = TransactionType.LOAN_DISBURSEMENT.name,
            amount = loanAmount,
            date = loanDate,
            memberId = memberId,
            paymentMethod = paymentMethod.name,
            description = "Loan disbursed to ${member.fullName}",
            remarks = loanReason,
            referenceId = loanId,
            createdByEmail = normalizedActorEmail()
        )
        transactionDao.insertTransaction(tx)

        adjustTreasury(paymentMethod, -loanAmount)

        loanId
    }

    suspend fun recordLoanRepayment(
        loanId: Long,
        amount: Long,
        paymentDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod,
        remarks: String?,
        forYearMonth: String = DateUtils.toYearMonth(paymentDate)
    ) = db.withTransaction {
        if (amount <= 0L) {
            throw IllegalArgumentException("Repayment amount must be greater than 0")
        }

        val loan = loanDao.getLoanById(loanId) ?: throw IllegalArgumentException("Loan not found")
        val member = memberDao.getMemberById(loan.memberId) ?: throw IllegalArgumentException("Member not found")

        if (loan.outstandingBalance == 0L) {
            throw IllegalArgumentException("Loan is already fully repaid")
        }

        // Rule: Reject anything above the outstanding balance with an error message. Never silently drop money.
        if (amount > loan.outstandingBalance) {
            throw IllegalArgumentException("Repayment amount (Rs. $amount) exceeds outstanding balance of Rs. ${loan.outstandingBalance}")
        }

        val newTotalRepaid = loan.totalRepaid + amount
        val newStatus = if (newTotalRepaid >= loan.loanAmount) LoanStatus.COMPLETED.name else LoanStatus.ACTIVE.name

        val updatedLoan = loan.copy(
            totalRepaid = newTotalRepaid,
            status = newStatus
        )
        loanDao.updateLoan(updatedLoan)

        val repayment = LoanRepaymentEntity(
            loanId = loanId,
            memberId = loan.memberId,
            amount = amount,
            repaymentDate = paymentDate,
            paymentMethod = paymentMethod.name,
            remarks = remarks,
            forYearMonth = forYearMonth
        )
        val repaymentId = loanRepaymentDao.insertRepayment(repayment)

        val tx = TransactionEntity(
            type = TransactionType.LOAN_REPAYMENT.name,
            amount = amount,
            date = paymentDate,
            memberId = loan.memberId,
            paymentMethod = paymentMethod.name,
            description = "Loan repayment from ${member.fullName}",
            remarks = remarks,
            referenceId = repaymentId,
            createdByEmail = normalizedActorEmail()
        )
        transactionDao.insertTransaction(tx)

        adjustTreasury(paymentMethod, amount)
    }

    fun getRepaymentsForLoan(loanId: Long): Flow<List<LoanRepaymentEntity>> =
        loanRepaymentDao.getRepaymentsForLoan(loanId)

    fun getRepaymentsForMember(memberId: Long): Flow<List<LoanRepaymentEntity>> =
        loanRepaymentDao.getRepaymentsForMember(memberId)

    val allRepayments: Flow<List<LoanRepaymentEntity>> = loanRepaymentDao.getAllRepayments()

    suspend fun updateLoanDocumentScan(loanId: Long, scanPath: String?) = withContext(Dispatchers.IO) {
        val loan = loanDao.getLoanById(loanId) ?: return@withContext
        loanDao.updateLoan(loan.copy(documentScanUri = scanPath))
    }

    suspend fun updateLoanDetails(
        loanId: Long,
        newLoanAmount: Long,
        newReason: String?,
        newInstallment: Long,
        newDurationMonths: Int,
        newRemarks: String?,
        committeeApprovalStatus: String? = null,
        approvedByCommittee: String? = null,
        updateCommitteeApproval: Boolean = false
    ) = db.withTransaction {
        val loan = loanDao.getLoanById(loanId) ?: throw IllegalArgumentException("Loan not found")
        if (newLoanAmount <= 0L) throw IllegalArgumentException("Loan amount must be greater than 0")
        if (newInstallment <= 0L) throw IllegalArgumentException("Monthly installment must be greater than 0")
        if (newDurationMonths <= 0) throw IllegalArgumentException("Duration must be at least 1 month")

        val repayments = loanRepaymentDao.getRepaymentsForLoanSync(loanId)
        val amountChanged = newLoanAmount != loan.loanAmount
        if (amountChanged) {
            if (repayments.isNotEmpty() || loan.totalRepaid > 0L) {
                throw IllegalStateException("Loan amount cannot be changed once repayments have been recorded.")
            }
            val method = runCatching { PaymentMethod.valueOf(loan.paymentMethod) }.getOrDefault(PaymentMethod.CASH)
            val delta = newLoanAmount - loan.loanAmount
            // Increasing loan amount deducts more from treasury; decreasing refunds difference to treasury
            adjustTreasury(method, -delta)

            val disbTx = transactionDao.getByReferenceAndType(loanId, TransactionType.LOAN_DISBURSEMENT.name)
            if (disbTx != null) {
                val editedTag = "[Edited ${DateUtils.formatSlashDate(System.currentTimeMillis())}]"
                val baseRemark = newRemarks?.trim()?.ifBlank { null } ?: disbTx.remarks
                val finalRemark = if (baseRemark.isNullOrBlank()) editedTag else if (baseRemark.contains(editedTag)) baseRemark else "$baseRemark $editedTag"
                transactionDao.updateTransaction(
                    disbTx.copy(
                        amount = newLoanAmount,
                        remarks = finalRemark,
                        updatedByEmail = normalizedActorEmail() ?: disbTx.updatedByEmail,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }

        val finalApprovalStatus = if (updateCommitteeApproval) {
            committeeApprovalStatus?.trim()?.ifBlank { null }
        } else {
            committeeApprovalStatus?.trim()?.ifBlank { null } ?: loan.committeeApprovalStatus
        }
        val finalApprovers = if (updateCommitteeApproval) {
            approvedByCommittee?.trim()?.ifBlank { null }
        } else {
            approvedByCommittee?.trim()?.ifBlank { null } ?: loan.approvedByCommittee
        }

        loanDao.updateLoan(
            loan.copy(
                loanAmount = newLoanAmount,
                loanReason = newReason?.trim()?.ifBlank { null },
                monthlyInstallment = newInstallment,
                repaymentDurationMonths = newDurationMonths,
                remarks = newRemarks?.trim()?.ifBlank { null },
                status = if (loan.totalRepaid >= newLoanAmount) LoanStatus.COMPLETED.name else LoanStatus.ACTIVE.name,
                committeeApprovalStatus = finalApprovalStatus,
                approvedByCommittee = finalApprovers
            )
        )
    }

    private fun isLoanSettledOnExit(
        loan: LoanEntity,
        repayments: List<LoanRepaymentEntity>,
        memberTxs: List<TransactionEntity>
    ): Boolean {
        val repaymentIds = repayments.map { it.id }.toSet()
        return loan.isSettledOnExit ||
            loan.remarks == "Settled against contributions on member exit" ||
            loan.remarks == "Shortfall settled on member exit" ||
            memberTxs.any { it.type == TransactionType.LOAN_SETTLED.name && it.referenceId == loan.id } ||
            memberTxs.any {
                it.type == TransactionType.LOAN_REPAYMENT.name &&
                    it.referenceId in repaymentIds &&
                    it.description.contains("settlement on exit", ignoreCase = true)
            } ||
            repayments.any { it.remarks?.contains("member exit", ignoreCase = true) == true }
    }

    suspend fun deleteLoanWithRepayments(loanId: Long): String? = db.withTransaction {
        val loan = loanDao.getLoanById(loanId) ?: throw IllegalArgumentException("Loan not found")
        val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
        val repayments = loanRepaymentDao.getRepaymentsForLoanSync(loanId)
        if (isLoanSettledOnExit(loan, repayments, memberTxs)) {
            throw IllegalStateException("Cannot delete a loan settled on member exit.")
        }
        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        var newCash = treasury.cashBalance
        var newBank = treasury.bankBalance

        // Reversing loan disbursement restores cash/bank
        if (loan.paymentMethod == PaymentMethod.CASH.name) {
            newCash += loan.loanAmount
        } else {
            newBank += loan.loanAmount
        }

        // Reversing each repayment deducts from cash/bank
        for (rep in repayments) {
            if (rep.paymentMethod == PaymentMethod.CASH.name) {
                newCash -= rep.amount
            } else {
                newBank -= rep.amount
            }
        }

        if (newCash < 0L || newBank < 0L) {
            throw IllegalStateException("Cannot delete loan and its repayments: Cash or Bank balance would become negative.")
        }

        for (rep in repayments) {
            transactionDao.deleteByReferenceAndType(rep.id, TransactionType.LOAN_REPAYMENT.name)
        }
        loanRepaymentDao.deleteByLoanId(loanId)
        transactionDao.deleteByReferenceAndType(loanId, TransactionType.LOAN_DISBURSEMENT.name)
        loanDao.deleteLoan(loanId)
        treasuryDao.insertOrUpdate(treasury.copy(cashBalance = newCash, bankBalance = newBank))
        loan.documentScanUri
    }

    // ──────────────── Exit & Settlement ────────────────
    suspend fun getMemberSettlementPreview(memberId: Long): SettlementPreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")
        val unsettledTotal = contributionDao.getUnsettledTotalPaidForMember(memberId) ?: 0L
        val activeLoans = loanDao.getActiveLoansForMember(memberId).first()
        val activeLoan = activeLoans.firstOrNull()
        val outstanding = activeLoan?.outstandingBalance ?: 0L
        SettlementPreview(
            member = member,
            totalUnsettledContributionsPaid = unsettledTotal,
            outstandingLoan = outstanding,
            activeLoan = activeLoan,
            net = unsettledTotal - outstanding
        )
    }

    suspend fun settleMemberExit(
        memberId: Long,
        settlementDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod = PaymentMethod.CASH
    ) = db.withTransaction {
        val preview = getMemberSettlementPreview(memberId)
        val member = preview.member
        if (!member.isActive) {
            throw IllegalStateException("Member has already exited.")
        }
        val activeLoan = preview.activeLoan
        val net = preview.net

        val settledAgainstContrib = if (activeLoan != null && preview.outstandingLoan > 0L) {
            preview.totalUnsettledContributionsPaid.coerceAtMost(preview.outstandingLoan)
        } else 0L

        if (settledAgainstContrib > 0L && activeLoan != null) {
            transactionDao.insertTransaction(
                TransactionEntity(
                    type = TransactionType.LOAN_SETTLED.name,
                    amount = settledAgainstContrib,
                    date = settlementDate,
                    memberId = memberId,
                    paymentMethod = "Contributions",
                    description = "Loan settled against contributions on exit - ${member.fullName}",
                    referenceId = activeLoan.id,
                    createdByEmail = normalizedActorEmail()
                )
            )
        }

        if (net >= 0L) {
            // Loan settled against contributions (no cash movement)
            if (activeLoan != null) {
                loanDao.updateLoan(
                    activeLoan.copy(
                        totalRepaid = activeLoan.loanAmount,
                        status = LoanStatus.COMPLETED.name,
                        remarks = "Settled against contributions on member exit",
                        isSettledOnExit = true
                    )
                )
            }
            // Record refund if net > 0
            if (net > 0L) {
                val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
                val available = if (paymentMethod == PaymentMethod.CASH) treasury.cashBalance else treasury.bankBalance
                if (available < net) {
                    val accountName = if (paymentMethod == PaymentMethod.CASH) "Cash in hand" else "Bank"
                    throw IllegalStateException("Insufficient funds in $accountName to process exit refund: available Rs. $available, required Rs. $net")
                }
                val tx = TransactionEntity(
                    type = TransactionType.MEMBER_REFUND.name,
                    amount = net,
                    date = settlementDate,
                    memberId = memberId,
                    paymentMethod = paymentMethod.name,
                    description = "Member exit refund - ${member.fullName}",
                    createdByEmail = normalizedActorEmail()
                )
                transactionDao.insertTransaction(tx)
                adjustTreasury(paymentMethod, -net)
            }
        } else {
            // Net < 0: member pays shortfall now, recorded as loan repayment
            val shortfall = -net
            if (activeLoan != null) {
                loanDao.updateLoan(
                    activeLoan.copy(
                        totalRepaid = activeLoan.loanAmount,
                        status = LoanStatus.COMPLETED.name,
                        remarks = "Shortfall settled on member exit",
                        isSettledOnExit = true
                    )
                )
                val repayment = LoanRepaymentEntity(
                    loanId = activeLoan.id,
                    memberId = memberId,
                    amount = shortfall,
                    repaymentDate = settlementDate,
                    paymentMethod = paymentMethod.name,
                    remarks = "Shortfall payment on member exit",
                    forYearMonth = DateUtils.toYearMonth(settlementDate)
                )
                val repaymentId = loanRepaymentDao.insertRepayment(repayment)
                val tx = TransactionEntity(
                    type = TransactionType.LOAN_REPAYMENT.name,
                    amount = shortfall,
                    date = settlementDate,
                    memberId = memberId,
                    paymentMethod = paymentMethod.name,
                    description = "Loan settlement on exit - ${member.fullName}",
                    referenceId = repaymentId,
                    createdByEmail = normalizedActorEmail()
                )
                transactionDao.insertTransaction(tx)
                adjustTreasury(paymentMethod, shortfall)
            }
        }

        // Post-settlement: set member inactive with exit date, mark settled contributions, delete future unpaid rows
        memberDao.updateMember(member.copy(isActive = false, exitDate = settlementDate))
        contributionDao.markMemberContributionsSettled(memberId)
        val exitYm = DateUtils.toYearMonth(settlementDate)
        contributionDao.deleteUnpaidContributionsFromMonth(memberId, exitYm)
    }

    suspend fun getRejoinBackPaymentMonths(
        memberId: Long,
        rejoinDateMillis: Long = System.currentTimeMillis()
    ): List<Pair<String, Long>> = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId) ?: return@withContext emptyList()
        val exitYm = DateUtils.toYearMonth(member.exitDate ?: member.joiningDate)
        val currentYm = DateUtils.toYearMonth(rejoinDateMillis)
        val lastMissedYm = DateUtils.getPreviousMonth(currentYm)
        if (exitYm > lastMissedYm) return@withContext emptyList()

        val allMonths = DateUtils.getMonthsBetween(exitYm, lastMissedYm)
        val existingByMonth = contributionDao.getContributionsForMember(memberId).first().associateBy { it.yearMonth }

        val result = mutableListOf<Pair<String, Long>>()
        for (ym in allMonths) {
            val existing = existingByMonth[ym]
            if (existing != null && (existing.amountPaid > 0L || existing.status == PaymentStatus.PAID.name)) {
                continue
            }
            result.add(ym to getRateForMonth(ym))
        }
        result
    }

    suspend fun reactivateMember(
        memberId: Long,
        rejoinDate: Long = System.currentTimeMillis()
    ) = reactivateMemberWithBackPayment(
        memberId = memberId,
        missedMonthAmounts = emptyMap(),
        paymentDate = rejoinDate,
        paymentMethod = PaymentMethod.CASH
    )

    suspend fun reactivateMemberWithBackPayment(
        memberId: Long,
        missedMonthAmounts: Map<String, Long>,
        paymentDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod = PaymentMethod.CASH
    ) = db.withTransaction {
        for ((_, amt) in missedMonthAmounts) {
            if (amt < 0L) {
                throw IllegalArgumentException("Rejoin month amount cannot be negative.")
            }
        }
        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")
        if (member.isActive) {
            throw IllegalStateException("Member is already active.")
        }

        val sortedMonths = missedMonthAmounts.keys.sorted()
        val insertedContributionIds = mutableListOf<Long>()
        val recordedMonths = mutableListOf<String>()
        var totalBackPayment = 0L

        for (month in sortedMonths) {
            val amount = missedMonthAmounts[month] ?: continue
            val existing = contributionDao.getContribution(memberId, month)
            if (existing != null && (existing.amountPaid > 0L || existing.status == PaymentStatus.PAID.name)) {
                continue
            }
            if (existing != null) {
                contributionDao.deleteContribution(existing.id)
            }
            val contrib = ContributionEntity(
                memberId = memberId,
                yearMonth = month,
                amountDue = amount,
                amountPaid = amount,
                paymentDate = paymentDate,
                paymentMethod = paymentMethod.name,
                status = PaymentStatus.PAID.name,
                remarks = REJOIN_BACK_PAYMENT_REMARK,
                isSettled = false
            )
            val contribId = contributionDao.insertContribution(contrib)
            insertedContributionIds.add(contribId)
            recordedMonths.add(month)
            totalBackPayment += amount
        }

        if (totalBackPayment > 0L && recordedMonths.isNotEmpty()) {
            val firstMonth = DateUtils.formatYearMonth(recordedMonths.first())
            val lastMonth = DateUtils.formatYearMonth(recordedMonths.last())
            val spanLabel = if (recordedMonths.size == 1) firstMonth else "$firstMonth to $lastMonth"
            val tx = TransactionEntity(
                type = TransactionType.CONTRIBUTION.name,
                amount = totalBackPayment,
                date = paymentDate,
                memberId = memberId,
                paymentMethod = paymentMethod.name,
                description = "$REJOIN_CONTRIBUTION_PREFIX for ${recordedMonths.size} month(s) ($spanLabel) - ${member.fullName}",
                remarks = REJOIN_BACK_PAYMENT_REMARK,
                referenceId = insertedContributionIds.firstOrNull(),
                linkedContributionIds = insertedContributionIds.joinToString(","),
                createdByEmail = normalizedActorEmail()
            )
            transactionDao.insertTransaction(tx)
            adjustTreasury(paymentMethod, totalBackPayment)
        }

        val resumeMonth = DateUtils.getNextMonth(DateUtils.toYearMonth(paymentDate))
        memberDao.updateMember(
            member.copy(
                isActive = true,
                exitDate = null,
                dueFromMonth = resumeMonth
            )
        )
        ensureMonthlyContributionsExist(resumeMonth)
    }

    // ──────────────── Member Statement ────────────────
    suspend fun getMemberStatement(memberId: Long): MemberStatementData = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId) ?: throw IllegalArgumentException("Member not found")
        val txs = transactionDao.getTransactionsForMember(memberId).first()
            .sortedWith(compareBy({ it.date }, { it.id }))

        var runningContrib = 0L
        var runningLoanTaken = 0L
        var runningLoanRepaid = 0L

        val items = txs.map { tx ->
            when (tx.type) {
                TransactionType.CONTRIBUTION.name -> runningContrib += tx.amount
                TransactionType.LOAN_DISBURSEMENT.name -> runningLoanTaken += tx.amount
                TransactionType.LOAN_REPAYMENT.name -> runningLoanRepaid += tx.amount
                TransactionType.LOAN_SETTLED.name -> {
                    runningLoanRepaid += tx.amount
                    runningContrib = (runningContrib - tx.amount).coerceAtLeast(0L)
                }
                TransactionType.MEMBER_REFUND.name -> {
                    runningContrib = (runningContrib - tx.amount).coerceAtLeast(0L)
                }
                TransactionType.CASH_WITHDRAWAL.name,
                TransactionType.BANK_WITHDRAWAL.name -> {
                    if (tx.description.contains("Contribution adjustment (debit)")) {
                        runningContrib = (runningContrib - tx.amount).coerceAtLeast(0L)
                    }
                }
                else -> {}
            }
            val outstanding = (runningLoanTaken - runningLoanRepaid).coerceAtLeast(0L)
            val isCredit = tx.type == TransactionType.CONTRIBUTION.name ||
                tx.type == TransactionType.LOAN_REPAYMENT.name ||
                tx.type == TransactionType.LOAN_SETTLED.name

            MemberStatementItem(
                date = tx.date,
                type = tx.type,
                description = tx.description,
                amount = tx.amount,
                isCredit = isCredit,
                paymentMethod = tx.paymentMethod,
                runningContribution = runningContrib,
                runningLoanTaken = runningLoanTaken,
                runningLoanRepaid = runningLoanRepaid,
                runningOutstandingLoan = outstanding
            )
        }

        MemberStatementData(
            member = member,
            items = items,
            totalContributionsPaid = runningContrib,
            totalLoanTaken = runningLoanTaken,
            totalLoanRepaid = runningLoanRepaid,
            currentOutstandingLoan = (runningLoanTaken - runningLoanRepaid).coerceAtLeast(0L)
        )
    }

    // ──────────────── Transactions ────────────────
    val allTransactions: Flow<List<TransactionEntity>> = transactionDao.getAllTransactions()
    fun getRecentTransactions(limit: Int = 10): Flow<List<TransactionEntity>> =
        transactionDao.getRecentTransactions(limit)
    fun getTransactionsForMember(memberId: Long): Flow<List<TransactionEntity>> =
        transactionDao.getTransactionsForMember(memberId)

    suspend fun recordTreasuryAdjustment(
        type: TransactionType,
        amount: Long,
        paymentMethod: PaymentMethod,
        date: Long = System.currentTimeMillis(),
        description: String,
        remarks: String?
    ) = db.withTransaction {
        if (amount <= 0L) {
            throw IllegalArgumentException("Transaction amount must be greater than 0")
        }

        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        when (type) {
            TransactionType.CASH_DEPOSIT -> {
                treasuryDao.insertOrUpdate(treasury.copy(cashBalance = treasury.cashBalance + amount))
            }
            TransactionType.BANK_DEPOSIT -> {
                treasuryDao.insertOrUpdate(treasury.copy(bankBalance = treasury.bankBalance + amount))
            }
            TransactionType.CASH_WITHDRAWAL -> {
                if (treasury.cashBalance < amount) {
                    throw IllegalStateException("Insufficient Cash balance: available Rs. ${treasury.cashBalance}, required Rs. $amount")
                }
                treasuryDao.insertOrUpdate(treasury.copy(cashBalance = treasury.cashBalance - amount))
            }
            TransactionType.BANK_WITHDRAWAL -> {
                if (treasury.bankBalance < amount) {
                    throw IllegalStateException("Insufficient Bank balance: available Rs. ${treasury.bankBalance}, required Rs. $amount")
                }
                treasuryDao.insertOrUpdate(treasury.copy(bankBalance = treasury.bankBalance - amount))
            }
            TransactionType.TRANSFER_CASH_TO_BANK -> {
                if (treasury.cashBalance < amount) {
                    throw IllegalStateException("Insufficient Cash balance for transfer: available Rs. ${treasury.cashBalance}, required Rs. $amount")
                }
                treasuryDao.insertOrUpdate(
                    treasury.copy(
                        cashBalance = treasury.cashBalance - amount,
                        bankBalance = treasury.bankBalance + amount
                    )
                )
            }
            TransactionType.TRANSFER_BANK_TO_CASH -> {
                if (treasury.bankBalance < amount) {
                    throw IllegalStateException("Insufficient Bank balance for transfer: available Rs. ${treasury.bankBalance}, required Rs. $amount")
                }
                treasuryDao.insertOrUpdate(
                    treasury.copy(
                        bankBalance = treasury.bankBalance - amount,
                        cashBalance = treasury.cashBalance + amount
                    )
                )
            }
            TransactionType.OTHER_INCOME -> {
                adjustTreasury(paymentMethod, amount)
            }
            else -> {}
        }

        val tx = TransactionEntity(
            type = type.name,
            amount = amount,
            date = date,
            paymentMethod = paymentMethod.name,
            description = description,
            remarks = remarks,
            createdByEmail = normalizedActorEmail()
        )
        transactionDao.insertTransaction(tx)
    }

    suspend fun deleteTransaction(txId: Long) = db.withTransaction {
        val tx = transactionDao.getTransactionById(txId) ?: return@withTransaction
        val amount = tx.amount
        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()

        // Block deleting settlement entries from the ledger
        if (tx.type == TransactionType.MEMBER_REFUND.name ||
            tx.type == TransactionType.LOAN_SETTLED.name ||
            tx.description.contains("settlement on exit") ||
            tx.description.contains("Member exit refund") ||
            tx.description.contains("Loan settled against contributions")
        ) {
            throw IllegalStateException("Cannot delete settlement entries from the ledger.")
        }

        // Pre-validate contribution & adjustment deletion integrity before treasury/mutation checks
        if (tx.type == TransactionType.CONTRIBUTION.name) {
            val linkedIds = tx.linkedContributionIds
                ?.split(",")
                ?.mapNotNull { it.trim().toLongOrNull() }
                ?.takeIf { it.isNotEmpty() }
            val targetContribIds = linkedIds ?: listOfNotNull(tx.referenceId)
            val cachedMemberTxs = mutableMapOf<Long, List<TransactionEntity>>()
            for (contribId in targetContribIds) {
                val contrib = contributionDao.getContributionById(contribId)
                if (contrib?.isSettled == true) {
                    val msg = if (linkedIds != null) {
                        "Cannot delete lump contribution: already settled on member exit."
                    } else {
                        "Cannot delete contribution: already settled on member exit."
                    }
                    throw IllegalStateException(msg)
                }
                val refTxs = transactionDao.getTransactionsByReferenceId(contribId)
                val targetMemberId = tx.memberId ?: contrib?.memberId
                val memberTxs = if (targetMemberId != null) {
                    cachedMemberTxs.getOrPut(targetMemberId) {
                        transactionDao.getTransactionsForMember(targetMemberId).first()
                    }
                } else {
                    emptyList()
                }
                val ymLabel = contrib?.let { DateUtils.formatYearMonth(it.yearMonth) }
                val hasAdjustment = (refTxs + memberTxs).any { other ->
                    other.id != tx.id &&
                        (other.type == TransactionType.CASH_WITHDRAWAL.name || other.type == TransactionType.BANK_WITHDRAWAL.name) &&
                        other.description.contains("Contribution adjustment (debit)") &&
                        (other.referenceId == contribId ||
                            (contrib != null && other.memberId == contrib.memberId && ymLabel != null &&
                                other.description.contains("Contribution adjustment (debit) for $ymLabel")))
                }
                if (hasAdjustment) {
                    throw IllegalStateException("This month has correction entries. Delete those first, or use Clear month payment.")
                }
            }
        } else if ((tx.type == TransactionType.CASH_WITHDRAWAL.name || tx.type == TransactionType.BANK_WITHDRAWAL.name) &&
            tx.description.contains("Contribution adjustment (debit)")
        ) {
            val contrib = tx.referenceId?.let { contributionDao.getContributionById(it) }
            if (contrib != null) {
                if (contrib.isSettled) {
                    throw IllegalStateException("Cannot delete adjustment: contribution already settled on member exit.")
                }
                val restoredPaid = contrib.amountPaid + amount
                val memberTxs = transactionDao.getTransactionsForMember(contrib.memberId).first()
                val refTxs = transactionDao.getTransactionsByReferenceId(contrib.id)
                val allRelatedTxs = (memberTxs + refTxs).distinctBy { it.id }

                val backingContributionTotal = allRelatedTxs
                    .filter { it.type == TransactionType.CONTRIBUTION.name }
                    .sumOf { cTx ->
                        val linked = cTx.linkedContributionIds
                            ?.split(",")
                            ?.mapNotNull { s -> s.trim().toLongOrNull() }
                            ?.takeIf { list -> list.isNotEmpty() }
                        when {
                            linked != null && contrib.id in linked ->
                                if (linked.size == 1) cTx.amount else contrib.amountDue
                            linked == null && cTx.referenceId == contrib.id ->
                                cTx.amount
                            else -> 0L
                        }
                    }

                val ymLabel = DateUtils.formatYearMonth(contrib.yearMonth)
                val remainingAdjustmentTotal = allRelatedTxs
                    .filter { other ->
                        other.id != tx.id &&
                            (other.type == TransactionType.CASH_WITHDRAWAL.name || other.type == TransactionType.BANK_WITHDRAWAL.name) &&
                            other.description.contains("Contribution adjustment (debit)") &&
                            (other.referenceId == contrib.id ||
                                (other.memberId == contrib.memberId && other.description.contains("Contribution adjustment (debit) for $ymLabel")))
                    }
                    .sumOf { it.amount }

                val maxAllowedPaid = backingContributionTotal - remainingAdjustmentTotal
                if (restoredPaid > maxAllowedPaid) {
                    throw IllegalStateException(
                        "Cannot delete adjustment: restored month total (${CurrencyFormatter.formatPkr(restoredPaid)}) would exceed recorded contribution entries (${CurrencyFormatter.formatPkr(maxAllowedPaid.coerceAtLeast(0L))})."
                    )
                }
            }
        } else if (tx.type == TransactionType.LOAN_REPAYMENT.name) {
            val repayment = tx.referenceId?.let { loanRepaymentDao.getRepaymentById(it) }
            val loan = repayment?.let { loanDao.getLoanById(it.loanId) }
            if (loan != null) {
                val loanReps = loanRepaymentDao.getRepaymentsForLoanSync(loan.id)
                val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
                if (isLoanSettledOnExit(loan, loanReps, memberTxs)) {
                    throw IllegalStateException("Cannot delete repayment: loan was settled on member exit.")
                }
            }
        } else if (tx.type == TransactionType.LOAN_DISBURSEMENT.name) {
            val loan = tx.referenceId?.let { loanDao.getLoanById(it) }
            if (loan != null) {
                val loanReps = loanRepaymentDao.getRepaymentsForLoanSync(loan.id)
                val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
                if (isLoanSettledOnExit(loan, loanReps, memberTxs)) {
                    throw IllegalStateException("Cannot delete loan disbursement: loan was settled on member exit.")
                }
            }
        }

        // 1. Block deletion if reversing would make a balance negative
        when (tx.type) {
            TransactionType.CONTRIBUTION.name,
            TransactionType.LOAN_REPAYMENT.name,
            TransactionType.CASH_DEPOSIT.name,
            TransactionType.BANK_DEPOSIT.name,
            TransactionType.OTHER_INCOME.name -> {
                if (tx.paymentMethod == PaymentMethod.CASH.name && treasury.cashBalance < amount) {
                    throw IllegalStateException("Cannot delete transaction: would result in negative Cash balance (available: ${treasury.cashBalance}, requires: $amount)")
                }
                if (tx.paymentMethod != PaymentMethod.CASH.name && treasury.bankBalance < amount) {
                    throw IllegalStateException("Cannot delete transaction: would result in negative Bank balance (available: ${treasury.bankBalance}, requires: $amount)")
                }
            }
            TransactionType.TRANSFER_CASH_TO_BANK.name -> {
                if (treasury.bankBalance < amount) {
                    throw IllegalStateException("Cannot delete transfer: would result in negative Bank balance")
                }
            }
            TransactionType.TRANSFER_BANK_TO_CASH.name -> {
                if (treasury.cashBalance < amount) {
                    throw IllegalStateException("Cannot delete transfer: would result in negative Cash balance")
                }
            }
        }

        // 2. Reverse linked records
        when (tx.type) {
            TransactionType.CONTRIBUTION.name -> {
                val linkedIds = tx.linkedContributionIds
                    ?.split(",")
                    ?.mapNotNull { it.trim().toLongOrNull() }
                    ?.takeIf { it.isNotEmpty() }

                if (linkedIds != null) {
                    val linkedContribs = linkedIds.mapNotNull { contributionDao.getContributionById(it) }
                    if (linkedContribs.any { it.isSettled }) {
                        throw IllegalStateException("Cannot delete lump contribution: already settled on member exit.")
                    }
                    val isRejoinLump = tx.description.startsWith(REJOIN_CONTRIBUTION_PREFIX) ||
                        tx.remarks?.startsWith(REJOIN_BACK_PAYMENT_REMARK) == true ||
                        linkedContribs.any { it.remarks?.startsWith(REJOIN_BACK_PAYMENT_REMARK) == true }
                    for (contrib in linkedContribs) {
                        if (isRejoinLump) {
                            contributionDao.deleteContribution(contrib.id)
                        } else {
                            contributionDao.updateContribution(
                                contrib.copy(
                                    amountPaid = 0L,
                                    status = PaymentStatus.UNPAID.name,
                                    paymentDate = null
                                )
                            )
                        }
                    }
                } else {
                    tx.referenceId?.let { contribId ->
                        val contrib = contributionDao.getContributionById(contribId)
                        if (contrib != null) {
                            if (contrib.isSettled) {
                                throw IllegalStateException("Cannot delete contribution: already settled on member exit.")
                            }
                            val newPaid = (contrib.amountPaid - amount).coerceAtLeast(0)
                            val newStatus = when {
                                newPaid >= contrib.amountDue -> PaymentStatus.PAID.name
                                newPaid > 0 -> PaymentStatus.PARTIAL.name
                                else -> PaymentStatus.UNPAID.name
                            }
                            contributionDao.updateContribution(
                                contrib.copy(
                                    amountPaid = newPaid,
                                    status = newStatus,
                                    paymentDate = if (newPaid > 0) contrib.paymentDate else null
                                )
                            )
                        }
                    }
                }
            }
            TransactionType.CASH_WITHDRAWAL.name,
            TransactionType.BANK_WITHDRAWAL.name -> {
                // Rule A.5: When a "Contribution adjustment (debit)" transaction is deleted, restore the contribution's amountPaid and status
                tx.referenceId?.let { contribId ->
                    if (tx.description.contains("Contribution adjustment (debit)")) {
                        val contrib = contributionDao.getContributionById(contribId)
                        if (contrib != null) {
                            val restoredPaid = contrib.amountPaid + amount
                            val status = when {
                                restoredPaid >= contrib.amountDue -> PaymentStatus.PAID.name
                                restoredPaid > 0 -> PaymentStatus.PARTIAL.name
                                else -> PaymentStatus.UNPAID.name
                            }
                            contributionDao.updateContribution(
                                contrib.copy(
                                    amountPaid = restoredPaid,
                                    status = status,
                                    paymentDate = contrib.paymentDate ?: tx.date
                                )
                            )
                        }
                    }
                }
            }
            TransactionType.LOAN_REPAYMENT.name -> {
                tx.referenceId?.let { repaymentId ->
                    val repayment = loanRepaymentDao.getRepaymentById(repaymentId)
                    if (repayment != null) {
                        val loan = loanDao.getLoanById(repayment.loanId)
                        if (loan != null) {
                            val newTotalRepaid = (loan.totalRepaid - amount).coerceAtLeast(0)
                            loanDao.updateLoan(
                                loan.copy(
                                    totalRepaid = newTotalRepaid,
                                    status = LoanStatus.ACTIVE.name // Reopen loan
                                )
                            )
                        }
                        loanRepaymentDao.deleteRepayment(repayment.id)
                    }
                }
            }
            TransactionType.LOAN_DISBURSEMENT.name -> {
                tx.referenceId?.let { loanId ->
                    val loan = loanDao.getLoanById(loanId)
                    if (loan != null) {
                        if (loan.totalRepaid > 0) {
                            throw IllegalStateException("Cannot delete loan disbursement: repayments have already been recorded")
                        }
                        loanDao.deleteLoan(loanId)
                    }
                }
            }
        }

        // 3. Reverse the treasury impact
        when (tx.type) {
            TransactionType.CONTRIBUTION.name,
            TransactionType.LOAN_REPAYMENT.name,
            TransactionType.OTHER_INCOME.name -> {
                if (tx.paymentMethod == PaymentMethod.CASH.name) {
                    treasuryDao.insertOrUpdate(treasury.copy(cashBalance = treasury.cashBalance - amount))
                } else {
                    treasuryDao.insertOrUpdate(treasury.copy(bankBalance = treasury.bankBalance - amount))
                }
            }
            TransactionType.LOAN_DISBURSEMENT.name -> {
                if (tx.paymentMethod == PaymentMethod.CASH.name) {
                    treasuryDao.insertOrUpdate(treasury.copy(cashBalance = treasury.cashBalance + amount))
                } else {
                    treasuryDao.insertOrUpdate(treasury.copy(bankBalance = treasury.bankBalance + amount))
                }
            }
            TransactionType.CASH_DEPOSIT.name -> {
                treasuryDao.insertOrUpdate(treasury.copy(cashBalance = treasury.cashBalance - amount))
            }
            TransactionType.BANK_DEPOSIT.name -> {
                treasuryDao.insertOrUpdate(treasury.copy(bankBalance = treasury.bankBalance - amount))
            }
            TransactionType.CASH_WITHDRAWAL.name -> {
                treasuryDao.insertOrUpdate(treasury.copy(cashBalance = treasury.cashBalance + amount))
            }
            TransactionType.BANK_WITHDRAWAL.name -> {
                treasuryDao.insertOrUpdate(treasury.copy(bankBalance = treasury.bankBalance + amount))
            }
            TransactionType.TRANSFER_CASH_TO_BANK.name -> {
                treasuryDao.insertOrUpdate(
                    treasury.copy(
                        cashBalance = treasury.cashBalance + amount,
                        bankBalance = treasury.bankBalance - amount
                    )
                )
            }
            TransactionType.TRANSFER_BANK_TO_CASH.name -> {
                treasuryDao.insertOrUpdate(
                    treasury.copy(
                        bankBalance = treasury.bankBalance + amount,
                        cashBalance = treasury.cashBalance - amount
                    )
                )
            }
        }

        // 4. Delete the ledger transaction record
        transactionDao.deleteTransaction(txId)
    }

    private data class PlannedTxEdit(
        val changes: List<String>,
        val newCash: Long,
        val newBank: Long,
        val updatedTxType: String,
        val finalRemarks: String
    )

    private fun formatDeltaLine(accountLabel: String, delta: Long): String {
        val sign = if (delta >= 0L) "+" else "−"
        return "$accountLabel $sign${CurrencyFormatter.formatPkr(kotlin.math.abs(delta))}"
    }

    private fun appendEditedDateRemark(remarks: String?): String {
        val tag = "[Edited ${DateUtils.formatSlashDate(System.currentTimeMillis())}]"
        val clean = remarks?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            clean == null -> tag
            clean.contains(tag) -> clean
            else -> "$clean $tag"
        }
    }

    private suspend fun buildTransactionEditPlan(
        tx: TransactionEntity,
        newAmount: Long,
        newDate: Long,
        newMethod: PaymentMethod,
        newRemarks: String?
    ): PlannedTxEdit {
        if (newAmount <= 0L) {
            throw IllegalArgumentException("Amount must be greater than 0.")
        }
        if (tx.type == TransactionType.MEMBER_REFUND.name ||
            tx.type == TransactionType.LOAN_SETTLED.name ||
            tx.description.contains("settlement on exit") ||
            tx.description.contains("Member exit refund") ||
            tx.description.contains("Loan settled against contributions")
        ) {
            throw IllegalStateException("Already settled on exit and cannot be edited.")
        }

        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        var cash = treasury.cashBalance
        var bank = treasury.bankBalance

        fun applyDeltaToAccounts(methodName: String, delta: Long) {
            if (methodName == PaymentMethod.CASH.name) cash += delta else bank += delta
        }

        val memberName = tx.memberId?.let { memberDao.getMemberById(it)?.fullName }
        val changes = mutableListOf<String>()
        var updatedType = tx.type

        when (tx.type) {
            TransactionType.CONTRIBUTION.name -> {
                val linkedIds = tx.linkedContributionIds
                    ?.split(",")
                    ?.mapNotNull { it.trim().toLongOrNull() }
                    ?.takeIf { it.isNotEmpty() }

                if (linkedIds != null) {
                    val linked = linkedIds.mapNotNull { contributionDao.getContributionById(it) }
                    if (linked.any { it.isSettled }) {
                        throw IllegalStateException("Cannot edit lump contribution: already settled on member exit.")
                    }
                    if (newAmount != tx.amount) {
                        throw IllegalArgumentException("Cannot change the total amount of a multi-month lump contribution. Delete and re-record it instead.")
                    }
                    applyDeltaToAccounts(tx.paymentMethod, -tx.amount)
                    applyDeltaToAccounts(newMethod.name, newAmount)
                    changes.add("${linked.size} lump contribution months updated (${newMethod.displayName}, ${DateUtils.formatDate(newDate)})")
                } else {
                    val contrib = tx.referenceId?.let { contributionDao.getContributionById(it) }
                    if (contrib?.isSettled == true) {
                        throw IllegalStateException("Cannot edit contribution: already settled on member exit.")
                    }
                    applyDeltaToAccounts(tx.paymentMethod, -tx.amount)
                    applyDeltaToAccounts(newMethod.name, newAmount)
                    if (contrib != null) {
                        val diff = newAmount - tx.amount
                        val newContribPaid = contrib.amountPaid + diff
                        if (newContribPaid < 0L) {
                            throw IllegalArgumentException(
                                "Cannot edit contribution: resulting paid total for ${DateUtils.formatYearMonth(contrib.yearMonth)} would be negative (${CurrencyFormatter.formatPkr(newContribPaid)})."
                            )
                        }
                        val namePrefix = if (memberName != null) "${memberName}'s " else ""
                        changes.add("${namePrefix}${DateUtils.formatYearMonth(contrib.yearMonth)} contribution becomes ${CurrencyFormatter.formatPkr(newContribPaid)}")
                    }
                }
            }
            TransactionType.LOAN_REPAYMENT.name -> {
                val repayment = tx.referenceId?.let { loanRepaymentDao.getRepaymentById(it) }
                    ?: throw IllegalStateException("Linked repayment record not found.")
                val loan = loanDao.getLoanById(repayment.loanId) ?: throw IllegalStateException("Linked loan not found.")
                val loanReps = loanRepaymentDao.getRepaymentsForLoanSync(loan.id)
                val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
                if (isLoanSettledOnExit(loan, loanReps, memberTxs)) {
                    throw IllegalStateException("Cannot edit repayment: loan was settled on member exit.")
                }

                val repaidWithoutThis = (loan.totalRepaid - tx.amount).coerceAtLeast(0L)
                val maxAllowed = (loan.loanAmount - repaidWithoutThis).coerceAtLeast(0L)
                if (newAmount > maxAllowed) {
                    throw IllegalArgumentException("Repayment amount (${CurrencyFormatter.formatPkr(newAmount)}) would exceed loan balance of ${CurrencyFormatter.formatPkr(maxAllowed)}.")
                }

                applyDeltaToAccounts(tx.paymentMethod, -tx.amount)
                applyDeltaToAccounts(newMethod.name, newAmount)

                val newBalance = (loan.loanAmount - (repaidWithoutThis + newAmount)).coerceAtLeast(0L)
                val namePrefix = if (memberName != null) "${memberName}'s " else ""
                changes.add("${namePrefix}loan balance becomes ${CurrencyFormatter.formatPkr(newBalance)}")
            }
            TransactionType.LOAN_DISBURSEMENT.name -> {
                val loan = tx.referenceId?.let { loanDao.getLoanById(it) }
                if (loan != null) {
                    val loanReps = loanRepaymentDao.getRepaymentsForLoanSync(loan.id)
                    val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
                    if (isLoanSettledOnExit(loan, loanReps, memberTxs)) {
                        throw IllegalStateException("Cannot edit loan: settled on member exit.")
                    }
                    if (loan.totalRepaid > 0L && newAmount != tx.amount) {
                        throw IllegalStateException("Cannot change loan amount after repayments have been recorded.")
                    }
                    val namePrefix = if (memberName != null) "${memberName}'s " else ""
                    changes.add("${namePrefix}loan amount becomes ${CurrencyFormatter.formatPkr(newAmount)}")
                }
                applyDeltaToAccounts(tx.paymentMethod, tx.amount)
                applyDeltaToAccounts(newMethod.name, -newAmount)
            }
            TransactionType.CASH_DEPOSIT.name,
            TransactionType.BANK_DEPOSIT.name,
            TransactionType.OTHER_INCOME.name -> {
                if (tx.type == TransactionType.CASH_DEPOSIT.name) cash -= tx.amount
                else if (tx.type == TransactionType.BANK_DEPOSIT.name) bank -= tx.amount
                else applyDeltaToAccounts(tx.paymentMethod, -tx.amount)

                if (tx.type != TransactionType.OTHER_INCOME.name) {
                    updatedType = if (newMethod == PaymentMethod.CASH) TransactionType.CASH_DEPOSIT.name else TransactionType.BANK_DEPOSIT.name
                }
                applyDeltaToAccounts(newMethod.name, newAmount)
            }
            TransactionType.CASH_WITHDRAWAL.name,
            TransactionType.BANK_WITHDRAWAL.name -> {
                if (tx.description.contains("Contribution adjustment (debit)")) {
                    val contrib = tx.referenceId?.let { contributionDao.getContributionById(it) }
                    if (contrib?.isSettled == true) {
                        throw IllegalStateException("Cannot edit adjustment: contribution already settled on member exit.")
                    }
                    if (contrib != null) {
                        val restored = contrib.amountPaid + tx.amount
                        if (newAmount > restored) {
                            throw IllegalArgumentException("Debit adjustment cannot exceed original paid contribution of ${CurrencyFormatter.formatPkr(restored)}.")
                        }
                        val finalPaid = restored - newAmount
                        val memberTxs = transactionDao.getTransactionsForMember(contrib.memberId).first()
                        val refTxs = transactionDao.getTransactionsByReferenceId(contrib.id)
                        val allRelatedTxs = (memberTxs + refTxs).distinctBy { it.id }
                        val backingContributionTotal = allRelatedTxs
                            .filter { it.type == TransactionType.CONTRIBUTION.name }
                            .sumOf { cTx ->
                                val linked = cTx.linkedContributionIds
                                    ?.split(",")
                                    ?.mapNotNull { s -> s.trim().toLongOrNull() }
                                    ?.takeIf { list -> list.isNotEmpty() }
                                when {
                                    linked != null && contrib.id in linked ->
                                        if (linked.size == 1) cTx.amount else contrib.amountDue
                                    linked == null && cTx.referenceId == contrib.id ->
                                        cTx.amount
                                    else -> 0L
                                }
                            }
                        val ymLabel = DateUtils.formatYearMonth(contrib.yearMonth)
                        val remainingAdjustmentTotal = allRelatedTxs
                            .filter { other ->
                                other.id != tx.id &&
                                    (other.type == TransactionType.CASH_WITHDRAWAL.name || other.type == TransactionType.BANK_WITHDRAWAL.name) &&
                                    other.description.contains("Contribution adjustment (debit)") &&
                                    (other.referenceId == contrib.id ||
                                        (other.memberId == contrib.memberId && other.description.contains("Contribution adjustment (debit) for $ymLabel")))
                            }
                            .sumOf { it.amount }
                        val maxAllowedPaid = backingContributionTotal - remainingAdjustmentTotal
                        if (finalPaid > maxAllowedPaid) {
                            throw IllegalStateException(
                                "Cannot edit adjustment: resulting month total (${CurrencyFormatter.formatPkr(finalPaid)}) would exceed recorded contribution entries (${CurrencyFormatter.formatPkr(maxAllowedPaid.coerceAtLeast(0L))})."
                            )
                        }
                        val namePrefix = if (memberName != null) "${memberName}'s " else ""
                        changes.add("${namePrefix}${DateUtils.formatYearMonth(contrib.yearMonth)} contribution becomes ${CurrencyFormatter.formatPkr(finalPaid)}")
                    }
                }

                if (tx.type == TransactionType.CASH_WITHDRAWAL.name) cash += tx.amount else bank += tx.amount
                updatedType = if (newMethod == PaymentMethod.CASH) TransactionType.CASH_WITHDRAWAL.name else TransactionType.BANK_WITHDRAWAL.name
                applyDeltaToAccounts(newMethod.name, -newAmount)
            }
            TransactionType.TRANSFER_CASH_TO_BANK.name -> {
                cash += tx.amount
                bank -= tx.amount
                cash -= newAmount
                bank += newAmount
            }
            TransactionType.TRANSFER_BANK_TO_CASH.name -> {
                bank += tx.amount
                cash -= tx.amount
                bank -= newAmount
                cash += newAmount
            }
        }

        if (cash < 0L) {
            throw IllegalStateException("Cannot save edit: Cash balance would become negative (${CurrencyFormatter.formatPkr(cash)}).")
        }
        if (bank < 0L) {
            throw IllegalStateException("Cannot save edit: Bank balance would become negative (${CurrencyFormatter.formatPkr(bank)}).")
        }

        val cashDelta = cash - treasury.cashBalance
        val bankDelta = bank - treasury.bankBalance
        val summaryParts = mutableListOf<String>()
        if (cashDelta != 0L) summaryParts.add(formatDeltaLine("Cash", cashDelta))
        if (bankDelta != 0L) summaryParts.add(formatDeltaLine("Bank", bankDelta))
        summaryParts.addAll(changes)
        if (summaryParts.isEmpty()) {
            summaryParts.add("Date/method/remarks updated (${newMethod.displayName}, ${DateUtils.formatDate(newDate)})")
        }

        return PlannedTxEdit(
            changes = summaryParts,
            newCash = cash,
            newBank = bank,
            updatedTxType = updatedType,
            finalRemarks = appendEditedDateRemark(newRemarks)
        )
    }

    suspend fun previewEditTransaction(
        txId: Long,
        newAmount: Long,
        newDate: Long,
        newMethod: PaymentMethod,
        newRemarks: String?
    ): String = withContext(Dispatchers.IO) {
        val tx = transactionDao.getTransactionById(txId) ?: throw IllegalArgumentException("Transaction not found.")
        val plan = buildTransactionEditPlan(tx, newAmount, newDate, newMethod, newRemarks)
        plan.changes.joinToString("; ")
    }

    suspend fun editTransaction(
        txId: Long,
        newAmount: Long,
        newDate: Long,
        newMethod: PaymentMethod,
        newRemarks: String?
    ) = db.withTransaction {
        val tx = transactionDao.getTransactionById(txId) ?: throw IllegalArgumentException("Transaction not found.")
        val plan = buildTransactionEditPlan(tx, newAmount, newDate, newMethod, newRemarks)

        // Apply linked record changes atomically
        when (tx.type) {
            TransactionType.CONTRIBUTION.name -> {
                val linkedIds = tx.linkedContributionIds
                    ?.split(",")
                    ?.mapNotNull { it.trim().toLongOrNull() }
                    ?.takeIf { it.isNotEmpty() }
                if (linkedIds != null) {
                    for (id in linkedIds) {
                        val c = contributionDao.getContributionById(id) ?: continue
                        val preservedRemarks = if (c.remarks?.startsWith(REJOIN_BACK_PAYMENT_REMARK) == true) {
                            if (plan.finalRemarks.startsWith(REJOIN_BACK_PAYMENT_REMARK)) {
                                plan.finalRemarks
                            } else {
                                "$REJOIN_BACK_PAYMENT_REMARK — ${plan.finalRemarks}"
                            }
                        } else {
                            plan.finalRemarks
                        }
                        contributionDao.updateContribution(
                            c.copy(
                                paymentDate = newDate,
                                paymentMethod = newMethod.name,
                                remarks = preservedRemarks
                            )
                        )
                    }
                } else {
                    tx.referenceId?.let { contribId ->
                        val c = contributionDao.getContributionById(contribId)
                        if (c != null) {
                            val diff = newAmount - tx.amount
                            val newPaid = c.amountPaid + diff
                            if (newPaid < 0L) {
                                throw IllegalArgumentException(
                                    "Cannot edit contribution: resulting paid total for ${DateUtils.formatYearMonth(c.yearMonth)} would be negative (${CurrencyFormatter.formatPkr(newPaid)})."
                                )
                            }
                            val status = when {
                                newPaid >= c.amountDue -> PaymentStatus.PAID.name
                                newPaid > 0L -> PaymentStatus.PARTIAL.name
                                else -> PaymentStatus.UNPAID.name
                            }
                            contributionDao.updateContribution(
                                c.copy(
                                    amountPaid = newPaid,
                                    paymentDate = if (newPaid > 0L) newDate else null,
                                    paymentMethod = newMethod.name,
                                    status = status,
                                    remarks = plan.finalRemarks
                                )
                            )
                        }
                    }
                }
            }
            TransactionType.LOAN_REPAYMENT.name -> {
                val repayment = tx.referenceId?.let { loanRepaymentDao.getRepaymentById(it) }
                val loanId = repayment?.loanId ?: tx.referenceId!!
                val loan = loanDao.getLoanById(loanId)!!
                val repaidWithoutThis = (loan.totalRepaid - tx.amount).coerceAtLeast(0L)
                val newTotalRepaid = repaidWithoutThis + newAmount
                val newStatus = if (newTotalRepaid >= loan.loanAmount) LoanStatus.COMPLETED.name else LoanStatus.ACTIVE.name
                loanDao.updateLoan(loan.copy(totalRepaid = newTotalRepaid, status = newStatus))
                if (repayment != null) {
                    loanRepaymentDao.insertRepayment(
                        repayment.copy(
                            amount = newAmount,
                            repaymentDate = newDate,
                            paymentMethod = newMethod.name,
                            remarks = plan.finalRemarks
                        )
                    )
                }
            }
            TransactionType.LOAN_DISBURSEMENT.name -> {
                tx.referenceId?.let { loanId ->
                    val loan = loanDao.getLoanById(loanId)
                    if (loan != null) {
                        loanDao.updateLoan(
                            loan.copy(
                                loanAmount = newAmount,
                                loanDate = newDate,
                                paymentMethod = newMethod.name,
                                status = if (loan.totalRepaid >= newAmount) LoanStatus.COMPLETED.name else LoanStatus.ACTIVE.name
                            )
                        )
                    }
                }
            }
            TransactionType.CASH_WITHDRAWAL.name,
            TransactionType.BANK_WITHDRAWAL.name -> {
                if (tx.description.contains("Contribution adjustment (debit)") && tx.referenceId != null) {
                    val c = contributionDao.getContributionById(tx.referenceId)
                    if (c != null) {
                        val newPaid = (c.amountPaid + tx.amount - newAmount).coerceAtLeast(0L)
                        val status = when {
                            newPaid >= c.amountDue -> PaymentStatus.PAID.name
                            newPaid > 0L -> PaymentStatus.PARTIAL.name
                            else -> PaymentStatus.UNPAID.name
                        }
                        contributionDao.updateContribution(
                            c.copy(
                                amountPaid = newPaid,
                                status = status,
                                paymentDate = if (newPaid > 0L) c.paymentDate else null
                            )
                        )
                    }
                }
            }
        }

        // Update treasury and transaction record
        val currentTreasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        treasuryDao.insertOrUpdate(
            currentTreasury.copy(
                cashBalance = plan.newCash,
                bankBalance = plan.newBank
            )
        )
        transactionDao.updateTransaction(
            tx.copy(
                type = plan.updatedTxType,
                amount = newAmount,
                date = newDate,
                paymentMethod = newMethod.name,
                remarks = plan.finalRemarks,
                updatedByEmail = normalizedActorEmail() ?: tx.updatedByEmail,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun resetAllData() = db.withTransaction {
        loanRepaymentDao.deleteAll()
        loanDao.deleteAll()
        contributionDao.deleteAll()
        memberDao.deleteAll()
        contributionRateDao.deleteAll()
        transactionDao.deleteAll()
        treasuryDao.deleteAll()
    }

    // ──────────────── Treasury ────────────────
    val treasury: Flow<TreasuryEntity?> = treasuryDao.getTreasury()

    suspend fun setOpeningBalances(cashBalance: Long, bankBalance: Long) = db.withTransaction {
        if (cashBalance < 0L || bankBalance < 0L) {
            throw IllegalArgumentException("Opening balances cannot be negative.")
        }
        val treasury = TreasuryEntity(
            id = 1,
            cashBalance = cashBalance,
            bankBalance = bankBalance,
            isInitialized = true
        )
        treasuryDao.insertOrUpdate(treasury)

        if (cashBalance > 0) {
            transactionDao.insertTransaction(
                TransactionEntity(
                    type = TransactionType.CASH_DEPOSIT.name,
                    amount = cashBalance,
                    paymentMethod = PaymentMethod.CASH.name,
                    description = "Opening Cash in Hand Balance",
                    createdByEmail = normalizedActorEmail()
                )
            )
        }
        if (bankBalance > 0) {
            transactionDao.insertTransaction(
                TransactionEntity(
                    type = TransactionType.BANK_DEPOSIT.name,
                    amount = bankBalance,
                    paymentMethod = PaymentMethod.BANK_TRANSFER.name,
                    description = "Opening Bank Account Balance",
                    createdByEmail = normalizedActorEmail()
                )
            )
        }
    }

    private suspend fun adjustTreasury(method: PaymentMethod, delta: Long) {
        val current = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        val newCash = if (method == PaymentMethod.CASH) current.cashBalance + delta else current.cashBalance
        val newBank = if (method != PaymentMethod.CASH) current.bankBalance + delta else current.bankBalance
        if (newCash < 0 || newBank < 0) {
            val accountName = if (method == PaymentMethod.CASH) "Cash in hand" else "Bank"
            val available = if (method == PaymentMethod.CASH) current.cashBalance else current.bankBalance
            throw IllegalStateException("Insufficient funds in $accountName (available: $available, requested delta: $delta)")
        }
        treasuryDao.insertOrUpdate(current.copy(cashBalance = newCash, bankBalance = newBank))
    }

    // ──────────────── Backup & Restore ────────────────
    suspend fun exportDataAsJson(): String = withContext(Dispatchers.IO) {
        val members = memberDao.getAllMembers().first()
        val contributions = contributionDao.getAllContributions().first()
        val loans = loanDao.getAllLoans().first()
        val repayments = loanRepaymentDao.getAllRepayments().first()
        val transactions = transactionDao.getAllTransactions().first()
        val rates = contributionRateDao.getAllRates().first()
        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()

        val root = JSONObject()
        root.put("version", AppDatabase.CURRENT_VERSION)
        root.put("timestamp", System.currentTimeMillis())
        root.put("app", "Welfare Fund")

        val membersArray = JSONArray()
        members.forEach { m ->
            membersArray.put(JSONObject().apply {
                put("id", m.id)
                put("fullName", m.fullName)
                put("phoneNumber", m.phoneNumber)
                put("cnic", m.cnic ?: "")
                put("joiningDate", m.joiningDate)
                put("monthlyContribution", m.monthlyContribution)
                put("isActive", m.isActive)
                put("documentScanUri", m.documentScanUri ?: "")
                put("remarks", m.remarks ?: "")
                put("exitDate", m.exitDate ?: 0L)
                put("dueFromMonth", m.dueFromMonth ?: "")
            })
        }
        root.put("members", membersArray)

        val contributionsArray = JSONArray()
        contributions.forEach { c ->
            contributionsArray.put(JSONObject().apply {
                put("id", c.id)
                put("memberId", c.memberId)
                put("yearMonth", c.yearMonth)
                put("amountDue", c.amountDue)
                put("amountPaid", c.amountPaid)
                put("paymentDate", c.paymentDate ?: 0L)
                put("paymentMethod", c.paymentMethod)
                put("status", c.status)
                put("remarks", c.remarks ?: "")
                put("isSettled", c.isSettled)
            })
        }
        root.put("contributions", contributionsArray)

        val loansArray = JSONArray()
        loans.forEach { l ->
            loansArray.put(JSONObject().apply {
                put("id", l.id)
                put("memberId", l.memberId)
                put("loanAmount", l.loanAmount)
                put("loanDate", l.loanDate)
                put("loanReason", l.loanReason ?: "")
                put("monthlyInstallment", l.monthlyInstallment)
                put("durationMonths", l.repaymentDurationMonths)
                put("paymentMethod", l.paymentMethod)
                put("totalRepaid", l.totalRepaid)
                put("status", l.status)
                put("remarks", l.remarks ?: "")
                put("isSettledOnExit", l.isSettledOnExit)
                put("documentScanUri", l.documentScanUri ?: "")
                put("committeeApprovalStatus", l.committeeApprovalStatus ?: "")
                put("approvedByCommittee", l.approvedByCommittee ?: "")
            })
        }
        root.put("loans", loansArray)

        val repaymentsArray = JSONArray()
        repayments.forEach { r ->
            repaymentsArray.put(JSONObject().apply {
                put("id", r.id)
                put("loanId", r.loanId)
                put("memberId", r.memberId)
                put("amount", r.amount)
                put("repaymentDate", r.repaymentDate)
                put("paymentMethod", r.paymentMethod)
                put("remarks", r.remarks ?: "")
                put("forYearMonth", r.forYearMonth)
            })
        }
        root.put("repayments", repaymentsArray)

        val ratesArray = JSONArray()
        rates.forEach { rate ->
            ratesArray.put(JSONObject().apply {
                put("id", rate.id)
                put("effectiveFromMonth", rate.effectiveFromMonth)
                put("amount", rate.amount)
                put("createdAt", rate.createdAt)
            })
        }
        root.put("contribution_rates", ratesArray)

        val transactionsArray = JSONArray()
        transactions.forEach { t ->
            transactionsArray.put(JSONObject().apply {
                put("id", t.id)
                put("type", t.type)
                put("amount", t.amount)
                put("date", t.date)
                put("memberId", t.memberId ?: 0L)
                put("paymentMethod", t.paymentMethod)
                put("description", t.description)
                put("remarks", t.remarks ?: "")
                put("referenceId", t.referenceId ?: 0L)
                put("linkedContributionIds", t.linkedContributionIds ?: "")
                put("createdByEmail", t.createdByEmail ?: "")
                put("updatedByEmail", t.updatedByEmail ?: "")
                put("updatedAtMillis", t.updatedAtMillis ?: 0L)
            })
        }
        root.put("transactions", transactionsArray)

        root.put("treasury", JSONObject().apply {
            put("cashBalance", treasury.cashBalance)
            put("bankBalance", treasury.bankBalance)
            put("isInitialized", treasury.isInitialized)
        })

        root.toString(2)
    }

    private data class ParsedBackupPayload(
        val version: Int,
        val timestamp: Long,
        val members: List<MemberEntity>,
        val contributions: List<ContributionEntity>,
        val loans: List<LoanEntity>,
        val repayments: List<LoanRepaymentEntity>,
        val rates: List<ContributionRateEntity>,
        val transactions: List<TransactionEntity>,
        val treasury: TreasuryEntity?
    )

    private fun validateAndParseBackupJson(jsonString: String, context: Context? = null): Result<ParsedBackupPayload> {
        if (jsonString.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup file is empty."))
        }
        val root = try {
            JSONObject(jsonString)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Backup file is invalid or corrupted."))
        }

        val backupAppName = root.optString("app")
        if ((backupAppName != "Welfare Fund" && backupAppName != "Amanah Circle") || !root.has("version")) {
            return Result.failure(IllegalArgumentException("This file is not a valid Welfare Fund backup."))
        }

        val version = root.optInt("version", -1)
        if (version < 1) {
            return Result.failure(IllegalArgumentException("Backup file has an invalid database version."))
        }
        if (version > AppDatabase.CURRENT_VERSION) {
            return Result.failure(
                IllegalStateException(
                    "Backup was created by a newer database version (v$version). Update Welfare Fund before restoring."
                )
            )
        }

        return try {
            val membersArray = root.optJSONArray("members") ?: JSONArray()
            val contributionsArray = root.optJSONArray("contributions") ?: JSONArray()
            val loansArray = root.optJSONArray("loans") ?: JSONArray()
            val repaymentsArray = root.optJSONArray("repayments") ?: JSONArray()
            val ratesArray = root.optJSONArray("contribution_rates") ?: JSONArray()
            val transactionsArray = root.optJSONArray("transactions") ?: JSONArray()
            val treasuryObj = root.optJSONObject("treasury")

            val restoredMembers = mutableListOf<MemberEntity>()
            for (i in 0 until membersArray.length()) {
                val obj = membersArray.getJSONObject(i)
                val rawExit = obj.optLong("exitDate", 0L)
                val joinDate = obj.optLong("joiningDate", System.currentTimeMillis())
                val rawDueFrom = obj.optString("dueFromMonth").ifBlank { null }
                    ?: DateUtils.getNextMonth(DateUtils.toYearMonth(joinDate))
                val rawDocUri = obj.optString("documentScanUri").ifBlank { null }
                val mappedDocUri = if (context != null) {
                    DocumentStorageHelper.remapDocumentPathForRestore(context, rawDocUri)
                } else {
                    rawDocUri
                }
                restoredMembers.add(
                    MemberEntity(
                        id = obj.optLong("id"),
                        fullName = obj.getString("fullName"),
                        phoneNumber = obj.getString("phoneNumber"),
                        cnic = obj.optString("cnic").ifBlank { null },
                        joiningDate = joinDate,
                        monthlyContribution = obj.getLong("monthlyContribution"),
                        isActive = obj.optBoolean("isActive", true),
                        documentScanUri = mappedDocUri,
                        remarks = obj.optString("remarks").ifBlank { null },
                        exitDate = if (rawExit > 0L) rawExit else null,
                        dueFromMonth = rawDueFrom
                    )
                )
            }

            val restoredContributions = mutableListOf<ContributionEntity>()
            for (i in 0 until contributionsArray.length()) {
                val obj = contributionsArray.getJSONObject(i)
                val pDate = obj.optLong("paymentDate", 0L)
                restoredContributions.add(
                    ContributionEntity(
                        id = obj.optLong("id"),
                        memberId = obj.getLong("memberId"),
                        yearMonth = obj.getString("yearMonth"),
                        amountDue = obj.getLong("amountDue"),
                        amountPaid = obj.optLong("amountPaid", 0L),
                        paymentDate = if (pDate > 0) pDate else null,
                        paymentMethod = obj.optString("paymentMethod", PaymentMethod.CASH.name),
                        status = obj.optString("status", PaymentStatus.UNPAID.name),
                        remarks = obj.optString("remarks").ifBlank { null },
                        isSettled = obj.optBoolean("isSettled", false)
                    )
                )
            }

            val restoredLoans = mutableListOf<LoanEntity>()
            for (i in 0 until loansArray.length()) {
                val obj = loansArray.getJSONObject(i)
                val rawLoanDocUri = obj.optString("documentScanUri").ifBlank { null }
                val mappedLoanDocUri = if (context != null) {
                    DocumentStorageHelper.remapLoanDocumentPathForRestore(context, rawLoanDocUri)
                } else {
                    rawLoanDocUri
                }
                restoredLoans.add(
                    LoanEntity(
                        id = obj.optLong("id"),
                        memberId = obj.getLong("memberId"),
                        loanAmount = obj.getLong("loanAmount"),
                        loanDate = obj.optLong("loanDate", System.currentTimeMillis()),
                        loanReason = obj.optString("loanReason").ifBlank { null },
                        monthlyInstallment = obj.getLong("monthlyInstallment"),
                        repaymentDurationMonths = obj.optInt("durationMonths", 1),
                        paymentMethod = obj.optString("paymentMethod", PaymentMethod.CASH.name),
                        totalRepaid = obj.optLong("totalRepaid", 0L),
                        status = obj.optString("status", LoanStatus.ACTIVE.name),
                        remarks = obj.optString("remarks").ifBlank { null },
                        isSettledOnExit = obj.optBoolean("isSettledOnExit", false),
                        documentScanUri = mappedLoanDocUri,
                        committeeApprovalStatus = obj.optString("committeeApprovalStatus").ifBlank { null },
                        approvedByCommittee = obj.optString("approvedByCommittee").ifBlank { null }
                    )
                )
            }

            val restoredRepayments = mutableListOf<LoanRepaymentEntity>()
            for (i in 0 until repaymentsArray.length()) {
                val obj = repaymentsArray.getJSONObject(i)
                val rDate = obj.optLong("repaymentDate", System.currentTimeMillis())
                val rawForYm = obj.optString("forYearMonth").ifBlank { DateUtils.toYearMonth(rDate) }
                restoredRepayments.add(
                    LoanRepaymentEntity(
                        id = obj.optLong("id"),
                        loanId = obj.getLong("loanId"),
                        memberId = obj.getLong("memberId"),
                        amount = obj.getLong("amount"),
                        repaymentDate = rDate,
                        paymentMethod = obj.optString("paymentMethod", PaymentMethod.CASH.name),
                        remarks = obj.optString("remarks").ifBlank { null },
                        forYearMonth = rawForYm
                    )
                )
            }

            val restoredRates = mutableListOf<ContributionRateEntity>()
            for (i in 0 until ratesArray.length()) {
                val obj = ratesArray.getJSONObject(i)
                restoredRates.add(
                    ContributionRateEntity(
                        id = obj.optLong("id"),
                        effectiveFromMonth = obj.getString("effectiveFromMonth"),
                        amount = obj.getLong("amount"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }

            val restoredTransactions = mutableListOf<TransactionEntity>()
            for (i in 0 until transactionsArray.length()) {
                val obj = transactionsArray.getJSONObject(i)
                val mId = obj.optLong("memberId", 0L)
                val refId = obj.optLong("referenceId", 0L)
                val rawUpdatedMillis = obj.optLong("updatedAtMillis", 0L)
                restoredTransactions.add(
                    TransactionEntity(
                        id = obj.optLong("id"),
                        type = obj.getString("type"),
                        amount = obj.getLong("amount"),
                        date = obj.optLong("date", System.currentTimeMillis()),
                        memberId = if (mId > 0) mId else null,
                        paymentMethod = obj.optString("paymentMethod", PaymentMethod.CASH.name),
                        description = obj.getString("description"),
                        remarks = obj.optString("remarks").ifBlank { null },
                        referenceId = if (refId > 0) refId else null,
                        linkedContributionIds = obj.optString("linkedContributionIds").ifBlank { null },
                        createdByEmail = obj.optString("createdByEmail").ifBlank { null },
                        updatedByEmail = obj.optString("updatedByEmail").ifBlank { null },
                        updatedAtMillis = if (rawUpdatedMillis > 0L) rawUpdatedMillis else null
                    )
                )
            }

            val treasuryEntity = treasuryObj?.let {
                TreasuryEntity(
                    id = 1,
                    cashBalance = it.optLong("cashBalance", 0L),
                    bankBalance = it.optLong("bankBalance", 0L),
                    isInitialized = it.optBoolean("isInitialized", true)
                )
            }

            Result.success(
                ParsedBackupPayload(
                    version = version,
                    timestamp = root.optLong("timestamp", 0L),
                    members = restoredMembers,
                    contributions = restoredContributions,
                    loans = restoredLoans,
                    repayments = restoredRepayments,
                    rates = restoredRates,
                    transactions = restoredTransactions,
                    treasury = treasuryEntity
                )
            )
        } catch (_: Exception) {
            Result.failure(IllegalArgumentException("Backup file is corrupted or missing required fields."))
        }
    }

    suspend fun restoreDataWithResult(jsonString: String, context: Context? = null): RestoreResult = db.withTransaction {
        val parsed = validateAndParseBackupJson(jsonString, context)
        if (parsed.isFailure) {
            return@withTransaction RestoreResult.Error(parsed.exceptionOrNull()?.message ?: "Failed to restore backup.")
        }
        val payload = parsed.getOrThrow()

        // Wipe and restore atomically
        loanRepaymentDao.deleteAll()
        loanDao.deleteAll()
        contributionDao.deleteAll()
        memberDao.deleteAll()
        contributionRateDao.deleteAll()
        transactionDao.deleteAll()
        treasuryDao.deleteAll()

        memberDao.insertAll(payload.members)
        contributionDao.insertAll(payload.contributions)
        loanDao.insertAll(payload.loans)
        loanRepaymentDao.insertAll(payload.repayments)
        for (rate in payload.rates) {
            contributionRateDao.insertRate(rate)
        }
        transactionDao.insertAll(payload.transactions)

        if (payload.treasury != null) {
            treasuryDao.insertOrUpdate(payload.treasury)
        }

        RestoreResult.Success(
            memberCount = payload.members.size,
            transactionCount = payload.transactions.size,
            loanCount = payload.loans.size
        )
    }

    suspend fun restoreDataFromJson(jsonString: String): Boolean {
        return restoreDataWithResult(jsonString) is RestoreResult.Success
    }

    // ──────────────── Non-Mutating Destructive Action Previews ────────────────
    suspend fun previewDeleteTransaction(txId: Long): DestructivePreview = withContext(Dispatchers.IO) {
        val tx = transactionDao.getTransactionById(txId)
            ?: return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Delete Ledger Entry",
                confirmLabel = "Delete entry",
                targetSummary = "Transaction #$txId",
                effects = emptyList(),
                refusalReason = "Transaction not found."
            )

        val memberName = tx.memberId?.let { memberDao.getMemberById(it)?.fullName }
        val accountLabel = if (tx.paymentMethod == PaymentMethod.CASH.name) "Cash" else "Bank"
        val txType = runCatching { TransactionType.valueOf(tx.type) }.getOrNull()
        val typeLabel = txType?.displayName ?: tx.type
        val summaryHeader = buildString {
            append(typeLabel)
            append(" — ")
            append(CurrencyFormatter.formatPkr(tx.amount))
            if (!memberName.isNullOrBlank()) append(" • $memberName")
            append(" • ${DateUtils.formatDate(tx.date)}")
            if (tx.description.isNotBlank()) append("\n${tx.description}")
        }

        val isAdjustmentDebit = (tx.type == TransactionType.CASH_WITHDRAWAL.name || tx.type == TransactionType.BANK_WITHDRAWAL.name) &&
            tx.description.contains("Contribution adjustment (debit)")

        val isLoanOrContribution = tx.type == TransactionType.CONTRIBUTION.name ||
            tx.type == TransactionType.LOAN_REPAYMENT.name ||
            tx.type == TransactionType.LOAN_DISBURSEMENT.name ||
            tx.type == TransactionType.LOAN_SETTLED.name ||
            tx.type == TransactionType.MEMBER_REFUND.name ||
            isAdjustmentDebit

        val level = if (isLoanOrContribution) ConfirmLevel.LEVEL_2 else ConfirmLevel.LEVEL_1
        val effects = mutableListOf<String>()
        var refusalReason: String? = null

        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()

        if (tx.type == TransactionType.MEMBER_REFUND.name ||
            tx.type == TransactionType.LOAN_SETTLED.name ||
            tx.description.contains("settlement on exit") ||
            tx.description.contains("Member exit refund") ||
            tx.description.contains("Loan settled against contributions")
        ) {
            refusalReason = "Cannot delete settlement entries from the ledger."
        }

        if (refusalReason == null && tx.type == TransactionType.CONTRIBUTION.name) {
            val linkedIds = tx.linkedContributionIds
                ?.split(",")
                ?.mapNotNull { it.trim().toLongOrNull() }
                ?.takeIf { it.isNotEmpty() }
            val targetContribIds = linkedIds ?: listOfNotNull(tx.referenceId)
            val cachedMemberTxs = mutableMapOf<Long, List<TransactionEntity>>()
            for (contribId in targetContribIds) {
                val contrib = contributionDao.getContributionById(contribId)
                if (contrib?.isSettled == true) {
                    refusalReason = if (linkedIds != null) {
                        "Cannot delete lump contribution: already settled on member exit."
                    } else {
                        "Cannot delete contribution: already settled on member exit."
                    }
                    break
                }
                val refTxs = transactionDao.getTransactionsByReferenceId(contribId)
                val targetMemberId = tx.memberId ?: contrib?.memberId
                val memberTxs = if (targetMemberId != null) {
                    cachedMemberTxs.getOrPut(targetMemberId) {
                        transactionDao.getTransactionsForMember(targetMemberId).first()
                    }
                } else emptyList()
                val ymLabel = contrib?.let { DateUtils.formatYearMonth(it.yearMonth) }
                val hasAdjustment = (refTxs + memberTxs).any { other ->
                    other.id != tx.id &&
                        (other.type == TransactionType.CASH_WITHDRAWAL.name || other.type == TransactionType.BANK_WITHDRAWAL.name) &&
                        other.description.contains("Contribution adjustment (debit)") &&
                        (other.referenceId == contribId ||
                            (contrib != null && other.memberId == contrib.memberId && ymLabel != null &&
                                other.description.contains("Contribution adjustment (debit) for $ymLabel")))
                }
                if (hasAdjustment) {
                    refusalReason = "This month has correction entries. Delete those first, or use Clear month payment."
                    break
                }
                if (contrib != null && linkedIds == null) {
                    val newPaid = (contrib.amountPaid - tx.amount).coerceAtLeast(0L)
                    val who = memberName?.let { "$it's " } ?: ""
                    effects.add(
                        if (newPaid == 0L) "$who${DateUtils.formatYearMonth(contrib.yearMonth)} contribution becomes unpaid"
                        else "$who${DateUtils.formatYearMonth(contrib.yearMonth)} contribution drops from ${CurrencyFormatter.formatPkr(contrib.amountPaid)} to ${CurrencyFormatter.formatPkr(newPaid)}"
                    )
                }
            }
            if (refusalReason == null && linkedIds != null) {
                val linkedContribs = linkedIds.mapNotNull { contributionDao.getContributionById(it) }
                val isRejoinLump = tx.description.startsWith(REJOIN_CONTRIBUTION_PREFIX) ||
                    tx.remarks?.startsWith(REJOIN_BACK_PAYMENT_REMARK) == true ||
                    linkedContribs.any { it.remarks?.startsWith(REJOIN_BACK_PAYMENT_REMARK) == true }
                val who = memberName?.let { "$it's " } ?: ""
                if (isRejoinLump) {
                    effects.add("${linkedIds.size} ${who}rejoin back-payment month row(s) will be removed")
                } else {
                    effects.add("${linkedIds.size} lump ${who}missed-month contributions will become unpaid")
                }
            }
        } else if (refusalReason == null && isAdjustmentDebit) {
            val contrib = tx.referenceId?.let { contributionDao.getContributionById(it) }
            if (contrib != null) {
                if (contrib.isSettled) {
                    refusalReason = "Cannot delete adjustment: contribution already settled on member exit."
                } else {
                    val restoredPaid = contrib.amountPaid + tx.amount
                    val memberTxs = transactionDao.getTransactionsForMember(contrib.memberId).first()
                    val refTxs = transactionDao.getTransactionsByReferenceId(contrib.id)
                    val allRelatedTxs = (memberTxs + refTxs).distinctBy { it.id }
                    val backingContributionTotal = allRelatedTxs
                        .filter { it.type == TransactionType.CONTRIBUTION.name }
                        .sumOf { cTx ->
                            val linked = cTx.linkedContributionIds
                                ?.split(",")
                                ?.mapNotNull { s -> s.trim().toLongOrNull() }
                                ?.takeIf { list -> list.isNotEmpty() }
                            when {
                                linked != null && contrib.id in linked ->
                                    if (linked.size == 1) cTx.amount else contrib.amountDue
                                linked == null && cTx.referenceId == contrib.id -> cTx.amount
                                else -> 0L
                            }
                        }
                    val ymLabel = DateUtils.formatYearMonth(contrib.yearMonth)
                    val remainingAdjustmentTotal = allRelatedTxs
                        .filter { other ->
                            other.id != tx.id &&
                                (other.type == TransactionType.CASH_WITHDRAWAL.name || other.type == TransactionType.BANK_WITHDRAWAL.name) &&
                                other.description.contains("Contribution adjustment (debit)") &&
                                (other.referenceId == contrib.id ||
                                    (other.memberId == contrib.memberId && other.description.contains("Contribution adjustment (debit) for $ymLabel")))
                        }
                        .sumOf { it.amount }
                    val maxAllowedPaid = backingContributionTotal - remainingAdjustmentTotal
                    if (restoredPaid > maxAllowedPaid) {
                        refusalReason = "Cannot delete adjustment: restored month total (${CurrencyFormatter.formatPkr(restoredPaid)}) would exceed recorded contribution entries (${CurrencyFormatter.formatPkr(maxAllowedPaid.coerceAtLeast(0L))})."
                    } else {
                        val who = memberName?.let { "$it's " } ?: ""
                        effects.add("$who${DateUtils.formatYearMonth(contrib.yearMonth)} contribution will restore to ${CurrencyFormatter.formatPkr(restoredPaid)}")
                    }
                }
            }
        } else if (refusalReason == null && tx.type == TransactionType.LOAN_REPAYMENT.name) {
            val repayment = tx.referenceId?.let { loanRepaymentDao.getRepaymentById(it) }
            val loan = repayment?.let { loanDao.getLoanById(it.loanId) }
            if (loan != null) {
                val loanReps = loanRepaymentDao.getRepaymentsForLoanSync(loan.id)
                val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
                if (isLoanSettledOnExit(loan, loanReps, memberTxs)) {
                    refusalReason = "Cannot delete repayment: loan was settled on member exit."
                } else {
                    val newTotalRepaid = (loan.totalRepaid - tx.amount).coerceAtLeast(0L)
                    val newOutstanding = (loan.loanAmount - newTotalRepaid).coerceAtLeast(0L)
                    val prefix = if (loan.status == LoanStatus.COMPLETED.name) "Loan reopens" else "Loan remains active"
                    effects.add("$prefix with ${CurrencyFormatter.formatPkr(newOutstanding)} outstanding")
                    effects.add("Repayment record of ${CurrencyFormatter.formatPkr(tx.amount)} will be deleted")
                }
            }
        } else if (refusalReason == null && tx.type == TransactionType.LOAN_DISBURSEMENT.name) {
            val loan = tx.referenceId?.let { loanDao.getLoanById(it) }
            if (loan != null) {
                val loanReps = loanRepaymentDao.getRepaymentsForLoanSync(loan.id)
                val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
                if (isLoanSettledOnExit(loan, loanReps, memberTxs)) {
                    refusalReason = "Cannot delete loan disbursement: loan was settled on member exit."
                } else if (loan.totalRepaid > 0L) {
                    refusalReason = "Cannot delete loan disbursement: repayments have already been recorded"
                } else {
                    effects.add("Loan record (${CurrencyFormatter.formatPkr(loan.loanAmount)}) will be permanently deleted")
                }
            }
        }

        // Balance impact & negative-balance refusal check
        when (tx.type) {
            TransactionType.CONTRIBUTION.name,
            TransactionType.LOAN_REPAYMENT.name,
            TransactionType.CASH_DEPOSIT.name,
            TransactionType.BANK_DEPOSIT.name,
            TransactionType.OTHER_INCOME.name -> {
                val avail = if (tx.paymentMethod == PaymentMethod.CASH.name) treasury.cashBalance else treasury.bankBalance
                if (refusalReason == null && avail < tx.amount) {
                    refusalReason = "Cannot delete transaction: would result in negative $accountLabel balance (available: ${CurrencyFormatter.formatPkr(avail)}, requires: ${CurrencyFormatter.formatPkr(tx.amount)})"
                }
                effects.add(0, "$accountLabel will decrease by ${CurrencyFormatter.formatPkr(tx.amount)}")
            }
            TransactionType.LOAN_DISBURSEMENT.name,
            TransactionType.CASH_WITHDRAWAL.name,
            TransactionType.BANK_WITHDRAWAL.name -> {
                effects.add(0, "$accountLabel will increase by ${CurrencyFormatter.formatPkr(tx.amount)}")
            }
            TransactionType.TRANSFER_CASH_TO_BANK.name -> {
                if (refusalReason == null && treasury.bankBalance < tx.amount) {
                    refusalReason = "Cannot delete transfer: would result in negative Bank balance"
                }
                effects.add("Cash will increase by ${CurrencyFormatter.formatPkr(tx.amount)}")
                effects.add("Bank will decrease by ${CurrencyFormatter.formatPkr(tx.amount)}")
            }
            TransactionType.TRANSFER_BANK_TO_CASH.name -> {
                if (refusalReason == null && treasury.cashBalance < tx.amount) {
                    refusalReason = "Cannot delete transfer: would result in negative Cash balance"
                }
                effects.add("Bank will increase by ${CurrencyFormatter.formatPkr(tx.amount)}")
                effects.add("Cash will decrease by ${CurrencyFormatter.formatPkr(tx.amount)}")
            }
        }
        effects.add("This ledger entry will be permanently deleted")

        DestructivePreview(
            level = level,
            title = if (level == ConfirmLevel.LEVEL_2) "Delete Protected Ledger Entry" else "Delete Ledger Entry",
            confirmLabel = "Delete entry",
            targetSummary = summaryHeader,
            effects = effects.distinct(),
            refusalReason = refusalReason
        )
    }

    suspend fun previewDeleteLoanWithRepayments(loanId: Long): DestructivePreview = withContext(Dispatchers.IO) {
        val loan = loanDao.getLoanById(loanId)
            ?: return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_2,
                title = "Delete Loan Record",
                confirmLabel = "Delete loan",
                targetSummary = "Loan #$loanId",
                effects = emptyList(),
                refusalReason = "Loan not found."
            )
        val member = memberDao.getMemberById(loan.memberId)
        val memberTxs = transactionDao.getTransactionsForMember(loan.memberId).first()
        val repayments = loanRepaymentDao.getRepaymentsForLoanSync(loanId)
        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()

        var newCash = treasury.cashBalance
        var newBank = treasury.bankBalance
        if (loan.paymentMethod == PaymentMethod.CASH.name) newCash += loan.loanAmount else newBank += loan.loanAmount
        for (rep in repayments) {
            if (rep.paymentMethod == PaymentMethod.CASH.name) newCash -= rep.amount else newBank -= rep.amount
        }

        val cashDelta = newCash - treasury.cashBalance
        val bankDelta = newBank - treasury.bankBalance
        val effects = mutableListOf<String>()
        effects.add("Loan record and disbursement ledger entry will be deleted")
        effects.add(
            if (repayments.isEmpty()) "0 repayment records affected"
            else "${repayments.size} repayment ${if (repayments.size == 1) "entry" else "entries"} totaling ${CurrencyFormatter.formatPkr(repayments.sumOf { it.amount })} will be deleted"
        )
        if (!loan.documentScanUri.isNullOrBlank()) {
            effects.add("Attached signed loan form scan will be deleted from this phone")
        }
        if (cashDelta > 0L) effects.add("Cash will increase by ${CurrencyFormatter.formatPkr(cashDelta)}")
        if (cashDelta < 0L) effects.add("Cash will decrease by ${CurrencyFormatter.formatPkr(-cashDelta)}")
        if (bankDelta > 0L) effects.add("Bank will increase by ${CurrencyFormatter.formatPkr(bankDelta)}")
        if (bankDelta < 0L) effects.add("Bank will decrease by ${CurrencyFormatter.formatPkr(-bankDelta)}")

        val refusalReason = when {
            isLoanSettledOnExit(loan, repayments, memberTxs) -> "Cannot delete a loan settled on member exit."
            newCash < 0L || newBank < 0L -> "Cannot delete loan and its repayments: Cash or Bank balance would become negative."
            else -> null
        }

        val memberLabel = member?.fullName ?: "Member #${loan.memberId}"
        DestructivePreview(
            level = ConfirmLevel.LEVEL_2,
            title = "Delete Loan & Repayments",
            confirmLabel = "Delete loan",
            targetSummary = "Loan — ${CurrencyFormatter.formatPkr(loan.loanAmount)} • $memberLabel • ${DateUtils.formatDate(loan.loanDate)}",
            effects = effects,
            refusalReason = refusalReason
        )
    }

    suspend fun previewDeleteMember(memberId: Long): DestructivePreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId)
            ?: return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Delete Member",
                confirmLabel = "Delete member",
                targetSummary = "Member #$memberId",
                effects = emptyList(),
                refusalReason = "Member not found."
            )
        val contribs = contributionDao.getContributionsForMember(memberId).first()
        val hasPaidContribs = contribs.any { it.amountPaid > 0L }
        val hasLoans = loanDao.getLoansForMember(memberId).first().isNotEmpty()
        val hasTxs = transactionDao.getTransactionsForMember(memberId).first().isNotEmpty()

        val refusal = if (hasPaidContribs || hasLoans || hasTxs) {
            "Member has payments or loans. Use Exit instead."
        } else null

        val effects = mutableListOf(
            "${member.fullName}'s profile and ${contribs.size} unpaid contribution record(s) will be deleted"
        )
        if (!member.documentScanUri.isNullOrBlank()) {
            effects.add("Attached document scan will be deleted from this phone")
        }

        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Delete Unused Member",
            confirmLabel = "Delete member",
            targetSummary = "${member.fullName} • ${member.phoneNumber} • Joined ${DateUtils.formatDate(member.joiningDate)}",
            effects = effects,
            refusalReason = refusal
        )
    }

    suspend fun previewClearMonthlyContribution(memberId: Long, yearMonth: String): DestructivePreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId)
        val existing = contributionDao.getContribution(memberId, yearMonth)
        val memberName = member?.fullName ?: "Member #$memberId"
        val monthLabel = DateUtils.formatYearMonth(yearMonth)

        if (existing == null || existing.amountPaid <= 0L) {
            return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Clear Monthly Payment",
                confirmLabel = "Clear payment",
                targetSummary = "Contribution — Rs. 0 • $memberName • $monthLabel",
                effects = listOf("No paid contribution found for $monthLabel"),
                refusalReason = "No contribution payment recorded for $monthLabel."
            )
        }

        val memberRepayments = loanRepaymentDao.getRepaymentsForMember(memberId).first()
        val paidLoanThisMonth = memberRepayments
            .filter { it.forYearMonth.ifBlank { DateUtils.toYearMonth(it.repaymentDate) } == yearMonth }
            .sumOf { it.amount }
        val oldMethod = runCatching { PaymentMethod.valueOf(existing.paymentMethod) }.getOrDefault(PaymentMethod.CASH)
        val accountLabel = if (oldMethod == PaymentMethod.CASH) "Cash" else "Bank"
        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        val avail = if (oldMethod == PaymentMethod.CASH) treasury.cashBalance else treasury.bankBalance

        val refusalReason = when {
            existing.isSettled -> "Cannot clear contribution: already settled on member exit."
            paidLoanThisMonth > 0L -> "Reverse the loan repayment from the ledger first"
            avail < existing.amountPaid -> "Insufficient funds in $accountLabel (available: ${CurrencyFormatter.formatPkr(avail)}, requires: ${CurrencyFormatter.formatPkr(existing.amountPaid)})"
            else -> null
        }

        val effects = listOf(
            "$memberName's $monthLabel contribution becomes unpaid (Rs. 0)",
            "$accountLabel will decrease by ${CurrencyFormatter.formatPkr(existing.amountPaid)}",
            "A debit adjustment entry of ${CurrencyFormatter.formatPkr(existing.amountPaid)} will be logged in the ledger"
        )

        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Clear Monthly Payment",
            confirmLabel = "Clear payment",
            targetSummary = "Contribution — ${CurrencyFormatter.formatPkr(existing.amountPaid)} • $memberName • $monthLabel",
            effects = effects,
            refusalReason = refusalReason
        )
    }

    suspend fun previewMonthlyPaymentUpdate(
        memberId: Long,
        yearMonth: String,
        newTotalPaid: Long,
        method: PaymentMethod
    ): DestructivePreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId)
        val memberName = member?.fullName ?: "Member #$memberId"
        val monthLabel = DateUtils.formatYearMonth(yearMonth)
        val existing = contributionDao.getContribution(memberId, yearMonth)
        val activeLoans = loanDao.getActiveLoansForMember(memberId).first()
        val activeLoan = activeLoans.firstOrNull()
        val contributionDue = existing?.amountDue ?: getRateForMonth(yearMonth)
        val loanOutstanding = activeLoan?.outstandingBalance ?: 0L
        val alreadyPaidContrib = existing?.amountPaid ?: 0L
        val memberRepayments = loanRepaymentDao.getRepaymentsForMember(memberId).first()
        val alreadyPaidLoanThisMonth = memberRepayments
            .filter { it.forYearMonth.ifBlank { DateUtils.toYearMonth(it.repaymentDate) } == yearMonth }
            .sumOf { it.amount }
        val alreadyPaidTotal = alreadyPaidContrib + alreadyPaidLoanThisMonth
        val remainingContributionDue = (contributionDue - alreadyPaidContrib).coerceAtLeast(0L)
        val maxPayable = alreadyPaidTotal + remainingContributionDue + loanOutstanding

        val accountLabel = if (method == PaymentMethod.CASH) "Cash" else "Bank"
        val delta = newTotalPaid - alreadyPaidTotal
        val effects = mutableListOf<String>()
        var refusalReason: String? = when {
            existing?.isSettled == true -> "Cannot modify contribution: already settled on member exit."
            newTotalPaid < alreadyPaidLoanThisMonth -> "Reverse the loan repayment from the ledger first"
            newTotalPaid > maxPayable -> "Entered amount (${CurrencyFormatter.formatPkr(newTotalPaid)}) exceeds maximum due of ${CurrencyFormatter.formatPkr(maxPayable)}."
            else -> null
        }

        if (delta > 0L) {
            val contribAdd = delta.coerceAtMost(remainingContributionDue)
            val loanAdd = (delta - contribAdd).coerceAtMost(loanOutstanding)
            if (contribAdd > 0L) {
                effects.add("$memberName's $monthLabel contribution increases from ${CurrencyFormatter.formatPkr(alreadyPaidContrib)} to ${CurrencyFormatter.formatPkr(alreadyPaidContrib + contribAdd)}")
            }
            if (loanAdd > 0L && activeLoan != null) {
                val newBal = (activeLoan.outstandingBalance - loanAdd).coerceAtLeast(0L)
                effects.add("${CurrencyFormatter.formatPkr(loanAdd)} applied as loan repayment (new loan balance ${CurrencyFormatter.formatPkr(newBal)})")
            }
            effects.add("$accountLabel will increase by ${CurrencyFormatter.formatPkr(delta)}")
        } else if (delta < 0L) {
            val newContrib = (newTotalPaid - alreadyPaidLoanThisMonth).coerceAtLeast(0L).coerceAtMost(contributionDue)
            val debit = alreadyPaidContrib - newContrib
            val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
            val oldMethod = existing?.let { runCatching { PaymentMethod.valueOf(it.paymentMethod) }.getOrDefault(PaymentMethod.CASH) } ?: method
            val oldIsCash = oldMethod == PaymentMethod.CASH
            val newIsCash = method == PaymentMethod.CASH
            if (existing != null && existing.amountPaid > 0L && oldIsCash != newIsCash) {
                val oldLabel = if (oldIsCash) "Cash" else "Bank"
                val oldAvail = if (oldIsCash) treasury.cashBalance else treasury.bankBalance
                if (refusalReason == null && oldAvail < existing.amountPaid) {
                    refusalReason = "Insufficient funds in $oldLabel (available: ${CurrencyFormatter.formatPkr(oldAvail)}, requires: ${CurrencyFormatter.formatPkr(existing.amountPaid)})"
                }
                effects.add("$memberName's $monthLabel contribution reduces from ${CurrencyFormatter.formatPkr(alreadyPaidContrib)} to ${CurrencyFormatter.formatPkr(newContrib)}")
                effects.add("$oldLabel will decrease by ${CurrencyFormatter.formatPkr(existing.amountPaid)}")
                if (newContrib > 0L) {
                    effects.add("$accountLabel will increase by ${CurrencyFormatter.formatPkr(newContrib)}")
                }
                effects.add("A debit adjustment entry of ${CurrencyFormatter.formatPkr(debit)} will be logged")
            } else {
                val avail = if (method == PaymentMethod.CASH) treasury.cashBalance else treasury.bankBalance
                if (refusalReason == null && avail < debit) {
                    refusalReason = "Insufficient funds in $accountLabel (available: ${CurrencyFormatter.formatPkr(avail)}, requires: ${CurrencyFormatter.formatPkr(debit)})"
                }
                effects.add("$memberName's $monthLabel contribution reduces from ${CurrencyFormatter.formatPkr(alreadyPaidContrib)} to ${CurrencyFormatter.formatPkr(newContrib)}")
                effects.add("$accountLabel will decrease by ${CurrencyFormatter.formatPkr(debit)}")
                effects.add("A debit adjustment entry of ${CurrencyFormatter.formatPkr(debit)} will be logged")
            }
        } else {
            effects.add("Payment date, method ($accountLabel), or remarks will be updated for $monthLabel")
            val oldMethod = existing?.let { runCatching { PaymentMethod.valueOf(it.paymentMethod) }.getOrDefault(PaymentMethod.CASH) }
            if (existing != null && existing.amountPaid > 0L && oldMethod != null && oldMethod != method) {
                val oldIsCash = oldMethod == PaymentMethod.CASH
                val newIsCash = method == PaymentMethod.CASH
                if (oldIsCash != newIsCash) {
                    val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
                    val oldAvail = if (oldIsCash) treasury.cashBalance else treasury.bankBalance
                    if (refusalReason == null && oldAvail < existing.amountPaid) {
                        val oldLabel = if (oldIsCash) "Cash" else "Bank"
                        refusalReason = "Insufficient funds in $oldLabel to switch payment method (available: ${CurrencyFormatter.formatPkr(oldAvail)})."
                    }
                    effects.add("${if (oldIsCash) "Cash" else "Bank"} will decrease by ${CurrencyFormatter.formatPkr(existing.amountPaid)} and $accountLabel will increase by ${CurrencyFormatter.formatPkr(existing.amountPaid)}")
                }
            }
        }

        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Overwrite Past Payment",
            confirmLabel = "Update payment",
            targetSummary = "Monthly Payment — ${CurrencyFormatter.formatPkr(alreadyPaidTotal)} → ${CurrencyFormatter.formatPkr(newTotalPaid)} • $memberName • $monthLabel",
            effects = effects,
            refusalReason = refusalReason
        )
    }

    suspend fun previewEditTransactionAsDestructive(
        txId: Long,
        newAmount: Long,
        newDate: Long,
        newMethod: PaymentMethod,
        newRemarks: String?
    ): DestructivePreview = withContext(Dispatchers.IO) {
        val tx = transactionDao.getTransactionById(txId)
            ?: return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Edit Ledger Entry",
                confirmLabel = "Save changes",
                targetSummary = "Transaction #$txId",
                effects = emptyList(),
                refusalReason = "Transaction not found."
            )
        val memberName = tx.memberId?.let { memberDao.getMemberById(it)?.fullName }
        val txType = runCatching { TransactionType.valueOf(tx.type) }.getOrNull()
        val typeLabel = txType?.displayName ?: tx.type
        val isAdjustmentDebit = (tx.type == TransactionType.CASH_WITHDRAWAL.name || tx.type == TransactionType.BANK_WITHDRAWAL.name) &&
            tx.description.contains("Contribution adjustment (debit)")
        val level = if (tx.type == TransactionType.CONTRIBUTION.name ||
            tx.type == TransactionType.LOAN_REPAYMENT.name ||
            tx.type == TransactionType.LOAN_DISBURSEMENT.name ||
            isAdjustmentDebit
        ) ConfirmLevel.LEVEL_2 else ConfirmLevel.LEVEL_1

        val summary = buildString {
            append("$typeLabel — ${CurrencyFormatter.formatPkr(tx.amount)} → ${CurrencyFormatter.formatPkr(newAmount)}")
            if (!memberName.isNullOrBlank()) append(" • $memberName")
            append(" • ${DateUtils.formatDate(newDate)}")
        }

        return@withContext try {
            val plan = buildTransactionEditPlan(tx, newAmount, newDate, newMethod, newRemarks)
            DestructivePreview(
                level = level,
                title = "Overwrite Ledger Entry",
                confirmLabel = "Save changes",
                targetSummary = summary,
                effects = plan.changes + "Transaction record will be overwritten and tagged [Edited]",
                refusalReason = null
            )
        } catch (e: Exception) {
            DestructivePreview(
                level = level,
                title = "Overwrite Ledger Entry",
                confirmLabel = "Save changes",
                targetSummary = summary,
                effects = emptyList(),
                refusalReason = e.message ?: "Edit cannot be applied."
            )
        }
    }

    suspend fun previewReactivateMember(
        memberId: Long,
        missedMonthAmounts: Map<String, Long>? = null,
        paymentDate: Long = System.currentTimeMillis(),
        paymentMethod: PaymentMethod = PaymentMethod.CASH
    ): DestructivePreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId)
            ?: return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Reactivate Member",
                confirmLabel = "Reactivate member",
                targetSummary = "Member #$memberId",
                effects = emptyList(),
                refusalReason = "Member not found."
            )
        val effectiveMap = missedMonthAmounts ?: getRejoinBackPaymentMonths(memberId, paymentDate).toMap()
        val sortedMonths = effectiveMap.keys.sorted()
        val totalBackPayment = effectiveMap.values.sum()
        val resumeMonth = DateUtils.getNextMonth(DateUtils.toYearMonth(paymentDate))
        val resumeRate = getRateForMonth(resumeMonth)
        val exitLabel = member.exitDate?.let { DateUtils.formatDate(it) } ?: "Exited"

        val effects = mutableListOf(
            "${member.fullName} will be marked Active and their exit date will be cleared"
        )
        if (sortedMonths.isEmpty()) {
            effects.add("No missed months to back-pay (rejoining in same month)")
        } else {
            val previewList = if (sortedMonths.size <= 6) {
                sortedMonths.joinToString(", ") { ym ->
                    "${DateUtils.formatYearMonth(ym)} (${CurrencyFormatter.formatPkr(effectiveMap[ym] ?: 0L)})"
                }
            } else {
                val firstPart = sortedMonths.take(5).joinToString(", ") { ym ->
                    "${DateUtils.formatYearMonth(ym)} (${CurrencyFormatter.formatPkr(effectiveMap[ym] ?: 0L)})"
                }
                "$firstPart, +${sortedMonths.size - 5} more"
            }
            effects.add("Back-payment for ${sortedMonths.size} month(s): $previewList")
            effects.add("Total back-payment: ${CurrencyFormatter.formatPkr(totalBackPayment)}")
            if (totalBackPayment > 0L) {
                val accountLabel = if (paymentMethod == PaymentMethod.CASH) "Cash" else "Bank"
                effects.add("$accountLabel will increase by ${CurrencyFormatter.formatPkr(totalBackPayment)} (${paymentMethod.displayName})")
            } else {
                effects.add("No back-payment will be recorded.")
            }
        }
        effects.add("Monthly contributions will resume starting ${DateUtils.formatYearMonth(resumeMonth)} at ${CurrencyFormatter.formatPkr(resumeRate)}/month")
        effects.add("Past settled records before exit remain unchanged")

        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Reactivate Exited Member",
            confirmLabel = if (totalBackPayment > 0L) "Collect & reactivate" else "Reactivate member",
            targetSummary = "${member.fullName} • ${member.phoneNumber} • Exited $exitLabel",
            effects = effects,
            refusalReason = if (member.isActive) "Member is already active." else null
        )
    }

    suspend fun previewChangeMonthlyAmount(newAmount: Long, effectiveFromMonth: String): DestructivePreview = withContext(Dispatchers.IO) {
        val currentRate = getRateForMonth(effectiveFromMonth)
        val futureUnpaidCount = contributionDao.countFutureUnpaidFromMonth(effectiveFromMonth)
        val monthLabel = DateUtils.formatYearMonth(effectiveFromMonth)

        val refusal = if (newAmount <= 0L) "Contribution amount must be greater than 0." else null
        val effects = buildList {
            if (contributionRateDao.countRates() == 0) {
                val nowRate = getRateForMonth(DateUtils.getCurrentYearMonth())
                add("Historical base rate of ${CurrencyFormatter.formatPkr(nowRate)} will be preserved for earlier months")
            }
            add("Committee monthly contribution changes from ${CurrencyFormatter.formatPkr(currentRate)} to ${CurrencyFormatter.formatPkr(newAmount)} starting $monthLabel")
            add("$futureUnpaidCount existing unpaid contribution row(s) from $monthLabel onward will be updated")
            add("Already-paid months and months before $monthLabel will stay unchanged")
        }

        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Change Monthly Contribution Rate",
            confirmLabel = "Apply new rate",
            targetSummary = "Monthly Rate — ${CurrencyFormatter.formatPkr(currentRate)} → ${CurrencyFormatter.formatPkr(newAmount)} • Effective $monthLabel",
            effects = effects,
            refusalReason = refusal
        )
    }

    suspend fun previewSettleMemberExit(memberId: Long, paymentMethod: PaymentMethod): DestructivePreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId)
            ?: return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_2,
                title = "Confirm Exit & Settlement",
                confirmLabel = "Confirm exit & settle",
                targetSummary = "Member #$memberId",
                effects = emptyList(),
                refusalReason = "Member not found."
            )
        val settlement = getMemberSettlementPreview(memberId)
        val treasury = treasuryDao.getTreasurySync() ?: TreasuryEntity()
        val accountLabel = if (paymentMethod == PaymentMethod.CASH) "Cash" else "Bank"
        val avail = if (paymentMethod == PaymentMethod.CASH) treasury.cashBalance else treasury.bankBalance

        var refusalReason: String? = if (!member.isActive) "Member has already exited." else null
        val effects = mutableListOf<String>()

        if (settlement.activeLoan != null && settlement.outstandingLoan > 0L) {
            effects.add("${member.fullName}'s loan (${CurrencyFormatter.formatPkr(settlement.outstandingLoan)} outstanding) will be marked completed & settled on exit")
        }
        when {
            settlement.net > 0L -> {
                if (refusalReason == null && avail < settlement.net) {
                    refusalReason = "Insufficient funds in $accountLabel to process exit refund: available ${CurrencyFormatter.formatPkr(avail)}, required ${CurrencyFormatter.formatPkr(settlement.net)}"
                }
                effects.add("$accountLabel will decrease by ${CurrencyFormatter.formatPkr(settlement.net)} (exit refund)")
            }
            settlement.net < 0L -> {
                val shortfall = -settlement.net
                effects.add("$accountLabel will increase by ${CurrencyFormatter.formatPkr(shortfall)} (shortfall collected)")
            }
            else -> {
                effects.add("No Cash or Bank transfer needed (contributions cover remaining balance)")
            }
        }
        effects.add("${member.fullName} will be marked Exited (Inactive) and future unpaid rows removed")
        effects.add("Unsettled contributions (${CurrencyFormatter.formatPkr(settlement.totalUnsettledContributionsPaid)}) will be locked as settled")

        DestructivePreview(
            level = ConfirmLevel.LEVEL_2,
            title = "Confirm Member Exit & Settlement",
            confirmLabel = "Confirm exit & settle",
            targetSummary = "Exit Settlement — ${member.fullName} • Contributions ${CurrencyFormatter.formatPkr(settlement.totalUnsettledContributionsPaid)} vs Loan ${CurrencyFormatter.formatPkr(settlement.outstandingLoan)}",
            effects = effects,
            refusalReason = refusalReason
        )
    }

    suspend fun previewRestoreBackup(jsonString: String, documentCount: Int = 0): DestructivePreview = withContext(Dispatchers.IO) {
        val currentMemberCount = memberDao.getAllMembers().first().size
        val currentTxCount = transactionDao.getAllTransactions().first().size
        val parsed = validateAndParseBackupJson(jsonString, context = null)

        if (parsed.isFailure) {
            return@withContext DestructivePreview(
                level = ConfirmLevel.LEVEL_2,
                title = "Restore Backup Data",
                confirmLabel = "Restore backup",
                targetSummary = "Selected backup file",
                effects = emptyList(),
                refusalReason = parsed.exceptionOrNull()?.message ?: "Invalid backup file.",
                supportsBackupFirst = false
            )
        }

        val payload = parsed.getOrThrow()
        val backupDate = if (payload.timestamp > 0L) DateUtils.formatDateTime(payload.timestamp) else "Unknown date"
        val effects = mutableListOf(
            "ALL current data on this phone ($currentMemberCount members, $currentTxCount ledger entries) will be permanently replaced",
            "Backup data will be restored: ${payload.members.size} members, ${payload.loans.size} loans, ${payload.transactions.size} ledger entries"
        )
        if (documentCount > 0) {
            effects.add("$documentCount member document image(s) (and any attached loan scans) from the ZIP archive will be restored")
        }

        DestructivePreview(
            level = ConfirmLevel.LEVEL_2,
            title = "Overwrite All Data with Backup",
            confirmLabel = "Restore backup",
            targetSummary = "Welfare Fund Backup (v${payload.version}) • Exported $backupDate",
            effects = effects,
            refusalReason = null,
            supportsBackupFirst = true
        )
    }

    suspend fun previewRemoveMemberDocument(memberId: Long): DestructivePreview = withContext(Dispatchers.IO) {
        val member = memberDao.getMemberById(memberId)
        val name = member?.fullName ?: "Member #$memberId"
        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Remove Scanned Joining Form",
            confirmLabel = "Remove document",
            targetSummary = "Joining Form Scan • $name",
            effects = listOf(
                "Remove the scanned joining form? The file will be deleted from this phone.",
                "$name's profile will no longer have a joining form attached"
            ),
            refusalReason = if (member?.documentScanUri.isNullOrBlank()) "No document scan is attached." else null
        )
    }

    suspend fun previewRemoveLoanDocument(loanId: Long): DestructivePreview = withContext(Dispatchers.IO) {
        val loan = loanDao.getLoanById(loanId)
        val member = loan?.let { memberDao.getMemberById(it.memberId) }
        val memberName = member?.fullName ?: loan?.let { "Member #${it.memberId}" } ?: "Loan #$loanId"
        DestructivePreview(
            level = ConfirmLevel.LEVEL_1,
            title = "Remove Signed Loan Form",
            confirmLabel = "Remove document",
            targetSummary = "Signed Loan Form #$loanId • $memberName",
            effects = listOf(
                "Remove the signed loan form scan? The file will be deleted from this phone.",
                "Loan #$loanId will no longer have a signed form attached"
            ),
            refusalReason = if (loan?.documentScanUri.isNullOrBlank()) "No signed loan form scan is attached." else null
        )
    }
}
