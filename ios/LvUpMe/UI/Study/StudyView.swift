import SwiftUI

public struct StudyView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let subjectId: Int64
    public let initialPinnedCardId: Int64?
    public let initialFocusUnitId: Int64?
    public let initialExtraPractice: Bool
    public let onOpenExam: (Int64, Int64?) -> Void
    public let onEditCurriculum: (Int64) -> Void

    @State private var currentScheduled: ScheduledQuestion?
    @State private var shuffledChoices: [String] = []
    @State private var activeUnit: CurriculumUnitEntity?
    @State private var unitReadiness: Float = 0
    @State private var unitPracticedCount: Int = 0
    @State private var unitTotalCards: Int = 0
    @State private var allUnitsCompleted: Bool = false
    @State private var anyCardAttempted: Bool = false

    @State private var focusUnitId: Int64?
    @State private var isPastUnitReviewMode: Bool = false
    @State private var reviewRoundTotal: Int = 0
    @State private var sessionCoveredCardIds: Set<Int64> = []
    @State private var continueAfterUnitComplete: Bool = false
    @State private var showUnitCompleteGate: Bool = false
    @State private var showPastReviewCompleteGate: Bool = false

    @State private var sessionIndex: Int = 0
    @State private var recentCardIds: [Int64] = []
    @State private var recentPastCardIds: [Int64] = []
    @State private var recentQuestionTypes: [String] = []
    @State private var comboStreak: Int = 0

    @State private var selectedChoice: String?
    @State private var shortInput: String = ""
    @State private var answered: Bool = false
    @State private var isCorrect: Bool = false
    @State private var canAiRecheck: Bool = false
    @State private var isAiRechecking: Bool = false
    @State private var aiRecheckExplanation: String?
    @State private var showLessonCard: Bool = false

    @State private var pendingWrongCommit: (scheduled: ScheduledQuestion, userInput: String)?
    @State private var celebrationBanner: String?
    @State private var isLoading: Bool = true
    @State private var errorMessage: String?

    @State private var showUnitsSheet = false
    @State private var showExpansionSheet = false
    @State private var showTheorySheet = false
    @State private var theoryUnit: CurriculumUnitEntity?
    @State private var theoryCards: [LearningCardEntity] = []
    @State private var isTheoryLoading = false
    @State private var theoryError: String?

    public init(
        subjectId: Int64,
        initialPinnedCardId: Int64? = nil,
        initialFocusUnitId: Int64? = nil,
        initialExtraPractice: Bool = false,
        onOpenExam: @escaping (Int64, Int64?) -> Void,
        onEditCurriculum: @escaping (Int64) -> Void
    ) {
        self.subjectId = subjectId
        self.initialPinnedCardId = initialPinnedCardId
        self.initialFocusUnitId = initialFocusUnitId
        self.initialExtraPractice = initialExtraPractice
        self.onOpenExam = onOpenExam
        self.onEditCurriculum = onEditCurriculum
    }

    public var body: some View {
        let subject = repo.subject(by: subjectId)
        let unitsMap = Dictionary(uniqueKeysWithValues: repo.units(for: subjectId).map { ($0.id, $0) })
        let headerProgress: Float = (isPastUnitReviewMode && reviewRoundTotal > 0)
            ? min(max(Float(sessionCoveredCardIds.count) / Float(reviewRoundTotal), 0), 1)
            : unitReadiness
        let headerColor = isPastUnitReviewMode ? g.violet : g.emerald

        LvUpBackground(themeMode: repo.settings.themeMode) {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    // Progress subheader
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 8) {
                            Text(
                                isPastUnitReviewMode
                                    ? "단원 복습 \(sessionCoveredCardIds.count)/\(max(1, reviewRoundTotal))"
                                    : (allUnitsCompleted ? "전체 커리큘럼 완료 🎉" : "단원 성취도 \(Int(unitReadiness * 100))%")
                            )
                            .font(.system(size: 13, weight: .heavy))
                            .foregroundStyle(headerColor)

                            if comboStreak >= 2 {
                                GamePillBadge(
                                    text: "🔥 \(comboStreak)콤보!",
                                    containerColor: g.goldSoft,
                                    contentColor: g.gold
                                )
                            }
                            Spacer()
                            Button {
                                guard !isAiRechecking else { return }
                                repo.ttsManager.stop()
                                showUnitsSheet = true
                            } label: {
                                Label("단원 목록", systemImage: "list.number")
                                    .font(.system(size: 12.5, weight: .heavy))
                                    .foregroundStyle(g.sky)
                            }
                            .buttonStyle(.plain)
                        }
                        ChunkyProgressBar(progress: headerProgress, fillColor: headerColor, height: 10)
                    }

                    if let banner = celebrationBanner {
                        GamifiedCard(borderColor: g.gold, lipColor: g.goldLip) {
                            HStack(spacing: 10) {
                                Image(systemName: "sparkles")
                                    .foregroundStyle(g.gold)
                                Text(banner)
                                    .font(.system(size: 13.5, weight: .heavy))
                                Spacer()
                            }
                            .padding(12)
                        }
                    }

                    if repo.reinforcementToastSubjectId == subjectId {
                        GamifiedCard(borderColor: g.violet, lipColor: g.violetLip) {
                            HStack(spacing: 10) {
                                Image(systemName: "wand.and.stars")
                                    .foregroundStyle(g.violet)
                                Text("AI가 방금 헷갈린 개념의 맞춤형 약점 보강 카드를 추가했어요!")
                                    .font(.system(size: 13, weight: .bold))
                                Spacer()
                                Button("확인") {
                                    repo.reinforcementToastSubjectId = nil
                                }
                                .font(.system(size: 12, weight: .heavy))
                                .foregroundStyle(g.violet)
                            }
                            .padding(12)
                        }
                    }

                    // Pre-study theory nudge when unit hasn't been attempted or viewed yet
                    if let unit = activeUnit,
                       !isLoading,
                       !allUnitsCompleted,
                       !isPastUnitReviewMode,
                       !anyCardAttempted,
                       !repo.isTheoryViewed(unitId: unit.id) {
                        Button {
                            openTheory(unitId: unit.id)
                        } label: {
                            GamifiedCard(borderColor: g.violet, lipColor: g.violetLip) {
                                HStack {
                                    Image(systemName: "book.fill")
                                        .foregroundStyle(g.violet)
                                    Text("\(unit.orderIndex)단원 핵심 이론 먼저 가볍게 훑어볼까요?")
                                        .font(.system(size: 13.5, weight: .heavy))
                                        .foregroundStyle(g.violet)
                                    Spacer()
                                    Text("이론 보기 →")
                                        .font(.system(size: 13, weight: .black))
                                        .foregroundStyle(g.violet)
                                }
                                .padding(13)
                            }
                        }
                        .buttonStyle(.plain)
                    }

                    // Main Content Body
                    if isLoading {
                        VStack(spacing: 14) {
                            ProgressView().tint(g.emerald)
                            Text("학습 카드를 준비하고 있어요...")
                                .font(.system(size: 14.5, weight: .bold))
                                .foregroundStyle(g.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 56)
                    } else if let errorMessage {
                        GamifiedCard(borderColor: g.coral, lipColor: g.coralLip) {
                            VStack(alignment: .leading, spacing: 12) {
                                Text(errorMessage)
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundStyle(g.coral)
                                TactileButton(style: .sky, action: {
                                    Task { await loadInitialSession() }
                                }) {
                                    Text("다시 불러오기")
                                }
                            }
                            .padding(18)
                        }
                    } else if showUnitCompleteGate {
                        unitCompleteCard
                    } else if showPastReviewCompleteGate {
                        pastReviewCompleteCard
                    } else if let scheduled = currentScheduled {
                        questionCardContent(scheduled: scheduled, subject: subject, unitsMap: unitsMap)
                    } else {
                        GamifiedCard {
                            VStack(spacing: 12) {
                                Text("출제할 학습 카드가 아직 없습니다.")
                                    .font(.system(size: 15, weight: .bold))
                                TactileButton(style: .emerald, action: {
                                    Task { await loadInitialSession() }
                                }) {
                                    Text("AI로 단원 카드 생성하기")
                                }
                            }
                            .padding(20)
                        }
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle(subject?.name ?? "학습")
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(isAiRechecking)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                HStack(spacing: 12) {
                    Button {
                        guard !isAiRechecking else { return }
                        openTheory(unitId: activeUnit?.id)
                    } label: {
                        Image(systemName: "book.closed.fill")
                            .foregroundStyle(g.violet)
                    }
                    Button {
                        guard !isAiRechecking else { return }
                        Task { await flushPendingWrongIfNeeded() }
                        repo.ttsManager.stop()
                        onOpenExam(subjectId, activeUnit?.id)
                    } label: {
                        Image(systemName: "trophy.fill")
                            .foregroundStyle(g.gold)
                    }
                }
            }
        }
        .sheet(isPresented: $showUnitsSheet) {
            CurriculumUnitsSheet(
                subjectId: subjectId,
                onSelectUnitStudy: { u in
                    Task {
                        await flushPendingWrongIfNeeded()
                        focusUnitId = u.id
                        sessionCoveredCardIds = []
                        continueAfterUnitComplete = false
                        showUnitCompleteGate = false
                        showPastReviewCompleteGate = false
                        await loadNextQuestion(pinnedCardId: nil)
                    }
                },
                onSelectUnitTheory: { u in
                    openTheory(unitId: u.id)
                },
                onSelectUnitExam: { u in
                    Task {
                        await flushPendingWrongIfNeeded()
                        repo.ttsManager.stop()
                        onOpenExam(subjectId, u.id)
                    }
                },
                onOpenEditCurriculum: {
                    Task {
                        await flushPendingWrongIfNeeded()
                        repo.ttsManager.stop()
                        onEditCurriculum(subjectId)
                    }
                },
                onOpenExpandCurriculum: {
                    Task {
                        await flushPendingWrongIfNeeded()
                        repo.ttsManager.stop()
                        showExpansionSheet = true
                    }
                }
            )
        }
        .sheet(isPresented: $showExpansionSheet) {
            CurriculumExpansionSheet(
                subjectId: subjectId,
                onStartNewStageStudy: {
                    Task {
                        focusUnitId = nil
                        continueAfterUnitComplete = false
                        showUnitCompleteGate = false
                        await loadInitialSession()
                    }
                }
            )
        }
        .sheet(isPresented: $showTheorySheet) {
            UnitTheorySheet(
                subject: subject,
                unit: theoryUnit,
                cards: theoryCards,
                isLoading: isTheoryLoading,
                errorMessage: theoryError,
                onRetry: { openTheory(unitId: theoryUnit?.id) }
            )
        }
        .task {
            focusUnitId = initialFocusUnitId
            continueAfterUnitComplete = initialExtraPractice
            await loadInitialSession()
        }
        .onDisappear {
            repo.ttsManager.stop()
            if let pending = pendingWrongCommit {
                pendingWrongCommit = nil
                Task {
                    _ = await repo.recordStudyAnswer(
                        scheduled: pending.scheduled,
                        isCorrect: false,
                        userInput: pending.userInput
                    )
                }
            }
        }
    }

    // MARK: - Subviews

    private var unitCompleteCard: some View {
        GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
            VStack(spacing: 14) {
                Image(systemName: "trophy.fill")
                    .font(.system(size: 38))
                    .foregroundStyle(g.emerald)
                    .padding(14)
                    .background(g.emeraldSoft, in: RoundedRectangle(cornerRadius: 18))

                GamePillBadge(
                    text: "진행도 100% 달성 (\(unitPracticedCount)/\(unitTotalCards) 카드)",
                    containerColor: g.emeraldSoft,
                    contentColor: g.emerald
                )

                Text("\(activeUnit?.orderIndex ?? 1)단원 학습 완료! 🎉")
                    .font(.system(size: 22, weight: .black))
                    .multilineTextAlignment(.center)

                if let u = activeUnit {
                    Text(u.title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(g.sky)
                }

                Text("이 단원의 모든 핵심 카드를 익혔어요.\n체크포인트 시험을 통과하면 다음 단원이 해금됩니다!")
                    .font(.system(size: 14))
                    .foregroundStyle(g.textSecondary)
                    .multilineTextAlignment(.center)

                TactileButton(style: .emerald, action: {
                    repo.ttsManager.stop()
                    onOpenExam(subjectId, activeUnit?.id)
                }) {
                    Text("🎯 체크포인트 시험 보러 가기")
                }

                TactileButton(style: .sky, height: 46, action: {
                    continueAfterUnitComplete = true
                    showUnitCompleteGate = false
                    Task { await loadNextQuestion(pinnedCardId: nil) }
                }) {
                    Text("이 단원 추가 복습 계속하기")
                }

                TactileButton(style: .violet, height: 46, action: {
                    showUnitsSheet = true
                }) {
                    Text("다른 단원 선택하기")
                }
            }
            .padding(22)
        }
    }

    private var pastReviewCompleteCard: some View {
        GamifiedCard(borderColor: g.violet, lipColor: g.violetLip) {
            VStack(spacing: 14) {
                Image(systemName: "arrow.triangle.2.circlepath.circle.fill")
                    .font(.system(size: 38))
                    .foregroundStyle(g.violet)

                Text("\(activeUnit?.orderIndex ?? 1)단원 복습 1회독 완료! ✨")
                    .font(.system(size: 21, weight: .black))

                TactileButton(style: .violet, action: {
                    sessionCoveredCardIds = []
                    showPastReviewCompleteGate = false
                    Task { await loadNextQuestion(pinnedCardId: nil) }
                }) {
                    Text("한 바퀴 더 복습하기")
                }

                TactileButton(style: .emerald, height: 46, action: {
                    focusUnitId = nil
                    sessionCoveredCardIds = []
                    showPastReviewCompleteGate = false
                    Task { await loadNextQuestion(pinnedCardId: nil) }
                }) {
                    Text("현재 진행 단원으로 돌아가기")
                }
            }
            .padding(22)
        }
    }

    @ViewBuilder
    private func questionCardContent(
        scheduled: ScheduledQuestion,
        subject: SubjectEntity?,
        unitsMap: [Int64: CurriculumUnitEntity]
    ) -> some View {
        let card = scheduled.card
        let q = scheduled.question
        let cardUnit = unitsMap[card.unitId]
        let maxWords = AnswerGrader.maxAllowedWords(expectedAnswer: q.answerText, acceptedAnswers: q.decodedAcceptedAnswers)
        let letters = ["A", "B", "C", "D"]
        let ttsEnabled = (subject?.ttsEnabled == true)
        let ttsLocale = subject?.ttsLocale ?? "en-US"
        let ttsRate = repo.settings.ttsSpeechRate
        let speakWord: (String, String) -> Void = { word, key in
            repo.ttsManager.speak(text: word, localeTag: ttsLocale, speechRate: ttsRate, speakKey: key)
        }

        // Mode & Type Badges + Full Card Audio Button
        HStack {
            WrappingFlowLayout(horizontalSpacing: 6, verticalSpacing: 6) {
                if isPastUnitReviewMode {
                    GamePillBadge(text: "완료 단원 집중 복습", containerColor: g.violetSoft, contentColor: g.violet, systemImage: "arrow.counterclockwise")
                } else if allUnitsCompleted {
                    GamePillBadge(text: "전 단원 균형 복습", containerColor: g.emeraldSoft, contentColor: g.emerald, systemImage: "sparkles")
                } else if scheduled.isFromPastReview {
                    GamePillBadge(text: "과거 복습 \(repo.settings.newToReviewRatio):1", containerColor: g.goldSoft, contentColor: g.gold, systemImage: "clock.arrow.circlepath")
                } else {
                    GamePillBadge(text: "현재 진도", containerColor: g.skySoft, contentColor: g.sky, systemImage: "bolt.fill")
                }

                GamePillBadge(
                    text: q.type == QuestionType.shortAnswer ? "주관식 ≤\(maxWords)단어" : "객관식",
                    containerColor: g.subtleSurface,
                    contentColor: g.textSecondary
                )

                if card.isAiReinforced {
                    GamePillBadge(text: "AI 약점 보강", containerColor: g.violetSoft, contentColor: g.violet, systemImage: "wand.and.stars")
                }
            }
            Spacer()
            if ttsEnabled {
                let fullText = card.ttsText.isEmpty ? card.title : card.ttsText
                let fullKey = "study_full_\(card.id)"
                let isSpeaking = (repo.ttsManager.activeSpeakKey == fullKey)
                Button {
                    repo.ttsManager.speak(text: fullText, localeTag: ttsLocale, speechRate: ttsRate, speakKey: fullKey)
                } label: {
                    Image(systemName: "speaker.wave.2.fill")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(isSpeaking ? .white : g.sky)
                        .frame(width: 40, height: 40)
                        .background(isSpeaking ? g.sky : g.skySoft, in: RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(.plain)
            }
        }

        if allUnitsCompleted && !isPastUnitReviewMode {
            GamifiedCard(borderColor: g.emerald) {
                HStack {
                    Text("전체 단원 마스터 완료! 다음 상위 단계로 확장할 수 있어요.")
                        .font(.system(size: 13, weight: .bold))
                    Spacer()
                    Button("단계 확장 →") {
                        showExpansionSheet = true
                    }
                    .font(.system(size: 13, weight: .black))
                    .foregroundStyle(g.emerald)
                }
                .padding(12)
            }
        }

        // Prompt Card
        GamifiedCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("\(cardUnit?.orderIndex ?? card.unitOrderIndex)단원 · \(cardUnit?.title ?? "")")
                    .font(.system(size: 12.5, weight: .heavy))
                    .foregroundStyle(g.textSecondary)

                TappableTtsText(
                    text: q.prompt,
                    keyPrefix: "study_prompt_\(q.id)",
                    ttsEnabled: ttsEnabled,
                    activeSpeakKey: repo.ttsManager.activeSpeakKey,
                    onSpeakWord: speakWord,
                    fontSize: 19,
                    isBold: true
                )

                if ttsEnabled {
                    Text("💡 지문이나 예문의 단어를 탭하면 해당 단어 발음을 들을 수 있어요.")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(g.sky)
                }

                HStack(spacing: 8) {
                    GamePillBadge(
                        text: showLessonCard ? "개념 카드 닫기" : "개념 카드 미리 보기",
                        containerColor: g.violetSoft,
                        contentColor: g.violet,
                        systemImage: "book.fill",
                        onClick: { showLessonCard.toggle() }
                    )
                    GamePillBadge(
                        text: "단원 이론",
                        containerColor: g.skySoft,
                        contentColor: g.sky,
                        systemImage: "list.bullet.rectangle.portrait",
                        onClick: {
                            guard !isAiRechecking else { return }
                            openTheory(unitId: card.unitId)
                        }
                    )
                }
                .padding(.top, 2)
            }
            .padding(18)
        }

        if showLessonCard && !answered {
            lessonCardBox(card: card, ttsEnabled: ttsEnabled, speakWord: speakWord)
        }

        // Choices or Short-Answer Input
        if q.type == QuestionType.multipleChoice && !shuffledChoices.isEmpty {
            VStack(spacing: 10) {
                ForEach(Array(shuffledChoices.enumerated()), id: \.offset) { idx, choice in
                    let isThisAnswer = AnswerGrader.isMultipleChoiceMatch(
                        selectedChoice: choice,
                        expectedAnswer: q.answerText,
                        allChoices: shuffledChoices
                    )
                    let state: ChoiceVisualState = {
                        if !answered { return .idle }
                        if isThisAnswer { return .correct }
                        if choice == selectedChoice { return .wrong }
                        return .dimmed
                    }()
                    let choiceKey = "study_choice_\(q.id)_\(idx)"

                    ChoiceTileCard(
                        letter: idx < letters.count ? letters[idx] : "\(idx + 1)",
                        text: choice,
                        state: state,
                        enabled: !answered,
                        onClick: {
                            repo.ttsManager.stop()
                            submitMultipleChoice(choice, scheduled: scheduled)
                        },
                        onSpeakChoice: ttsEnabled ? {
                            repo.ttsManager.speak(text: choice, localeTag: ttsLocale, speechRate: ttsRate, speakKey: choiceKey)
                        } : nil,
                        isSpeakingChoice: repo.ttsManager.activeSpeakKey == choiceKey
                    )
                }
            }
        } else if !answered {
            let wc = AnswerGrader.countWords(shortInput)
            GamifiedCard {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text("정답 입력 (최대 \(maxWords)단어)")
                            .font(.system(size: 13.5, weight: .heavy))
                        Spacer()
                        Text("\(wc)/\(maxWords) 단어")
                            .font(.system(size: 12.5, weight: .bold))
                            .foregroundStyle(wc > maxWords ? g.coral : g.textSecondary)
                    }

                    TextField("단답형 정답을 입력하세요", text: $shortInput)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.done)
                        .onSubmit {
                            submitShortAnswer(scheduled: scheduled)
                        }
                        .padding(12)
                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))

                    HStack(spacing: 10) {
                        TactileButton(style: .neutral, height: 46, action: {
                            giveUpShortAnswer(scheduled: scheduled)
                        }) {
                            Text("모르겠어요")
                        }

                        TactileButton(
                            style: .emerald,
                            height: 46,
                            enabled: !shortInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                            action: { submitShortAnswer(scheduled: scheduled) }
                        ) {
                            Text("정답 확인")
                        }
                    }
                }
                .padding(16)
            }
        }

        // Feedback Panel after answering
        if answered {
            GamifiedCard(
                borderColor: isCorrect ? g.emerald : g.coral,
                lipColor: isCorrect ? g.emeraldLip : g.coralLip
            ) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        GamePillBadge(
                            text: isCorrect ? "정답입니다! 🎉" : "아쉬워요! 오답입니다",
                            containerColor: isCorrect ? g.emeraldSoft : g.coralSoft,
                            contentColor: isCorrect ? g.emerald : g.coral
                        )
                        Spacer()
                    }

                    if !isCorrect {
                        Text("정답: \(q.answerText)")
                            .font(.system(size: 15.5, weight: .black))
                            .foregroundStyle(g.emerald)
                        if q.type == QuestionType.shortAnswer && !shortInput.isEmpty {
                            Text("내 입력: \(shortInput)")
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(g.coral)
                        }
                    }

                    if let aiExp = aiRecheckExplanation {
                        Text("🤖 AI 채점 코멘트: \(aiExp)")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(g.sky)
                    } else if !q.wrongReason.isEmpty {
                        Text("💡 \(q.wrongReason)")
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(g.textSecondary)
                    }

                    if !isCorrect && canAiRecheck {
                        TactileButton(
                            style: .violet,
                            height: 44,
                            enabled: !isAiRechecking,
                            action: { requestAiRecheck(scheduled: scheduled) }
                        ) {
                            if isAiRechecking {
                                ProgressView().tint(.white)
                                Text("AI가 의미상 정답인지 확인 중...")
                            } else {
                                Label("AI로 의미상 정답 재채점 요청", systemImage: "sparkles")
                            }
                        }
                    }

                    TactileButton(
                        style: isCorrect ? .emerald : .sky,
                        enabled: !isAiRechecking,
                        action: {
                            Task {
                                await flushPendingWrongIfNeeded()
                                await advanceAfterAnswer(answeredCardId: card.id)
                            }
                        }
                    ) {
                        Text("다음 문제 →")
                    }
                }
                .padding(16)
            }

            lessonCardBox(card: card, ttsEnabled: ttsEnabled, speakWord: speakWord)
        }
    }

    @ViewBuilder
    private func lessonCardBox(
        card: LearningCardEntity,
        ttsEnabled: Bool,
        speakWord: @escaping (String, String) -> Void
    ) -> some View {
        GamifiedCard(borderColor: g.violet.opacity(0.75)) {
            VStack(alignment: .leading, spacing: 8) {
                GamePillBadge(
                    text: "핵심 개념 카드",
                    containerColor: g.violetSoft,
                    contentColor: g.violet,
                    systemImage: "lightbulb.fill"
                )
                TappableTtsText(
                    text: card.title,
                    keyPrefix: "study_card_title_\(card.id)",
                    ttsEnabled: ttsEnabled,
                    activeSpeakKey: repo.ttsManager.activeSpeakKey,
                    onSpeakWord: speakWord,
                    fontSize: 17,
                    isBold: true
                )
                TappableTtsText(
                    text: card.microSummary,
                    keyPrefix: "study_card_sum_\(card.id)",
                    ttsEnabled: ttsEnabled,
                    activeSpeakKey: repo.ttsManager.activeSpeakKey,
                    onSpeakWord: speakWord,
                    fontSize: 14.5,
                    isBold: true,
                    textColor: g.sky
                )
                if !card.detailExplanation.isEmpty {
                    TappableTtsText(
                        text: card.detailExplanation,
                        keyPrefix: "study_card_det_\(card.id)",
                        ttsEnabled: ttsEnabled,
                        activeSpeakKey: repo.ttsManager.activeSpeakKey,
                        onSpeakWord: speakWord,
                        fontSize: 13.5,
                        isBold: false,
                        textColor: g.textSecondary
                    )
                }
                if !card.exampleText.isEmpty {
                    let prefix = "예시: "
                    TappableTtsText(
                        text: "\(prefix)\(card.exampleText)",
                        keyPrefix: "study_card_ex_\(card.id)",
                        ttsEnabled: ttsEnabled,
                        activeSpeakKey: repo.ttsManager.activeSpeakKey,
                        onSpeakWord: speakWord,
                        nonTappablePrefixUtf16Length: (prefix as NSString).length,
                        fontSize: 13.5,
                        isBold: true,
                        textColor: g.emerald
                    )
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(g.emeraldSoft, in: RoundedRectangle(cornerRadius: 10))
                }
            }
            .padding(16)
        }
    }

    // MARK: - Logic

    private func loadInitialSession() async {
        isLoading = true
        errorMessage = nil
        do {
            if let fid = focusUnitId {
                _ = try await repo.ensureUnitPrefetched(subjectId: subjectId, unitId: fid)
            } else {
                _ = try await repo.ensureActiveUnitPrefetched(subjectId: subjectId)
            }
            let hist = await repo.getRecentSessionHistory(subjectId: subjectId)
            sessionIndex = hist.totalAttempts
            recentCardIds = hist.recentCardIds
            recentPastCardIds = hist.recentPastCardIds
            recentQuestionTypes = hist.recentQuestionTypes
            await loadNextQuestion(pinnedCardId: initialPinnedCardId)
        } catch {
            errorMessage = error.localizedDescription
            isLoading = false
        }
    }

    private func refreshReadinessSnapshot() async -> UnitReadiness {
        let r = await repo.getUnitReadiness(subjectId: subjectId, targetUnitId: focusUnitId)
        activeUnit = r.unit
        unitReadiness = r.readiness
        unitPracticedCount = r.practicedCards
        unitTotalCards = r.totalCards
        allUnitsCompleted = r.allUnitsCompleted
        isPastUnitReviewMode = r.isFocusUnitReview
        reviewRoundTotal = r.focusRoundTotalCards
        anyCardAttempted = r.anyCardAttempted
        return r
    }

    private func loadNextQuestion(pinnedCardId: Int64?) async {
        isLoading = true
        errorMessage = nil
        selectedChoice = nil
        shortInput = ""
        answered = false
        isCorrect = false
        canAiRecheck = false
        aiRecheckExplanation = nil
        showLessonCard = false

        let r = await refreshReadinessSnapshot()
        if pinnedCardId == nil && !r.allUnitsCompleted && !r.isFocusUnitReview && !continueAfterUnitComplete && r.totalCards > 0 && r.readiness >= 1.0 {
            showUnitCompleteGate = true
            isLoading = false
            repo.soundManager.playUnitComplete()
            return
        }

        let next = await repo.nextStudyQuestion(
            subjectId: subjectId,
            sessionIndex: sessionIndex,
            recentCardIds: recentCardIds,
            recentQuestionTypes: recentQuestionTypes,
            recentPastCardIds: recentPastCardIds,
            pinnedCardId: pinnedCardId,
            focusUnitId: focusUnitId,
            sessionCoveredCardIds: sessionCoveredCardIds
        )
        currentScheduled = next
        if let q = next?.question, q.type == QuestionType.multipleChoice {
            shuffledChoices = q.decodedChoices.shuffled()
        } else {
            shuffledChoices = []
        }
        isLoading = false

        if let next,
           repo.settings.ttsAutoPlayDefault,
           let subj = repo.subject(by: subjectId),
           subj.ttsEnabled {
            let textToSpeak = next.card.ttsText.isEmpty ? next.card.title : next.card.ttsText
            if !textToSpeak.isEmpty {
                repo.ttsManager.speak(
                    text: textToSpeak,
                    localeTag: subj.ttsLocale,
                    speechRate: repo.settings.ttsSpeechRate,
                    speakKey: "study_full_\(next.card.id)"
                )
            }
        }
    }

    private func submitMultipleChoice(_ choice: String, scheduled: ScheduledQuestion) {
        guard !answered else { return }
        selectedChoice = choice
        let ok = AnswerGrader.isMultipleChoiceMatch(
            selectedChoice: choice,
            expectedAnswer: scheduled.question.answerText,
            allChoices: shuffledChoices
        )
        answered = true
        isCorrect = ok
        canAiRecheck = false
        updateComboAndPlayCue(ok)
        Task {
            let outcome = await repo.recordStudyAnswer(scheduled: scheduled, isCorrect: ok, userInput: choice)
            await handleAnswerOutcome(outcome, scheduled: scheduled)
        }
    }

    private func submitShortAnswer(scheduled: ScheduledQuestion) {
        let trimmed = shortInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !answered, !trimmed.isEmpty else { return }
        repo.ttsManager.stop()
        let grade = AnswerGrader.gradeShortAnswer(
            userInput: trimmed,
            expectedAnswer: scheduled.question.answerText,
            acceptedAnswers: scheduled.question.decodedAcceptedAnswers
        )
        answered = true
        isCorrect = grade.isCorrect
        canAiRecheck = !grade.isCorrect && grade.shouldOfferAiRecheck
        updateComboAndPlayCue(grade.isCorrect)

        if grade.isCorrect || !canAiRecheck {
            Task {
                let outcome = await repo.recordStudyAnswer(scheduled: scheduled, isCorrect: grade.isCorrect, userInput: trimmed)
                await handleAnswerOutcome(outcome, scheduled: scheduled)
            }
        } else {
            // Hold DB commit until Next or AI Recheck so AI regrade never double-records wrong + correct
            pendingWrongCommit = (scheduled, trimmed)
        }
    }

    private func giveUpShortAnswer(scheduled: ScheduledQuestion) {
        guard !answered else { return }
        repo.ttsManager.stop()
        answered = true
        isCorrect = false
        canAiRecheck = false
        updateComboAndPlayCue(false)
        Task {
            let outcome = await repo.recordStudyAnswer(scheduled: scheduled, isCorrect: false, userInput: "(모름)")
            await handleAnswerOutcome(outcome, scheduled: scheduled)
        }
    }

    private func requestAiRecheck(scheduled: ScheduledQuestion) {
        guard !isAiRechecking, canAiRecheck else { return }
        let userAns = shortInput.trimmingCharacters(in: .whitespacesAndNewlines)
        isAiRechecking = true
        Task {
            let subjName = repo.subject(by: subjectId)?.name ?? "학습"
            do {
                let res = try await repo.geminiClient.gradeShortAnswer(
                    subject: subjName,
                    prompt: scheduled.question.prompt,
                    expectedAnswer: scheduled.question.answerText,
                    userAnswer: userAns
                )
                pendingWrongCommit = nil
                canAiRecheck = false
                aiRecheckExplanation = res.explanation
                if res.isCorrect {
                    isCorrect = true
                    comboStreak += 1
                    repo.soundManager.playCorrect(comboStreak: comboStreak)
                }
                let outcome = await repo.recordStudyAnswer(
                    scheduled: scheduled,
                    isCorrect: res.isCorrect,
                    userInput: userAns
                )
                await handleAnswerOutcome(outcome, scheduled: scheduled)
            } catch {
                aiRecheckExplanation = "AI 재채점 요청 실패: \(error.localizedDescription)"
            }
            isAiRechecking = false
        }
    }

    private func flushPendingWrongIfNeeded() async {
        guard let pending = pendingWrongCommit else { return }
        pendingWrongCommit = nil
        let outcome = await repo.recordStudyAnswer(
            scheduled: pending.scheduled,
            isCorrect: false,
            userInput: pending.userInput
        )
        await handleAnswerOutcome(outcome, scheduled: pending.scheduled)
    }

    private func updateComboAndPlayCue(_ ok: Bool) {
        if ok {
            comboStreak += 1
            repo.soundManager.playCorrect(comboStreak: comboStreak)
        } else {
            comboStreak = 0
            repo.soundManager.playWrong()
        }
    }

    private func handleAnswerOutcome(_ outcome: StudyAnswerOutcome, scheduled: ScheduledQuestion) async {
        sessionIndex += 1
        recentCardIds.append(scheduled.card.id)
        if recentCardIds.count > 30 { recentCardIds.removeFirst() }
        if scheduled.isFromPastReview {
            recentPastCardIds.append(scheduled.card.id)
            if recentPastCardIds.count > 20 { recentPastCardIds.removeFirst() }
        }
        recentQuestionTypes.append(scheduled.question.type)
        if recentQuestionTypes.count > 30 { recentQuestionTypes.removeFirst() }

        if outcome.dailyGoalAchieved {
            celebrationBanner = "🎯 오늘의 목표(\(outcome.dailyGoal)문제)를 달성했어요!"
            repo.soundManager.playDailyGoal()
        } else if outcome.weakCleared {
            celebrationBanner = "💪 취약 개념 '\(scheduled.card.title)'을 완벽히 극복했어요!"
            repo.soundManager.playWeakCleared()
        }
        _ = await refreshReadinessSnapshot()
    }

    private func advanceAfterAnswer(answeredCardId: Int64) async {
        celebrationBanner = nil
        if isPastUnitReviewMode {
            sessionCoveredCardIds.insert(answeredCardId)
            if reviewRoundTotal > 0 && sessionCoveredCardIds.count >= reviewRoundTotal {
                showPastReviewCompleteGate = true
                repo.soundManager.playUnitComplete()
                return
            }
        }
        await loadNextQuestion(pinnedCardId: nil)
    }

    private func openTheory(unitId: Int64?) {
        repo.ttsManager.stop()
        showTheorySheet = true
        isTheoryLoading = true
        theoryError = nil
        theoryCards = []
        Task {
            do {
                let (u, cards) = try await repo.getUnitTheory(subjectId: subjectId, unitId: unitId)
                theoryUnit = u
                theoryCards = cards
                isTheoryLoading = false
            } catch {
                theoryError = error.localizedDescription
                isTheoryLoading = false
            }
        }
    }
}
