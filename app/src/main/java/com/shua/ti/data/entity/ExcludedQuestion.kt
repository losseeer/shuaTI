package com.shua.ti.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** 手工移出错题集的题；推导时排除，否则再答错会重新入集。 */
@Entity(
    tableName = "excluded_question",
    primaryKeys = ["bank_id", "question_id"],
    foreignKeys = [
        ForeignKey(
            entity = QuestionBank::class,
            parentColumns = ["bank_id"],
            childColumns = ["bank_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["question_id"])],
)
data class ExcludedQuestion(
    @ColumnInfo(name = "bank_id")
    val bankId: Long,
    @ColumnInfo(name = "question_id")
    val questionId: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
