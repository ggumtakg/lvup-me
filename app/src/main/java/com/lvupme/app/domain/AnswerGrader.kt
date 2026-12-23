package com.lvupme.app.domain

import kotlin.math.min

data class LocalGradeResult(
    val isCorrect: Boolean,
    val confidence: Float, // 1.0 = exact, 0.85 = typo tolerance, 0.0 = wrong
    val shouldOfferAiRecheck: Boolean,
    val wordCountExceeded: Boolean = false
)

/**
 * Local instant grader for <=3-word short answer and multiple-choice questions.
 * - Preserves decimals ("3.14" != "314") and programming syntax ("(1, 2)" != "[1, 2]", "run()" != "run").
 * - Strips only outer wrapping quotes/backticks and trailing natural-language sentence terminators.
 * - Restricts Levenshtein typo tolerance strictly to pure natural-language words (length >= 5).
 */
object AnswerGrader {
    const val MAX_SHORT_ANSWER_WORDS = 3

    private val PURE_WORD_REGEX = Regex("^[a-z가-힣]+$")
    private val TRAILING_SENTENCE_PUNCT_REGEX = Regex("(?<=[\\p{L}])[.!,]+$")
    private val SEPARATED_DIGITS_REGEX = Regex("\\d\\s+\\d")

    fun countWords(input: String): Int {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return 0
        return trimmed.split(Regex("\\s+")).size
    }

    /**
     * Dynamically allows >=3 words if AI generated a longer expected answer or accepted synonym,
     * preventing UI soft-locks while normally keeping the 3-word cap.
     */
    fun maxAllowedWords(expectedAnswer: String, acceptedAnswers: List<String> = emptyList()): Int {
        val acceptedMax = acceptedAnswers.maxOfOrNull { countWords(it) } ?: 0
        return maxOf(MAX_SHORT_ANSWER_WORDS, countWords(expectedAnswer), acceptedMax)
    }

    private fun collapseWhitespaceAndQuotes(raw: String): String {
        return raw.trim()
            .replace('\u3000', ' ')
            .replace('‘', '\'')
            .replace('’', '\'')
            .replace('“', '"')
            .replace('”', '"')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun normalize(raw: String): String {
        val collapsed = collapseWhitespaceAndQuotes(raw).lowercase()
        if (collapsed.isEmpty()) return ""

        val unwrapped = if (
            collapsed.length >= 2 &&
            ((collapsed.startsWith("\"") && collapsed.endsWith("\"") && !collapsed.substring(1, collapsed.length - 1).contains('"')) ||
                (collapsed.startsWith("`") && collapsed.endsWith("`") && !collapsed.substring(1, collapsed.length - 1).contains('`')))
        ) {
            collapsed.substring(1, collapsed.length - 1).trim()
        } else {
            collapsed
        }

        val stripped = unwrapped
            .replace(TRAILING_SENTENCE_PUNCT_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return stripped.ifEmpty { collapsed }
    }

    /**
     * Compares a selected multiple-choice option against [expectedAnswer].
     * Prioritizes exact and case-insensitive choice matching over normalized matching so distinct
     * code/numeric distractors (e.g. "run()" vs "run", "'true'" vs "true", "FOO" vs "foo") never collide.
     */
    fun isMultipleChoiceMatch(
        selectedChoice: String,
        expectedAnswer: String,
        allChoices: List<String> = emptyList()
    ): Boolean {
        val cleanExpected = collapseWhitespaceAndQuotes(expectedAnswer)
        val cleanSelected = collapseWhitespaceAndQuotes(selectedChoice)
        if (cleanExpected.isEmpty() || cleanSelected.isEmpty()) return false

        if (allChoices.isNotEmpty()) {
            val cleanedChoices = allChoices.map { collapseWhitespaceAndQuotes(it) }
            if (cleanedChoices.any { it == cleanExpected }) {
                return cleanSelected == cleanExpected
            }
            if (cleanedChoices.any { it.equals(cleanExpected, ignoreCase = true) }) {
                return cleanSelected.equals(cleanExpected, ignoreCase = true)
            }
        } else if (cleanSelected == cleanExpected || cleanSelected.equals(cleanExpected, ignoreCase = true)) {
            return true
        }

        val normSelected = normalize(selectedChoice)
        val normExpected = normalize(expectedAnswer)
        return normSelected.isNotEmpty() && normSelected == normExpected
    }

    fun gradeShortAnswer(
        userInput: String,
        expectedAnswer: String,
        acceptedAnswers: List<String>
    ): LocalGradeResult {
        val normalizedInput = normalize(userInput)
        if (normalizedInput.isEmpty()) {
            return LocalGradeResult(isCorrect = false, confidence = 0f, shouldOfferAiRecheck = false)
        }

        val maxWords = maxAllowedWords(expectedAnswer, acceptedAnswers)
        val wordCountExceeded = countWords(userInput) > maxWords
        val targets = (listOf(expectedAnswer) + acceptedAnswers)
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .distinct()

        // 1. Exact match (with space-insensitive fallback only when it does not merge separate numbers)
        val inputHasSeparatedDigits = SEPARATED_DIGITS_REGEX.containsMatchIn(normalizedInput)
        val noSpaceInput = normalizedInput.replace(" ", "")
        for (target in targets) {
            if (normalizedInput == target) {
                return LocalGradeResult(
                    isCorrect = true,
                    confidence = 1.0f,
                    shouldOfferAiRecheck = false,
                    wordCountExceeded = wordCountExceeded
                )
            }
            if (!inputHasSeparatedDigits &&
                !SEPARATED_DIGITS_REGEX.containsMatchIn(target) &&
                noSpaceInput == target.replace(" ", "")
            ) {
                return LocalGradeResult(
                    isCorrect = true,
                    confidence = 1.0f,
                    shouldOfferAiRecheck = false,
                    wordCountExceeded = wordCountExceeded
                )
            }
        }

        // 2. Minor typo tolerance ONLY for pure natural-language words >= 6 chars (or >= 5 with matching first letter)
        if (PURE_WORD_REGEX.matches(normalizedInput)) {
            for (target in targets) {
                val eligibleLength = target.length >= 6 ||
                    (target.length == 5 && normalizedInput.firstOrNull() == target.firstOrNull())
                if (eligibleLength && PURE_WORD_REGEX.matches(target) && levenshtein(normalizedInput, target) <= 1) {
                    return LocalGradeResult(
                        isCorrect = true,
                        confidence = 0.85f,
                        shouldOfferAiRecheck = false,
                        wordCountExceeded = wordCountExceeded
                    )
                }
            }
        }

        // 3. Not matched locally -> mark wrong, offer AI recheck if non-trivial input
        return LocalGradeResult(
            isCorrect = false,
            confidence = 0f,
            shouldOfferAiRecheck = normalizedInput.length >= 2,
            wordCountExceeded = wordCountExceeded
        )
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
