package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.TreasuryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TreasuryDao {
    @Query("SELECT * FROM treasury WHERE id = 1 LIMIT 1")
    fun getTreasury(): Flow<TreasuryEntity?>

    @Query("SELECT * FROM treasury WHERE id = 1 LIMIT 1")
    suspend fun getTreasurySync(): TreasuryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(treasury: TreasuryEntity)

    @Update
    suspend fun update(treasury: TreasuryEntity)

    @Query("DELETE FROM treasury")
    suspend fun deleteAll()
}
