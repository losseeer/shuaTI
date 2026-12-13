package com.shua.ti.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class BackupQuestion(
    val stem: String,
    @SerialName("option_a") val optionA: String,
    @SerialName("option_b") val optionB: String,
    @SerialName("option_c") val optionC: String,
    @SerialName("option_d") val optionD: String,
    val answer: String,
    val position: Int,
    /** 0.1.1 及更早的备份没有该字段，缺省为空串。 */
    val explanation: String = "",
)

@Serializable
data class BackupRecord(
    @SerialName("round_no") val roundNo: Int,
    /** 用题目的 position 定位，而不是旧库的 question_id：还原后自增 ID 会变。 */
    @SerialName("position") val position: Int,
    @SerialName("chosen_option") val chosenOption: String,
    @SerialName("is_correct") val isCorrect: Boolean,
    @SerialName("answered_at") val answeredAt: Long,
    /** 缺省 NORMAL；旧备份没有该字段，还原后按顺序轮处理。 */
    @SerialName("round_kind") val roundKind: String = "NORMAL",
)

@Serializable
data class BackupProgress(
    @SerialName("completed_rounds") val completedRounds: Int,
    @SerialName("next_round_start") val nextRoundStart: Int,
    @SerialName("last_round_size") val lastRoundSize: Int,
    @SerialName("updated_at") val updatedAt: Long,
)

@Serializable
data class BackupBank(
    @SerialName("source_file_name") val sourceFileName: String,
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("imported_at") val importedAt: Long,
    val questions: List<BackupQuestion>,
    val progress: BackupProgress? = null,
    val records: List<BackupRecord> = emptyList(),
    /** 收藏与移出按 position 定位；v1 备份缺这两个字段，缺省为空、不阻塞还原。 */
    @SerialName("favorites") val favorites: List<Int> = emptyList(),
    @SerialName("exclusions") val exclusions: List<Int> = emptyList(),
)

@Serializable
data class BackupPayload(
    @SerialName("backup_type") val backupType: String = BACKUP_TYPE,
    @SerialName("format_version") val formatVersion: Int = FORMAT_VERSION,
    @SerialName("exported_at") val exportedAt: Long,
    val banks: List<BackupBank>,
) {
    companion object {
        const val BACKUP_TYPE = "shuati_backup"

        /** 备份格式版本；v2 增加 favorites / exclusions。 */
        const val FORMAT_VERSION = 2
    }
}

sealed interface DecodeOutcome {
    data class Ok(val payload: BackupPayload) : DecodeOutcome
    data class Err(val message: String) : DecodeOutcome
}

/** 只处理备份格式；不做版本预检，结构不符即报 E_RESTORE_PARSE_FAILED。 */
object BackupCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(payload: BackupPayload): String =
        json.encodeToString(BackupPayload.serializer(), payload)

    /** 只看顶层 backup_type 供导入入口分流；完整校验交给 [decode]。 */
    fun looksLikeBackup(content: String): Boolean = runCatching {
        val root = json.parseToJsonElement(content) as? JsonObject
        root?.get("backup_type")?.jsonPrimitive?.contentOrNull == BackupPayload.BACKUP_TYPE
    }.getOrDefault(false)

    fun decode(content: String): DecodeOutcome {
        val payload = try {
            json.decodeFromString<BackupPayload>(content)
        } catch (e: Exception) {
            return DecodeOutcome.Err("备份文件无法解析：${e.message ?: "格式不符"}")
        }
        if (payload.backupType != BackupPayload.BACKUP_TYPE) {
            return DecodeOutcome.Err("不是本 App 的备份文件")
        }
        if (payload.banks.isEmpty()) {
            return DecodeOutcome.Err("备份里没有题库")
        }
        payload.banks.forEachIndexed { index, bank ->
            val no = index + 1
            if (bank.questions.isEmpty()) {
                return DecodeOutcome.Err("第 $no 个题库没有题目")
            }
            bank.questions.forEachIndexed { qIndex, q ->
                if (q.answer !in setOf("A", "B", "C", "D")) {
                    return DecodeOutcome.Err(
                        "第 $no 个题库的第 ${qIndex + 1} 题答案非法：${q.answer}",
                    )
                }
            }
        }
        return DecodeOutcome.Ok(payload)
    }
}
