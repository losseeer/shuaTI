package com.shua.ti.domain

import com.shua.ti.data.entity.AnswerRecord
import com.shua.ti.data.entity.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewServiceMergeTest {

    private fun q(id: Long) = Question(
        questionId = id,
        bankId = 1,
        stem = "第 $id 题",
        optionA = "A",
        optionB = "B",
        optionC = "C",
        optionD = "D",
        answer = "A",
        position = id.toInt(),
    )

    @Test
    fun `overlapping question appears once with both flags`() {
        val merged = ReviewService.mergeSpecial(
            wrong = listOf(q(1), q(2), q(3)),
            favorites = listOf(q(2), q(3), q(4)),
        )

        assertEquals(4, merged.size)
        assertEquals(listOf(1L, 2L, 3L, 4L), merged.map { it.question.questionId })

        val second = merged.first { it.question.questionId == 2L }
        assertTrue(second.inWrong)
        assertTrue(second.inFav)

        val onlyWrong = merged.first { it.question.questionId == 1L }
        assertTrue(onlyWrong.inWrong)
        assertFalse(onlyWrong.inFav)

        val onlyFav = merged.first { it.question.questionId == 4L }
        assertFalse(onlyFav.inWrong)
        assertTrue(onlyFav.inFav)
    }

    @Test
    fun `same question listed twice in wrong is deduplicated`() {
        val merged = ReviewService.mergeSpecial(
            wrong = listOf(q(1), q(1)),
            favorites = emptyList(),
        )
        assertEquals(1, merged.size)
    }

    private fun record(qid: Long, bankId: Long, correct: Boolean, at: Long) = AnswerRecord(
        bankId = bankId,
        roundNo = 1,
        questionId = qid,
        chosenOption = if (correct) "A" else "B",
        isCorrect = correct,
        answeredAt = at,
        roundKind = "NORMAL",
    )

    @Test
    fun `latest result merges across banks by question id`() {
        // 同题：普通库答错，之后特殊库答对 —— 必须取特殊库的最近一次（答对）。
        val latest = ReviewService.latestResultByQuestion(
            listOf(
                record(qid = 7, bankId = 1, correct = false, at = 100),
                record(qid = 7, bankId = 6, correct = true, at = 200),
            ),
        )
        assertEquals(true, latest[7])
    }

    @Test
    fun `later wrong answer overrides earlier correct one`() {
        val latest = ReviewService.latestResultByQuestion(
            listOf(
                record(qid = 3, bankId = 1, correct = true, at = 100),
                record(qid = 3, bankId = 6, correct = false, at = 300),
            ),
        )
        assertEquals(false, latest[3])
    }

    @Test
    fun `same timestamp falls back to round number`() {
        val latest = ReviewService.latestResultByQuestion(
            listOf(
                AnswerRecord(bankId = 1, roundNo = 1, questionId = 9, chosenOption = "B", isCorrect = false, answeredAt = 500),
                AnswerRecord(bankId = 1, roundNo = 2, questionId = 9, chosenOption = "A", isCorrect = true, answeredAt = 500),
            ),
        )
        assertEquals(true, latest[9])
    }

    @Test
    fun `empty inputs produce empty union`() {
        assertTrue(ReviewService.mergeSpecial(emptyList(), emptyList()).isEmpty())
    }
}
