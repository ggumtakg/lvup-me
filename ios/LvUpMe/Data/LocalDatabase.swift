import Foundation

public enum BackupValidationError: LocalizedError {
    case emptyFile
    case exceedsSizeLimit
    case invalidJson(String)
    case unsupportedVersion(Int)
    case corruptedReference(String)

    public var errorDescription: String? {
        switch self {
        case .emptyFile:
            return "빈 백업 파일입니다."
        case .exceedsSizeLimit:
            return "백업 파일 크기가 제한(10MB)을 초과했습니다."
        case .invalidJson(let msg):
            return "올바른 LvUp Me JSON 백업 파일이 아닙니다: \(msg)"
        case .unsupportedVersion(let v):
            return "지원하지 않는 백업 버전입니다 (v\(v))."
        case .corruptedReference(let msg):
            return "손상된 백업 파일입니다: \(msg)"
        }
    }
}

public struct PersistedStoreState: Codable, Sendable {
    public var settings: AppSettings = AppSettings()
    public var subjects: [SubjectEntity] = []
    public var units: [CurriculumUnitEntity] = []
    public var cards: [LearningCardEntity] = []
    public var questions: [QuizQuestionEntity] = []
    public var reviewStates: [ReviewStateEntity] = []
    public var attempts: [AttemptLogEntity] = []
    public var exams: [ExamSessionEntity] = []
    public var viewedTheoryUnitIds: Set<Int64> = []
    public var dailyGoalCelebratedDate: String = ""

    public var nextSubjectId: Int64 = 1
    public var nextUnitId: Int64 = 1
    public var nextCardId: Int64 = 1
    public var nextQuestionId: Int64 = 1
    public var nextAttemptId: Int64 = 1
    public var nextExamId: Int64 = 1

    public init() {}

    public mutating func recomputeSequenceCounters() {
        nextSubjectId = max(nextSubjectId, (subjects.map(\.id).max() ?? 0) + 1)
        nextUnitId = max(nextUnitId, (units.map(\.id).max() ?? 0) + 1)
        nextCardId = max(nextCardId, (cards.map(\.id).max() ?? 0) + 1)
        nextQuestionId = max(nextQuestionId, (questions.map(\.id).max() ?? 0) + 1)
        nextAttemptId = max(nextAttemptId, (attempts.map(\.id).max() ?? 0) + 1)
        nextExamId = max(nextExamId, (exams.map(\.id).max() ?? 0) + 1)
    }
}

/// Thread-safe local persistence actor with atomic file writes, automatic Files-app mirror backup
/// (`Documents/lvupme_auto_backup.json` for 7-day free sideload safety), and 100% Android v1.7.3
/// `BackupPayload` JSON export/import compatibility.
public actor LocalDatabase {
    private let fileURL: URL?
    private let autoBackupURL: URL?
    private var state: PersistedStoreState

    public init(
        fileURL: URL? = LocalDatabase.defaultStoreURL(),
        autoBackupURL: URL? = nil,
        enableDefaultAutoBackup: Bool = true
    ) {
        self.fileURL = fileURL
        if let autoBackupURL {
            self.autoBackupURL = autoBackupURL
        } else if enableDefaultAutoBackup && fileURL == LocalDatabase.defaultStoreURL() {
            self.autoBackupURL = LocalDatabase.defaultAutoBackupURL()
        } else {
            self.autoBackupURL = nil
        }

        if let fileURL,
           let data = try? Data(contentsOf: fileURL),
           var loaded = try? JSONDecoder().decode(PersistedStoreState.self, from: data) {
            loaded.settings = loaded.settings.sanitized()
            loaded.recomputeSequenceCounters()
            self.state = loaded
        } else {
            self.state = PersistedStoreState()
        }
    }

    public static func defaultStoreURL() -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = base.appendingPathComponent("LvUpMe", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("lvupme_store.json")
    }

    /// Visible in iPhone Files app ("나의 iPhone > LvUp Me > lvupme_auto_backup.json") and iTunes File Sharing
    /// so Free Apple ID sideloaders never lose study progress even if a 7-day certificate expires.
    public static func defaultAutoBackupURL() -> URL? {
        guard let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return nil
        }
        try? FileManager.default.createDirectory(at: docs, withIntermediateDirectories: true)
        return docs.appendingPathComponent("lvupme_auto_backup.json")
    }

    private func persist() {
        if let fileURL, let data = try? JSONEncoder().encode(state) {
            try? data.write(to: fileURL, options: .atomic)
        }
        if let autoBackupURL, !state.subjects.isEmpty {
            let payload = BackupPayload(
                version: BackupPayload.supportedVersion,
                exportedAt: currentEpochMillis(),
                settings: state.settings.sanitized(),
                subjects: state.subjects,
                units: state.units,
                cards: state.cards,
                questions: state.questions,
                reviewStates: state.reviewStates,
                attempts: state.attempts,
                exams: state.exams,
                viewedTheoryUnitIds: Array(state.viewedTheoryUnitIds).sorted()
            )
            if let backupData = try? JSONEncoder().encode(payload) {
                try? backupData.write(to: autoBackupURL, options: .atomic)
            }
        }
    }

    public func snapshot() -> PersistedStoreState {
        state
    }

    @discardableResult
    public func mutate<T: Sendable>(_ block: @Sendable (inout PersistedStoreState) throws -> T) rethrows -> T {
        let result = try block(&state)
        state.settings = state.settings.sanitized()
        state.recomputeSequenceCounters()
        persist()
        return result
    }

    public func updateSettings(_ transform: @Sendable (AppSettings) -> AppSettings) -> AppSettings {
        mutate { s in
            s.settings = transform(s.settings).sanitized()
            return s.settings
        }
    }

    public func markTheoryUnitViewed(_ unitId: Int64) {
        guard unitId > 0 else { return }
        mutate { s in
            s.viewedTheoryUnitIds.insert(unitId)
        }
    }

    public func removeViewedTheoryUnits(_ unitIds: [Int64]) {
        guard !unitIds.isEmpty else { return }
        mutate { s in
            for id in unitIds {
                s.viewedTheoryUnitIds.remove(id)
            }
        }
    }

    public func markDailyGoalCelebratedIfFirstToday(_ dateKey: String) -> Bool {
        guard !dateKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return false }
        return mutate { s in
            if s.dailyGoalCelebratedDate != dateKey {
                s.dailyGoalCelebratedDate = dateKey
                return true
            }
            return false
        }
    }

    public func exportBackupJson() throws -> String {
        let payload = BackupPayload(
            version: BackupPayload.supportedVersion,
            exportedAt: currentEpochMillis(),
            settings: state.settings.sanitized(),
            subjects: state.subjects,
            units: state.units,
            cards: state.cards,
            questions: state.questions,
            reviewStates: state.reviewStates,
            attempts: state.attempts,
            exams: state.exams,
            viewedTheoryUnitIds: Array(state.viewedTheoryUnitIds).sorted()
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let data = try encoder.encode(payload)
        return String(decoding: data, as: UTF8.self)
    }

    public static func validateBackupPayload(_ payload: BackupPayload) throws {
        guard payload.version == BackupPayload.supportedVersion else {
            throw BackupValidationError.unsupportedVersion(payload.version)
        }
        let subjectIds = Set(payload.subjects.map(\.id))
        let unitIds = Set(payload.units.map(\.id))
        let cardIds = Set(payload.cards.map(\.id))

        guard payload.units.allSatisfy({ subjectIds.contains($0.subjectId) }) else {
            throw BackupValidationError.corruptedReference("존재하지 않는 과목을 참조하는 단원이 있습니다.")
        }
        guard payload.cards.allSatisfy({ subjectIds.contains($0.subjectId) && unitIds.contains($0.unitId) }) else {
            throw BackupValidationError.corruptedReference("존재하지 않는 단원을 참조하는 카드가 있습니다.")
        }
        guard payload.questions.allSatisfy({
            cardIds.contains($0.cardId) && subjectIds.contains($0.subjectId) && unitIds.contains($0.unitId)
        }) else {
            throw BackupValidationError.corruptedReference("존재하지 않는 카드 또는 단원을 참조하는 문제가 있습니다.")
        }
        guard payload.reviewStates.allSatisfy({
            cardIds.contains($0.cardId) && subjectIds.contains($0.subjectId) && unitIds.contains($0.unitId)
        }) else {
            throw BackupValidationError.corruptedReference("존재하지 않는 카드 또는 단원을 참조하는 복습 상태가 있습니다.")
        }
        guard payload.exams.allSatisfy({ subjectIds.contains($0.subjectId) }) else {
            throw BackupValidationError.corruptedReference("존재하지 않는 과목을 참조하는 시험 기록이 있습니다.")
        }
    }

    @discardableResult
    public func importBackupJson(_ rawJson: String) throws -> AppSettings {
        let trimmed = rawJson.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw BackupValidationError.emptyFile
        }
        let utf8Data = Data(trimmed.utf8)
        guard utf8Data.count <= BackupPayload.maxBackupBytes else {
            throw BackupValidationError.exceedsSizeLimit
        }

        let payload: BackupPayload
        do {
            payload = try JSONDecoder().decode(BackupPayload.self, from: utf8Data)
        } catch {
            throw BackupValidationError.invalidJson(error.localizedDescription)
        }

        try Self.validateBackupPayload(payload)

        let validSubjectIds = Set(payload.subjects.map(\.id))
        let validUnitIds = Set(payload.units.map(\.id))
        let validAttempts = payload.attempts.filter { validSubjectIds.contains($0.subjectId) }
        let validViewed = Set(payload.viewedTheoryUnitIds.filter { $0 > 0 && validUnitIds.contains($0) })

        return mutate { s in
            var fresh = PersistedStoreState()
            fresh.settings = payload.settings.sanitized()
            fresh.subjects = payload.subjects
            fresh.units = payload.units
            fresh.cards = payload.cards
            fresh.questions = payload.questions
            fresh.reviewStates = payload.reviewStates
            fresh.attempts = validAttempts
            fresh.exams = payload.exams
            fresh.viewedTheoryUnitIds = validViewed
            fresh.dailyGoalCelebratedDate = ""
            fresh.recomputeSequenceCounters()
            s = fresh
            return s.settings
        }
    }
}
