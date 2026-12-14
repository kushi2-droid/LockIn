package com.krushi.systemd.proof

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProofTextMatcherTest {

    @Test
    fun rejectsBelowMinimumWordCountEvenWhenKeywordMatches() {
        val eval = ProofTextMatcher.evaluateOcrText(
            recognizedText = "Calculus derivatives chain rule product rule limit",
            taskTitles = listOf("Study calculus derivatives")
        )
        assertFalse(eval.passed)
        assertEquals(7, eval.wordCount)
        assertNotNull(eval.failureReason)
    }

    @Test
    fun requiresMatchingTaskKeywordWhenEnabled() {
        val text16Words = "Newton second law force equals mass times acceleration conservation of momentum impulse kinetic energy potential energy"
        val wrongTask = ProofTextMatcher.evaluateOcrText(
            recognizedText = text16Words,
            taskTitles = listOf("Complete organic chemistry worksheet"),
            checkKeyword = true
        )
        assertFalse(wrongTask.passed)
        assertTrue(wrongTask.wordCount >= 15)
        assertNull(wrongTask.matchedKeyword)

        val rightTask = ProofTextMatcher.evaluateOcrText(
            recognizedText = text16Words,
            taskTitles = listOf("Finish physics momentum problems"),
            checkKeyword = true
        )
        assertTrue(rightTask.passed)
        assertEquals("momentum", rightTask.matchedKeyword)
    }

    @Test
    fun keywordCheckToggleAllowsDisablingKeywordRequirementCleanly() {
        val notes = "One two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen"
        val relaxed = ProofTextMatcher.evaluateOcrText(
            recognizedText = notes,
            taskTitles = listOf("Calculus"),
            checkKeyword = false
        )
        assertTrue(relaxed.passed)
        assertNull(relaxed.failureReason)
    }
}
