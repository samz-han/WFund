package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.ContributionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ContributionDao {
    @Query("SELECT * FROM contributions WHERE yearMonth = :yearMonth")
    fun getContributionsByMonth(yearMonth: String): Flow<List<ContributionEntity>>

    @Query("SELECT * FROM contributions WHERE memberId = :memberId ORDER BY yearMonth DESC")
    fun getContributionsForMember(memberId: Long): Flow<List<ContributionEntity>>

    @Query("SELECT * FROM contributions WHERE memberId = :memberId AND yearMonth = :yearMonth LIMIT 1")
    suspend fun getContribution(memberId: Long, yearMonth: String): ContributionEntity?

    @Query("SELECT * FROM contributions WHERE id = :id LIMIT 1")
    suspend fun getContributionById(id: Long): ContributionEntity?

    @Query("SELECT SUM(amountPaid) FROM contributions WHERE memberId = :memberId")
    fun getTotalContributionsForMember(memberId: Long): Flow<Long?>

    @Query("SELECT SUM(amountPaid) FROM contributions WHERE yearMonth = :yearMonth")
    fun getMonthTotalCollection(yearMonth: String): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContribution(contribution: ContributionEntity): Long

    @Update
    suspend fun updateContribution(contribution: ContributionEntity)

    @Query("DELETE FROM contributions WHERE id = :id")
    suspend fun deleteContribution(id: Long)

    @Query("SELECT * FROM contributions WHERE memberId = :memberId AND isSettled = 0 ORDER BY yearMonth ASC")
    suspend fun getUnsettledContributionsForMember(memberId: Long): List<ContributionEntity>

    @Query("SELECT SUM(amountPaid) FROM contributions WHERE memberId = :memberId AND isSettled = 0")
    suspend fun getUnsettledTotalPaidForMember(memberId: Long): Long?

    @Query("UPDATE contributions SET isSettled = 1 WHERE memberId = :memberId AND isSettled = 0")
    suspend fun markMemberContributionsSettled(memberId: Long)

    @Query("DELETE FROM contributions WHERE memberId = :memberId AND yearMonth >= :fromYearMonth AND amountPaid = 0")
    suspend fun deleteUnpaidContributionsFromMonth(memberId: Long, fromYearMonth: String)

    @Query("DELETE FROM contributions WHERE memberId = :memberId AND yearMonth < :dueFromMonth AND amountPaid = 0")
    suspend fun deleteUnpaidContributionsBeforeMonth(memberId: Long, dueFromMonth: String)

    @Query("SELECT memberId FROM contributions WHERE yearMonth = :yearMonth")
    suspend fun getMemberIdsWithContributionForMonth(yearMonth: String): List<Long>

    @Query("UPDATE contributions SET amountDue = :newAmount WHERE yearMonth >= :effectiveFromMonth AND amountPaid = 0")
    suspend fun updateFutureUnpaidAmountDue(effectiveFromMonth: String, newAmount: Long)

    @Query("SELECT COUNT(*) FROM contributions WHERE yearMonth >= :effectiveFromMonth AND amountPaid = 0")
    suspend fun countFutureUnpaidFromMonth(effectiveFromMonth: String): Int

    @Query("SELECT * FROM contributions")
    fun getAllContributions(): Flow<List<ContributionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(contributions: List<ContributionEntity>)

    @Query("DELETE FROM contributions")
    suspend fun deleteAll()
}
