package com.shua.ti.domain

import androidx.room.withTransaction
import com.shua.ti.data.AppDatabase
import com.shua.ti.data.dao.AnswerRecordDao
import com.shua.ti.data.dao.ExcludedQuestionDao
import com.shua.ti.data.dao.FavoriteDao
import com.shua.ti.data.dao.PracticeProgressDao
import com.shua.ti.data.dao.QuestionBankDao
import com.shua.ti.data.dao.QuestionDao
import com.shua.ti.data.entity.AnswerRecord
import com.shua.ti.data.entity.ExcludedQuestion
import com.shua.ti.data.entity.Favorite
import com.shua.ti.data.entity.Question
import com.shua.ti.data.entity.QuestionBank

/** 错题由记录推导（最近一次答错即入集，答对移出）；常驻错题库是 is_special 行，不参与导入去重/备份/删除。 */
class ReviewService(
    private val db: AppDatabase,
    private val bankDao: QuestionBankDao,
    private val questionDao: QuestionDao,
    private val answerRecordDao: AnswerRecordDao,
    private val progressDao: PracticeProgressDao,
    private val favoriteDao: FavoriteDao,
    private val excludedQuestionDao: ExcludedQuestionDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** 常驻错题库：不存在则创建，整个生命周期只有一行。 */
    suspend fun ensureSpecialBank(): QuestionBank =
        bankDao.findSpecial() ?: bankDao.insert(
            QuestionBank(
                sourceFileName = "错题与收藏题库",
                schemaVersion = 1,
                questionCount = 0,
                importedAt = clock(),
                isSpecial = true,
            ),
        ).let { bankDao.findSpecial()!! }

    /** 错题集：全部记录按 (bank_id, question_id) 取最近一次，答错且未被移出。 */
    suspend fun wrongQuestions(): List<Question> {
        val last = latestResults()
        val excluded = excludedIds()
        val wrongIds = last.filterValues { !it }
            .keys.filter { it !in excluded }
        if (wrongIds.isEmpty()) return emptyList()
        return questionDao.findByIds(wrongIds).sortedBy { it.questionId }
    }

    /** 当前收藏的题，按收藏时间先后。 */
    suspend fun favoriteQuestions(): List<Question> {
        val ids = favoriteDao.findAllIds()
        if (ids.isEmpty()) return emptyList()
        return questionDao.findByIds(ids)
            .sortedBy { ids.indexOf(it.questionId) }
    }

    /** @return true 表示现在是已收藏状态。 */
    suspend fun toggleFavorite(questionId: Long): Boolean = db.withTransaction {
        val existing = favoriteDao.findAllIds().contains(questionId)
        if (existing) {
            favoriteDao.deleteByQuestion(questionId)
            false
        } else {
            favoriteDao.insert(Favorite(questionId = questionId, createdAt = clock()))
            true
        }
    }

    /** 取消收藏；重复调用不改变结果（幂等）。 */
    suspend fun unfavorite(questionId: Long) {
        favoriteDao.deleteByQuestion(questionId)
    }

    /** 把题移出错题集：此后推导不再把它算作错题，即使将来再答错。 */
    suspend fun excludeFromWrong(questionId: Long) {
        val bankId = questionDao.findByIds(listOf(questionId)).firstOrNull()?.bankId ?: return
        excludedQuestionDao.insert(
            ExcludedQuestion(bankId = bankId, questionId = questionId, createdAt = clock()),
        )
    }

    /** 清空记录与进度，当前错题转为收藏；返回自动收藏题数。 */
    suspend fun clearProgress(bankId: Long): Int {
        return db.withTransaction {
            val last = latestResultsForBank(bankId)
            val excluded = excludedQuestionDao.findAll().map { it.questionId }.toSet()
            val existingFavs = favoriteDao.findAllIds().toSet()
            val candidates = last.filterValues { !it }
                .keys.filter { it !in excluded && it !in existingFavs }
            // 已移除的题仍在记录里，直接插收藏会违反外键，先按当前题目过滤。
            val existingIds = questionDao.findByIds(candidates).map { it.questionId }.toSet()
            val toFavor = candidates.filter { it in existingIds }
            toFavor.forEach { qid ->
                favoriteDao.insert(Favorite(questionId = qid, createdAt = clock()))
            }
            answerRecordDao.deleteByBank(bankId)
            progressDao.delete(bankId)
            toFavor.size
        }
    }

    /** 移除题目；作答记录保留，收藏随外键级联删除。 */
    suspend fun removeQuestion(bankId: Long, questionId: Long) {
        questionDao.deleteById(bankId, questionId)
    }

    /** 回看行；题目可能已移除，question 为 null 时界面显示占位。 */
    data class ReviewRow(
        val record: AnswerRecord,
        val question: Question?,
    )

    suspend fun roundRows(bankId: Long, roundNo: Int): List<ReviewRow> {
        val records = answerRecordDao.findAllByBank(bankId)
            .filter { it.roundNo == roundNo }
        val ids = records.map { it.questionId }
        val byId = if (ids.isEmpty()) emptyMap() else questionDao.findByIds(ids).associateBy { it.questionId }
        return records.map { ReviewRow(record = it, question = byId[it.questionId]) }
    }

    /** 特殊库取题：错题 + 收藏按题号去重；空列表表示无可刷。 */
    suspend fun specialRoundQuestions(rotateBy: Int = 0): List<Question> {
        val all = mergeSpecial(wrongQuestions(), favoriteQuestions()).map { it.question }
        if (all.isEmpty() || rotateBy <= 0) return all
        val offset = rotateBy % all.size
        return all.drop(offset) + all.take(offset)
    }

    /** 每题最近一次作答结果；按 questionId 跨库归并（同题在特殊库与源库各有一条记录）。 */
    private suspend fun latestResults(): Map<Long, Boolean> =
        latestResultByQuestion(answerRecordDao.findAll())

    private suspend fun latestResultsForBank(bankId: Long): Map<Long, Boolean> {
        val last = HashMap<Long, Boolean>()
        answerRecordDao.findAllByBank(bankId)
            .sortedWith(compareBy({ it.questionId }, { it.answeredAt }, { it.roundNo }))
            .forEach { last[it.questionId] = it.isCorrect }
        return last
    }

    /** 手工移出的题按 questionId 排除；存量行的 bank_id 可能是特殊库，不参与比对。 */
    private suspend fun excludedIds(): Set<Long> =
        excludedQuestionDao.findAll().map { it.questionId }.toSet()

    /** 错题与收藏的并集项：同一题只出现一次，两个标记可同时为 true。 */
    data class SpecialEntry(
        val question: Question,
        val inWrong: Boolean,
        val inFav: Boolean,
    )

    companion object {
        /**
         * 每道题最近一次作答结果：按 questionId 跨库归并。
         * 同一题可能在源库与特殊库各有一条记录，必须取全局最近一次。
         */
        fun latestResultByQuestion(records: List<AnswerRecord>): Map<Long, Boolean> {
            val last = HashMap<Long, Boolean>()
            records
                .sortedWith(compareBy({ it.questionId }, { it.answeredAt }, { it.roundNo }))
                .forEach { last[it.questionId] = it.isCorrect }
            return last
        }

        /** 并集去重：错题与收藏重叠的题只保留一条，两个标记都置 true。 */
        fun mergeSpecial(wrong: List<Question>, favorites: List<Question>): List<SpecialEntry> {
            val wrongIds = wrong.map { it.questionId }.toSet()
            val favIds = favorites.map { it.questionId }.toSet()
            return (wrong + favorites)
                .distinctBy { it.questionId }
                .sortedBy { it.questionId }
                .map { q ->
                    SpecialEntry(
                        question = q,
                        inWrong = q.questionId in wrongIds,
                        inFav = q.questionId in favIds,
                    )
                }
        }
    }
}
