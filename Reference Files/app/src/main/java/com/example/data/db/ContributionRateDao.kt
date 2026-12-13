package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.model.ContributionRateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ContributionRateDao {
    @Query("SELECT * FROM contribution_rates ORDER BY effectiveFromMonth DESC, id DESC")
    fun getAllRates(): Flow<List<ContributionRateEntity>>

    @Query("SELECT * FROM contribution_rates WHERE effectiveFromMonth <= :yearMonth ORDER BY effectiveFromMonth DESC, id DESC LIMIT 1")
    suspend fun getRateForMonth(yearMonth: String): ContributionRateEntity?

    @Query("SELECT * FROM contribution_rates ORDER BY effectiveFromMonth DESC, id DESC LIMIT 1")
    fun getLatestRate(): Flow<ContributionRateEntity?>

    @Query("SELECT * FROM contribution_rates ORDER BY effectiveFromMonth DESC, id DESC LIMIT 1")
    suspend fun getLatestRateSync(): ContributionRateEntity?

    @Query("SELECT * FROM contribution_rates ORDER BY effectiveFromMonth ASC, id DESC LIMIT 1")
    suspend fun getEarliestRateSync(): ContributionRateEntity?

    @Query("SELECT COUNT(*) FROM contribution_rates")
    suspend fun countRates(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRate(rate: ContributionRateEntity): Long

    @Query("DELETE FROM contribution_rates")
    suspend fun deleteAll()
}
