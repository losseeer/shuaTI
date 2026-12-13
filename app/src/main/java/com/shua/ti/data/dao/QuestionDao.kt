package com.shua.ti.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.shua.ti.data.entity.Question

@Dao
interface QuestionDao {

    @Insert
    suspend fun insertAll(questions: List<Question>): List<Long>

    @Query(
        "SELECT * FROM question WHERE bank_id = :bankId " +
            "ORDER BY position ASC LIMIT :limit OFFSET :offset"
    )
    suspend fun page(bankId: Long, limit: Int, offset: Int): List<Question>

    @Query("SELECT COUNT(*) FROM question WHERE bank_id = :bankId")
    suspend fun countByBank(bankId: Long): Int

    @Query("SELECT COUNT(*) FROM question WHERE bank_id = :bankId AND position >= :startPosition")
    suspend fun countFrom(bankId: Long, startPosition: Int): Int

    @Query(
        "SELECT * FROM question WHERE bank_id = :bankId AND position >= :startPosition " +
            "ORDER BY position ASC LIMIT :limit"
    )
    suspend fun pageFrom(bankId: Long, startPosition: Int, limit: Int): List<Question>


    @Query("SELECT * FROM question WHERE question_id IN (:questionIds)")
    suspend fun findByIds(questionIds: List<Long>): List<Question>

    @Query("DELETE FROM question WHERE bank_id = :bankId AND question_id = :questionId")
    suspend fun deleteById(bankId: Long, questionId: Long)
}
