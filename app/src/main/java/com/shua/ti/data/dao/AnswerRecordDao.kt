package com.shua.ti.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.shua.ti.data.entity.AnswerRecord

@Dao
interface AnswerRecordDao {

    /** 唯一索引 + REPLACE 保证同一轮重复交卷只有一条记录（AC-004）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<AnswerRecord>)

    @Query(
        "SELECT * FROM answer_record WHERE bank_id = :bankId " +
            "ORDER BY round_no DESC, question_id ASC"
    )
    suspend fun findAllByBank(bankId: Long): List<AnswerRecord>

    @Query("DELETE FROM answer_record WHERE bank_id = :bankId")
    suspend fun deleteByBank(bankId: Long)

    @Query("SELECT * FROM answer_record")
    suspend fun findAll(): List<AnswerRecord>

    @Query(
        "SELECT COUNT(*) FROM answer_record WHERE bank_id = :bankId AND round_no = :roundNo"
    )
    suspend fun countRound(bankId: Long, roundNo: Int): Int
}
