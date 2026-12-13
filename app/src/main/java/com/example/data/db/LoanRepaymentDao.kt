package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.model.LoanRepaymentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LoanRepaymentDao {
    @Query("SELECT * FROM loan_repayments WHERE loanId = :loanId ORDER BY repaymentDate DESC")
    fun getRepaymentsForLoan(loanId: Long): Flow<List<LoanRepaymentEntity>>

    @Query("SELECT * FROM loan_repayments WHERE memberId = :memberId ORDER BY repaymentDate DESC")
    fun getRepaymentsForMember(memberId: Long): Flow<List<LoanRepaymentEntity>>

    @Query("SELECT * FROM loan_repayments ORDER BY repaymentDate DESC")
    fun getAllRepayments(): Flow<List<LoanRepaymentEntity>>

    @Query("SELECT * FROM loan_repayments WHERE id = :id")
    suspend fun getRepaymentById(id: Long): LoanRepaymentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRepayment(repayment: LoanRepaymentEntity): Long

    @Query("SELECT * FROM loan_repayments WHERE loanId = :loanId ORDER BY repaymentDate DESC")
    suspend fun getRepaymentsForLoanSync(loanId: Long): List<LoanRepaymentEntity>

    @Query("DELETE FROM loan_repayments WHERE id = :id")
    suspend fun deleteRepayment(id: Long)

    @Query("DELETE FROM loan_repayments WHERE loanId = :loanId")
    suspend fun deleteByLoanId(loanId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(repayments: List<LoanRepaymentEntity>)

    @Query("DELETE FROM loan_repayments")
    suspend fun deleteAll()
}
