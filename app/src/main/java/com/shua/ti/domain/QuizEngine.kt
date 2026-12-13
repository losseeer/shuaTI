package com.shua.ti.domain

import androidx.room.withTransaction
import com.shua.ti.data.AppDatabase
import com.shua.ti.data.dao.AnswerRecordDao
import com.shua.ti.data.dao.PracticeProgressDao
import com.shua.ti.data.dao.QuestionBankDao
import com.shua.ti.data.dao.QuestionDao
import com.shua.ti.data.entity.AnswerRecord
import com.shua.ti.data.entity.PracticeProgress
import com.shua.ti.data.entity.Question

enum class QuizErrorCode {
    EMPTY_BANK,
    DOUBLE_SUBMIT,
    WRITE_FAILED,
    BANK_DELETED,
}

/** 轮次类型；SPECIAL/REPLAY 不推进顺序进度，但轮次号与记录照常。 */
enum class RoundKind { NORMAL, SPECIAL, REPLAY }

sealed interface RoundStart {
    data class Started(
        val bankId: Long,
        val roundNo: Int,
        val requestedSize: Int,
        val actualSize: Int,
        val questions: List<Question>,
    ) : RoundStart {
        val insufficient: Boolean get() = actualSize < requestedSize
    }

    data class Failed(val code: QuizErrorCode, val message: String) : RoundStart
}

sealed interface SubmitResult {
    /** 有未作答题，等用户确认；确认后带 confirmed = true 重新提交。 */
    data class NeedConfirm(val unanswered: Int) : SubmitResult

    data class Graded(
        val bankId: Long,
        val roundNo: Int,
        val correct: Int,
        val size: Int,
        val rows: List<GradedRow>,
        val nextRoundStart: Int,
        val roundKind: RoundKind = RoundKind.NORMAL,
    ) : SubmitResult

    data class Failed(val code: QuizErrorCode, val message: String) : SubmitResult
}

/** 一轮一存、重复交卷幂等、未作答先确认、写入失败不静默（IF-002/IF-003）。 */
class QuizEngine(
    private val db: AppDatabase,
    private val bankDao: QuestionBankDao,
    private val questionDao: QuestionDao,
    private val answerRecordDao: AnswerRecordDao,
    private val progressDao: PracticeProgressDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun startRound(bankId: Long, requestedSize: Int): RoundStart {
        if (bankDao.findById(bankId) == null) {
            return RoundStart.Failed(QuizErrorCode.EMPTY_BANK, "题库不存在或已删除")
        }

        val count = questionDao.countByBank(bankId)
        if (count == 0) {
            return RoundStart.Failed(QuizErrorCode.EMPTY_BANK, "题库中没有题目")
        }

        val progress = progressDao.find(bankId)
        val startPosition = (progress?.nextRoundStart ?: 1).coerceAtLeast(1)
        val remaining = questionDao.countFrom(bankId, startPosition)
        if (remaining <= 0) {
            return RoundStart.Failed(QuizErrorCode.EMPTY_BANK, "该题库已刷完")
        }

        val actual = minOf(requestedSize, remaining)
        val questions = questionDao.pageFrom(bankId, startPosition, actual)
        val roundNo = (progress?.completedRounds ?: 0) + 1
        return RoundStart.Started(
            bankId = bankId,
            roundNo = roundNo,
            requestedSize = requestedSize,
            actualSize = actual,
            questions = questions,
        )
    }

    /** 按给定题目集合开轮；顺序进度是否推进由交卷时的类型决定。 */
    suspend fun startRoundFromQuestions(
        bankId: Long,
        questions: List<Question>,
    ): RoundStart {
        if (bankDao.findById(bankId) == null) {
            return RoundStart.Failed(QuizErrorCode.EMPTY_BANK, "题库不存在或已删除")
        }
        if (questions.isEmpty()) {
            return RoundStart.Failed(QuizErrorCode.EMPTY_BANK, "没有可刷的题")
        }
        val progress = progressDao.find(bankId)
        val roundNo = (progress?.completedRounds ?: 0) + 1
        return RoundStart.Started(
            bankId = bankId,
            roundNo = roundNo,
            requestedSize = questions.size,
            actualSize = questions.size,
            questions = questions,
        )
    }

    suspend fun submit(
        bankId: Long,
        roundNo: Int,
        questions: List<Question>,
        answers: Map<Long, String>,
        confirmedUnanswered: Boolean,
        kind: RoundKind = RoundKind.NORMAL,
    ): SubmitResult {
        if (bankDao.findById(bankId) == null) {
            return SubmitResult.Failed(QuizErrorCode.BANK_DELETED, "题库已删除，本轮作废")
        }

        val existing = answerRecordDao.countRound(bankId, roundNo)
        if (existing > 0) {
            return SubmitResult.Failed(QuizErrorCode.DOUBLE_SUBMIT, "本轮已交卷，结果不变")
        }

        val grade = QuizGrader.grade(questions, answers)
        if (grade.unanswered > 0 && !confirmedUnanswered) {
            return SubmitResult.NeedConfirm(grade.unanswered)
        }

        val now = clock()
        return try {
            val advance = kind == RoundKind.NORMAL
            db.withTransaction {
                answerRecordDao.insertAll(
                    grade.rows.map { row ->
                        AnswerRecord(
                            bankId = bankId,
                            roundNo = roundNo,
                            questionId = row.questionId,
                            chosenOption = row.chosen,
                            isCorrect = row.correct,
                            answeredAt = now,
                            roundKind = kind.name,
                        )
                    },
                )
                val previous = progressDao.find(bankId)
                val currentStart = previous?.nextRoundStart ?: 1
                // 按最后一题的 position + 1 推进，题目被移除留下空档时不会重复或跳过。
                val lastPosition = questions.maxOfOrNull { it.position } ?: (currentStart - 1)
                val nextStart = if (advance) maxOf(currentStart, lastPosition + 1) else currentStart
                progressDao.upsert(
                    PracticeProgress(
                        bankId = bankId,
                        completedRounds = roundNo,
                        nextRoundStart = nextStart,
                        lastRoundSize = questions.size,
                        updatedAt = now,
                    ),
                )
                nextStart
            }.let { nextStart ->
                SubmitResult.Graded(
                    bankId = bankId,
                    roundNo = roundNo,
                    correct = grade.correct,
                    size = questions.size,
                    rows = grade.rows,
                    nextRoundStart = nextStart,
                    roundKind = kind,
                )
            }
        } catch (e: Exception) {
            SubmitResult.Failed(
                QuizErrorCode.WRITE_FAILED,
                "本机存储写入失败：${e.message ?: "未知原因"}",
            )
        }
    }

    /** 删除题库并显式清记录与进度；外键已 CASCADE，保留显式删除以表达语义。 */
    suspend fun deleteBank(bankId: Long) {
        db.withTransaction {
            answerRecordDao.deleteByBank(bankId)
            progressDao.delete(bankId)
            bankDao.deleteById(bankId)
        }
    }
}
