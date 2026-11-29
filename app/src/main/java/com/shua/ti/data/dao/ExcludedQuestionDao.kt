package com.shua.ti.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.shua.ti.data.entity.ExcludedQuestion

@Dao
interface ExcludedQuestionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(excluded: ExcludedQuestion)

    @Query("SELECT * FROM excluded_question")
    suspend fun findAll(): List<ExcludedQuestion>
}
