import Foundation

public struct CheckpointQuestionOutcome: Equatable, Sendable {
    public var cardId: Int64
    public var questionId: Int64
    public var questionType: String
    public var userInput: String
    public var isCorrect: Bool

    public init(
        cardId: Int64,
        questionId: Int64,
        questionType: String,
        userInput: String,
        isCorrect: Bool
    ) {
        self.cardId = cardId
        self.questionId = questionId
        self.questionType = questionType
        self.userInput = userInput
        self.isCorrect = isCorrect
    }
}

/// Central @MainActor repository and app container orchestrating LocalDatabase, Keychain,
/// GeminiClient, SrsScheduler, SoundEffectManager, TtsManager, AppUpdateManager, WidgetKit, and Notifications.
@MainActor
public final class LearningRepository: ObservableObject {
    public static let maxRevisedRemainingUnits = 15

    public let database: LocalDatabase
    public let geminiClient: GeminiClient
    nonisolated public let scheduler = SrsScheduler()
    public let soundManager: SoundEffectManager
    public let ttsManager: TtsManager
    public let updateManager: AppUpdateManager

    @Published public private(set) var store: PersistedStoreState = PersistedStoreState()
    @Published public private(set) var apiKey: String = ""
    @Published public private(set) var expansionStates: [Int64: CurriculumExpansionUiState] = [:]
    @Published public var reinforcementToastSubjectId: Int64?

    private var dataEpoch: Int64 = 0
    private var inFlightReinforcementCardIds: Set<Int64> = []
    private var isPrefetching = false

    public init(database: LocalDatabase = LocalDatabase()) {
        self.database = database
        self.geminiClient = GeminiClient(database: database)
        self.soundManager = SoundEffectManager()
        self.ttsManager = TtsManager()
        self.updateManager = AppUpdateManager(database: database)
        self.apiKey = KeychainHelper.loadApiKey()

        Task {
            await reloadStore()
            await syncWidgetAndNotifications()
        }
    }

    public func reloadStore() async {
        let snap = await database.snapshot()
        self.store = snap
        self.soundManager.isEnabled = snap.settings.soundEffectsEnabled
    }

    // MARK: - Reactive Computed Views

    public var settings: AppSettings { store.settings }
    public var subjects: [SubjectEntity] { store.subjects }

    private func isCardMasteredForUnit(_ state: ReviewStateEntity?) -> Bool {
        guard let state else { return false }
        return state.masteryLevel >= 2 && !state.isWeak
    }

    private func coreUsableCards(
        unitCards: [LearningCardEntity],
        questionCardIds: Set<Int64>
    ) -> [LearningCardEntity] {
        let usable = unitCards.filter { questionCardIds.contains($0.id) }
        let core = usable.filter { !$0.isAiReinforced }
        return core.isEmpty ? usable : core
    }

    public var subjectDashboards: [SubjectDashboardItem] {
        let unitsBySubject = Dictionary(grouping: store.units, by: \.subjectId)
        let cardsBySubject = Dictionary(grouping: store.cards, by: \.subjectId)
        let questionCardIds = Set(store.questions.map(\.cardId))
        let statesBySubject = Dictionary(grouping: store.reviewStates, by: \.subjectId)

        return store.subjects.map { subject in
            let units = (unitsBySubject[subject.id] ?? []).sorted { $0.orderIndex < $1.orderIndex }
            let activeUnit = units.first(where: { $0.status == UnitStatus.active }) ?? units.last
            let cards = cardsBySubject[subject.id] ?? []
            let states = statesBySubject[subject.id] ?? []
            let statesByCard = Dictionary(uniqueKeysWithValues: states.map { ($0.cardId, $0) })
            let allDone = !units.isEmpty && units.allSatisfy { $0.status == UnitStatus.completed }

            let activeUsableCards: [LearningCardEntity]
            if let activeUnit, !allDone {
                activeUsableCards = coreUsableCards(
                    unitCards: cards.filter { $0.unitId == activeUnit.id },
                    questionCardIds: questionCardIds
                )
            } else {
                activeUsableCards = []
            }
            let activeReadiness: Float
            if !activeUsableCards.isEmpty {
                let mastered = activeUsableCards.filter { isCardMasteredForUnit(statesByCard[$0.id]) }.count
                activeReadiness = Float(mastered) / Float(activeUsableCards.count)
            } else {
                activeReadiness = 0
            }

            let activeTitle: String
            if allDone {
                activeTitle = "모든 단원 완료 🎉"
            } else if let activeUnit {
                activeTitle = activeUnit.title
            } else {
                activeTitle = "준비 중"
            }

            return SubjectDashboardItem(
                subject: subject,
                activeUnitTitle: activeTitle,
                completedUnits: units.filter { $0.status == UnitStatus.completed }.count,
                totalUnits: units.count,
                totalCards: cards.count,
                weakCardsCount: states.filter(\.isWeak).count,
                activeUnitReadiness: activeReadiness,
                activeUnitTotalCards: activeUsableCards.count
            )
        }
    }

    public func subject(by id: Int64) -> SubjectEntity? {
        store.subjects.first(where: { $0.id == id })
    }

    public func units(for subjectId: Int64) -> [CurriculumUnitEntity] {
        store.units
            .filter { $0.subjectId == subjectId }
            .sorted { $0.orderIndex < $1.orderIndex }
    }

    public func unitProgressList(for subjectId: Int64) -> [UnitProgressItem] {
        let subjectUnits = units(for: subjectId)
        let subjectCards = store.cards.filter { $0.subjectId == subjectId }
        let cardsByUnit = Dictionary(grouping: subjectCards, by: \.unitId)
        let questionCardIds = Set(store.questions.filter { $0.subjectId == subjectId }.map(\.cardId))
        let statesByCard = Dictionary(
            uniqueKeysWithValues: store.reviewStates.filter { $0.subjectId == subjectId }.map { ($0.cardId, $0) }
        )

        return subjectUnits.map { unit in
            let allUnitCards = cardsByUnit[unit.id] ?? []
            let coreCards = coreUsableCards(unitCards: allUnitCards, questionCardIds: questionCardIds)
            let unitStates = allUnitCards.compactMap { statesByCard[$0.id] }
            return UnitProgressItem(
                unit: unit,
                totalCards: coreCards.count,
                practicedCards: coreCards.filter { isCardMasteredForUnit(statesByCard[$0.id]) }.count,
                weakCards: unitStates.filter(\.isWeak).count
            )
        }
    }

    public func exams(for subjectId: Int64) -> [ExamSessionEntity] {
        store.exams
            .filter { $0.subjectId == subjectId }
            .sorted { $0.takenAt > $1.takenAt }
    }

    public var allExamsSorted: [ExamSessionEntity] {
        store.exams.sorted { $0.takenAt > $1.takenAt }
    }

    public var todayCount: Int {
        let startOfDay = Calendar.current.startOfDay(for: Date())
        let startMillis = Int64(startOfDay.timeIntervalSince1970 * 1000.0)
        return store.attempts.filter { $0.answeredAt >= startMillis }.count
    }

    public var streakDays: Int {
        guard !store.attempts.isEmpty else { return 0 }
        let cal = Calendar.current
        let studiedDays = Set(store.attempts.map { attempt -> Date in
            let d = Date(timeIntervalSince1970: Double(attempt.answeredAt) / 1000.0)
            return cal.startOfDay(for: d)
        })
        var streak = 0
        var cursor = cal.startOfDay(for: Date())
        if !studiedDays.contains(cursor) {
            guard let yesterday = cal.date(byAdding: .day, value: -1, to: cursor) else { return 0 }
            cursor = yesterday
        }
        while studiedDays.contains(cursor) {
            streak += 1
            guard let prev = cal.date(byAdding: .day, value: -1, to: cursor) else { break }
            cursor = prev
        }
        return streak
    }

    public var recentAccuracy: (correct: Int, total: Int) {
        let recent = store.attempts.sorted { $0.answeredAt > $1.answeredAt }.prefix(500)
        let correct = recent.filter(\.isCorrect).count
        return (correct, recent.count)
    }

    public var weakCards: [WeakCardItem] {
        let subjectsById = Dictionary(uniqueKeysWithValues: store.subjects.map { ($0.id, $0.name) })
        let cardsById = Dictionary(uniqueKeysWithValues: store.cards.map { ($0.id, $0) })
        return store.reviewStates
            .filter(\.isWeak)
            .sorted { a, b in
                if a.wrongCount != b.wrongCount { return a.wrongCount > b.wrongCount }
                return a.lastReviewedAt > b.lastReviewedAt
            }
            .compactMap { st in
                guard let card = cardsById[st.cardId] else { return nil }
                return WeakCardItem(
                    subjectName: subjectsById[st.subjectId] ?? "과목",
                    card: card,
                    state: st
                )
            }
    }

    public func isTheoryViewed(unitId: Int64) -> Bool {
        store.viewedTheoryUnitIds.contains(unitId)
    }

    // MARK: - Settings, API Key & Backup

    public func saveApiKey(_ rawKey: String) throws {
        try KeychainHelper.saveApiKey(rawKey)
        self.apiKey = KeychainHelper.loadApiKey()
    }

    public func updateSettings(_ transform: @Sendable (AppSettings) -> AppSettings) async {
        let updated = await database.updateSettings(transform)
        self.soundManager.isEnabled = updated.soundEffectsEnabled
        await reloadStore()
        await syncWidgetAndNotifications()
    }

    public func exportBackupJson() async throws -> String {
        try await database.exportBackupJson()
    }

    public func importBackupJson(_ rawJson: String) async throws {
        dataEpoch &+= 1
        inFlightReinforcementCardIds.removeAll()
        expansionStates.removeAll()
        _ = try await database.importBackupJson(rawJson)
        await reloadStore()
        await syncWidgetAndNotifications()
    }

    // MARK: - Widget & Notifications Sync

    public func syncWidgetAndNotifications() async {
        let snap = await database.snapshot()
        let mainSubject = snap.subjects.first(where: \.isMainForWidget) ?? snap.subjects.first
        guard let mainSubject else {
            SharedWidgetBridge.saveSnapshot(nil)
            await NotificationScheduler.syncSchedules(settings: snap.settings, widgetSnapshot: nil)
            return
        }

        let subjectUnits = snap.units
            .filter { $0.subjectId == mainSubject.id }
            .sorted { $0.orderIndex < $1.orderIndex }
        let unitsById = Dictionary(uniqueKeysWithValues: subjectUnits.map { ($0.id, $0) })
        let allDone = !subjectUnits.isEmpty && subjectUnits.allSatisfy { $0.status == UnitStatus.completed }
        let unlockedIds = Set(subjectUnits.filter { $0.status != UnitStatus.locked }.map(\.id))
        let activeUnit = subjectUnits.first(where: { $0.status == UnitStatus.active }) ?? subjectUnits.last
        let subjectCards = snap.cards.filter { $0.subjectId == mainSubject.id }

        let pool: [LearningCardEntity]
        if allDone {
            pool = subjectCards
                .filter { unlockedIds.contains($0.unitId) }
                .sorted { ($0.unitOrderIndex, $0.id) < ($1.unitOrderIndex, $1.id) }
        } else if let activeUnit {
            let activeCards = subjectCards.filter { $0.unitId == activeUnit.id }
            pool = activeCards.isEmpty ? subjectCards.filter { unlockedIds.contains($0.unitId) } : activeCards
        } else {
            pool = subjectCards.filter { unlockedIds.contains($0.unitId) }
        }

        let items: [WidgetCardItem] = pool.prefix(60).map { card in
            let u = unitsById[card.unitId]
            return WidgetCardItem(
                cardId: card.id,
                unitOrderIndex: u?.orderIndex ?? card.unitOrderIndex,
                unitTitle: u?.title ?? "",
                cardTitle: card.title,
                microSummary: card.microSummary,
                exampleText: card.exampleText
            )
        }

        // Preserve any widget button advances since last app launch
        let existingWidgetIndex = SharedWidgetBridge.loadSnapshot()
            .flatMap { $0.subjectId == mainSubject.id ? $0.currentIndex : nil }
        let idx = existingWidgetIndex ?? snap.settings.widgetCardIndex

        let widgetPayload = WidgetSnapshotPayload(
            subjectId: mainSubject.id,
            subjectName: mainSubject.name,
            subTopic: mainSubject.subTopic,
            userLevel: mainSubject.userLevel,
            currentIndex: max(0, idx),
            cards: items
        )
        SharedWidgetBridge.saveSnapshot(widgetPayload)
        await NotificationScheduler.syncSchedules(settings: snap.settings, widgetSnapshot: widgetPayload)
    }

    // MARK: - Subject & Curriculum Lifecycle

    public func createSubjectFromEvaluation(
        name: String,
        subTopic: String,
        goalSummary: String,
        ttsEnabled: Bool,
        ttsLocale: String,
        evaluation: LevelEvaluationDto,
        levelTestCorrect: Int,
        levelTestTotal: Int
    ) async -> Int64 {
        let subjectId: Int64 = await database.mutate { s in
            let shouldBeMain = s.subjects.isEmpty
            let sId = s.nextSubjectId
            s.nextSubjectId += 1

            s.subjects.append(
                SubjectEntity(
                    id: sId,
                    name: name,
                    subTopic: subTopic,
                    goalSummary: goalSummary,
                    userLevel: evaluation.assessedLevel,
                    isMainForWidget: shouldBeMain,
                    ttsEnabled: ttsEnabled,
                    ttsLocale: ttsLocale
                )
            )

            let rawUnits = evaluation.units.isEmpty
                ? [CurriculumUnitDraftDto(orderIndex: 1, title: "\(subTopic) 기초 핵심", description: "\(name) \(subTopic) 핵심 개념 입문")]
                : evaluation.units

            for (idx, u) in rawUnits.sorted(by: { $0.orderIndex < $1.orderIndex }).enumerated() {
                let uId = s.nextUnitId
                s.nextUnitId += 1
                s.units.append(
                    CurriculumUnitEntity(
                        id: uId,
                        subjectId: sId,
                        orderIndex: idx + 1,
                        title: u.title,
                        description: u.description,
                        status: idx == 0 ? UnitStatus.active : UnitStatus.locked,
                        isPrefetched: false
                    )
                )
            }

            let scorePct = levelTestTotal > 0 ? (levelTestCorrect * 100) / levelTestTotal : 0
            let exId = s.nextExamId
            s.nextExamId += 1
            s.exams.append(
                ExamSessionEntity(
                    id: exId,
                    subjectId: sId,
                    examType: ExamType.levelTest,
                    totalQuestions: levelTestTotal,
                    correctCount: levelTestCorrect,
                    scorePercent: scorePct,
                    passed: true,
                    aiFeedback: evaluation.feedback
                )
            )
            return sId
        }

        await reloadStore()
        _ = try? await ensureActiveUnitPrefetched(subjectId: subjectId)
        await syncWidgetAndNotifications()
        return subjectId
    }

    public func setMainWidgetSubject(_ subjectId: Int64) async {
        await database.mutate { s in
            for i in s.subjects.indices {
                s.subjects[i].isMainForWidget = (s.subjects[i].id == subjectId)
            }
            s.settings.widgetCardIndex = 0
        }
        SharedWidgetBridge.saveSnapshot(nil)
        await reloadStore()
        await syncWidgetAndNotifications()
    }

    public func updateSubjectTts(subjectId: Int64, enabled: Bool, locale: String) async {
        await database.mutate { s in
            if let idx = s.subjects.firstIndex(where: { $0.id == subjectId }) {
                s.subjects[idx].ttsEnabled = enabled
                s.subjects[idx].ttsLocale = locale
            }
        }
        await reloadStore()
    }

    public func deleteSubject(_ subject: SubjectEntity) async {
        dataEpoch &+= 1
        expansionStates.removeValue(forKey: subject.id)
        await database.mutate { s in
            let deletedUnitIds = Set(s.units.filter { $0.subjectId == subject.id }.map(\.id))
            s.subjects.removeAll { $0.id == subject.id }
            s.units.removeAll { $0.subjectId == subject.id }
            s.cards.removeAll { $0.subjectId == subject.id }
            s.questions.removeAll { $0.subjectId == subject.id }
            s.reviewStates.removeAll { $0.subjectId == subject.id }
            s.attempts.removeAll { $0.subjectId == subject.id }
            s.exams.removeAll { $0.subjectId == subject.id }
            for uid in deletedUnitIds {
                s.viewedTheoryUnitIds.remove(uid)
            }
            if !s.subjects.isEmpty && !s.subjects.contains(where: \.isMainForWidget) {
                s.subjects[0].isMainForWidget = true
            }
        }
        await reloadStore()
        await syncWidgetAndNotifications()
    }

    public func getCurriculumRevisionSnapshot(subjectId: Int64) async -> CurriculumRevisionSnapshot? {
        let snap = await database.snapshot()
        guard let subject = snap.subjects.first(where: { $0.id == subjectId }) else { return nil }
        let subjectUnits = snap.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }
        let completed = subjectUnits.filter { $0.status == UnitStatus.completed }
        let remaining = subjectUnits.filter { $0.status != UnitStatus.completed }
        let cardsById = Dictionary(uniqueKeysWithValues: snap.cards.filter { $0.subjectId == subjectId }.map { ($0.id, $0) })

        var weakTopics: [String] = []
        var seen = Set<String>()
        for st in snap.reviewStates.filter({ $0.subjectId == subjectId && $0.isWeak }).sorted(by: { $0.wrongCount > $1.wrongCount }) {
            if let title = cardsById[st.cardId]?.title, seen.insert(title).inserted {
                weakTopics.append(title)
                if weakTopics.count >= 10 { break }
            }
        }
        return CurriculumRevisionSnapshot(
            subject: subject,
            completedUnits: completed,
            remainingUnits: remaining,
            weakTopics: weakTopics
        )
    }

    public func applyRevisedRemainingCurriculum(
        subjectId: Int64,
        updatedSubTopic: String,
        updatedGoalSummary: String,
        updatedLevel: String,
        draftRemainingUnits: [CurriculumUnitDraftDto]
    ) async throws -> CurriculumRevisionApplyResult {
        var seenDraftTitles = Set<String>()
        var rawClean: [CurriculumUnitDraftDto] = []
        for draft in draftRemainingUnits.sorted(by: { $0.orderIndex < $1.orderIndex }) {
            let t = draft.title.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !t.isEmpty else { continue }
            if seenDraftTitles.insert(t.lowercased()).inserted {
                rawClean.append(CurriculumUnitDraftDto(orderIndex: draft.orderIndex, title: t, description: draft.description))
            }
            if rawClean.count >= Self.maxRevisedRemainingUnits { break }
        }
        guard !rawClean.isEmpty else {
            throw GeminiApiException("적용할 새 단원이 없습니다. AI와 대화를 통해 재구성할 단원을 먼저 생성해 주세요.")
        }
        let rawCleanSnap = rawClean

        dataEpoch &+= 1
        let result: CurriculumRevisionApplyResult = try await database.mutate { s in
            guard let subjIdx = s.subjects.firstIndex(where: { $0.id == subjectId }) else {
                throw GeminiApiException("과목을 찾을 수 없습니다.")
            }
            let currentUnits = s.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }
            let completedUnits = currentUnits.filter { $0.status == UnitStatus.completed }
            let removedUnitIds = Set(currentUnits.filter { $0.status != UnitStatus.completed }.map(\.id))
            let completedTitles = Set(completedUnits.map { $0.title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() })

            var deduplicated = rawCleanSnap.filter { !completedTitles.contains($0.title.lowercased()) }
            if deduplicated.isEmpty {
                deduplicated = rawCleanSnap.map {
                    CurriculumUnitDraftDto(orderIndex: $0.orderIndex, title: "\($0.title) (심화)", description: $0.description)
                }
            }

            // Re-index completed units contiguously 1..K
            for (idx, comp) in completedUnits.enumerated() {
                let expectedOrder = idx + 1
                if comp.orderIndex != expectedOrder {
                    if let uIdx = s.units.firstIndex(where: { $0.id == comp.id }) {
                        s.units[uIdx].orderIndex = expectedOrder
                    }
                    for cIdx in s.cards.indices where s.cards[cIdx].unitId == comp.id {
                        s.cards[cIdx].unitOrderIndex = expectedOrder
                    }
                    for rIdx in s.reviewStates.indices where s.reviewStates[rIdx].unitId == comp.id {
                        s.reviewStates[rIdx].unitOrderIndex = expectedOrder
                    }
                }
            }

            // Cascade remove uncompleted units + their cards/questions/reviewStates
            let removedCardIds = Set(s.cards.filter { removedUnitIds.contains($0.unitId) }.map(\.id))
            s.units.removeAll { removedUnitIds.contains($0.id) }
            s.cards.removeAll { removedUnitIds.contains($0.unitId) }
            s.questions.removeAll { removedCardIds.contains($0.cardId) || removedUnitIds.contains($0.unitId) }
            s.reviewStates.removeAll { removedCardIds.contains($0.cardId) || removedUnitIds.contains($0.unitId) }
            for uid in removedUnitIds {
                s.viewedTheoryUnitIds.remove(uid)
            }

            let startOrder = completedUnits.count + 1
            var inserted: [CurriculumUnitEntity] = []
            for (idx, draft) in deduplicated.enumerated() {
                let uid = s.nextUnitId
                s.nextUnitId += 1
                let entity = CurriculumUnitEntity(
                    id: uid,
                    subjectId: subjectId,
                    orderIndex: startOrder + idx,
                    title: draft.title.trimmingCharacters(in: .whitespacesAndNewlines),
                    description: draft.description.trimmingCharacters(in: .whitespacesAndNewlines),
                    status: idx == 0 ? UnitStatus.active : UnitStatus.locked,
                    isPrefetched: false
                )
                s.units.append(entity)
                inserted.append(entity)
            }

            let subTrim = updatedSubTopic.trimmingCharacters(in: .whitespacesAndNewlines)
            let goalTrim = updatedGoalSummary.trimmingCharacters(in: .whitespacesAndNewlines)
            let levelTrim = updatedLevel.trimmingCharacters(in: .whitespacesAndNewlines)
            if !subTrim.isEmpty { s.subjects[subjIdx].subTopic = subTrim }
            if !goalTrim.isEmpty { s.subjects[subjIdx].goalSummary = goalTrim }
            if !levelTrim.isEmpty { s.subjects[subjIdx].userLevel = levelTrim }

            return CurriculumRevisionApplyResult(
                preservedCompletedCount: completedUnits.count,
                previousTotalUnits: currentUnits.count,
                newTotalUnits: completedUnits.count + inserted.count,
                addedRemainingUnits: inserted,
                updatedLevel: s.subjects[subjIdx].userLevel
            )
        }

        clearCurriculumExpansionState(subjectId: subjectId)
        await reloadStore()
        _ = try? await ensureActiveUnitPrefetched(subjectId: subjectId)
        await syncWidgetAndNotifications()
        return result
    }

    public func expansionState(for subjectId: Int64) -> CurriculumExpansionUiState {
        expansionStates[subjectId] ?? .idle
    }

    public func clearCurriculumExpansionState(subjectId: Int64) {
        if case .loading = expansionStates[subjectId] { return }
        expansionStates.removeValue(forKey: subjectId)
    }

    public func startCurriculumExpansion(subjectId: Int64) {
        if let cur = expansionStates[subjectId] {
            if case .loading = cur { return }
            if case .success = cur { return }
        }
        expansionStates[subjectId] = .loading

        Task {
            do {
                let res = try await expandCurriculumToNextStage(subjectId: subjectId)
                if subject(by: subjectId) != nil {
                    expansionStates[subjectId] = .success(res)
                } else {
                    expansionStates.removeValue(forKey: subjectId)
                }
            } catch {
                if subject(by: subjectId) != nil {
                    expansionStates[subjectId] = .error(error.localizedDescription)
                } else {
                    expansionStates.removeValue(forKey: subjectId)
                }
            }
        }
    }

    public func expandCurriculumToNextStage(subjectId: Int64) async throws -> CurriculumExpansionResult {
        let snap = await database.snapshot()
        guard let subj = snap.subjects.first(where: { $0.id == subjectId }) else {
            throw GeminiApiException("과목을 찾을 수 없습니다.")
        }
        let existingUnits = snap.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }
        guard !existingUnits.isEmpty && existingUnits.allSatisfy({ $0.status == UnitStatus.completed }) else {
            throw GeminiApiException("모든 기존 단원을 완료한 뒤에 다음 단계로 확장할 수 있습니다.")
        }

        let completedTitles = existingUnits.map { "\($0.orderIndex)단원: \($0.title)" }
        let cardsById = Dictionary(uniqueKeysWithValues: snap.cards.filter { $0.subjectId == subjectId }.map { ($0.id, $0) })
        var weakTopics: [String] = []
        var seenWeak = Set<String>()
        for st in snap.reviewStates.filter({ $0.subjectId == subjectId && $0.isWeak }).sorted(by: { $0.wrongCount > $1.wrongCount }) {
            if let t = cardsById[st.cardId]?.title, seenWeak.insert(t).inserted {
                weakTopics.append(t)
                if weakTopics.count >= 10 { break }
            }
        }

        let nextStartOrder = (existingUnits.map(\.orderIndex).max() ?? 0) + 1
        let dto = try await geminiClient.generateNextStageCurriculum(
            subject: subj.name,
            subTopic: subj.subTopic,
            goalSummary: subj.goalSummary,
            currentLevel: subj.userLevel,
            completedUnitTitles: completedTitles,
            weakTopics: weakTopics,
            startOrderIndex: nextStartOrder,
            unitCount: 5
        )

        let existingTitleSet = Set(existingUnits.map { $0.title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() })
        var seenDraft = Set<String>()
        var cleanUnits: [CurriculumUnitDraftDto] = []
        for u in dto.units.sorted(by: { $0.orderIndex < $1.orderIndex }) {
            let t = u.title.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !t.isEmpty else { continue }
            let lower = t.lowercased()
            if !existingTitleSet.contains(lower) && seenDraft.insert(lower).inserted {
                cleanUnits.append(u)
                if cleanUnits.count >= 6 { break }
            }
        }
        guard !cleanUnits.isEmpty else {
            throw GeminiApiException("AI가 기존 단원과 중복되지 않는 새 단원을 생성하지 못했습니다. 다시 시도해 주세요.")
        }
        let cleanUnitsSnap = cleanUnits

        let nextLevelRaw = dto.nextLevel.trimmingCharacters(in: .whitespacesAndNewlines)
        let (prevLevel, finalNextLevel, addedUnits): (String, String, [CurriculumUnitEntity]) = try await database.mutate { s in
            guard let sIdx = s.subjects.firstIndex(where: { $0.id == subjectId }) else {
                throw GeminiApiException("과목을 찾을 수 없습니다.")
            }
            let curUnits = s.units.filter { $0.subjectId == subjectId }
            guard !curUnits.isEmpty && curUnits.allSatisfy({ $0.status == UnitStatus.completed }) else {
                throw GeminiApiException("이미 진행 중인 단원이 있습니다.")
            }
            let prev = s.subjects[sIdx].userLevel
            let resolvedLevel = nextLevelRaw.isEmpty ? prev : nextLevelRaw
            let startOrder = (curUnits.map(\.orderIndex).max() ?? 0) + 1

            var inserted: [CurriculumUnitEntity] = []
            for (idx, draft) in cleanUnitsSnap.enumerated() {
                let uid = s.nextUnitId
                s.nextUnitId += 1
                let entity = CurriculumUnitEntity(
                    id: uid,
                    subjectId: subjectId,
                    orderIndex: startOrder + idx,
                    title: draft.title.trimmingCharacters(in: .whitespacesAndNewlines),
                    description: draft.description.trimmingCharacters(in: .whitespacesAndNewlines),
                    status: idx == 0 ? UnitStatus.active : UnitStatus.locked,
                    isPrefetched: false
                )
                s.units.append(entity)
                inserted.append(entity)
            }
            s.subjects[sIdx].userLevel = resolvedLevel
            return (prev, resolvedLevel, inserted)
        }

        await reloadStore()
        _ = try? await ensureActiveUnitPrefetched(subjectId: subjectId)
        await syncWidgetAndNotifications()

        let summary = dto.summaryMessage.trimmingCharacters(in: .whitespacesAndNewlines)
        return CurriculumExpansionResult(
            previousLevel: prevLevel,
            nextLevel: finalNextLevel,
            summaryMessage: summary.isEmpty ? "축하합니다! \(finalNextLevel) 단계의 새 단원 \(addedUnits.count)개가 열렸습니다." : summary,
            addedUnits: addedUnits
        )
    }

    // MARK: - Prefetch & Theory

    nonisolated public static func selectTargetUnitsForPrefetch(
        units: [CurriculumUnitEntity],
        aheadUnitCount: Int
    ) -> [CurriculumUnitEntity] {
        guard !units.isEmpty else { return [] }
        let sorted = units.sorted { $0.orderIndex < $1.orderIndex }
        guard let active = sorted.first(where: { $0.status == UnitStatus.active }) else {
            return []
        }
        let safeAhead = min(
            max(aheadUnitCount, AppSettings.minPrefetchAheadUnits),
            AppSettings.maxPrefetchAheadUnits
        )
        let upcomingLocked = sorted
            .filter { $0.orderIndex > active.orderIndex && $0.status == UnitStatus.locked }
            .prefix(safeAhead)
        return [active] + Array(upcomingLocked)
    }

    @discardableResult
    public func ensureActiveUnitPrefetched(subjectId: Int64) async throws -> Int {
        let snap = await database.snapshot()
        guard let activeUnit = snap.units.first(where: { $0.subjectId == subjectId && $0.status == UnitStatus.active }) else {
            return 0
        }
        return try await prefetchSingleUnit(subjectId: subjectId, unitId: activeUnit.id)
    }

    @discardableResult
    public func ensureUnitPrefetched(subjectId: Int64, unitId: Int64) async throws -> Int {
        let snap = await database.snapshot()
        guard let unit = snap.units.first(where: { $0.id == unitId && $0.subjectId == subjectId }),
              unit.status != UnitStatus.locked else {
            return 0
        }
        return try await prefetchSingleUnit(subjectId: subjectId, unitId: unit.id)
    }

    private func prefetchSingleUnit(subjectId: Int64, unitId: Int64) async throws -> Int {
        while isPrefetching {
            try await Task.sleep(nanoseconds: 150_000_000)
        }
        isPrefetching = true
        defer { isPrefetching = false }

        let snap = await database.snapshot()
        guard let subject = snap.subjects.first(where: { $0.id == subjectId }),
              let unit = snap.units.first(where: { $0.id == unitId && $0.subjectId == subjectId }) else {
            return 0
        }
        let existingCards = snap.cards.filter { $0.unitId == unit.id }
        if unit.isPrefetched && !existingCards.isEmpty {
            return existingCards.count
        }

        let existingTitles = Array(
            snap.cards
                .filter { $0.subjectId == subjectId && !$0.isAiReinforced }
                .suffix(60)
                .map(\.title)
        )
        let batchSize = snap.settings.prefetchBatchSize
        let batch = try await geminiClient.generateUnitContentBatch(
            subject: subject.name,
            subTopic: subject.subTopic,
            userLevel: subject.userLevel,
            unitTitle: unit.title,
            unitDescription: unit.description,
            count: batchSize,
            existingTitles: existingTitles
        )

        let saved = await saveGeneratedCards(subjectId: subjectId, unitId: unit.id, cards: batch.cards)
        await reloadStore()
        if saved > 0 {
            await syncWidgetAndNotifications()
        }
        return saved
    }

    public func prefetchUpcomingForAllSubjectsDetailed() async throws -> PrefetchBatchSummary {
        while isPrefetching {
            try await Task.sleep(nanoseconds: 150_000_000)
        }
        isPrefetching = true
        defer { isPrefetching = false }

        var generatedUnits = 0
        var generatedCards = 0
        var alreadyReadyUnits = 0
        var targetUnitTotal = 0

        let initialSnap = await database.snapshot()
        let batchSize = initialSnap.settings.prefetchBatchSize
        let aheadCount = initialSnap.settings.prefetchAheadUnitCount

        for subject in initialSnap.subjects {
            let curSnap = await database.snapshot()
            let subjectUnits = curSnap.units.filter { $0.subjectId == subject.id }
            let targets = Self.selectTargetUnitsForPrefetch(units: subjectUnits, aheadUnitCount: aheadCount)
            targetUnitTotal += targets.count

            for target in targets {
                let latestSnap = await database.snapshot()
                guard let latestUnit = latestSnap.units.first(where: { $0.id == target.id }),
                      latestUnit.status != UnitStatus.completed else { continue }
                let existing = latestSnap.cards.filter { $0.unitId == latestUnit.id }
                if !existing.isEmpty && (latestUnit.isPrefetched || existing.count >= batchSize) {
                    if !latestUnit.isPrefetched {
                        await database.mutate { s in
                            if let idx = s.units.firstIndex(where: { $0.id == latestUnit.id }) {
                                s.units[idx].isPrefetched = true
                            }
                        }
                    }
                    alreadyReadyUnits += 1
                    continue
                }

                let existingTitles = Array(
                    latestSnap.cards
                        .filter { $0.subjectId == subject.id && !$0.isAiReinforced }
                        .suffix(80)
                        .map(\.title)
                )
                let batch = try await geminiClient.generateUnitContentBatch(
                    subject: subject.name,
                    subTopic: subject.subTopic,
                    userLevel: subject.userLevel,
                    unitTitle: latestUnit.title,
                    unitDescription: latestUnit.description,
                    count: batchSize,
                    existingTitles: existingTitles
                )
                let saved = await saveGeneratedCards(subjectId: subject.id, unitId: latestUnit.id, cards: batch.cards)
                if saved > 0 {
                    generatedUnits += 1
                    generatedCards += saved
                }
            }
        }

        await reloadStore()
        if generatedCards > 0 {
            await syncWidgetAndNotifications()
        }
        return PrefetchBatchSummary(
            generatedUnits: generatedUnits,
            generatedCards: generatedCards,
            alreadyReadyUnits: alreadyReadyUnits,
            targetUnitTotal: targetUnitTotal
        )
    }

    private func hasCompleteQuestion(_ dto: GeneratedCardDto) -> Bool {
        let title = dto.title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return false }

        let mcAns = dto.multipleChoice.answerText.trimmingCharacters(in: .whitespacesAndNewlines)
        let mcPrompt = dto.multipleChoice.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let mcChoices = (!mcAns.isEmpty && !mcPrompt.isEmpty)
            ? GeminiClient.resolveMultipleChoiceOptions(rawChoices: dto.multipleChoice.choices, rawAnswer: mcAns).1
            : []
        let hasMc = mcChoices.count >= 2

        let saAns = dto.shortAnswer.answerText.trimmingCharacters(in: .whitespacesAndNewlines)
        let saPrompt = dto.shortAnswer.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasSa = !saAns.isEmpty && !saPrompt.isEmpty

        return hasMc || hasSa
    }

    nonisolated private static func encodeStringArray(_ items: [String]) -> String {
        guard let data = try? JSONEncoder().encode(items) else { return "[]" }
        return String(decoding: data, as: UTF8.self)
    }

    private func saveGeneratedCards(
        subjectId: Int64,
        unitId: Int64,
        cards: [GeneratedCardDto]
    ) async -> Int {
        let validCards = cards.filter { hasCompleteQuestion($0) }
        guard !validCards.isEmpty else { return 0 }

        return await database.mutate { s in
            guard let uIdx = s.units.firstIndex(where: { $0.id == unitId && $0.subjectId == subjectId }) else {
                return 0
            }
            let unitOrder = s.units[uIdx].orderIndex
            var savedCount = 0

            for dto in validCards {
                let cardId = s.nextCardId
                s.nextCardId += 1

                s.cards.append(
                    LearningCardEntity(
                        id: cardId,
                        subjectId: subjectId,
                        unitId: unitId,
                        unitOrderIndex: unitOrder,
                        title: dto.title.trimmingCharacters(in: .whitespacesAndNewlines),
                        microSummary: dto.microSummary.trimmingCharacters(in: .whitespacesAndNewlines),
                        detailExplanation: dto.detailExplanation.trimmingCharacters(in: .whitespacesAndNewlines),
                        exampleText: dto.exampleText.trimmingCharacters(in: .whitespacesAndNewlines),
                        ttsText: dto.ttsText.trimmingCharacters(in: .whitespacesAndNewlines),
                        isAiReinforced: false
                    )
                )
                s.reviewStates.append(
                    ReviewStateEntity(
                        cardId: cardId,
                        subjectId: subjectId,
                        unitId: unitId,
                        unitOrderIndex: unitOrder
                    )
                )

                let rawMcAns = dto.multipleChoice.answerText.trimmingCharacters(in: .whitespacesAndNewlines)
                let mcPrompt = dto.multipleChoice.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
                if !rawMcAns.isEmpty && !mcPrompt.isEmpty {
                    let (resolvedMcAns, mcChoices) = GeminiClient.resolveMultipleChoiceOptions(
                        rawChoices: dto.multipleChoice.choices,
                        rawAnswer: rawMcAns
                    )
                    if mcChoices.count >= 2 {
                        let qId = s.nextQuestionId
                        s.nextQuestionId += 1
                        let accepted = Array(Set((dto.multipleChoice.acceptedAnswers + [resolvedMcAns, rawMcAns])
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }))
                        s.questions.append(
                            QuizQuestionEntity(
                                id: qId,
                                subjectId: subjectId,
                                unitId: unitId,
                                cardId: cardId,
                                type: QuestionType.multipleChoice,
                                prompt: mcPrompt,
                                choicesJson: Self.encodeStringArray(mcChoices),
                                answerText: resolvedMcAns,
                                acceptedAnswersJson: Self.encodeStringArray(accepted),
                                wrongReason: dto.multipleChoice.wrongReason.trimmingCharacters(in: .whitespacesAndNewlines)
                            )
                        )
                    }
                }

                let saAns = dto.shortAnswer.answerText.trimmingCharacters(in: .whitespacesAndNewlines)
                let saPrompt = dto.shortAnswer.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
                if !saAns.isEmpty && !saPrompt.isEmpty {
                    let qId = s.nextQuestionId
                    s.nextQuestionId += 1
                    let accepted = Array(Set((dto.shortAnswer.acceptedAnswers + [saAns])
                        .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                        .filter { !$0.isEmpty }))
                    s.questions.append(
                        QuizQuestionEntity(
                            id: qId,
                            subjectId: subjectId,
                            unitId: unitId,
                            cardId: cardId,
                            type: QuestionType.shortAnswer,
                            prompt: saPrompt,
                            choicesJson: "[]",
                            answerText: saAns,
                            acceptedAnswersJson: Self.encodeStringArray(accepted),
                            wrongReason: dto.shortAnswer.wrongReason.trimmingCharacters(in: .whitespacesAndNewlines)
                        )
                    )
                }
                savedCount += 1
            }

            if savedCount > 0 {
                s.units[uIdx].isPrefetched = true
            }
            return savedCount
        }
    }

    public func getUnitTheory(
        subjectId: Int64,
        unitId: Int64? = nil
    ) async throws -> (CurriculumUnitEntity?, [LearningCardEntity]) {
        let snap = await database.snapshot()
        let subjectUnits = snap.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }
        guard !subjectUnits.isEmpty else { return (nil, []) }

        let targetUnit: CurriculumUnitEntity?
        if let unitId {
            targetUnit = subjectUnits.first(where: { $0.id == unitId && $0.status != UnitStatus.locked })
        } else {
            targetUnit = subjectUnits.first(where: { $0.status == UnitStatus.active }) ?? subjectUnits.last
        }
        guard let targetUnit else { return (nil, []) }

        var unitCards = snap.cards.filter { $0.unitId == targetUnit.id }
        if unitCards.isEmpty && targetUnit.status != UnitStatus.locked {
            _ = try await ensureUnitPrefetched(subjectId: subjectId, unitId: targetUnit.id)
            let updatedSnap = await database.snapshot()
            unitCards = updatedSnap.cards.filter { $0.unitId == targetUnit.id }
        }

        let ordered = unitCards.sorted { a, b in
            if a.isAiReinforced != b.isAiReinforced { return !a.isAiReinforced && b.isAiReinforced }
            return a.id < b.id
        }
        if !ordered.isEmpty {
            await database.markTheoryUnitViewed(targetUnit.id)
            await reloadStore()
        }
        return (targetUnit, ordered)
    }

    // MARK: - Study & SRS

    public func getRecentSessionHistory(subjectId: Int64) async -> StudyHistorySnapshot {
        let snap = await database.snapshot()
        let subjectAttempts = snap.attempts
            .filter { $0.subjectId == subjectId }
            .sorted { $0.answeredAt < $1.answeredAt }
        let recent = Array(subjectAttempts.suffix(30))
        return StudyHistorySnapshot(
            totalAttempts: subjectAttempts.count,
            recentCardIds: recent.map(\.cardId),
            recentPastCardIds: recent.filter(\.isFromPastReview).map(\.cardId),
            recentQuestionTypes: recent.map(\.questionType)
        )
    }

    public func nextStudyQuestion(
        subjectId: Int64,
        sessionIndex: Int,
        recentCardIds: [Int64],
        recentQuestionTypes: [String],
        recentPastCardIds: [Int64] = [],
        pinnedCardId: Int64? = nil,
        focusUnitId: Int64? = nil,
        sessionCoveredCardIds: Set<Int64> = []
    ) async -> ScheduledQuestion? {
        let snap = await database.snapshot()
        let subjectUnits = snap.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }
        guard !subjectUnits.isEmpty else { return nil }

        let allDone = subjectUnits.allSatisfy { $0.status == UnitStatus.completed }
        let focusedUnit = focusUnitId.flatMap { fid in
            subjectUnits.first(where: { $0.id == fid && $0.status != UnitStatus.locked })
        }
        guard let activeUnit = focusedUnit
            ?? subjectUnits.first(where: { $0.status == UnitStatus.active })
            ?? subjectUnits.last else {
            return nil
        }

        let cards = snap.cards.filter { $0.subjectId == subjectId }
        let questions = snap.questions.filter { $0.subjectId == subjectId }
        let states = Dictionary(
            uniqueKeysWithValues: snap.reviewStates.filter { $0.subjectId == subjectId }.map { ($0.cardId, $0) }
        )

        if let pinnedCardId,
           let card = cards.first(where: { $0.id == pinnedCardId }) {
            let cardQs = questions.filter { $0.cardId == pinnedCardId }
            if !cardQs.isEmpty {
                let state = states[card.id] ?? scheduler.defaultReviewState(card)
                let q = scheduler.pickQuestionType(
                    cardQuestions: cardQs,
                    state: state,
                    settings: snap.settings,
                    recentQuestionTypes: recentQuestionTypes
                )
                return ScheduledQuestion(
                    card: card,
                    question: q,
                    reviewState: state,
                    isFromPastReview: card.unitId != activeUnit.id
                )
            }
        }

        let isFocusUnitOnly = (focusedUnit != nil && focusedUnit?.status == UnitStatus.completed)
        let isReviewAll = (focusedUnit == nil && allDone)

        return scheduler.selectNextQuestion(
            activeUnitId: activeUnit.id,
            activeUnitOrder: activeUnit.orderIndex,
            cards: cards,
            questions: questions,
            states: states,
            settings: snap.settings,
            sessionIndex: sessionIndex,
            recentCardIds: recentCardIds,
            recentQuestionTypes: recentQuestionTypes,
            recentPastCardIds: recentPastCardIds,
            focusUnitOnly: isFocusUnitOnly,
            reviewAllUnits: isReviewAll,
            sessionCoveredCardIds: sessionCoveredCardIds
        )
    }

    public func recordStudyAnswer(
        scheduled: ScheduledQuestion,
        isCorrect: Bool,
        userInput: String
    ) async -> StudyAnswerOutcome {
        let snap = await database.snapshot()
        let currentSettings = snap.settings
        let latestState = snap.reviewStates.first(where: { $0.cardId == scheduled.card.id }) ?? scheduled.reviewState
        let updatedState = scheduler.updateReviewState(
            current: latestState,
            isCorrect: isCorrect,
            questionType: scheduled.question.type,
            weakThreshold: currentSettings.weakWrongThreshold
        )
        let weakCleared = latestState.isWeak && !updatedState.isWeak

        let startOfDay = Calendar.current.startOfDay(for: Date())
        let startOfDayMillis = Int64(startOfDay.timeIntervalSince1970 * 1000.0)

        let todayTotal: Int = await database.mutate { s in
            if let idx = s.reviewStates.firstIndex(where: { $0.cardId == updatedState.cardId }) {
                s.reviewStates[idx] = updatedState
            } else {
                s.reviewStates.append(updatedState)
            }
            let attId = s.nextAttemptId
            s.nextAttemptId += 1
            s.attempts.append(
                AttemptLogEntity(
                    id: attId,
                    subjectId: scheduled.card.subjectId,
                    unitId: scheduled.card.unitId,
                    cardId: scheduled.card.id,
                    questionId: scheduled.question.id,
                    questionType: scheduled.question.type,
                    isFromPastReview: scheduled.isFromPastReview,
                    isCorrect: isCorrect,
                    userInput: userInput
                )
            )
            return s.attempts.filter { $0.answeredAt >= startOfDayMillis }.count
        }

        let fmt = DateFormatter()
        fmt.calendar = Calendar(identifier: .gregorian)
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "yyyy-MM-dd"
        let todayKey = fmt.string(from: Date())

        let dailyGoalAchieved: Bool
        if currentSettings.dailyGoalQuestions > 0 && todayTotal >= currentSettings.dailyGoalQuestions {
            dailyGoalAchieved = await database.markDailyGoalCelebratedIfFirstToday(todayKey)
        } else {
            dailyGoalAchieved = false
        }

        await reloadStore()

        let shouldReinforce = !scheduled.card.isAiReinforced
            && !isCorrect
            && updatedState.isWeak
            && !updatedState.reinforcementGenerated

        if shouldReinforce {
            let capturedCard = scheduled.card
            let capturedState = updatedState
            Task {
                let created = await generateAndAttachReinforcement(card: capturedCard, state: capturedState)
                if created {
                    self.reinforcementToastSubjectId = capturedCard.subjectId
                }
            }
        }

        return StudyAnswerOutcome(
            reinforcementCreated: false,
            weakCleared: weakCleared,
            dailyGoalAchieved: dailyGoalAchieved,
            todayCount: todayTotal,
            dailyGoal: currentSettings.dailyGoalQuestions
        )
    }

    private func generateAndAttachReinforcement(
        card: LearningCardEntity,
        state: ReviewStateEntity
    ) async -> Bool {
        if card.isAiReinforced { return false }
        guard !inFlightReinforcementCardIds.contains(card.id) else { return false }
        let startEpoch = dataEpoch
        inFlightReinforcementCardIds.insert(card.id)
        defer { inFlightReinforcementCardIds.remove(card.id) }

        let preSnap = await database.snapshot()
        if preSnap.reviewStates.first(where: { $0.cardId == card.id })?.reinforcementGenerated == true {
            return false
        }
        guard let subject = preSnap.subjects.first(where: { $0.id == card.subjectId }) else { return false }

        guard let dto = try? await geminiClient.generateReinforcementCard(
            subject: subject.name,
            subTopic: subject.subTopic,
            userLevel: subject.userLevel,
            originalTitle: card.title,
            originalSummary: card.microSummary,
            wrongCount: state.wrongCount
        ) else {
            return false
        }

        let title = dto.title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty, self.dataEpoch == startEpoch else { return false }

        let rawMcAns = dto.multipleChoice.answerText.trimmingCharacters(in: .whitespacesAndNewlines)
        let mcPrompt = dto.multipleChoice.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let (mcAns, mcChoices) = (!rawMcAns.isEmpty && !mcPrompt.isEmpty)
            ? GeminiClient.resolveMultipleChoiceOptions(rawChoices: dto.multipleChoice.choices, rawAnswer: rawMcAns)
            : ("", [])
        let hasMc = mcChoices.count >= 2 && !mcAns.isEmpty

        let saAns = dto.shortAnswer.answerText.trimmingCharacters(in: .whitespacesAndNewlines)
        let saPrompt = dto.shortAnswer.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasSa = !saAns.isEmpty && !saPrompt.isEmpty
        guard hasMc || hasSa else { return false }

        let saved = await database.mutate { s -> Bool in
            guard let storedCard = s.cards.first(where: { $0.id == card.id }),
                  storedCard.subjectId == card.subjectId,
                  storedCard.unitId == card.unitId else {
                return false
            }
            if let rIdx = s.reviewStates.firstIndex(where: { $0.cardId == card.id }),
               s.reviewStates[rIdx].reinforcementGenerated {
                return false
            }

            let newCardId = s.nextCardId
            s.nextCardId += 1
            let ttsTrim = dto.ttsText.trimmingCharacters(in: .whitespacesAndNewlines)
            s.cards.append(
                LearningCardEntity(
                    id: newCardId,
                    subjectId: storedCard.subjectId,
                    unitId: storedCard.unitId,
                    unitOrderIndex: storedCard.unitOrderIndex,
                    title: title,
                    microSummary: dto.microSummary.trimmingCharacters(in: .whitespacesAndNewlines),
                    detailExplanation: dto.detailExplanation.trimmingCharacters(in: .whitespacesAndNewlines),
                    exampleText: dto.exampleText.trimmingCharacters(in: .whitespacesAndNewlines),
                    ttsText: ttsTrim.isEmpty ? storedCard.ttsText : ttsTrim,
                    isAiReinforced: true
                )
            )
            s.reviewStates.append(
                ReviewStateEntity(
                    cardId: newCardId,
                    subjectId: storedCard.subjectId,
                    unitId: storedCard.unitId,
                    unitOrderIndex: storedCard.unitOrderIndex
                )
            )
            if hasMc {
                let qId = s.nextQuestionId
                s.nextQuestionId += 1
                let accepted = Array(Set((dto.multipleChoice.acceptedAnswers + [mcAns])
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty }))
                s.questions.append(
                    QuizQuestionEntity(
                        id: qId,
                        subjectId: storedCard.subjectId,
                        unitId: storedCard.unitId,
                        cardId: newCardId,
                        type: QuestionType.multipleChoice,
                        prompt: mcPrompt,
                        choicesJson: Self.encodeStringArray(mcChoices),
                        answerText: mcAns,
                        acceptedAnswersJson: Self.encodeStringArray(accepted),
                        wrongReason: dto.multipleChoice.wrongReason.trimmingCharacters(in: .whitespacesAndNewlines),
                        isAiReinforced: true
                    )
                )
            }
            if hasSa {
                let qId = s.nextQuestionId
                s.nextQuestionId += 1
                let accepted = Array(Set((dto.shortAnswer.acceptedAnswers + [saAns])
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty }))
                s.questions.append(
                    QuizQuestionEntity(
                        id: qId,
                        subjectId: storedCard.subjectId,
                        unitId: storedCard.unitId,
                        cardId: newCardId,
                        type: QuestionType.shortAnswer,
                        prompt: saPrompt,
                        choicesJson: "[]",
                        answerText: saAns,
                        acceptedAnswersJson: Self.encodeStringArray(accepted),
                        wrongReason: dto.shortAnswer.wrongReason.trimmingCharacters(in: .whitespacesAndNewlines),
                        isAiReinforced: true
                    )
                )
            }
            if let rIdx = s.reviewStates.firstIndex(where: { $0.cardId == card.id }) {
                s.reviewStates[rIdx].reinforcementGenerated = true
            }
            return true
        }
        if saved {
            await reloadStore()
        }
        return saved
    }

    public func getUnitReadiness(subjectId: Int64, targetUnitId: Int64? = nil) async -> UnitReadiness {
        let snap = await database.snapshot()
        let subjectUnits = snap.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }
        guard !subjectUnits.isEmpty else {
            return UnitReadiness(unit: nil, readiness: 0, allUnitsCompleted: false)
        }
        let allDone = subjectUnits.allSatisfy { $0.status == UnitStatus.completed }

        if let targetUnitId,
           let targetUnit = subjectUnits.first(where: { $0.id == targetUnitId && $0.status != UnitStatus.locked }) {
            let unitCards = snap.cards.filter { $0.unitId == targetUnit.id }
            let questionCardIds = Set(snap.questions.filter { $0.unitId == targetUnit.id }.map(\.cardId))
            let isCompletedFocus = (targetUnit.status == UnitStatus.completed)
            let usableCards = unitCards.filter { questionCardIds.contains($0.id) }
            let coreCards = coreUsableCards(unitCards: unitCards, questionCardIds: questionCardIds)
            let statesByCard = Dictionary(
                uniqueKeysWithValues: snap.reviewStates.filter { $0.subjectId == subjectId && $0.unitId == targetUnit.id }.map { ($0.cardId, $0) }
            )
            let total = coreCards.count
            let practiced = coreCards.filter { isCardMasteredForUnit(statesByCard[$0.id]) }.count
            let attempted = coreCards.contains { (statesByCard[$0.id]?.totalAttempts ?? 0) > 0 }
            let ratio: Float = total > 0 ? Float(practiced) / Float(total) : 0
            return UnitReadiness(
                unit: targetUnit,
                readiness: ratio,
                practicedCards: practiced,
                totalCards: total,
                allUnitsCompleted: allDone,
                isFocusUnitReview: isCompletedFocus,
                focusRoundTotalCards: isCompletedFocus ? usableCards.count : total,
                anyCardAttempted: attempted
            )
        }

        guard let activeUnit = subjectUnits.first(where: { $0.status == UnitStatus.active }) else {
            let allCards = snap.cards.filter { $0.subjectId == subjectId }
            return UnitReadiness(
                unit: subjectUnits.last,
                readiness: allDone ? 1 : 0,
                practicedCards: allDone ? allCards.count : 0,
                totalCards: allCards.count,
                allUnitsCompleted: allDone,
                isFocusUnitReview: false,
                anyCardAttempted: allDone
            )
        }

        let unitCards = snap.cards.filter { $0.unitId == activeUnit.id }
        let questionCardIds = Set(snap.questions.filter { $0.unitId == activeUnit.id }.map(\.cardId))
        let coreCards = coreUsableCards(unitCards: unitCards, questionCardIds: questionCardIds)
        let statesByCard = Dictionary(
            uniqueKeysWithValues: snap.reviewStates.filter { $0.subjectId == subjectId && $0.unitId == activeUnit.id }.map { ($0.cardId, $0) }
        )
        guard !coreCards.isEmpty else {
            return UnitReadiness(unit: activeUnit, readiness: 0, practicedCards: 0, totalCards: 0, allUnitsCompleted: false)
        }
        let practiced = coreCards.filter { isCardMasteredForUnit(statesByCard[$0.id]) }.count
        let attempted = coreCards.contains { (statesByCard[$0.id]?.totalAttempts ?? 0) > 0 }
        return UnitReadiness(
            unit: activeUnit,
            readiness: Float(practiced) / Float(coreCards.count),
            practicedCards: practiced,
            totalCards: coreCards.count,
            allUnitsCompleted: false,
            isFocusUnitReview: false,
            anyCardAttempted: attempted
        )
    }

    // MARK: - Exams

    public func buildUnitCheckpointQuestions(subjectId: Int64, unitId: Int64) async -> [LevelTestQuestionDto] {
        let snap = await database.snapshot()
        let unitQuestions = snap.questions.filter { $0.unitId == unitId }
        let targetTotal = min(10, unitQuestions.count)
        guard targetTotal > 0 else { return [] }

        let questionsByCard = Dictionary(grouping: unitQuestions, by: \.cardId)
        let statesByCard = Dictionary(
            uniqueKeysWithValues: snap.reviewStates.filter { $0.subjectId == subjectId && $0.unitId == unitId }.map { ($0.cardId, $0) }
        )

        let weakCardIds = questionsByCard.keys
            .filter { cid in
                guard let st = statesByCard[cid] else { return false }
                return st.isWeak || st.wrongCount > 0
            }
            .sorted { (statesByCard[$0]?.wrongCount ?? 0) > (statesByCard[$1]?.wrongCount ?? 0) }
        let weakSet = Set(weakCardIds)
        let otherCardIds = questionsByCard.keys.filter { !weakSet.contains($0) }.shuffled()
        let orderedCardIds = Array((weakCardIds + otherCardIds).prefix(targetTotal))

        let targetSa = targetTotal - (targetTotal * 7) / 10
        let saEligible = orderedCardIds.filter { cid in
            (questionsByCard[cid] ?? []).contains { $0.type == QuestionType.shortAnswer }
        }.shuffled()
        let saCardSet = Set(saEligible.prefix(targetSa))

        var picked: [QuizQuestionEntity] = []
        var pickedIds = Set<Int64>()
        for cid in orderedCardIds {
            let qs = questionsByCard[cid] ?? []
            let preferred = saCardSet.contains(cid) ? QuestionType.shortAnswer : QuestionType.multipleChoice
            if let chosen = qs.first(where: { $0.type == preferred }) ?? qs.first {
                picked.append(chosen)
                pickedIds.insert(chosen.id)
            }
        }

        if picked.count < targetTotal {
            let remaining = unitQuestions.filter { !pickedIds.contains($0.id) }.shuffled()
            picked.append(contentsOf: remaining.prefix(targetTotal - picked.count))
        }

        return picked.shuffled().enumerated().map { idx, q in
            let choices = q.type == QuestionType.multipleChoice ? q.decodedChoices.shuffled() : q.decodedChoices
            return LevelTestQuestionDto(
                id: idx + 1,
                type: q.type,
                prompt: q.prompt,
                choices: choices,
                answerText: q.answerText,
                acceptedAnswers: q.decodedAcceptedAnswers,
                explanation: q.wrongReason,
                cardId: q.cardId,
                questionId: q.id
            )
        }
    }

    private func sampleBalancedUnlockedConcepts(
        subject: SubjectEntity,
        units: [CurriculumUnitEntity],
        cards: [LearningCardEntity],
        reviewStates: [ReviewStateEntity],
        maxCount: Int = 40
    ) -> [String] {
        let unlockedUnits = units.filter { $0.status != UnitStatus.locked }.sorted { $0.orderIndex < $1.orderIndex }
        let unlockedIds = Set(unlockedUnits.map(\.id))
        let allUnlockedCards = cards.filter { unlockedIds.contains($0.unitId) }
        if allUnlockedCards.isEmpty {
            return ["\(subject.name) - \(subject.subTopic)"]
        }
        let nonReinforced = allUnlockedCards.filter { !$0.isAiReinforced }
        let baseCards = nonReinforced.isEmpty ? allUnlockedCards : nonReinforced
        let statesByCard = Dictionary(uniqueKeysWithValues: reviewStates.map { ($0.cardId, $0) })

        var selected: [LearningCardEntity] = []
        var selectedIds = Set<Int64>()

        func addUpTo(_ pool: [LearningCardEntity], limit: Int) {
            var added = 0
            for c in pool {
                if selected.count >= maxCount || added >= limit { break }
                if selectedIds.insert(c.id).inserted {
                    selected.append(c)
                    added += 1
                }
            }
        }

        let recentUnitIds = Set(unlockedUnits.sorted { $0.orderIndex > $1.orderIndex }.prefix(3).map(\.id))
        addUpTo(baseCards.filter { recentUnitIds.contains($0.unitId) }.shuffled(), limit: maxCount / 2)

        let weakCards = baseCards
            .filter { c in
                guard let st = statesByCard[c.id] else { return false }
                return st.isWeak || st.wrongCount > 0
            }
            .sorted { (statesByCard[$0.id]?.wrongCount ?? 0) > (statesByCard[$1.id]?.wrongCount ?? 0) }
        addUpTo(weakCards, limit: maxCount / 4)

        var queues: [[LearningCardEntity]] = unlockedUnits.map { u in
            baseCards.filter { $0.unitId == u.id && !selectedIds.contains($0.id) }.shuffled()
        }
        var progressed = true
        while selected.count < maxCount && progressed {
            progressed = false
            for i in queues.indices {
                if selected.count >= maxCount { break }
                if !queues[i].isEmpty {
                    let next = queues[i].removeFirst()
                    if selectedIds.insert(next.id).inserted {
                        selected.append(next)
                        progressed = true
                    }
                }
            }
        }

        return selected.map { "\($0.title): \($0.microSummary)" }
    }

    public func generateMockExamQuestions(subjectId: Int64) async throws -> (String, [LevelTestQuestionDto]) {
        let snap = await database.snapshot()
        guard let subject = snap.subjects.first(where: { $0.id == subjectId }) else {
            throw GeminiApiException("과목을 찾을 수 없습니다.")
        }
        let concepts = sampleBalancedUnlockedConcepts(
            subject: subject,
            units: snap.units.filter { $0.subjectId == subjectId },
            cards: snap.cards.filter { $0.subjectId == subjectId },
            reviewStates: snap.reviewStates.filter { $0.subjectId == subjectId },
            maxCount: 40
        )
        let mock = try await geminiClient.generateMockExam(
            subject: subject.name,
            subTopic: subject.subTopic,
            userLevel: subject.userLevel,
            coveredConcepts: concepts,
            questionCount: 10
        )
        return (mock.title, mock.questions)
    }

    public func generateAdvancedChallengeQuestions(
        subjectId: Int64,
        unitId: Int64? = nil,
        fullScope: Bool = false
    ) async throws -> (String, [LevelTestQuestionDto]) {
        var snap = await database.snapshot()
        guard let subject = snap.subjects.first(where: { $0.id == subjectId }) else {
            throw GeminiApiException("과목을 찾을 수 없습니다.")
        }
        let subjectUnits = snap.units.filter { $0.subjectId == subjectId }.sorted { $0.orderIndex < $1.orderIndex }

        let targetUnit: CurriculumUnitEntity?
        if fullScope {
            targetUnit = nil
        } else if let unitId {
            targetUnit = subjectUnits.first(where: { $0.id == unitId && $0.status != UnitStatus.locked })
        } else {
            targetUnit = subjectUnits.first(where: { $0.status == UnitStatus.active })
                ?? subjectUnits.last(where: { $0.status != UnitStatus.locked })
        }

        var unitCards = targetUnit.map { u in snap.cards.filter { $0.unitId == u.id } } ?? []
        if let targetUnit, unitCards.isEmpty, targetUnit.status != UnitStatus.locked {
            _ = try? await ensureUnitPrefetched(subjectId: subjectId, unitId: targetUnit.id)
            snap = await database.snapshot()
            unitCards = snap.cards.filter { $0.unitId == targetUnit.id }
        }

        let concepts: [String]
        if !unitCards.isEmpty {
            let core = unitCards.filter { !$0.isAiReinforced }
            concepts = (core.isEmpty ? unitCards : core).map { "\($0.title): \($0.microSummary)" }
        } else {
            concepts = sampleBalancedUnlockedConcepts(
                subject: subject,
                units: subjectUnits,
                cards: snap.cards.filter { $0.subjectId == subjectId },
                reviewStates: snap.reviewStates.filter { $0.subjectId == subjectId },
                maxCount: 40
            )
        }

        let advanced = try await geminiClient.generateAdvancedChallengeExam(
            subject: subject.name,
            subTopic: subject.subTopic,
            userLevel: subject.userLevel,
            unitTitle: targetUnit.map { "\($0.orderIndex)단원 \($0.title)" },
            coveredConcepts: concepts,
            questionCount: 8
        )
        let customTitle = advanced.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTitle: String
        if let targetUnit {
            resolvedTitle = "\(targetUnit.orderIndex)단원 AI 심화 응용문제"
        } else if !customTitle.isEmpty && customTitle != "AI 종합 모의시험" {
            resolvedTitle = customTitle
        } else {
            resolvedTitle = "AI 심화 응용문제 풀이"
        }
        return (resolvedTitle, advanced.questions)
    }

    public func recheckAmbiguousExamAnswers(
        subjectId: Int64,
        wrongItems: [ExamWrongItemDto],
        ambiguousQuestionNumbers: Set<Int>
    ) async -> (Int, [ExamWrongItemDto]) {
        guard !ambiguousQuestionNumbers.isEmpty && !wrongItems.isEmpty else {
            return (0, wrongItems)
        }
        let snap = await database.snapshot()
        guard let subject = snap.subjects.first(where: { $0.id == subjectId }) else {
            return (0, wrongItems)
        }
        let client = self.geminiClient
        let subjectName = subject.name

        let indexedResults = await withTaskGroup(of: (Int, ExamWrongItemDto?).self) { group in
            for (idx, item) in wrongItems.enumerated() {
                group.addTask {
                    let trimmedAns = item.userAnswer.trimmingCharacters(in: .whitespacesAndNewlines)
                    if ambiguousQuestionNumbers.contains(item.questionNumber) && !trimmedAns.isEmpty {
                        if let aiGrade = try? await client.gradeShortAnswer(
                            subject: subjectName,
                            prompt: item.prompt,
                            expectedAnswer: item.correctAnswer,
                            userAnswer: item.userAnswer
                        ) {
                            if aiGrade.isCorrect {
                                return (idx, nil)
                            } else if !aiGrade.explanation.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                var updated = item
                                updated.explanation = aiGrade.explanation
                                return (idx, updated)
                            }
                        }
                    }
                    return (idx, item)
                }
            }
            var pairs: [(Int, ExamWrongItemDto?)] = []
            for await pair in group {
                pairs.append(pair)
            }
            return pairs.sorted { $0.0 < $1.0 }
        }

        let remaining = indexedResults.compactMap(\.1)
        let extraCorrect = wrongItems.count - remaining.count
        return (extraCorrect, remaining)
    }

    public func completeExam(
        subjectId: Int64,
        unitId: Int64?,
        examType: String,
        totalQuestions: Int,
        correctCount: Int,
        wrongItems: [ExamWrongItemDto],
        checkpointOutcomes: [CheckpointQuestionOutcome] = []
    ) async -> ExamSessionEntity {
        let snap = await database.snapshot()
        let currentSettings = snap.settings
        let scorePercent = totalQuestions > 0 ? (correctCount * 100) / totalQuestions : 0
        let passed = scorePercent >= currentSettings.checkpointPassPercent

        let wrongPrompts = wrongItems.map { w in
            "Q\(w.questionNumber). \(w.prompt) (정답: \(w.correctAnswer), 내 답: \(w.userAnswer))"
        }
        let examLabel: String
        switch examType {
        case ExamType.unitCheckpoint: examLabel = "단원 체크포인트 시험"
        case ExamType.advancedChallenge: examLabel = "AI 심화 응용문제 풀이"
        default: examLabel = "AI 종합 모의시험"
        }

        let subject = snap.subjects.first(where: { $0.id == subjectId })
        var aiFeedback = ""
        if let subject,
           let fb = try? await geminiClient.generateExamFeedback(
               subject: subject.name,
               examTitle: examLabel,
               scorePercent: scorePercent,
               wrongItemsSummary: wrongPrompts.isEmpty ? "없음 (전 문항 정답)" : wrongPrompts.joined(separator: "\n")
           ) {
            var parts: [String] = [fb.summary]
            if !fb.weakTopics.isEmpty {
                parts.append("보강 필요: \(fb.weakTopics.joined(separator: ", "))")
            }
            if !fb.nextActionTip.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                parts.append("추천 행동: \(fb.nextActionTip)")
            }
            aiFeedback = parts.joined(separator: "\n\n")
        } else {
            aiFeedback = passed
                ? "합격 기준(\(currentSettings.checkpointPassPercent)%)을 통과했습니다! 다음 단계로 진행하세요."
                : "합격 기준(\(currentSettings.checkpointPassPercent)%)에 조금 못 미쳤습니다. 틀린 문제를 확인하고 복습한 뒤 재응시해 주세요."
        }

        let finalAiFeedback = aiFeedback
        let encodedWrong = (try? JSONEncoder().encode(wrongItems)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"

        let savedSession: ExamSessionEntity = await database.mutate { s in
            let exId = s.nextExamId
            s.nextExamId += 1
            let session = ExamSessionEntity(
                id: exId,
                subjectId: subjectId,
                unitId: unitId,
                examType: examType,
                totalQuestions: totalQuestions,
                correctCount: correctCount,
                scorePercent: scorePercent,
                passed: passed,
                aiFeedback: finalAiFeedback,
                wrongItemsJson: encodedWrong
            )
            s.exams.append(session)

            if examType == ExamType.unitCheckpoint && !checkpointOutcomes.isEmpty {
                let cardsById = Dictionary(
                    uniqueKeysWithValues: s.cards.filter { $0.subjectId == subjectId }.map { ($0.id, $0) }
                )
                for item in checkpointOutcomes {
                    guard let card = cardsById[item.cardId] else { continue }
                    let prev = s.reviewStates.first(where: { $0.cardId == card.id }) ?? scheduler.defaultReviewState(card)
                    let updated = scheduler.updateReviewState(
                        current: prev,
                        isCorrect: item.isCorrect,
                        questionType: item.questionType,
                        weakThreshold: s.settings.weakWrongThreshold
                    )
                    if let rIdx = s.reviewStates.firstIndex(where: { $0.cardId == card.id }) {
                        s.reviewStates[rIdx] = updated
                    } else {
                        s.reviewStates.append(updated)
                    }
                    let attId = s.nextAttemptId
                    s.nextAttemptId += 1
                    s.attempts.append(
                        AttemptLogEntity(
                            id: attId,
                            subjectId: subjectId,
                            unitId: card.unitId,
                            cardId: card.id,
                            questionId: item.questionId,
                            questionType: item.questionType,
                            isFromPastReview: (unitId != nil && card.unitId != unitId),
                            isCorrect: item.isCorrect,
                            userInput: item.userInput
                        )
                    )
                }
            }

            if examType == ExamType.unitCheckpoint && passed, let unitId {
                let subjectUnits = s.units.filter { $0.subjectId == subjectId }
                if let current = subjectUnits.first(where: { $0.id == unitId && $0.status == UnitStatus.active }),
                   let curIdx = s.units.firstIndex(where: { $0.id == current.id }) {
                    s.units[curIdx].status = UnitStatus.completed
                    if let next = subjectUnits.first(where: { $0.orderIndex == current.orderIndex + 1 && $0.status == UnitStatus.locked }),
                       let nextIdx = s.units.firstIndex(where: { $0.id == next.id }) {
                        s.units[nextIdx].status = UnitStatus.active
                    }
                }
            }
            return session
        }

        await reloadStore()
        if examType == ExamType.unitCheckpoint && passed {
            Task {
                _ = try? await self.ensureActiveUnitPrefetched(subjectId: subjectId)
            }
        }
        await syncWidgetAndNotifications()
        return savedSession
    }

    nonisolated public func parseExamWrongItems(_ rawJson: String) -> [ExamWrongItemDto] {
        let t = rawJson.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty, t != "[]", let data = t.data(using: .utf8) else { return [] }
        return (try? JSONDecoder().decode([ExamWrongItemDto].self, from: data)) ?? []
    }
}
