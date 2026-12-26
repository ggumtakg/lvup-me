import Foundation

public struct GeminiApiException: LocalizedError, Equatable, Sendable {
    public let message: String
    public let httpCode: Int?
    public let isRetryable: Bool

    public init(_ message: String, httpCode: Int? = nil, isRetryable: Bool = false) {
        self.message = message
        self.httpCode = httpCode
        self.isRetryable = isRetryable
    }

    public var errorDescription: String? { message }
}

/// 1:1 port of Android v1.7.3 GeminiResponseParser:
/// - Filters `thought == true` parts so Gemini 2.5 thinking traces are never parsed as payload
/// - Rejects safety-blocked and truncated `MAX_TOKENS` responses
/// - Uses a JSON string-aware balanced bracket scanner so nested ```sql ... ``` fences or trailing prose never break decoding.
public enum GeminiResponseParser {
    private struct ContentObj: Decodable {
        var role: String?
        var parts: [PartObj]?
    }

    private struct PartObj: Decodable {
        var text: String?
        var thought: Bool?
    }

    private struct CandidateObj: Decodable {
        var content: ContentObj?
        var finishReason: String?
    }

    private struct GeminiErrorObj: Decodable {
        var code: Int?
        var message: String?
    }

    private struct GeminiEnvelope: Decodable {
        var candidates: [CandidateObj]?
        var error: GeminiErrorObj?
    }

    private static let blockedReasons: Set<String> = [
        "SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII"
    ]

    public static func extractResponseText(_ responseText: String) throws -> String {
        guard let data = responseText.data(using: .utf8),
              let parsed = try? JSONDecoder().decode(GeminiEnvelope.self, from: data) else {
            throw GeminiApiException("AI 서버 응답 형식이 올바르지 않습니다.")
        }

        if let err = parsed.error {
            throw GeminiApiException(
                "Gemini API 오류 (\(err.code ?? 0)): \(err.message ?? "")",
                httpCode: err.code
            )
        }

        guard let candidate = parsed.candidates?.first else {
            throw GeminiApiException("AI 응답 후보가 비어 있습니다.")
        }

        if let reason = candidate.finishReason, blockedReasons.contains(reason) {
            throw GeminiApiException("안전 필터(\(reason))로 인해 응답이 차단되었습니다. 표현을 바꿔 다시 시도해 주세요.")
        }

        let parts = candidate.content?.parts ?? []
        let nonThoughtText = parts
            .filter { ($0.thought ?? false) == false }
            .compactMap { $0.text }
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .joined(separator: "\n")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        if candidate.finishReason == "MAX_TOKENS" && nonThoughtText.isEmpty {
            throw GeminiApiException("AI 응답 길이 한도(MAX_TOKENS)를 초과해 결과가 잘렸습니다. 단원당 생성 수를 줄이거나 다시 시도해 주세요.")
        }

        if nonThoughtText.isEmpty {
            throw GeminiApiException("AI 응답 본문이 비어 있습니다.")
        }

        let extracted = extractJsonPayload(nonThoughtText)
        if candidate.finishReason == "MAX_TOKENS" && !isCompleteJsonEnvelope(extracted) {
            throw GeminiApiException("AI 응답 길이 한도(MAX_TOKENS)를 초과해 JSON이 완전히 생성되지 않았습니다. 다시 시도해 주세요.")
        }
        return extracted
    }

    public static func extractJsonPayload(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return trimmed }

        let chars = Array(trimmed)
        let firstJsonStart = chars.firstIndex(where: { $0 == "{" || $0 == "[" })

        var searchStart = 0
        if firstJsonStart != 0,
           let fenceRegex = try? NSRegularExpression(pattern: "```(?:json)?\\s*", options: [.caseInsensitive]) {
            let nsRange = NSRange(trimmed.startIndex..<trimmed.endIndex, in: trimmed)
            if let match = fenceRegex.firstMatch(in: trimmed, options: [], range: nsRange),
               let swiftRange = Range(match.range, in: trimmed) {
                let fenceStartCharIdx = trimmed.distance(from: trimmed.startIndex, to: swiftRange.lowerBound)
                let fenceEndCharIdx = trimmed.distance(from: trimmed.startIndex, to: swiftRange.upperBound)
                if firstJsonStart == nil || fenceStartCharIdx < firstJsonStart! {
                    searchStart = fenceEndCharIdx
                }
            }
        }

        if let slice = extractBalancedJsonSlice(chars, fromIndex: searchStart) {
            return slice
        }
        if searchStart > 0, let slice = extractBalancedJsonSlice(chars, fromIndex: 0) {
            return slice
        }
        return trimmed
    }

    private static func extractBalancedJsonSlice(_ chars: [Character], fromIndex: Int) -> String? {
        var startIdx = -1
        var openChar: Character = "{"
        var closeChar: Character = "}"
        let safeStart = max(0, fromIndex)
        guard safeStart < chars.count else { return nil }

        for i in safeStart..<chars.count {
            let ch = chars[i]
            if ch == "{" || ch == "[" {
                startIdx = i
                openChar = ch
                closeChar = (ch == "{") ? "}" : "]"
                break
            }
        }
        if startIdx == -1 { return nil }

        var depth = 0
        var inString = false
        var escaped = false
        for i in startIdx..<chars.count {
            let ch = chars[i]
            if inString {
                if escaped {
                    escaped = false
                } else if ch == "\\" {
                    escaped = true
                } else if ch == "\"" {
                    inString = false
                }
            } else {
                if ch == "\"" {
                    inString = true
                } else if ch == openChar {
                    depth += 1
                } else if ch == closeChar {
                    depth -= 1
                    if depth == 0 {
                        return String(chars[startIdx...i]).trimmingCharacters(in: .whitespacesAndNewlines)
                    }
                }
            }
        }
        return nil
    }

    private static func isCompleteJsonEnvelope(_ candidate: String) -> Bool {
        let t = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
        return (t.hasPrefix("{") && t.hasSuffix("}")) || (t.hasPrefix("[") && t.hasSuffix("]"))
    }
}
