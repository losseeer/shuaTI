package com.shua.ti.domain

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

    @Test
    fun `empty inputs produce empty union`() {
        assertTrue(ReviewService.mergeSpecial(emptyList(), emptyList()).isEmpty())
    }
}
