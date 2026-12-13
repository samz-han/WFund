package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.LoanEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans ORDER BY loanDate DESC")
    fun getAllLoans(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE status = 'ACTIVE' ORDER BY loanDate DESC")
    fun getActiveLoans(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE status = 'COMPLETED' ORDER BY loanDate DESC")
    fun getCompletedLoans(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE memberId = :memberId ORDER BY loanDate DESC")
    fun getLoansForMember(memberId: Long): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE memberId = :memberId AND status = 'ACTIVE'")
    fun getActiveLoansForMember(memberId: Long): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE id = :id")
    suspend fun getLoanById(id: Long): LoanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLoan(loan: LoanEntity): Long

    @Update
    suspend fun updateLoan(loan: LoanEntity)

    @Query("DELETE FROM loans WHERE id = :id")
    suspend fun deleteLoan(id: Long)

    @Query("SELECT SUM(loanAmount - totalRepaid) FROM loans WHERE status = 'ACTIVE'")
    fun getTotalOutstandingLoans(): Flow<Long?>

    @Query("SELECT SUM(loanAmount - totalRepaid) FROM loans WHERE memberId = :memberId AND status = 'ACTIVE'")
    fun getMemberOutstandingLoan(memberId: Long): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(loans: List<LoanEntity>)

    @Query("DELETE FROM loans")
    suspend fun deleteAll()
}
