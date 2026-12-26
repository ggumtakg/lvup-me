import AVFoundation
import Foundation

public enum SoundCue: String, CaseIterable, Sendable {
    case correct = "sfx_correct"
    case wrong = "sfx_wrong"
    case combo = "sfx_combo"
    case unitComplete = "sfx_unit_complete"
    case examPass = "sfx_exam_pass"
    case examFail = "sfx_exam_fail"
    case dailyGoal = "sfx_daily_goal"
    case weakCleared = "sfx_weak_cleared"
    case examPerfect = "sfx_exam_perfect"
    case examTap = "sfx_exam_tap"

    public var volume: Float {
        switch self {
        case .examTap: return 0.42
        case .wrong: return 0.55
        case .examFail: return 0.65
        case .examPerfect: return 0.85
        default: return 0.80
        }
    }
}

/// Low-latency gamified sound effect player backed by AVAudioPlayer.
/// Uses `.ambient` + `.mixWithOthers` so background music is never interrupted and iPhone Silent Mode is respected.
@MainActor
public final class SoundEffectManager: ObservableObject {
    public var isEnabled: Bool = true
    private var primaryPlayers: [SoundCue: AVAudioPlayer] = [:]
    private var overflowPlayers: [AVAudioPlayer] = []
    private var audioSessionConfigured = false

    public init() {
        preloadSamples()
    }

    private func configureAudioSessionIfNeeded() {
        guard !audioSessionConfigured else { return }
        audioSessionConfigured = true
        try? AVAudioSession.sharedInstance().setCategory(.ambient, mode: .default, options: [.mixWithOthers])
    }

    private func urlForCue(_ cue: SoundCue) -> URL? {
        if let url = Bundle.main.url(forResource: cue.rawValue, withExtension: "wav") {
            return url
        }
        return Bundle.main.url(forResource: cue.rawValue, withExtension: "wav", subdirectory: "Sounds")
    }

    private func preloadSamples() {
        for cue in SoundCue.allCases {
            guard let url = urlForCue(cue),
                  let player = try? AVAudioPlayer(contentsOf: url) else { continue }
            player.volume = cue.volume
            player.prepareToPlay()
            primaryPlayers[cue] = player
        }
    }

    public func play(_ cue: SoundCue, forcePreview: Bool = false) {
        guard forcePreview || isEnabled else { return }
        configureAudioSessionIfNeeded()

        if let player = primaryPlayers[cue] {
            if !player.isPlaying {
                player.volume = cue.volume
                player.currentTime = 0
                player.play()
                return
            }
        }
        guard let url = urlForCue(cue),
              let clone = try? AVAudioPlayer(contentsOf: url) else { return }
        overflowPlayers.removeAll { !$0.isPlaying }
        clone.volume = cue.volume
        clone.play()
        overflowPlayers.append(clone)
    }

    public func playCorrect(comboStreak: Int = 1) {
        play(comboStreak >= 3 ? .combo : .correct)
    }

    public func playWrong() {
        play(.wrong)
    }

    public func playUnitComplete() {
        play(.unitComplete)
    }

    public func playDailyGoal() {
        play(.dailyGoal)
    }

    public func playWeakCleared() {
        play(.weakCleared)
    }

    public func playExamPerfect() {
        play(.examPerfect)
    }

    public func playExamTap() {
        play(.examTap)
    }

    public func playExamResult(passed: Bool, scorePercent: Int = 0) {
        if passed && scorePercent >= 100 {
            play(.examPerfect)
        } else if passed {
            play(.examPass)
        } else {
            play(.examFail)
        }
    }
}
