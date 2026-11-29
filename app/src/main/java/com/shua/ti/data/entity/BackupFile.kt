package com.shua.ti.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 导出文件索引；文件本体由用户保管，列表不暴露 content uri。 */
@Entity(
    tableName = "backup_file",
    indices = [Index(value = ["exported_at"])],
)
data class BackupFile(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "backup_id")
    val backupId: Long = 0,
    @ColumnInfo(name = "file_uri")
    val fileUri: String,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "question_count")
    val questionCount: Int,
    @ColumnInfo(name = "round_count")
    val roundCount: Int,
    @ColumnInfo(name = "exported_at")
    val exportedAt: Long,
)
