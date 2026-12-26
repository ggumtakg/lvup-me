import Foundation

extension KeyedDecodingContainer {
    func decodeOrDefault<T: Decodable>(_ type: T.Type, forKey key: Key, default defaultValue: T) -> T {
        if let value = try? decodeIfPresent(type, forKey: key) {
            return value
        }
        return defaultValue
    }
}

public enum UnitStatus {
    public static let locked = "LOCKED"
    public static let active = "ACTIVE"
    public static let completed = "COMPLETED"
}

public enum QuestionType {
    public static let multipleChoice = "MULTIPLE_CHOICE"
    public static let shortAnswer = "SHORT_ANSWER"
}

public enum ExamType {
    public static let levelTest = "LEVEL_TEST"
    public static let unitCheckpoint = "UNIT_CHECKPOINT"
    public static let mockExam = "MOCK_EXAM"
    public static let advancedChallenge = "ADVANCED_CHALLENGE"
}

// MARK: - Persistent Entities (100% compatible with Android BackupPayload v1)

public struct AppSettings: Codable, Equatable, Sendable {
    public static let defaultGeminiModel = "gemini-2.5-flash"
    public static let minPrefetchAheadUnits = 1
    public static let maxPrefetchAheadUnits = 5
    public static let validThemeModes: Set<String> = ["SYSTEM", "DARK", "LIGHT"]

    public var geminiModel: String
    public var newToReviewRatio: Int
    public var mcPercent: Int
    public var dailyGoalQuestions: Int
    public var weakWrongThreshold: Int
    public var checkpointPassPercent: Int
    public var prefetchEnabled: Bool
    public var prefetchWifiOnly: Bool
    public var prefetchBatchSize: Int
    public var prefetchAheadUnitCount: Int
    public var lockScreenNotifEnabled: Bool
    public var lockScreenOngoing: Bool
    public var lockScreenOverlayEnabled: Bool
    public var lockScreenShowQuiz: Bool
    public var lockScreenIntervalMinutes: Int
    public var dndStartHour: Int
    public var dndEndHour: Int
    public var reminderEnabled: Bool
    public var reminderHour: Int
    public var reminderMinute: Int
    public var ttsAutoPlayDefault: Bool
    public var ttsSpeechRate: Float
    public var soundEffectsEnabled: Bool
    public var autoCheckUpdatesOnLaunch: Bool
    public var widgetCardIndex: Int
    public var themeMode: String

    public init(
        geminiModel: String = AppSettings.defaultGeminiModel,
        newToReviewRatio: Int = 5,
        mcPercent: Int = 70,
        dailyGoalQuestions: Int = 20,
        weakWrongThreshold: Int = 2,
        checkpointPassPercent: Int = 80,
        prefetchEnabled: Bool = true,
        prefetchWifiOnly: Bool = true,
        prefetchBatchSize: Int = 8,
        prefetchAheadUnitCount: Int = 1,
        lockScreenNotifEnabled: Bool = true,
        lockScreenOngoing: Bool = true,
        lockScreenOverlayEnabled: Bool = false,
        lockScreenShowQuiz: Bool = true,
        lockScreenIntervalMinutes: Int = 60,
        dndStartHour: Int = 23,
        dndEndHour: Int = 7,
        reminderEnabled: Bool = true,
        reminderHour: Int = 20,
        reminderMinute: Int = 0,
        ttsAutoPlayDefault: Bool = false,
        ttsSpeechRate: Float = 1.0,
        soundEffectsEnabled: Bool = true,
        autoCheckUpdatesOnLaunch: Bool = true,
        widgetCardIndex: Int = 0,
        themeMode: String = "SYSTEM"
    ) {
        self.geminiModel = AppSettings.sanitizeModel(geminiModel)
        self.newToReviewRatio = min(max(newToReviewRatio, 1), 10)
        self.mcPercent = min(max(mcPercent, 30), 100)
        self.dailyGoalQuestions = min(max(dailyGoalQuestions, 5), 200)
        self.weakWrongThreshold = min(max(weakWrongThreshold, 1), 10)
        self.checkpointPassPercent = min(max(checkpointPassPercent, 50), 100)
        self.prefetchEnabled = prefetchEnabled
        self.prefetchWifiOnly = prefetchWifiOnly
        self.prefetchBatchSize = min(max(prefetchBatchSize, 4), 20)
        self.prefetchAheadUnitCount = min(
            max(prefetchAheadUnitCount, AppSettings.minPrefetchAheadUnits),
            AppSettings.maxPrefetchAheadUnits
        )
        self.lockScreenNotifEnabled = lockScreenNotifEnabled
        self.lockScreenOngoing = lockScreenOngoing
        self.lockScreenOverlayEnabled = lockScreenOverlayEnabled
        self.lockScreenShowQuiz = lockScreenShowQuiz
        self.lockScreenIntervalMinutes = min(max(lockScreenIntervalMinutes, 15), 360)
        self.dndStartHour = min(max(dndStartHour, 0), 23)
        self.dndEndHour = min(max(dndEndHour, 0), 23)
        self.reminderEnabled = reminderEnabled
        self.reminderHour = min(max(reminderHour, 0), 23)
        self.reminderMinute = min(max(reminderMinute, 0), 59)
        self.ttsAutoPlayDefault = ttsAutoPlayDefault
        let safeRate = ttsSpeechRate.isNaN ? 1.0 : ttsSpeechRate
        self.ttsSpeechRate = min(max(safeRate, 0.5), 2.0)
        self.soundEffectsEnabled = soundEffectsEnabled
        self.autoCheckUpdatesOnLaunch = autoCheckUpdatesOnLaunch
        self.widgetCardIndex = max(widgetCardIndex, 0)
        self.themeMode = AppSettings.sanitizeThemeMode(themeMode)
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(
            geminiModel: c.decodeOrDefault(String.self, forKey: .geminiModel, default: Self.defaultGeminiModel),
            newToReviewRatio: c.decodeOrDefault(Int.self, forKey: .newToReviewRatio, default: 5),
            mcPercent: c.decodeOrDefault(Int.self, forKey: .mcPercent, default: 70),
            dailyGoalQuestions: c.decodeOrDefault(Int.self, forKey: .dailyGoalQuestions, default: 20),
            weakWrongThreshold: c.decodeOrDefault(Int.self, forKey: .weakWrongThreshold, default: 2),
            checkpointPassPercent: c.decodeOrDefault(Int.self, forKey: .checkpointPassPercent, default: 80),
            prefetchEnabled: c.decodeOrDefault(Bool.self, forKey: .prefetchEnabled, default: true),
            prefetchWifiOnly: c.decodeOrDefault(Bool.self, forKey: .prefetchWifiOnly, default: true),
            prefetchBatchSize: c.decodeOrDefault(Int.self, forKey: .prefetchBatchSize, default: 8),
            prefetchAheadUnitCount: c.decodeOrDefault(Int.self, forKey: .prefetchAheadUnitCount, default: 1),
            lockScreenNotifEnabled: c.decodeOrDefault(Bool.self, forKey: .lockScreenNotifEnabled, default: true),
            lockScreenOngoing: c.decodeOrDefault(Bool.self, forKey: .lockScreenOngoing, default: true),
            lockScreenOverlayEnabled: c.decodeOrDefault(Bool.self, forKey: .lockScreenOverlayEnabled, default: false),
            lockScreenShowQuiz: c.decodeOrDefault(Bool.self, forKey: .lockScreenShowQuiz, default: true),
            lockScreenIntervalMinutes: c.decodeOrDefault(Int.self, forKey: .lockScreenIntervalMinutes, default: 60),
            dndStartHour: c.decodeOrDefault(Int.self, forKey: .dndStartHour, default: 23),
            dndEndHour: c.decodeOrDefault(Int.self, forKey: .dndEndHour, default: 7),
            reminderEnabled: c.decodeOrDefault(Bool.self, forKey: .reminderEnabled, default: true),
            reminderHour: c.decodeOrDefault(Int.self, forKey: .reminderHour, default: 20),
            reminderMinute: c.decodeOrDefault(Int.self, forKey: .reminderMinute, default: 0),
            ttsAutoPlayDefault: c.decodeOrDefault(Bool.self, forKey: .ttsAutoPlayDefault, default: false),
            ttsSpeechRate: c.decodeOrDefault(Float.self, forKey: .ttsSpeechRate, default: 1.0),
            soundEffectsEnabled: c.decodeOrDefault(Bool.self, forKey: .soundEffectsEnabled, default: true),
            autoCheckUpdatesOnLaunch: c.decodeOrDefault(Bool.self, forKey: .autoCheckUpdatesOnLaunch, default: true),
            widgetCardIndex: c.decodeOrDefault(Int.self, forKey: .widgetCardIndex, default: 0),
            themeMode: c.decodeOrDefault(String.self, forKey: .themeMode, default: "SYSTEM")
        )
    }

    public func sanitized() -> AppSettings {
        AppSettings(
            geminiModel: geminiModel,
            newToReviewRatio: newToReviewRatio,
            mcPercent: mcPercent,
            dailyGoalQuestions: dailyGoalQuestions,
            weakWrongThreshold: weakWrongThreshold,
            checkpointPassPercent: checkpointPassPercent,
            prefetchEnabled: prefetchEnabled,
            prefetchWifiOnly: prefetchWifiOnly,
            prefetchBatchSize: prefetchBatchSize,
            prefetchAheadUnitCount: prefetchAheadUnitCount,
            lockScreenNotifEnabled: lockScreenNotifEnabled,
            lockScreenOngoing: lockScreenOngoing,
            lockScreenOverlayEnabled: lockScreenOverlayEnabled,
            lockScreenShowQuiz: lockScreenShowQuiz,
            lockScreenIntervalMinutes: lockScreenIntervalMinutes,
            dndStartHour: dndStartHour,
            dndEndHour: dndEndHour,
            reminderEnabled: reminderEnabled,
            reminderHour: reminderHour,
            reminderMinute: reminderMinute,
            ttsAutoPlayDefault: ttsAutoPlayDefault,
            ttsSpeechRate: ttsSpeechRate,
            soundEffectsEnabled: soundEffectsEnabled,
            autoCheckUpdatesOnLaunch: autoCheckUpdatesOnLaunch,
            widgetCardIndex: widgetCardIndex,
            themeMode: themeMode
        )
    }

    public static func sanitizeModel(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.range(of: #"^[a-zA-Z0-9._-]{2,80}$"#, options: .regularExpression) != nil else {
            return defaultGeminiModel
        }
        return trimmed
    }

    public static func sanitizeThemeMode(_ raw: String) -> String {
        validThemeModes.contains(raw) ? raw : "SYSTEM"
    }
}

public struct SubjectEntity: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var subTopic: String
    public var goalSummary: String
    public var userLevel: String
    public var isMainForWidget: Bool
    public var ttsEnabled: Bool
    public var ttsLocale: String
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        name: String,
        subTopic: String,
        goalSummary: String = "",
        userLevel: String = "초급",
        isMainForWidget: Bool = false,
        ttsEnabled: Bool = false,
        ttsLocale: String = "en-US",
        createdAt: Int64 = currentEpochMillis()
    ) {
        self.id = id
        self.name = name
        self.subTopic = subTopic
        self.goalSummary = goalSummary
        self.userLevel = userLevel
        self.isMainForWidget = isMainForWidget
        self.ttsEnabled = ttsEnabled
        self.ttsLocale = ttsLocale
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int64.self, forKey: .id, default: 0)
        self.name = try c.decode(String.self, forKey: .name)
        self.subTopic = try c.decode(String.self, forKey: .subTopic)
        self.goalSummary = c.decodeOrDefault(String.self, forKey: .goalSummary, default: "")
        self.userLevel = c.decodeOrDefault(String.self, forKey: .userLevel, default: "초급")
        self.isMainForWidget = c.decodeOrDefault(Bool.self, forKey: .isMainForWidget, default: false)
        self.ttsEnabled = c.decodeOrDefault(Bool.self, forKey: .ttsEnabled, default: false)
        self.ttsLocale = c.decodeOrDefault(String.self, forKey: .ttsLocale, default: "en-US")
        self.createdAt = c.decodeOrDefault(Int64.self, forKey: .createdAt, default: currentEpochMillis())
    }
}

public struct CurriculumUnitEntity: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var orderIndex: Int
    public var title: String
    public var description: String
    public var status: String
    public var isPrefetched: Bool

    public init(
        id: Int64 = 0,
        subjectId: Int64,
        orderIndex: Int,
        title: String,
        description: String,
        status: String = UnitStatus.locked,
        isPrefetched: Bool = false
    ) {
        self.id = id
        self.subjectId = subjectId
        self.orderIndex = orderIndex
        self.title = title
        self.description = description
        self.status = status
        self.isPrefetched = isPrefetched
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int64.self, forKey: .id, default: 0)
        self.subjectId = try c.decode(Int64.self, forKey: .subjectId)
        self.orderIndex = try c.decode(Int.self, forKey: .orderIndex)
        self.title = try c.decode(String.self, forKey: .title)
        self.description = c.decodeOrDefault(String.self, forKey: .description, default: "")
        self.status = c.decodeOrDefault(String.self, forKey: .status, default: UnitStatus.locked)
        self.isPrefetched = c.decodeOrDefault(Bool.self, forKey: .isPrefetched, default: false)
    }
}

public struct LearningCardEntity: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var unitId: Int64
    public var unitOrderIndex: Int
    public var title: String
    public var microSummary: String
    public var detailExplanation: String
    public var exampleText: String
    public var ttsText: String
    public var isAiReinforced: Bool
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        subjectId: Int64,
        unitId: Int64,
        unitOrderIndex: Int,
        title: String,
        microSummary: String,
        detailExplanation: String,
        exampleText: String = "",
        ttsText: String = "",
        isAiReinforced: Bool = false,
        createdAt: Int64 = currentEpochMillis()
    ) {
        self.id = id
        self.subjectId = subjectId
        self.unitId = unitId
        self.unitOrderIndex = unitOrderIndex
        self.title = title
        self.microSummary = microSummary
        self.detailExplanation = detailExplanation
        self.exampleText = exampleText
        self.ttsText = ttsText
        self.isAiReinforced = isAiReinforced
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int64.self, forKey: .id, default: 0)
        self.subjectId = try c.decode(Int64.self, forKey: .subjectId)
        self.unitId = try c.decode(Int64.self, forKey: .unitId)
        self.unitOrderIndex = try c.decode(Int.self, forKey: .unitOrderIndex)
        self.title = try c.decode(String.self, forKey: .title)
        self.microSummary = c.decodeOrDefault(String.self, forKey: .microSummary, default: "")
        self.detailExplanation = c.decodeOrDefault(String.self, forKey: .detailExplanation, default: "")
        self.exampleText = c.decodeOrDefault(String.self, forKey: .exampleText, default: "")
        self.ttsText = c.decodeOrDefault(String.self, forKey: .ttsText, default: "")
        self.isAiReinforced = c.decodeOrDefault(Bool.self, forKey: .isAiReinforced, default: false)
        self.createdAt = c.decodeOrDefault(Int64.self, forKey: .createdAt, default: currentEpochMillis())
    }
}

public struct QuizQuestionEntity: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var unitId: Int64
    public var cardId: Int64
    public var type: String
    public var prompt: String
    public var choicesJson: String
    public var answerText: String
    public var acceptedAnswersJson: String
    public var wrongReason: String
    public var isAiReinforced: Bool

    public init(
        id: Int64 = 0,
        subjectId: Int64,
        unitId: Int64,
        cardId: Int64,
        type: String,
        prompt: String,
        choicesJson: String = "[]",
        answerText: String,
        acceptedAnswersJson: String = "[]",
        wrongReason: String = "",
        isAiReinforced: Bool = false
    ) {
        self.id = id
        self.subjectId = subjectId
        self.unitId = unitId
        self.cardId = cardId
        self.type = type
        self.prompt = prompt
        self.choicesJson = choicesJson
        self.answerText = answerText
        self.acceptedAnswersJson = acceptedAnswersJson
        self.wrongReason = wrongReason
        self.isAiReinforced = isAiReinforced
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int64.self, forKey: .id, default: 0)
        self.subjectId = try c.decode(Int64.self, forKey: .subjectId)
        self.unitId = try c.decode(Int64.self, forKey: .unitId)
        self.cardId = try c.decode(Int64.self, forKey: .cardId)
        self.type = try c.decode(String.self, forKey: .type)
        self.prompt = try c.decode(String.self, forKey: .prompt)
        self.choicesJson = c.decodeOrDefault(String.self, forKey: .choicesJson, default: "[]")
        self.answerText = try c.decode(String.self, forKey: .answerText)
        self.acceptedAnswersJson = c.decodeOrDefault(String.self, forKey: .acceptedAnswersJson, default: "[]")
        self.wrongReason = c.decodeOrDefault(String.self, forKey: .wrongReason, default: "")
        self.isAiReinforced = c.decodeOrDefault(Bool.self, forKey: .isAiReinforced, default: false)
    }

    public var decodedChoices: [String] {
        guard let data = choicesJson.data(using: .utf8),
              let arr = try? JSONDecoder().decode([String].self, from: data) else {
            return []
        }
        return arr
    }

    public var decodedAcceptedAnswers: [String] {
        guard let data = acceptedAnswersJson.data(using: .utf8),
              let arr = try? JSONDecoder().decode([String].self, from: data) else {
            return []
        }
        return arr
    }
}

public struct ReviewStateEntity: Codable, Equatable, Hashable, Sendable {
    public var cardId: Int64
    public var subjectId: Int64
    public var unitId: Int64
    public var unitOrderIndex: Int
    public var masteryLevel: Int
    public var totalAttempts: Int
    public var wrongCount: Int
    public var consecutiveCorrect: Int
    public var intervalHours: Double
    public var easeFactor: Double
    public var lastReviewedAt: Int64
    public var nextReviewAt: Int64
    public var isWeak: Bool
    public var reinforcementGenerated: Bool

    public init(
        cardId: Int64,
        subjectId: Int64,
        unitId: Int64,
        unitOrderIndex: Int,
        masteryLevel: Int = 0,
        totalAttempts: Int = 0,
        wrongCount: Int = 0,
        consecutiveCorrect: Int = 0,
        intervalHours: Double = 4.0,
        easeFactor: Double = 2.5,
        lastReviewedAt: Int64 = 0,
        nextReviewAt: Int64 = 0,
        isWeak: Bool = false,
        reinforcementGenerated: Bool = false
    ) {
        self.cardId = cardId
        self.subjectId = subjectId
        self.unitId = unitId
        self.unitOrderIndex = unitOrderIndex
        self.masteryLevel = masteryLevel
        self.totalAttempts = totalAttempts
        self.wrongCount = wrongCount
        self.consecutiveCorrect = consecutiveCorrect
        self.intervalHours = intervalHours
        self.easeFactor = easeFactor
        self.lastReviewedAt = lastReviewedAt
        self.nextReviewAt = nextReviewAt
        self.isWeak = isWeak
        self.reinforcementGenerated = reinforcementGenerated
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cardId = try c.decode(Int64.self, forKey: .cardId)
        self.subjectId = try c.decode(Int64.self, forKey: .subjectId)
        self.unitId = try c.decode(Int64.self, forKey: .unitId)
        self.unitOrderIndex = try c.decode(Int.self, forKey: .unitOrderIndex)
        self.masteryLevel = c.decodeOrDefault(Int.self, forKey: .masteryLevel, default: 0)
        self.totalAttempts = c.decodeOrDefault(Int.self, forKey: .totalAttempts, default: 0)
        self.wrongCount = c.decodeOrDefault(Int.self, forKey: .wrongCount, default: 0)
        self.consecutiveCorrect = c.decodeOrDefault(Int.self, forKey: .consecutiveCorrect, default: 0)
        self.intervalHours = c.decodeOrDefault(Double.self, forKey: .intervalHours, default: 4.0)
        self.easeFactor = c.decodeOrDefault(Double.self, forKey: .easeFactor, default: 2.5)
        self.lastReviewedAt = c.decodeOrDefault(Int64.self, forKey: .lastReviewedAt, default: 0)
        self.nextReviewAt = c.decodeOrDefault(Int64.self, forKey: .nextReviewAt, default: 0)
        self.isWeak = c.decodeOrDefault(Bool.self, forKey: .isWeak, default: false)
        self.reinforcementGenerated = c.decodeOrDefault(Bool.self, forKey: .reinforcementGenerated, default: false)
    }
}

public struct AttemptLogEntity: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var unitId: Int64
    public var cardId: Int64
    public var questionId: Int64
    public var questionType: String
    public var isFromPastReview: Bool
    public var isCorrect: Bool
    public var userInput: String
    public var answeredAt: Int64

    public init(
        id: Int64 = 0,
        subjectId: Int64,
        unitId: Int64,
        cardId: Int64,
        questionId: Int64,
        questionType: String,
        isFromPastReview: Bool,
        isCorrect: Bool,
        userInput: String,
        answeredAt: Int64 = currentEpochMillis()
    ) {
        self.id = id
        self.subjectId = subjectId
        self.unitId = unitId
        self.cardId = cardId
        self.questionId = questionId
        self.questionType = questionType
        self.isFromPastReview = isFromPastReview
        self.isCorrect = isCorrect
        self.userInput = userInput
        self.answeredAt = answeredAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int64.self, forKey: .id, default: 0)
        self.subjectId = try c.decode(Int64.self, forKey: .subjectId)
        self.unitId = try c.decode(Int64.self, forKey: .unitId)
        self.cardId = try c.decode(Int64.self, forKey: .cardId)
        self.questionId = try c.decode(Int64.self, forKey: .questionId)
        self.questionType = try c.decode(String.self, forKey: .questionType)
        self.isFromPastReview = c.decodeOrDefault(Bool.self, forKey: .isFromPastReview, default: false)
        self.isCorrect = try c.decode(Bool.self, forKey: .isCorrect)
        self.userInput = c.decodeOrDefault(String.self, forKey: .userInput, default: "")
        self.answeredAt = c.decodeOrDefault(Int64.self, forKey: .answeredAt, default: currentEpochMillis())
    }
}

public struct ExamWrongItemDto: Codable, Equatable, Hashable, Sendable {
    public var questionNumber: Int
    public var prompt: String
    public var userAnswer: String
    public var correctAnswer: String
    public var explanation: String

    public init(
        questionNumber: Int,
        prompt: String,
        userAnswer: String,
        correctAnswer: String,
        explanation: String = ""
    ) {
        self.questionNumber = questionNumber
        self.prompt = prompt
        self.userAnswer = userAnswer
        self.correctAnswer = correctAnswer
        self.explanation = explanation
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.questionNumber = try c.decode(Int.self, forKey: .questionNumber)
        self.prompt = try c.decode(String.self, forKey: .prompt)
        self.userAnswer = c.decodeOrDefault(String.self, forKey: .userAnswer, default: "")
        self.correctAnswer = try c.decode(String.self, forKey: .correctAnswer)
        self.explanation = c.decodeOrDefault(String.self, forKey: .explanation, default: "")
    }
}

public struct ExamSessionEntity: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: Int64
    public var subjectId: Int64
    public var unitId: Int64?
    public var examType: String
    public var totalQuestions: Int
    public var correctCount: Int
    public var scorePercent: Int
    public var passed: Bool
    public var aiFeedback: String
    public var wrongItemsJson: String
    public var takenAt: Int64

    public init(
        id: Int64 = 0,
        subjectId: Int64,
        unitId: Int64? = nil,
        examType: String,
        totalQuestions: Int,
        correctCount: Int,
        scorePercent: Int,
        passed: Bool,
        aiFeedback: String = "",
        wrongItemsJson: String = "[]",
        takenAt: Int64 = currentEpochMillis()
    ) {
        self.id = id
        self.subjectId = subjectId
        self.unitId = unitId
        self.examType = examType
        self.totalQuestions = totalQuestions
        self.correctCount = correctCount
        self.scorePercent = scorePercent
        self.passed = passed
        self.aiFeedback = aiFeedback
        self.wrongItemsJson = wrongItemsJson
        self.takenAt = takenAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int64.self, forKey: .id, default: 0)
        self.subjectId = try c.decode(Int64.self, forKey: .subjectId)
        self.unitId = try? c.decodeIfPresent(Int64.self, forKey: .unitId)
        self.examType = try c.decode(String.self, forKey: .examType)
        self.totalQuestions = try c.decode(Int.self, forKey: .totalQuestions)
        self.correctCount = try c.decode(Int.self, forKey: .correctCount)
        self.scorePercent = try c.decode(Int.self, forKey: .scorePercent)
        self.passed = try c.decode(Bool.self, forKey: .passed)
        self.aiFeedback = c.decodeOrDefault(String.self, forKey: .aiFeedback, default: "")
        self.wrongItemsJson = c.decodeOrDefault(String.self, forKey: .wrongItemsJson, default: "[]")
        self.takenAt = c.decodeOrDefault(Int64.self, forKey: .takenAt, default: currentEpochMillis())
    }
}

public struct BackupPayload: Codable, Equatable, Sendable {
    public static let supportedVersion = 1
    public static let maxBackupBytes = 10 * 1024 * 1024 // 10 MB

    public var version: Int
    public var exportedAt: Int64
    public var settings: AppSettings
    public var subjects: [SubjectEntity]
    public var units: [CurriculumUnitEntity]
    public var cards: [LearningCardEntity]
    public var questions: [QuizQuestionEntity]
    public var reviewStates: [ReviewStateEntity]
    public var attempts: [AttemptLogEntity]
    public var exams: [ExamSessionEntity]
    public var viewedTheoryUnitIds: [Int64]

    public init(
        version: Int = BackupPayload.supportedVersion,
        exportedAt: Int64 = currentEpochMillis(),
        settings: AppSettings,
        subjects: [SubjectEntity],
        units: [CurriculumUnitEntity],
        cards: [LearningCardEntity],
        questions: [QuizQuestionEntity],
        reviewStates: [ReviewStateEntity],
        attempts: [AttemptLogEntity],
        exams: [ExamSessionEntity],
        viewedTheoryUnitIds: [Int64] = []
    ) {
        self.version = version
        self.exportedAt = exportedAt
        self.settings = settings
        self.subjects = subjects
        self.units = units
        self.cards = cards
        self.questions = questions
        self.reviewStates = reviewStates
        self.attempts = attempts
        self.exams = exams
        self.viewedTheoryUnitIds = Array(Set(viewedTheoryUnitIds)).sorted()
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.version = c.decodeOrDefault(Int.self, forKey: .version, default: Self.supportedVersion)
        self.exportedAt = c.decodeOrDefault(Int64.self, forKey: .exportedAt, default: currentEpochMillis())
        self.settings = try c.decode(AppSettings.self, forKey: .settings)
        self.subjects = c.decodeOrDefault([SubjectEntity].self, forKey: .subjects, default: [])
        self.units = c.decodeOrDefault([CurriculumUnitEntity].self, forKey: .units, default: [])
        self.cards = c.decodeOrDefault([LearningCardEntity].self, forKey: .cards, default: [])
        self.questions = c.decodeOrDefault([QuizQuestionEntity].self, forKey: .questions, default: [])
        self.reviewStates = c.decodeOrDefault([ReviewStateEntity].self, forKey: .reviewStates, default: [])
        self.attempts = c.decodeOrDefault([AttemptLogEntity].self, forKey: .attempts, default: [])
        self.exams = c.decodeOrDefault([ExamSessionEntity].self, forKey: .exams, default: [])
        let viewed = c.decodeOrDefault([Int64].self, forKey: .viewedTheoryUnitIds, default: [])
        self.viewedTheoryUnitIds = Array(Set(viewed)).sorted()
    }
}

// MARK: - AI DTOs

public struct ChatMessageDto: Codable, Equatable, Hashable, Sendable {
    public var role: String // "user" or "assistant"
    public var content: String

    public init(role: String, content: String) {
        self.role = role
        self.content = content
    }
}

public struct OnboardingReplyDto: Codable, Equatable, Sendable {
    public var assistantReply: String
    public var readyForLevelTest: Bool
    public var proposedSubject: String
    public var proposedSubTopic: String
    public var goalSummary: String
    public var suggestedTtsEnabled: Bool
    public var suggestedTtsLocale: String

    public init(
        assistantReply: String,
        readyForLevelTest: Bool = false,
        proposedSubject: String = "",
        proposedSubTopic: String = "",
        goalSummary: String = "",
        suggestedTtsEnabled: Bool = false,
        suggestedTtsLocale: String = "en-US"
    ) {
        self.assistantReply = assistantReply
        self.readyForLevelTest = readyForLevelTest
        self.proposedSubject = proposedSubject
        self.proposedSubTopic = proposedSubTopic
        self.goalSummary = goalSummary
        self.suggestedTtsEnabled = suggestedTtsEnabled
        self.suggestedTtsLocale = suggestedTtsLocale
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.assistantReply = c.decodeOrDefault(String.self, forKey: .assistantReply, default: "")
        self.readyForLevelTest = c.decodeOrDefault(Bool.self, forKey: .readyForLevelTest, default: false)
        self.proposedSubject = c.decodeOrDefault(String.self, forKey: .proposedSubject, default: "")
        self.proposedSubTopic = c.decodeOrDefault(String.self, forKey: .proposedSubTopic, default: "")
        self.goalSummary = c.decodeOrDefault(String.self, forKey: .goalSummary, default: "")
        self.suggestedTtsEnabled = c.decodeOrDefault(Bool.self, forKey: .suggestedTtsEnabled, default: false)
        self.suggestedTtsLocale = c.decodeOrDefault(String.self, forKey: .suggestedTtsLocale, default: "en-US")
    }
}

public struct OnboardingProposal: Equatable, Hashable, Sendable {
    public var subject: String
    public var subTopic: String
    public var goalSummary: String
    public var ttsEnabled: Bool
    public var ttsLocale: String

    public init(subject: String, subTopic: String, goalSummary: String, ttsEnabled: Bool, ttsLocale: String) {
        self.subject = subject
        self.subTopic = subTopic
        self.goalSummary = goalSummary
        self.ttsEnabled = ttsEnabled
        self.ttsLocale = ttsLocale
    }
}

public struct LevelTestQuestionDto: Codable, Equatable, Hashable, Sendable {
    public var id: Int
    public var type: String
    public var prompt: String
    public var choices: [String]
    public var answerText: String
    public var acceptedAnswers: [String]
    public var explanation: String
    public var cardId: Int64
    public var questionId: Int64

    public init(
        id: Int = 0,
        type: String = QuestionType.multipleChoice,
        prompt: String,
        choices: [String] = [],
        answerText: String,
        acceptedAnswers: [String] = [],
        explanation: String = "",
        cardId: Int64 = 0,
        questionId: Int64 = 0
    ) {
        self.id = id
        self.type = type
        self.prompt = prompt
        self.choices = choices
        self.answerText = answerText
        self.acceptedAnswers = acceptedAnswers
        self.explanation = explanation
        self.cardId = cardId
        self.questionId = questionId
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = c.decodeOrDefault(Int.self, forKey: .id, default: 0)
        self.type = c.decodeOrDefault(String.self, forKey: .type, default: QuestionType.multipleChoice)
        self.prompt = c.decodeOrDefault(String.self, forKey: .prompt, default: "")
        self.choices = c.decodeOrDefault([String].self, forKey: .choices, default: [])
        self.answerText = c.decodeOrDefault(String.self, forKey: .answerText, default: "")
        self.acceptedAnswers = c.decodeOrDefault([String].self, forKey: .acceptedAnswers, default: [])
        self.explanation = c.decodeOrDefault(String.self, forKey: .explanation, default: "")
        self.cardId = c.decodeOrDefault(Int64.self, forKey: .cardId, default: 0)
        self.questionId = c.decodeOrDefault(Int64.self, forKey: .questionId, default: 0)
    }
}

public struct LevelTestDto: Codable, Equatable, Sendable {
    public var introMessage: String
    public var questions: [LevelTestQuestionDto]

    public init(introMessage: String = "", questions: [LevelTestQuestionDto] = []) {
        self.introMessage = introMessage
        self.questions = questions
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.introMessage = c.decodeOrDefault(String.self, forKey: .introMessage, default: "")
        self.questions = c.decodeOrDefault([LevelTestQuestionDto].self, forKey: .questions, default: [])
    }
}

public struct CurriculumUnitDraftDto: Codable, Equatable, Hashable, Sendable {
    public var orderIndex: Int
    public var title: String
    public var description: String

    public init(orderIndex: Int = 0, title: String = "", description: String = "") {
        self.orderIndex = orderIndex
        self.title = title
        self.description = description
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.orderIndex = c.decodeOrDefault(Int.self, forKey: .orderIndex, default: 0)
        self.title = c.decodeOrDefault(String.self, forKey: .title, default: "")
        self.description = c.decodeOrDefault(String.self, forKey: .description, default: "")
    }
}

public struct LevelEvaluationDto: Codable, Equatable, Sendable {
    public var assessedLevel: String
    public var feedback: String
    public var units: [CurriculumUnitDraftDto]

    public init(assessedLevel: String, feedback: String, units: [CurriculumUnitDraftDto] = []) {
        self.assessedLevel = assessedLevel
        self.feedback = feedback
        self.units = units
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.assessedLevel = c.decodeOrDefault(String.self, forKey: .assessedLevel, default: "초급")
        self.feedback = c.decodeOrDefault(String.self, forKey: .feedback, default: "")
        self.units = c.decodeOrDefault([CurriculumUnitDraftDto].self, forKey: .units, default: [])
    }
}

public struct GeneratedQuizDto: Codable, Equatable, Sendable {
    public var type: String
    public var prompt: String
    public var choices: [String]
    public var answerText: String
    public var acceptedAnswers: [String]
    public var wrongReason: String

    public init(
        type: String = "",
        prompt: String = "",
        choices: [String] = [],
        answerText: String = "",
        acceptedAnswers: [String] = [],
        wrongReason: String = ""
    ) {
        self.type = type
        self.prompt = prompt
        self.choices = choices
        self.answerText = answerText
        self.acceptedAnswers = acceptedAnswers
        self.wrongReason = wrongReason
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.type = c.decodeOrDefault(String.self, forKey: .type, default: "")
        self.prompt = c.decodeOrDefault(String.self, forKey: .prompt, default: "")
        self.choices = c.decodeOrDefault([String].self, forKey: .choices, default: [])
        self.answerText = c.decodeOrDefault(String.self, forKey: .answerText, default: "")
        self.acceptedAnswers = c.decodeOrDefault([String].self, forKey: .acceptedAnswers, default: [])
        self.wrongReason = c.decodeOrDefault(String.self, forKey: .wrongReason, default: "")
    }
}

public struct GeneratedCardDto: Codable, Equatable, Sendable {
    public var title: String
    public var microSummary: String
    public var detailExplanation: String
    public var exampleText: String
    public var ttsText: String
    public var multipleChoice: GeneratedQuizDto
    public var shortAnswer: GeneratedQuizDto

    public init(
        title: String = "",
        microSummary: String = "",
        detailExplanation: String = "",
        exampleText: String = "",
        ttsText: String = "",
        multipleChoice: GeneratedQuizDto = GeneratedQuizDto(),
        shortAnswer: GeneratedQuizDto = GeneratedQuizDto()
    ) {
        self.title = title
        self.microSummary = microSummary
        self.detailExplanation = detailExplanation
        self.exampleText = exampleText
        self.ttsText = ttsText
        self.multipleChoice = multipleChoice
        self.shortAnswer = shortAnswer
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.title = c.decodeOrDefault(String.self, forKey: .title, default: "")
        self.microSummary = c.decodeOrDefault(String.self, forKey: .microSummary, default: "")
        self.detailExplanation = c.decodeOrDefault(String.self, forKey: .detailExplanation, default: "")
        self.exampleText = c.decodeOrDefault(String.self, forKey: .exampleText, default: "")
        self.ttsText = c.decodeOrDefault(String.self, forKey: .ttsText, default: "")
        self.multipleChoice = c.decodeOrDefault(GeneratedQuizDto.self, forKey: .multipleChoice, default: GeneratedQuizDto())
        self.shortAnswer = c.decodeOrDefault(GeneratedQuizDto.self, forKey: .shortAnswer, default: GeneratedQuizDto())
    }
}

public struct UnitContentBatchDto: Codable, Equatable, Sendable {
    public var cards: [GeneratedCardDto]

    public init(cards: [GeneratedCardDto] = []) {
        self.cards = cards
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cards = c.decodeOrDefault([GeneratedCardDto].self, forKey: .cards, default: [])
    }
}

public typealias ReinforceCardDto = GeneratedCardDto

public struct AiGradeDto: Codable, Equatable, Sendable {
    public var isCorrect: Bool
    public var explanation: String

    public init(isCorrect: Bool, explanation: String) {
        self.isCorrect = isCorrect
        self.explanation = explanation
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.isCorrect = c.decodeOrDefault(Bool.self, forKey: .isCorrect, default: false)
        self.explanation = c.decodeOrDefault(String.self, forKey: .explanation, default: "")
    }
}

public struct MockExamDto: Codable, Equatable, Sendable {
    public var title: String
    public var questions: [LevelTestQuestionDto]

    public init(title: String = "AI 종합 모의시험", questions: [LevelTestQuestionDto] = []) {
        self.title = title
        self.questions = questions
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.title = c.decodeOrDefault(String.self, forKey: .title, default: "AI 종합 모의시험")
        self.questions = c.decodeOrDefault([LevelTestQuestionDto].self, forKey: .questions, default: [])
    }
}

public struct ExamFeedbackDto: Codable, Equatable, Sendable {
    public var summary: String
    public var weakTopics: [String]
    public var nextActionTip: String

    public init(summary: String, weakTopics: [String] = [], nextActionTip: String = "") {
        self.summary = summary
        self.weakTopics = weakTopics
        self.nextActionTip = nextActionTip
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.summary = c.decodeOrDefault(String.self, forKey: .summary, default: "")
        self.weakTopics = c.decodeOrDefault([String].self, forKey: .weakTopics, default: [])
        self.nextActionTip = c.decodeOrDefault(String.self, forKey: .nextActionTip, default: "")
    }
}

public struct CurriculumExpansionDto: Codable, Equatable, Sendable {
    public var nextLevel: String
    public var summaryMessage: String
    public var units: [CurriculumUnitDraftDto]

    public init(nextLevel: String = "", summaryMessage: String = "", units: [CurriculumUnitDraftDto] = []) {
        self.nextLevel = nextLevel
        self.summaryMessage = summaryMessage
        self.units = units
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.nextLevel = c.decodeOrDefault(String.self, forKey: .nextLevel, default: "")
        self.summaryMessage = c.decodeOrDefault(String.self, forKey: .summaryMessage, default: "")
        self.units = c.decodeOrDefault([CurriculumUnitDraftDto].self, forKey: .units, default: [])
    }
}

public struct CurriculumRevisionReplyDto: Codable, Equatable, Sendable {
    public var assistantReply: String
    public var readyToApply: Bool
    public var updatedSubTopic: String
    public var updatedGoalSummary: String
    public var updatedLevel: String
    public var changeSummary: String
    public var remainingUnits: [CurriculumUnitDraftDto]

    public init(
        assistantReply: String = "",
        readyToApply: Bool = false,
        updatedSubTopic: String = "",
        updatedGoalSummary: String = "",
        updatedLevel: String = "",
        changeSummary: String = "",
        remainingUnits: [CurriculumUnitDraftDto] = []
    ) {
        self.assistantReply = assistantReply
        self.readyToApply = readyToApply
        self.updatedSubTopic = updatedSubTopic
        self.updatedGoalSummary = updatedGoalSummary
        self.updatedLevel = updatedLevel
        self.changeSummary = changeSummary
        self.remainingUnits = remainingUnits
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.assistantReply = c.decodeOrDefault(String.self, forKey: .assistantReply, default: "")
        self.readyToApply = c.decodeOrDefault(Bool.self, forKey: .readyToApply, default: false)
        self.updatedSubTopic = c.decodeOrDefault(String.self, forKey: .updatedSubTopic, default: "")
        self.updatedGoalSummary = c.decodeOrDefault(String.self, forKey: .updatedGoalSummary, default: "")
        self.updatedLevel = c.decodeOrDefault(String.self, forKey: .updatedLevel, default: "")
        self.changeSummary = c.decodeOrDefault(String.self, forKey: .changeSummary, default: "")
        self.remainingUnits = c.decodeOrDefault([CurriculumUnitDraftDto].self, forKey: .remainingUnits, default: [])
    }
}

// MARK: - View / Repository Models

public struct SubjectDashboardItem: Identifiable, Equatable, Sendable {
    public var id: Int64 { subject.id }
    public var subject: SubjectEntity
    public var activeUnitTitle: String
    public var completedUnits: Int
    public var totalUnits: Int
    public var totalCards: Int
    public var weakCardsCount: Int
    public var activeUnitReadiness: Float
    public var activeUnitTotalCards: Int
}

public struct UnitProgressItem: Identifiable, Equatable, Sendable {
    public var id: Int64 { unit.id }
    public var unit: CurriculumUnitEntity
    public var totalCards: Int
    public var practicedCards: Int
    public var weakCards: Int

    public var readiness: Float {
        guard totalCards > 0 else { return 0 }
        return min(max(Float(practicedCards) / Float(totalCards), 0), 1)
    }
}

public struct WeakCardItem: Identifiable, Equatable, Sendable {
    public var id: Int64 { card.id }
    public var subjectName: String
    public var card: LearningCardEntity
    public var state: ReviewStateEntity
}

public struct UnitReadiness: Equatable, Sendable {
    public var unit: CurriculumUnitEntity?
    public var readiness: Float
    public var practicedCards: Int
    public var totalCards: Int
    public var allUnitsCompleted: Bool
    public var isFocusUnitReview: Bool
    public var focusRoundTotalCards: Int
    public var anyCardAttempted: Bool

    public init(
        unit: CurriculumUnitEntity?,
        readiness: Float,
        practicedCards: Int = 0,
        totalCards: Int = 0,
        allUnitsCompleted: Bool = false,
        isFocusUnitReview: Bool = false,
        focusRoundTotalCards: Int? = nil,
        anyCardAttempted: Bool = false
    ) {
        self.unit = unit
        self.readiness = readiness
        self.practicedCards = practicedCards
        self.totalCards = totalCards
        self.allUnitsCompleted = allUnitsCompleted
        self.isFocusUnitReview = isFocusUnitReview
        self.focusRoundTotalCards = focusRoundTotalCards ?? totalCards
        self.anyCardAttempted = anyCardAttempted
    }
}

public struct StudyAnswerOutcome: Equatable, Sendable {
    public var reinforcementCreated: Bool
    public var weakCleared: Bool
    public var dailyGoalAchieved: Bool
    public var todayCount: Int
    public var dailyGoal: Int
}

public struct StudyHistorySnapshot: Equatable, Sendable {
    public var totalAttempts: Int
    public var recentCardIds: [Int64]
    public var recentPastCardIds: [Int64]
    public var recentQuestionTypes: [String]
}

public struct CurriculumExpansionResult: Equatable, Sendable {
    public var previousLevel: String
    public var nextLevel: String
    public var summaryMessage: String
    public var addedUnits: [CurriculumUnitEntity]
}

public struct CurriculumRevisionSnapshot: Equatable, Sendable {
    public var subject: SubjectEntity
    public var completedUnits: [CurriculumUnitEntity]
    public var remainingUnits: [CurriculumUnitEntity]
    public var weakTopics: [String]

    public var nextStartOrderIndex: Int {
        (completedUnits.map(\.orderIndex).max() ?? 0) + 1
    }

    public var totalUnitsCount: Int {
        completedUnits.count + remainingUnits.count
    }
}

public struct CurriculumRevisionApplyResult: Equatable, Sendable {
    public var preservedCompletedCount: Int
    public var previousTotalUnits: Int
    public var newTotalUnits: Int
    public var addedRemainingUnits: [CurriculumUnitEntity]
    public var updatedLevel: String
}

public struct PrefetchBatchSummary: Equatable, Sendable {
    public var generatedUnits: Int
    public var generatedCards: Int
    public var alreadyReadyUnits: Int
    public var targetUnitTotal: Int
}

public enum CurriculumExpansionUiState: Equatable, Sendable {
    case idle
    case loading
    case success(CurriculumExpansionResult)
    case error(String)
}

public func currentEpochMillis() -> Int64 {
    Int64(Date().timeIntervalSince1970 * 1000.0)
}
