import Foundation

public struct ScheduledQuestion: Equatable, Sendable {
    public var card: LearningCardEntity
    public var question: QuizQuestionEntity
    public var reviewState: ReviewStateEntity
    public var isFromPastReview: Bool

    public init(
        card: LearningCardEntity,
        question: QuizQuestionEntity,
        reviewState: ReviewStateEntity,
        isFromPastReview: Bool
    ) {
        self.card = card
        self.question = question
        self.reviewState = reviewState
        self.isFromPastReview = isFromPastReview
    }
}

/// 1:1 port of Android v1.7.3 SrsScheduler:
/// - Configurable 5:1 Current Unit : Past Curriculum mixing
/// - Past review weighting by error rate x unit recency (0.30 floor) x SRS due bonus
/// - Focused single-unit full-round coverage & balanced all-units review with decayed wrongs
/// - Configurable 7:3 Multiple-Choice : Short-Answer ratio (unseen cards always start with MC)
/// - SM-2 inspired spaced repetition interval updates & weakness flagging
public struct SrsScheduler: Sendable {
    public init() {}

    public func selectNextQuestion(
        activeUnitId: Int64,
        activeUnitOrder: Int,
        cards: [LearningCardEntity],
        questions: [QuizQuestionEntity],
        states: [Int64: ReviewStateEntity],
        settings: AppSettings,
        sessionIndex: Int,
        recentCardIds: [Int64],
        recentQuestionTypes: [String],
        recentPastCardIds: [Int64] = [],
        nowMillis: Int64 = currentEpochMillis(),
        focusUnitOnly: Bool = false,
        reviewAllUnits: Bool = false,
        sessionCoveredCardIds: Set<Int64> = []
    ) -> ScheduledQuestion? {
        if cards.isEmpty || questions.isEmpty { return nil }

        let questionsByCard = Dictionary(grouping: questions, by: \.cardId)
        let usableCards = cards.filter { !(questionsByCard[$0.id] ?? []).isEmpty }
        if usableCards.isEmpty { return nil }

        let currentUnitCards = usableCards.filter { $0.unitId == activeUnitId }
        let pastUnitCards = usableCards.filter { $0.unitOrderIndex < activeUnitOrder }

        let chosenCard: LearningCardEntity
        let isFromPast: Bool

        if focusUnitOnly {
            guard !currentUnitCards.isEmpty else { return nil }
            chosenCard = pickFocusedUnitCard(
                unitCards: currentUnitCards,
                states: states,
                recentCardIds: recentCardIds,
                sessionCoveredCardIds: sessionCoveredCardIds,
                nowMillis: nowMillis
            )
            isFromPast = false
        } else if reviewAllUnits {
            chosenCard = pickAllUnitsBalancedCard(
                allCards: usableCards,
                states: states,
                recentCardIds: recentCardIds,
                nowMillis: nowMillis
            )
            isFromPast = true
        } else {
            let cycleLength = settings.newToReviewRatio + 1 // default 5 + 1 = 6
            let wantsPastReview = !pastUnitCards.isEmpty && ((sessionIndex + 1) % cycleLength == 0)

            if wantsPastReview {
                chosenCard = pickWeightedPastCard(
                    pastCards: pastUnitCards,
                    states: states,
                    activeUnitOrder: activeUnitOrder,
                    recentPastCardIds: recentPastCardIds,
                    nowMillis: nowMillis
                )
                isFromPast = true
            } else if !currentUnitCards.isEmpty {
                chosenCard = pickCurrentUnitCard(
                    currentCards: currentUnitCards,
                    states: states,
                    recentCardIds: recentCardIds,
                    nowMillis: nowMillis
                )
                isFromPast = false
            } else {
                chosenCard = pickWeightedPastCard(
                    pastCards: usableCards,
                    states: states,
                    activeUnitOrder: activeUnitOrder,
                    recentPastCardIds: recentPastCardIds.isEmpty ? recentCardIds : recentPastCardIds,
                    nowMillis: nowMillis
                )
                isFromPast = true
            }
        }

        let state = states[chosenCard.id] ?? defaultReviewState(chosenCard)
        let cardQuestions = questionsByCard[chosenCard.id] ?? []
        let chosenQuestion = pickQuestionType(
            cardQuestions: cardQuestions,
            state: state,
            settings: settings,
            recentQuestionTypes: recentQuestionTypes
        )

        return ScheduledQuestion(
            card: chosenCard,
            question: chosenQuestion,
            reviewState: state,
            isFromPastReview: isFromPast
        )
    }

    public func computePastReviewPriority(
        card: LearningCardEntity,
        state: ReviewStateEntity,
        activeUnitOrder: Int,
        nowMillis: Int64
    ) -> Double {
        let unitDistance = max(1, activeUnitOrder - card.unitOrderIndex)
        let recencyWeight = max(0.30, exp(-0.18 * Double(unitDistance - 1)))

        let errorRate: Double = state.totalAttempts == 0
            ? 0.35
            : (Double(state.wrongCount) + 0.5) / (Double(state.totalAttempts) + 1.0)
        let errorWeight = 1.0 + (errorRate * 3.0) + (Double(min(state.wrongCount, 6)) * 0.45)

        let dueWeight: Double
        if state.nextReviewAt <= 0 {
            dueWeight = 1.4
        } else if nowMillis >= state.nextReviewAt {
            let overdueHours = Double(nowMillis - state.nextReviewAt) / 3_600_000.0
            dueWeight = 2.2 + min(overdueHours / 24.0, 3.0)
        } else {
            dueWeight = 0.45
        }

        let weakBonus = state.isWeak ? 1.6 : 1.0
        let overdueFloorBoost = (state.nextReviewAt >= 1 && state.nextReviewAt <= nowMillis) ? 1.5 : 0.0
        return (recencyWeight * errorWeight * dueWeight * weakBonus) + overdueFloorBoost
    }

    private func pickWeightedPastCard(
        pastCards: [LearningCardEntity],
        states: [Int64: ReviewStateEntity],
        activeUnitOrder: Int,
        recentPastCardIds: [Int64],
        nowMillis: Int64
    ) -> LearningCardEntity {
        let excludeCount = min(max(0, pastCards.count - 1), 3)
        let excluded = Set(recentPastCardIds.suffix(excludeCount))
        let filtered = pastCards.filter { !excluded.contains($0.id) }
        let candidates = filtered.isEmpty ? pastCards : filtered

        return candidates.max { a, b in
            let sa = states[a.id] ?? defaultReviewState(a)
            let sb = states[b.id] ?? defaultReviewState(b)
            let pa = computePastReviewPriority(card: a, state: sa, activeUnitOrder: activeUnitOrder, nowMillis: nowMillis)
            let pb = computePastReviewPriority(card: b, state: sb, activeUnitOrder: activeUnitOrder, nowMillis: nowMillis)
            if pa != pb { return pa < pb }
            return (-sa.lastReviewedAt) < (-sb.lastReviewedAt)
        }!
    }

    private func pickFocusedUnitCard(
        unitCards: [LearningCardEntity],
        states: [Int64: ReviewStateEntity],
        recentCardIds: [Int64],
        sessionCoveredCardIds: Set<Int64>,
        nowMillis: Int64
    ) -> LearningCardEntity {
        let uncovered = unitCards.filter { !sessionCoveredCardIds.contains($0.id) }
        if uncovered.isEmpty {
            return pickCurrentUnitCard(
                currentCards: unitCards,
                states: states,
                recentCardIds: recentCardIds,
                nowMillis: nowMillis
            )
        }
        let candidates: [LearningCardEntity]
        if uncovered.count > 1 {
            let excludeCount = min(uncovered.count - 1, 4)
            let recentSet = Set(recentCardIds.suffix(excludeCount))
            let filtered = uncovered.filter { !recentSet.contains($0.id) }
            candidates = filtered.isEmpty ? uncovered : filtered
        } else {
            candidates = uncovered
        }

        func score(_ card: LearningCardEntity) -> Double {
            let st = states[card.id] ?? defaultReviewState(card)
            var s = 0.0
            if st.isWeak { s += 4.0 }
            s += Double(min(st.wrongCount, 6)) * 0.75
            if st.nextReviewAt >= 1 && st.nextReviewAt <= nowMillis { s += 2.0 }
            s += Double(5 - min(st.masteryLevel, 5)) * 0.5
            return s
        }

        return candidates.max { a, b in
            let sa = score(a)
            let sb = score(b)
            if sa != sb { return sa < sb }
            let la = -(states[a.id]?.lastReviewedAt ?? 0)
            let lb = -(states[b.id]?.lastReviewedAt ?? 0)
            if la != lb { return la < lb }
            return (-a.id) < (-b.id)
        }!
    }

    private func pickAllUnitsBalancedCard(
        allCards: [LearningCardEntity],
        states: [Int64: ReviewStateEntity],
        recentCardIds: [Int64],
        nowMillis: Int64
    ) -> LearningCardEntity {
        let excludeCount = min(max(0, allCards.count - 1), 4)
        let excluded = Set(recentCardIds.suffix(excludeCount))
        let filtered = allCards.filter { !excluded.contains($0.id) }
        let candidates = filtered.isEmpty ? allCards : filtered

        func score(_ card: LearningCardEntity) -> Double {
            let st = states[card.id] ?? defaultReviewState(card)
            let errorRate = st.totalAttempts == 0
                ? 0.35
                : (Double(st.wrongCount) + 0.5) / (Double(st.totalAttempts) + 1.0)
            let decayedWrongs = max(0.0, Double(min(st.wrongCount, 6)) - (Double(st.consecutiveCorrect) * 0.5))
            let errorWeight = 1.0 + (errorRate * 3.0) + (decayedWrongs * 0.45)

            let dueWeight: Double
            if st.nextReviewAt <= 0 {
                dueWeight = 1.3
            } else if nowMillis >= st.nextReviewAt {
                let overdueHours = Double(nowMillis - st.nextReviewAt) / 3_600_000.0
                dueWeight = 1.5 + min(overdueHours / 24.0, 2.0)
            } else {
                dueWeight = 0.40
            }
            let weakBonus = st.isWeak ? 1.5 : 1.0
            let overdueFloorBoost = (st.nextReviewAt >= 1 && st.nextReviewAt <= nowMillis) ? 1.5 : 0.0
            return (errorWeight * dueWeight * weakBonus) + overdueFloorBoost
        }

        return candidates.max { a, b in
            let sa = score(a)
            let sb = score(b)
            if sa != sb { return sa < sb }
            let la = -(states[a.id]?.lastReviewedAt ?? 0)
            let lb = -(states[b.id]?.lastReviewedAt ?? 0)
            if la != lb { return la < lb }
            return (-a.id) < (-b.id)
        }!
    }

    private func pickCurrentUnitCard(
        currentCards: [LearningCardEntity],
        states: [Int64: ReviewStateEntity],
        recentCardIds: [Int64],
        nowMillis: Int64
    ) -> LearningCardEntity {
        let excludeCount = min(max(0, currentCards.count - 1), 4)
        let excluded = Set(recentCardIds.suffix(excludeCount))
        let filtered = currentCards.filter { !excluded.contains($0.id) }
        let candidates = filtered.isEmpty ? currentCards : filtered

        func score(_ card: LearningCardEntity) -> Double {
            let st = states[card.id] ?? defaultReviewState(card)
            let isUnseen = st.totalAttempts == 0
            let isDue = st.nextReviewAt >= 1 && st.nextReviewAt <= nowMillis
            let isOnCooldown = st.nextReviewAt > nowMillis

            var s = 1.0
            let needsUnitMastery = st.masteryLevel < 2 || st.isWeak
            if isUnseen {
                s += 6.0
                if card.isAiReinforced { s += 1.5 }
            } else if isDue {
                s += 4.5
                if st.isWeak { s += 2.5 }
            } else if isOnCooldown {
                if st.isWeak {
                    s += 2.4
                } else if st.masteryLevel < 2 {
                    s += 1.8
                }
            } else if st.isWeak {
                s += 3.0
            }
            if needsUnitMastery && !isUnseen { s += 1.2 }
            s += Double(3 - min(st.masteryLevel, 3)) * 0.6
            s += Double(min(st.wrongCount, 5)) * 0.35
            return s
        }

        return candidates.max { a, b in
            let sa = score(a)
            let sb = score(b)
            if sa != sb { return sa < sb }
            let la = -(states[a.id]?.lastReviewedAt ?? 0)
            let lb = -(states[b.id]?.lastReviewedAt ?? 0)
            if la != lb { return la < lb }
            return (-a.id) < (-b.id)
        }!
    }

    public func pickQuestionType(
        cardQuestions: [QuizQuestionEntity],
        state: ReviewStateEntity,
        settings: AppSettings,
        recentQuestionTypes: [String]
    ) -> QuizQuestionEntity {
        let mcQuestions = cardQuestions.filter { $0.type == QuestionType.multipleChoice }
        let saQuestions = cardQuestions.filter { $0.type == QuestionType.shortAnswer }

        if saQuestions.isEmpty { return mcQuestions[0] }
        if mcQuestions.isEmpty { return saQuestions[0] }

        if state.totalAttempts == 0 && state.masteryLevel == 0 {
            return mcQuestions[mcQuestions.count - 1]
        }
        if recentQuestionTypes.isEmpty {
            return mcQuestions[mcQuestions.count - 1]
        }

        let targetSaRatio = Double(100 - settings.mcPercent) / 100.0
        let window = Array(recentQuestionTypes.suffix(10))
        let saCount = window.filter { $0 == QuestionType.shortAnswer }.count
        let currentSaRatio = Double(saCount) / Double(window.count)

        let cardReadyForSa = state.masteryLevel >= 1 || state.consecutiveCorrect >= 1
        let needsSaToKeepRatio = currentSaRatio < targetSaRatio

        if cardReadyForSa && needsSaToKeepRatio {
            return saQuestions[saQuestions.count - 1]
        } else if !cardReadyForSa && state.totalAttempts >= 1 && window.count >= 3 && currentSaRatio < targetSaRatio * 0.5 {
            return saQuestions[0]
        } else {
            return mcQuestions[mcQuestions.count - 1]
        }
    }

    public func updateReviewState(
        current: ReviewStateEntity,
        isCorrect: Bool,
        questionType: String,
        weakThreshold: Int,
        nowMillis: Int64 = currentEpochMillis()
    ) -> ReviewStateEntity {
        let newTotal = current.totalAttempts + 1
        if isCorrect {
            let newConsecutive = current.consecutiveCorrect + 1
            let newEase = min(3.0, current.easeFactor + 0.1)
            let newIntervalHours: Double
            switch newConsecutive {
            case 1:
                newIntervalHours = 6.0
            case 2:
                newIntervalHours = 24.0
            default:
                newIntervalHours = min(24.0 * 60.0, current.intervalHours * newEase)
            }
            let masteryGain = (questionType == QuestionType.shortAnswer) ? 2 : 1
            let newMastery = min(5, current.masteryLevel + masteryGain)
            let clearedWeak = current.isWeak && newConsecutive >= 2

            var copy = current
            copy.masteryLevel = newMastery
            copy.totalAttempts = newTotal
            copy.consecutiveCorrect = newConsecutive
            copy.intervalHours = newIntervalHours
            copy.easeFactor = newEase
            copy.lastReviewedAt = nowMillis
            copy.nextReviewAt = nowMillis + Int64(newIntervalHours * 3_600_000.0)
            copy.isWeak = clearedWeak ? false : current.isWeak
            return copy
        } else {
            let newWrong = current.wrongCount + 1
            let newEase = max(1.3, current.easeFactor - 0.25)
            let newMastery = max(0, current.masteryLevel - 1)
            let becameWeak = newWrong >= weakThreshold

            var copy = current
            copy.masteryLevel = newMastery
            copy.totalAttempts = newTotal
            copy.wrongCount = newWrong
            copy.consecutiveCorrect = 0
            copy.intervalHours = 0.5
            copy.easeFactor = newEase
            copy.lastReviewedAt = nowMillis
            copy.nextReviewAt = nowMillis + 1_800_000
            copy.isWeak = current.isWeak || becameWeak
            return copy
        }
    }

    public func defaultReviewState(_ card: LearningCardEntity) -> ReviewStateEntity {
        ReviewStateEntity(
            cardId: card.id,
            subjectId: card.subjectId,
            unitId: card.unitId,
            unitOrderIndex: card.unitOrderIndex
        )
    }
}
