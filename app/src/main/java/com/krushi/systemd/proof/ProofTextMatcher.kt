package com.krushi.systemd.proof

import com.krushi.systemd.config.SystemDConfig

data class ProofOcrEvaluation(
    val passed: Boolean,
    val wordCount: Int,
    val matchedKeyword: String?,
    val expectedKeywords: List<String>,
    val failureReason: String?
)

/**
 * Pure word-count and task-keyword matcher for offline ML Kit OCR output.
 */
object ProofTextMatcher {

    private val WORD_REGEX = Regex("[\\p{L}\\p{N}]+")

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "into", "onto",
        "your", "our", "not", "are", "was", "were", "you", "all", "can", "will",
        "has", "have", "had", "but", "out", "new", "use", "using", "study",
        "complete", "finish", "review", "read", "work", "task", "tasks",
        "of", "to", "in", "on", "at", "by", "is", "as", "it", "an", "or", "be", "do", "my"
    )

    fun extractWords(text: String): List<String> =
        WORD_REGEX.findAll(text)
            .map { it.value.lowercase() }
            .filter { it.isNotEmpty() }
            .toList()

    fun extractTaskKeywords(taskTitles: List<String>): List<String> {
        val filtered = LinkedHashSet<String>()
        val fallbackShort = LinkedHashSet<String>()

        for (title in taskTitles) {
            for (token in extractWords(title)) {
                if (token.length >= 2) {
                    fallbackShort.add(token)
                }
                if (token.length >= 3 && token !in STOP_WORDS) {
                    filtered.add(token)
                }
            }
        }

        if (filtered.isNotEmpty()) return filtered.toList()
        return fallbackShort.filter { it !in STOP_WORDS }.ifEmpty { fallbackShort.toList() }
    }

    fun evaluateOcrText(
        recognizedText: String,
        taskTitles: List<String>,
        minWords: Int = SystemDConfig.OCR_MIN_WORDS,
        checkKeyword: Boolean = SystemDConfig.OCR_KEYWORD_CHECK_ENABLED
    ): ProofOcrEvaluation {
        val ocrWords = extractWords(recognizedText)
        val wordCount = ocrWords.size
        val keywords = extractTaskKeywords(taskTitles)

        if (wordCount < minWords) {
            return ProofOcrEvaluation(
                passed = false,
                wordCount = wordCount,
                matchedKeyword = null,
                expectedKeywords = keywords,
                failureReason = "Only $wordCount words recognized (need at least $minWords). Capture clearer study notes or a brighter shot."
            )
        }

        if (!checkKeyword || keywords.isEmpty()) {
            return ProofOcrEvaluation(
                passed = true,
                wordCount = wordCount,
                matchedKeyword = null,
                expectedKeywords = keywords,
                failureReason = null
            )
        }

        val normalizedFull = ocrWords.joinToString(separator = "")
        val matched = keywords.firstOrNull { kw ->
            ocrWords.any { token ->
                token == kw ||
                    (kw.length >= 4 && (token.contains(kw) || (token.length >= 4 && kw.contains(token))))
            } || (kw.length >= 4 && normalizedFull.contains(kw))
        }

        return if (matched != null) {
            ProofOcrEvaluation(
                passed = true,
                wordCount = wordCount,
                matchedKeyword = matched,
                expectedKeywords = keywords,
                failureReason = null
            )
        } else {
            ProofOcrEvaluation(
                passed = false,
                wordCount = wordCount,
                matchedKeyword = null,
                expectedKeywords = keywords,
                failureReason = "Found $wordCount words, but missing a keyword from: ${keywords.take(4).joinToString(", ")}."
            )
        }
    }
}
