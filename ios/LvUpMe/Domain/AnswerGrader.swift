import Foundation

public struct LocalGradeResult: Equatable, Sendable {
    public var isCorrect: Bool
    public var confidence: Float // 1.0 = exact, 0.85 = typo tolerance, 0.0 = wrong
    public var shouldOfferAiRecheck: Bool
    public var wordCountExceeded: Bool

    public init(
        isCorrect: Bool,
        confidence: Float,
        shouldOfferAiRecheck: Bool,
        wordCountExceeded: Bool = false
    ) {
        self.isCorrect = isCorrect
        self.confidence = confidence
        self.shouldOfferAiRecheck = shouldOfferAiRecheck
        self.wordCountExceeded = wordCountExceeded
    }
}

/// 1:1 port of Android v1.7.3 AnswerGrader:
/// - Preserves decimals ("3.14" != "314"), programming syntax ("(1, 2)" != "[1, 2]", "run()" != "run"), and nullable types ("String?" != "String").
/// - Strips only paired outer wrapping quotes/backticks and trailing natural-language sentence terminators.
/// - Restricts Levenshtein typo tolerance strictly to pure natural-language words (length >= 5).
public enum AnswerGrader {
    public static let maxShortAnswerWords = 3

    private static let pureWordRegex = try! NSRegularExpression(pattern: "^[a-z가-힣]+$")
    private static let trailingSentencePunctRegex = try! NSRegularExpression(pattern: "(?<=\\p{L})[.!,]+$")
    private static let separatedDigitsRegex = try! NSRegularExpression(pattern: "\\d\\s+\\d")
    private static let multiWhitespaceRegex = try! NSRegularExpression(pattern: "\\s+")

    public static func countWords(_ input: String) -> Int {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return 0 }
        return trimmed.components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }.count
    }

    public static func maxAllowedWords(expectedAnswer: String, acceptedAnswers: [String] = []) -> Int {
        let acceptedMax = acceptedAnswers.map { countWords($0) }.max() ?? 0
        return max(maxShortAnswerWords, countWords(expectedAnswer), acceptedMax)
    }

    private static func collapseWhitespaceAndQuotes(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "\u{3000}", with: " ")
            .replacingOccurrences(of: "‘", with: "'")
            .replacingOccurrences(of: "’", with: "'")
            .replacingOccurrences(of: "“", with: "\"")
            .replacingOccurrences(of: "”", with: "\"")
        let range = NSRange(s.startIndex..<s.endIndex, in: s)
        s = multiWhitespaceRegex.stringByReplacingMatches(in: s, options: [], range: range, withTemplate: " ")
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func normalize(_ raw: String) -> String {
        let collapsed = collapseWhitespaceAndQuotes(raw).lowercased()
        if collapsed.isEmpty { return "" }

        let unwrapped: String = {
            guard collapsed.count >= 2 else { return collapsed }
            let innerStart = collapsed.index(after: collapsed.startIndex)
            let innerEnd = collapsed.index(before: collapsed.endIndex)
            let inner = String(collapsed[innerStart..<innerEnd])
            if collapsed.hasPrefix("\"") && collapsed.hasSuffix("\"") && !inner.contains("\"") {
                return inner.trimmingCharacters(in: .whitespacesAndNewlines)
            }
            if collapsed.hasPrefix("`") && collapsed.hasSuffix("`") && !inner.contains("`") {
                return inner.trimmingCharacters(in: .whitespacesAndNewlines)
            }
            return collapsed
        }()

        let punctRange = NSRange(unwrapped.startIndex..<unwrapped.endIndex, in: unwrapped)
        var stripped = trailingSentencePunctRegex.stringByReplacingMatches(
            in: unwrapped,
            options: [],
            range: punctRange,
            withTemplate: ""
        )
        let wsRange = NSRange(stripped.startIndex..<stripped.endIndex, in: stripped)
        stripped = multiWhitespaceRegex.stringByReplacingMatches(
            in: stripped,
            options: [],
            range: wsRange,
            withTemplate: " "
        ).trimmingCharacters(in: .whitespacesAndNewlines)

        return stripped.isEmpty ? collapsed : stripped
    }

    public static func isMultipleChoiceMatch(
        selectedChoice: String,
        expectedAnswer: String,
        allChoices: [String] = []
    ) -> Bool {
        let cleanExpected = collapseWhitespaceAndQuotes(expectedAnswer)
        let cleanSelected = collapseWhitespaceAndQuotes(selectedChoice)
        if cleanExpected.isEmpty || cleanSelected.isEmpty { return false }

        if !allChoices.isEmpty {
            let cleanedChoices = allChoices.map { collapseWhitespaceAndQuotes($0) }
            if cleanedChoices.contains(cleanExpected) {
                return cleanSelected == cleanExpected
            }
            if cleanedChoices.contains(where: { $0.caseInsensitiveCompare(cleanExpected) == .orderedSame }) {
                return cleanSelected.caseInsensitiveCompare(cleanExpected) == .orderedSame
            }
        } else if cleanSelected == cleanExpected || cleanSelected.caseInsensitiveCompare(cleanExpected) == .orderedSame {
            return true
        }

        let normSelected = normalize(selectedChoice)
        let normExpected = normalize(expectedAnswer)
        return !normSelected.isEmpty && normSelected == normExpected
    }

    public static func gradeShortAnswer(
        userInput: String,
        expectedAnswer: String,
        acceptedAnswers: [String]
    ) -> LocalGradeResult {
        let normalizedInput = normalize(userInput)
        if normalizedInput.isEmpty {
            return LocalGradeResult(isCorrect: false, confidence: 0, shouldOfferAiRecheck: false)
        }

        let maxWords = maxAllowedWords(expectedAnswer: expectedAnswer, acceptedAnswers: acceptedAnswers)
        let wordCountExceeded = countWords(userInput) > maxWords

        var targets: [String] = []
        var seen = Set<String>()
        for raw in ([expectedAnswer] + acceptedAnswers) {
            let norm = normalize(raw)
            if !norm.isEmpty && seen.insert(norm).inserted {
                targets.append(norm)
            }
        }

        let inputHasSeparatedDigits = matches(separatedDigitsRegex, in: normalizedInput)
        let noSpaceInput = normalizedInput.replacingOccurrences(of: " ", with: "")
        for target in targets {
            if normalizedInput == target {
                return LocalGradeResult(
                    isCorrect: true,
                    confidence: 1.0,
                    shouldOfferAiRecheck: false,
                    wordCountExceeded: wordCountExceeded
                )
            }
            if !inputHasSeparatedDigits &&
                !matches(separatedDigitsRegex, in: target) &&
                noSpaceInput == target.replacingOccurrences(of: " ", with: "") {
                return LocalGradeResult(
                    isCorrect: true,
                    confidence: 1.0,
                    shouldOfferAiRecheck: false,
                    wordCountExceeded: wordCountExceeded
                )
            }
        }

        if matchesFull(pureWordRegex, in: normalizedInput) {
            for target in targets {
                let eligibleLength = target.count >= 6 ||
                    (target.count == 5 && normalizedInput.first == target.first)
                if eligibleLength &&
                    matchesFull(pureWordRegex, in: target) &&
                    levenshtein(normalizedInput, target) <= 1 {
                    return LocalGradeResult(
                        isCorrect: true,
                        confidence: 0.85,
                        shouldOfferAiRecheck: false,
                        wordCountExceeded: wordCountExceeded
                    )
                }
            }
        }

        return LocalGradeResult(
            isCorrect: false,
            confidence: 0,
            shouldOfferAiRecheck: normalizedInput.count >= 2,
            wordCountExceeded: wordCountExceeded
        )
    }

    public static func levenshtein(_ a: String, _ b: String) -> Int {
        if a == b { return 0 }
        let aChars = Array(a)
        let bChars = Array(b)
        if aChars.isEmpty { return bChars.count }
        if bChars.isEmpty { return aChars.count }

        var prev = Array(0...bChars.count)
        var curr = Array(repeating: 0, count: bChars.count + 1)
        for i in 1...aChars.count {
            curr[0] = i
            for j in 1...bChars.count {
                let cost = (aChars[i - 1] == bChars[j - 1]) ? 0 : 1
                curr[j] = min(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            swap(&prev, &curr)
        }
        return prev[bChars.count]
    }

    private static func matches(_ regex: NSRegularExpression, in text: String) -> Bool {
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        return regex.firstMatch(in: text, options: [], range: range) != nil
    }

    private static func matchesFull(_ regex: NSRegularExpression, in text: String) -> Bool {
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let m = regex.firstMatch(in: text, options: [], range: range) else { return false }
        return m.range.location == 0 && m.range.length == range.length
    }
}
