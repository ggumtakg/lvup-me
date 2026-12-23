package com.lvupme.app.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal object GeminiResponseParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Serializable
    data class ContentObj(
        val role: String? = null,
        val parts: List<PartObj> = emptyList()
    )

    @Serializable
    data class PartObj(
        val text: String? = null,
        val thought: Boolean = false
    )

    @Serializable
    data class GeminiResponse(
        val candidates: List<CandidateObj>? = null,
        val error: GeminiErrorObj? = null
    )

    @Serializable
    data class CandidateObj(
        val content: ContentObj? = null,
        val finishReason: String? = null
    )

    @Serializable
    data class GeminiErrorObj(
        val code: Int? = null,
        val message: String? = null
    )

    fun extractResponseText(responseText: String): String {
        val parsed = try {
            json.decodeFromString<GeminiResponse>(responseText)
        } catch (e: Exception) {
            throw GeminiApiException("AI 서버 응답 형식이 올바르지 않습니다.", cause = e)
        }

        parsed.error?.let { err ->
            throw GeminiApiException(
                "Gemini API 오류 (${err.code ?: 0}): ${err.message.orEmpty()}",
                httpCode = err.code
            )
        }

        val candidate = parsed.candidates?.firstOrNull()
            ?: throw GeminiApiException("AI 응답 후보가 비어 있습니다.")

        if (candidate.finishReason in listOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII")) {
            throw GeminiApiException("안전 필터(${candidate.finishReason})로 인해 응답이 차단되었습니다. 표현을 바꿔 다시 시도해 주세요.")
        }

        val nonThoughtText = candidate.content?.parts.orEmpty()
            .filter { !it.thought && !it.text.isNullOrBlank() }
            .joinToString("\n") { it.text.orEmpty() }
            .trim()

        if (candidate.finishReason == "MAX_TOKENS" && nonThoughtText.isBlank()) {
            throw GeminiApiException("AI 응답 길이 한도(MAX_TOKENS)를 초과해 결과가 잘렸습니다. 단원당 생성 수를 줄이거나 다시 시도해 주세요.")
        }

        if (nonThoughtText.isBlank()) {
            throw GeminiApiException("AI 응답 본문이 비어 있습니다.")
        }
        val extracted = extractJsonPayload(nonThoughtText)
        if (candidate.finishReason == "MAX_TOKENS" && !isCompleteJsonEnvelope(extracted)) {
            throw GeminiApiException("AI 응답 길이 한도(MAX_TOKENS)를 초과해 JSON이 완전히 생성되지 않았습니다. 다시 시도해 주세요.")
        }
        return extracted
    }

    /**
     * Extracts the top-level JSON object or array using a JSON string-aware bracket matcher so:
     * - Nested markdown fences inside string values (e.g. ```sql ... ```) never truncate the JSON,
     * - Leading preamble before ```json or '{' and trailing prose after '}' are cleanly stripped.
     */
    fun extractJsonPayload(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed

        // Prefer starting right after an outer ```json / ``` fence ONLY if that fence precedes the first '{' or '['
        val firstJsonStart = trimmed.indexOfFirst { it == '{' || it == '[' }
        val openFence = if (firstJsonStart != 0) {
            Regex("```(?:json)?\\s*", RegexOption.IGNORE_CASE).find(trimmed)
        } else null
        val searchStart = if (openFence != null && (firstJsonStart == -1 || openFence.range.first < firstJsonStart)) {
            openFence.range.last + 1
        } else {
            0
        }

        extractBalancedJsonSlice(trimmed, searchStart)?.let { return it }
        if (searchStart > 0) {
            extractBalancedJsonSlice(trimmed, 0)?.let { return it }
        }
        return trimmed
    }

    private fun extractBalancedJsonSlice(text: String, fromIndex: Int): String? {
        var startIdx = -1
        var openChar = '{'
        var closeChar = '}'
        for (i in fromIndex.coerceAtLeast(0) until text.length) {
            val ch = text[i]
            if (ch == '{' || ch == '[') {
                startIdx = i
                openChar = ch
                closeChar = if (ch == '{') '}' else ']'
                break
            }
        }
        if (startIdx == -1) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIdx until text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    openChar -> depth++
                    closeChar -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(startIdx, i + 1).trim()
                        }
                    }
                }
            }
        }
        return null
    }

    private fun isCompleteJsonEnvelope(candidate: String): Boolean {
        val t = candidate.trim()
        return (t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))
    }
}
