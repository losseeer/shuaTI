package com.shua.ti.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.shua.ti.data.entity.PracticeProgress

@Dao
interface PracticeProgressDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: PracticeProgress)

    @Query("SELECT * FROM practice_progress WHERE bank_id = :bankId")
    suspend fun find(bankId: Long): PracticeProgress?

    @Query("DELETE FROM practice_progress WHERE bank_id = :bankId")
    suspend fun delete(bankId: Long)
}
