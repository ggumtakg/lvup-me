import AVFoundation
import Foundation

public struct TtsWordSpan: Equatable, Hashable, Sendable {
    public let index: Int
    public let utf16Start: Int
    public let utf16Length: Int
    public let word: String

    public var nsRange: NSRange {
        NSRange(location: utf16Start, length: utf16Length)
    }

    public var utf16EndExclusive: Int {
        utf16Start + utf16Length
    }
}

/// 1:1 port of Android v1.7.3 TtsWordTokenizer:
/// - Separates Latin/code identifiers ("negotiate", "JOIN", "Don't", "3.14", "C++", "C#") from attached Korean particles ("negotiate의" -> "negotiate" + "의")
/// - Splits spaceless Japanese/Chinese runs cleanly into Katakana, Kanji, and Hiragana tokens
/// - Excludes punctuation and blank placeholders ("_____").
public enum TtsWordTokenizer {
    private static let pattern: String =
        #"[A-Za-z0-9\u00C0-\u024F]+(?:['’\-_.][A-Za-z0-9\u00C0-\u024F]+)*(?:\+\+|#)?"# +
        #"|[\uAC00-\uD7A3\u3131-\u318E]+(?:['’\-_][\uAC00-\uD7A3\u3131-\u318E]+)*"# +
        #"|[\u30A0-\u30FF\u30FC]+"# +
        #"|[\u4E00-\u9FFF]+"# +
        #"|[\u3040-\u309F]+"# +
        #"|[\p{L}\p{N}]+"#

    private static let wordRegex = try! NSRegularExpression(pattern: pattern)

    public static func extractWords(_ text: String, minUtf16StartOffset: Int = 0) -> [TtsWordSpan] {
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return []
        }
        let nsString = text as NSString
        let totalLen = nsString.length
        let safeStart = min(max(0, minUtf16StartOffset), totalLen)
        let searchRange = NSRange(location: safeStart, length: totalLen - safeStart)

        var results: [TtsWordSpan] = []
        var idx = 0
        for match in wordRegex.matches(in: text, options: [], range: searchRange) {
            let token = nsString.substring(with: match.range).trimmingCharacters(in: .whitespacesAndNewlines)
            if !token.isEmpty {
                results.append(
                    TtsWordSpan(
                        index: idx,
                        utf16Start: match.range.location,
                        utf16Length: match.range.length,
                        word: token
                    )
                )
                idx += 1
            }
        }
        return results
    }
}

/// Real-time word-tap & full-sentence TTS synthesizer using AVSpeechSynthesizer.
/// Publishes `activeSpeakKey` so tapped words highlight in Sky Blue + Bold + Underline while speaking.
@MainActor
public final class TtsManager: NSObject, ObservableObject, AVSpeechSynthesizerDelegate {
    @Published public private(set) var activeSpeakKey: String?

    private let synthesizer = AVSpeechSynthesizer()
    private var currentUtterance: ObjectIdentifier?
    private var watchdogTask: Task<Void, Never>?

    public override init() {
        super.init()
        synthesizer.delegate = self
    }

    public func speak(
        text: String,
        localeTag: String = "en-US",
        speechRate: Float = 1.0,
        speakKey: String? = nil
    ) {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return }

        watchdogTask?.cancel()
        if synthesizer.isSpeaking {
            synthesizer.stopSpeaking(at: .immediate)
        }

        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true, options: [])

        let effectiveTag = Self.resolveEffectiveLocaleTag(text: cleaned, preferredLocaleTag: localeTag)
        let utterance = AVSpeechUtterance(string: cleaned)
        utterance.voice = AVSpeechSynthesisVoice(language: effectiveTag)
            ?? AVSpeechSynthesisVoice(language: "en-US")
        utterance.rate = Self.mapToAvSpeechRate(speechRate)

        let id = ObjectIdentifier(utterance)
        currentUtterance = id
        activeSpeakKey = speakKey

        let timeoutMs = min(35_000, 6_000 + max(1, cleaned.count) * 140)
        watchdogTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(timeoutMs) * 1_000_000)
            guard !Task.isCancelled else { return }
            self?.clearIfCurrent(id)
        }

        synthesizer.speak(utterance)
    }

    public func stop() {
        watchdogTask?.cancel()
        watchdogTask = nil
        currentUtterance = nil
        activeSpeakKey = nil
        if synthesizer.isSpeaking {
            synthesizer.stopSpeaking(at: .immediate)
        }
    }

    private func clearIfCurrent(_ id: ObjectIdentifier) {
        guard currentUtterance == id else { return }
        watchdogTask?.cancel()
        watchdogTask = nil
        currentUtterance = nil
        activeSpeakKey = nil
    }

    nonisolated public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        let id = ObjectIdentifier(utterance)
        Task { @MainActor [weak self] in
            self?.clearIfCurrent(id)
        }
    }

    nonisolated public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        let id = ObjectIdentifier(utterance)
        Task { @MainActor [weak self] in
            self?.clearIfCurrent(id)
        }
    }

    /// Maps Android/UI 0.5x..2.0x speech multiplier (1.0 = normal) to AVSpeechUtterance rate.
    nonisolated public static func mapToAvSpeechRate(_ multiplier: Float) -> Float {
        let clamped = min(max(multiplier.isNaN ? 1.0 : multiplier, 0.5), 2.0)
        let base = AVSpeechUtteranceDefaultSpeechRate // ~0.5
        if clamped <= 1.0 {
            let t = (clamped - 0.5) / 0.5
            return AVSpeechUtteranceMinimumSpeechRate + (base - AVSpeechUtteranceMinimumSpeechRate) * (0.35 + 0.65 * t)
        } else {
            let t = (clamped - 1.0) / 1.0
            return min(AVSpeechUtteranceMaximumSpeechRate, base + (AVSpeechUtteranceMaximumSpeechRate - base) * 0.45 * t)
        }
    }

    private static let hangulRegex = try! NSRegularExpression(pattern: "[\\uAC00-\\uD7A3\\u3131-\\u318E]")
    private static let cjkKanaKanjiRegex = try! NSRegularExpression(pattern: "[\\u3040-\\u30FF\\u4E00-\\u9FFF]")

    nonisolated public static func resolveEffectiveLocaleTag(text: String, preferredLocaleTag: String) -> String {
        let trimmedBase = preferredLocaleTag.trimmingCharacters(in: .whitespacesAndNewlines)
        let base = trimmedBase.isEmpty ? "en-US" : trimmedBase
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        let hangulCount = hangulRegex.numberOfMatches(in: text, options: [], range: range)
        if hangulCount == 0 { return base }
        let cjkCount = cjkKanaKanjiRegex.numberOfMatches(in: text, options: [], range: range)
        if cjkCount > 0 && hangulCount < cjkCount * 2 && !base.lowercased().hasPrefix("ko") {
            return base
        }
        return "ko-KR"
    }
}
