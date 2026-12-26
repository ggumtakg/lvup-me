import SwiftUI

public struct ExamView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let subjectId: Int64
    public let initialUnitId: Int64?
    public let onGoStudy: (Int64, Int64?, Bool) -> Void
    public let onEditCurriculum: (Int64) -> Void

    @State private var selectedUnitId: Int64?
    @State private var activeExamType: String?
    @State private var activeExamTitle: String = ""
    @State private var activeExamUnitId: Int64?
    @State private var questions: [LevelTestQuestionDto] = []
    @State private var currentIndex: Int = 0
    @State private var shortInput: String = ""
    @State private var collectedWrongItems: [ExamWrongItemDto] = []
    @State private var ambiguousQuestionNumbers: Set<Int> = []
    @State private var checkpointOutcomes: [CheckpointQuestionOutcome] = []
    @State private var localCorrectCount: Int = 0

    @State private var finishedResult: ExamSessionEntity?
    @State private var isLoading: Bool = false
    @State private var loadingStageText: String = ""
    @State private var errorMessage: String?

    @State private var wrongSheetPayload: (title: String, items: [ExamWrongItemDto])?
    @State private var showUnitsSheet = false
    @State private var showExpansionSheet = false
    @State private var showExitConfirm = false

    public init(
        subjectId: Int64,
        initialUnitId: Int64? = nil,
        onGoStudy: @escaping (Int64, Int64?, Bool) -> Void,
        onEditCurriculum: @escaping (Int64) -> Void
    ) {
        self.subjectId = subjectId
        self.initialUnitId = initialUnitId
        self.onGoStudy = onGoStudy
        self.onEditCurriculum = onEditCurriculum
    }

    public var body: some View {
        let subject = repo.subject(by: subjectId)
        let subjectUnits = repo.units(for: subjectId)
        let pastExams = repo.exams(for: subjectId)
        let isRunningExam = (activeExamType != nil && !questions.isEmpty)
        let isGradingFinal = (isLoading && activeExamType != nil)

        LvUpBackground(themeMode: repo.settings.themeMode) {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if isLoading {
                        VStack(spacing: 14) {
                            ProgressView().tint(g.sky)
                            Text(loadingStageText)
                                .font(.system(size: 15, weight: .bold))
                                .multilineTextAlignment(.center)
                                .foregroundStyle(g.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 60)
                    } else if isRunningExam {
                        examRunnerBody(subject: subject)
                    } else if let result = finishedResult {
                        examResultBody(result: result, subject: subject, subjectUnits: subjectUnits)
                    } else {
                        examHubBody(subject: subject, subjectUnits: subjectUnits, pastExams: pastExams)
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle("시험 · \(subject?.name ?? "")")
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(isRunningExam || isGradingFinal)
        .toolbar {
            if isRunningExam && !isGradingFinal {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        showExitConfirm = true
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "chevron.left")
                            Text("중단")
                        }
                        .fontWeight(.bold)
                    }
                }
            }
        }
        .alert("시험을 중단할까요?", isPresented: $showExitConfirm) {
            Button("시험 중단", role: .destructive) {
                repo.ttsManager.stop()
                resetToHub()
            }
            Button("계속 풀기", role: .cancel) {}
        } message: {
            Text("지금 나가면 현재 풀고 있는 시험 진행 내역은 저장되지 않습니다.")
        }
        .sheet(isPresented: Binding(
            get: { wrongSheetPayload != nil },
            set: { if !$0 { wrongSheetPayload = nil } }
        )) {
            if let payload = wrongSheetPayload {
                ExamWrongAnswersSheet(
                    title: payload.title,
                    subject: subject,
                    wrongItems: payload.items
                )
            }
        }
        .sheet(isPresented: $showUnitsSheet) {
            CurriculumUnitsSheet(
                subjectId: subjectId,
                onSelectUnitStudy: { u in onGoStudy(subjectId, u.id, false) },
                onSelectUnitTheory: { u in onGoStudy(subjectId, u.id, false) },
                onSelectUnitExam: { u in selectedUnitId = u.id },
                onOpenEditCurriculum: { onEditCurriculum(subjectId) },
                onOpenExpandCurriculum: { showExpansionSheet = true }
            )
        }
        .sheet(isPresented: $showExpansionSheet) {
            CurriculumExpansionSheet(
                subjectId: subjectId,
                onStartNewStageStudy: { onGoStudy(subjectId, nil, false) }
            )
        }
        .onAppear {
            if selectedUnitId == nil {
                selectedUnitId = initialUnitId
            }
        }
        .onDisappear {
            repo.ttsManager.stop()
        }
    }

    // MARK: - 1. Exam Hub

    @ViewBuilder
    private func examHubBody(
        subject: SubjectEntity?,
        subjectUnits: [CurriculumUnitEntity],
        pastExams: [ExamSessionEntity]
    ) -> some View {
        let unlockedUnits = subjectUnits.filter { $0.status != UnitStatus.locked }
        let targetUnit = selectedUnitId.flatMap { id in unlockedUnits.first(where: { $0.id == id }) }
            ?? subjectUnits.first(where: { $0.status == UnitStatus.active })
            ?? unlockedUnits.last
        let allDone = !subjectUnits.isEmpty && subjectUnits.allSatisfy { $0.status == UnitStatus.completed }

        if let errorMessage {
            GamifiedCard(borderColor: g.coral, lipColor: g.coralLip) {
                Text(errorMessage)
                    .font(.system(size: 13.5, weight: .bold))
                    .foregroundStyle(g.coral)
                    .padding(14)
            }
        }

        // Card A: Unit Checkpoint Exam
        if let u = targetUnit {
            GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        GamePillBadge(
                            text: "단원 체크포인트 · 합격 \(repo.settings.checkpointPassPercent)%",
                            containerColor: g.emeraldSoft,
                            contentColor: g.emerald,
                            systemImage: "flag.checkered"
                        )
                        Spacer()
                        Button("단원 변경") {
                            showUnitsSheet = true
                        }
                        .font(.system(size: 12.5, weight: .heavy))
                        .foregroundStyle(g.sky)
                    }
                    Text("\(u.orderIndex)단원 · \(u.title)")
                        .font(.system(size: 19, weight: .black))
                    Text(u.status == UnitStatus.completed
                         ? "이미 통과한 단원입니다. 언제든 재응시해 기억을 점검할 수 있어요."
                         : "이 단원 체크포인트를 통과하면 다음 단원이 즉시 열립니다!")
                        .font(.system(size: 13.5))
                        .foregroundStyle(g.textSecondary)

                    TactileButton(style: .emerald, action: {
                        startCheckpointExam(unit: u)
                    }) {
                        Text("🎯 \(u.orderIndex)단원 체크포인트 시험 시작")
                    }
                }
                .padding(16)
            }
        }

        // Card B: AI Mock Exam
        GamifiedCard(borderColor: g.sky, lipColor: g.skyLip) {
            VStack(alignment: .leading, spacing: 10) {
                GamePillBadge(
                    text: "AI 종합 모의시험 · 10문항",
                    containerColor: g.skySoft,
                    contentColor: g.sky,
                    systemImage: "sparkles"
                )
                Text("학습한 전 범위 실전 점검")
                    .font(.system(size: 18, weight: .black))
                Text("지금까지 해금된 단원들과 취약 개념을 고르게 조합해 AI가 새로운 실전 모의고사를 출제합니다.")
                    .font(.system(size: 13.5))
                    .foregroundStyle(g.textSecondary)

                TactileButton(style: .sky, action: startMockExam) {
                    Text("⚡ AI 종합 모의시험 응시")
                }
            }
            .padding(16)
        }

        // Card C: AI Advanced Application Challenge
        GamifiedCard(borderColor: g.violet, lipColor: g.violetLip) {
            VStack(alignment: .leading, spacing: 10) {
                GamePillBadge(
                    text: "AI 심화 응용문제 · 8문항",
                    containerColor: g.violetSoft,
                    contentColor: g.violet,
                    systemImage: "flame.fill"
                )
                Text("함정·예외·복합 시나리오 응용 도전")
                    .font(.system(size: 18, weight: .black))
                Text("단순 암기를 넘어 유사 개념 뉘앙스 비교와 실전 응용력을 검증합니다.")
                    .font(.system(size: 13.5))
                    .foregroundStyle(g.textSecondary)

                HStack(spacing: 8) {
                    if let u = targetUnit {
                        TactileButton(style: .violet, height: 44, action: {
                            startAdvancedExam(unitId: u.id, fullScope: false)
                        }) {
                            Text("\(u.orderIndex)단원 심화")
                                .font(.system(size: 13.5, weight: .heavy))
                        }
                    }
                    TactileButton(style: .gold, height: 44, action: {
                        startAdvancedExam(unitId: nil, fullScope: true)
                    }) {
                        Text("전체 범위 심화")
                            .font(.system(size: 13.5, weight: .heavy))
                    }
                }
            }
            .padding(16)
        }

        if allDone {
            TactileButton(style: .emerald, height: 46, action: {
                showExpansionSheet = true
            }) {
                Label("다음 상위 단계로 커리큘럼 확장하기", systemImage: "arrow.up.right.circle.fill")
            }
        }

        // Past Exam History
        if !pastExams.isEmpty {
            Text("최근 시험 기록 (\(pastExams.count))")
                .font(.system(size: 17, weight: .black))
                .padding(.top, 6)

            ForEach(pastExams.prefix(15)) { ex in
                let wrongs = repo.parseExamWrongItems(ex.wrongItemsJson)
                GamifiedCard {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            GamePillBadge(
                                text: labelForExamType(ex.examType),
                                containerColor: ex.passed ? g.emeraldSoft : g.coralSoft,
                                contentColor: ex.passed ? g.emerald : g.coral
                            )
                            Text("\(ex.scorePercent)% (\(ex.correctCount)/\(ex.totalQuestions))")
                                .font(.system(size: 15, weight: .black))
                                .foregroundStyle(ex.passed ? g.emerald : g.coral)
                            Spacer()
                            Text(formatExamDate(ex.takenAt))
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(g.textSecondary)
                        }
                        if !ex.aiFeedback.isEmpty {
                            Text(ex.aiFeedback)
                                .font(.system(size: 13))
                                .foregroundStyle(g.textSecondary)
                                .lineLimit(3)
                        }
                        if !wrongs.isEmpty {
                            Button {
                                wrongSheetPayload = ("오답 확인 (\(wrongs.count)문항)", wrongs)
                            } label: {
                                Text("📝 틀린 문제 확인하기 (\(wrongs.count)문항) →")
                                    .font(.system(size: 13, weight: .heavy))
                                    .foregroundStyle(g.sky)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(14)
                }
            }
        }
    }

    // MARK: - 2. Active Exam Runner

    @ViewBuilder
    private func examRunnerBody(subject: SubjectEntity?) -> some View {
        let safeIdx = min(max(currentIndex, 0), questions.count - 1)
        let q = questions[safeIdx]
        let maxWords = AnswerGrader.maxAllowedWords(expectedAnswer: q.answerText, acceptedAnswers: q.acceptedAnswers)
        let letters = ["A", "B", "C", "D"]
        let ttsEnabled = (subject?.ttsEnabled == true)
        let ttsLocale = subject?.ttsLocale ?? "en-US"
        let ttsRate = repo.settings.ttsSpeechRate
        let speakWord: (String, String) -> Void = { word, key in
            repo.ttsManager.speak(text: word, localeTag: ttsLocale, speechRate: ttsRate, speakKey: key)
        }

        HStack {
            Text(activeExamTitle)
                .font(.system(size: 16, weight: .black))
                .lineLimit(1)
            Spacer()
            GamePillBadge(
                text: "\(safeIdx + 1) / \(questions.count)",
                containerColor: g.skySoft,
                contentColor: g.sky
            )
        }

        ChunkyProgressBar(
            progress: Float(safeIdx + 1) / Float(max(1, questions.count)),
            fillColor: g.sky,
            height: 11
        )

        GamifiedCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    GamePillBadge(
                        text: q.type == QuestionType.shortAnswer ? "주관식 (최대 \(maxWords)단어)" : "객관식",
                        containerColor: q.type == QuestionType.shortAnswer ? g.violetSoft : g.skySoft,
                        contentColor: q.type == QuestionType.shortAnswer ? g.violet : g.sky
                    )
                    Spacer()
                    if ttsEnabled && !q.prompt.isEmpty {
                        let key = "exam_prompt_full_\(safeIdx)"
                        Button {
                            repo.ttsManager.speak(text: q.prompt, localeTag: ttsLocale, speechRate: ttsRate, speakKey: key)
                        } label: {
                            Image(systemName: "speaker.wave.2.fill")
                                .font(.system(size: 15, weight: .bold))
                                .foregroundStyle(g.sky)
                                .padding(8)
                                .background(g.skySoft, in: RoundedRectangle(cornerRadius: 10))
                        }
                        .buttonStyle(.plain)
                    }
                }

                TappableTtsText(
                    text: q.prompt,
                    keyPrefix: "exam_prompt_\(safeIdx)",
                    ttsEnabled: ttsEnabled,
                    activeSpeakKey: repo.ttsManager.activeSpeakKey,
                    onSpeakWord: speakWord,
                    fontSize: 19,
                    isBold: true
                )
            }
            .padding(18)
        }

        if q.type == QuestionType.multipleChoice && !q.choices.isEmpty {
            VStack(spacing: 10) {
                ForEach(Array(q.choices.enumerated()), id: \.offset) { idx, choice in
                    let choiceKey = "exam_choice_\(safeIdx)_\(idx)"
                    ChoiceTileCard(
                        letter: idx < letters.count ? letters[idx] : "\(idx + 1)",
                        text: choice,
                        state: .idle,
                        enabled: true,
                        onClick: {
                            repo.ttsManager.stop()
                            repo.soundManager.playExamTap()
                            recordExamQuestionAnswer(question: q, userInput: choice, questionNumber: safeIdx + 1)
                        },
                        onSpeakChoice: ttsEnabled ? {
                            repo.ttsManager.speak(text: choice, localeTag: ttsLocale, speechRate: ttsRate, speakKey: choiceKey)
                        } : nil,
                        isSpeakingChoice: repo.ttsManager.activeSpeakKey == choiceKey
                    )
                }
            }
        } else {
            let wc = AnswerGrader.countWords(shortInput)
            GamifiedCard {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text("답안 입력 (최대 \(maxWords)단어)")
                            .font(.system(size: 13.5, weight: .heavy))
                        Spacer()
                        Text("\(wc)/\(maxWords) 단어")
                            .font(.system(size: 12.5, weight: .bold))
                            .foregroundStyle(wc > maxWords ? g.coral : g.textSecondary)
                    }

                    TextField("단답형 답안을 입력하세요", text: $shortInput)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.done)
                        .onSubmit {
                            let trimmed = shortInput.trimmingCharacters(in: .whitespacesAndNewlines)
                            guard !trimmed.isEmpty else { return }
                            repo.ttsManager.stop()
                            repo.soundManager.playExamTap()
                            recordExamQuestionAnswer(question: q, userInput: trimmed, questionNumber: safeIdx + 1)
                        }
                        .padding(12)
                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))

                    HStack(spacing: 10) {
                        TactileButton(style: .neutral, height: 46, action: {
                            repo.ttsManager.stop()
                            repo.soundManager.playExamTap()
                            recordExamQuestionAnswer(question: q, userInput: "", questionNumber: safeIdx + 1)
                        }) {
                            Text("건너뛰기")
                        }

                        TactileButton(
                            style: .emerald,
                            height: 46,
                            enabled: !shortInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                            action: {
                                let trimmed = shortInput.trimmingCharacters(in: .whitespacesAndNewlines)
                                repo.ttsManager.stop()
                                repo.soundManager.playExamTap()
                                recordExamQuestionAnswer(question: q, userInput: trimmed, questionNumber: safeIdx + 1)
                            }
                        ) {
                            Text(safeIdx + 1 == questions.count ? "최종 제출" : "다음 문항 →")
                        }
                    }
                }
                .padding(16)
            }
        }
    }

    // MARK: - 3. Exam Finished Result

    @ViewBuilder
    private func examResultBody(
        result: ExamSessionEntity,
        subject: SubjectEntity?,
        subjectUnits: [CurriculumUnitEntity]
    ) -> some View {
        let wrongs = repo.parseExamWrongItems(result.wrongItemsJson)
        let allDone = !subjectUnits.isEmpty && subjectUnits.allSatisfy { $0.status == UnitStatus.completed }

        GamifiedCard(
            borderColor: result.passed ? g.emerald : g.coral,
            lipColor: result.passed ? g.emeraldLip : g.coralLip
        ) {
            VStack(spacing: 14) {
                Image(systemName: result.passed ? "trophy.fill" : "arrow.counterclockwise.circle.fill")
                    .font(.system(size: 42))
                    .foregroundStyle(result.passed ? g.gold : g.coral)

                GamePillBadge(
                    text: result.scorePercent >= 100
                        ? "만점 퍼펙트 클리어! 🌟"
                        : (result.passed ? "시험 합격! 🎉" : "재도전 필요"),
                    containerColor: result.passed ? g.emeraldSoft : g.coralSoft,
                    contentColor: result.passed ? g.emerald : g.coral
                )

                Text("\(result.scorePercent)점 (\(result.correctCount) / \(result.totalQuestions))")
                    .font(.system(size: 30, weight: .black, design: .rounded))
                    .foregroundStyle(result.passed ? g.emerald : g.coral)

                if !result.aiFeedback.isEmpty {
                    Text(result.aiFeedback)
                        .font(.system(size: 14))
                        .foregroundStyle(g.textPrimary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))
                }

                if !wrongs.isEmpty {
                    TactileButton(style: .coral, height: 48, action: {
                        wrongSheetPayload = ("틀린 문제 오답노트 (\(wrongs.count)문항)", wrongs)
                    }) {
                        Text("📝 틀린 문제 확인하기 (\(wrongs.count)문항)")
                    }
                }

                if allDone {
                    TactileButton(style: .emerald, action: {
                        showExpansionSheet = true
                    }) {
                        Text("🚀 다음 상위 단계 커리큘럼 확장하기")
                    }
                } else {
                    TactileButton(style: .emerald, action: {
                        onGoStudy(subjectId, nil, false)
                    }) {
                        Text(result.passed ? "⚡ 다음 단원 학습하러 가기" : "📖 단원 복습하러 가기")
                    }
                }

                TactileButton(style: .violet, height: 46, action: {
                    let targetUid = result.unitId
                    resetToHub()
                    startAdvancedExam(unitId: targetUid, fullScope: targetUid == nil)
                }) {
                    Text("🔥 AI 심화 응용문제 풀이에 도전하기")
                }

                TactileButton(style: .neutral, height: 44, action: resetToHub) {
                    Text("시험 목록으로 돌아가기")
                }
            }
            .padding(20)
        }
    }

    // MARK: - Actions

    private func resetToHub() {
        activeExamType = nil
        activeExamTitle = ""
        activeExamUnitId = nil
        questions = []
        currentIndex = 0
        shortInput = ""
        collectedWrongItems = []
        ambiguousQuestionNumbers = []
        checkpointOutcomes = []
        localCorrectCount = 0
        finishedResult = nil
    }

    private func startCheckpointExam(unit: CurriculumUnitEntity) {
        isLoading = true
        errorMessage = nil
        finishedResult = nil
        loadingStageText = "\(unit.orderIndex)단원 체크포인트 시험 문항을 구성하고 있어요..."
        Task {
            do {
                _ = try await repo.ensureUnitPrefetched(subjectId: subjectId, unitId: unit.id)
                let qs = await repo.buildUnitCheckpointQuestions(subjectId: subjectId, unitId: unit.id)
                guard !qs.isEmpty else {
                    throw GeminiApiException("이 단원에 아직 생성된 문제가 없습니다. 먼저 단원 학습을 시작해 주세요.")
                }
                beginExamSession(
                    type: ExamType.unitCheckpoint,
                    title: "\(unit.orderIndex)단원 체크포인트 시험",
                    unitId: unit.id,
                    loadedQuestions: qs
                )
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }

    private func startMockExam() {
        isLoading = true
        errorMessage = nil
        finishedResult = nil
        loadingStageText = "AI가 학습 범위를 바탕으로 종합 모의시험 10문항을 출제하고 있어요..."
        Task {
            do {
                let (title, qs) = try await repo.generateMockExamQuestions(subjectId: subjectId)
                guard !qs.isEmpty else {
                    throw GeminiApiException("모의시험 문항 생성에 실패했습니다. 다시 시도해 주세요.")
                }
                beginExamSession(type: ExamType.mockExam, title: title, unitId: nil, loadedQuestions: qs)
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }

    private func startAdvancedExam(unitId: Int64?, fullScope: Bool) {
        isLoading = true
        errorMessage = nil
        finishedResult = nil
        loadingStageText = "AI가 실전 응용·함정 분석 심화 응용문제 8문항을 출제하고 있어요..."
        Task {
            do {
                let (title, qs) = try await repo.generateAdvancedChallengeQuestions(
                    subjectId: subjectId,
                    unitId: unitId,
                    fullScope: fullScope
                )
                guard !qs.isEmpty else {
                    throw GeminiApiException("심화 응용문제 생성에 실패했습니다. 다시 시도해 주세요.")
                }
                beginExamSession(type: ExamType.advancedChallenge, title: title, unitId: unitId, loadedQuestions: qs)
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }

    private func beginExamSession(
        type: String,
        title: String,
        unitId: Int64?,
        loadedQuestions: [LevelTestQuestionDto]
    ) {
        activeExamType = type
        activeExamTitle = title
        activeExamUnitId = unitId
        questions = loadedQuestions
        currentIndex = 0
        shortInput = ""
        collectedWrongItems = []
        ambiguousQuestionNumbers = []
        checkpointOutcomes = []
        localCorrectCount = 0
        isLoading = false
    }

    private func recordExamQuestionAnswer(
        question: LevelTestQuestionDto,
        userInput: String,
        questionNumber: Int
    ) {
        let ok: Bool
        var needsAiRecheck = false
        if question.type == QuestionType.multipleChoice {
            ok = AnswerGrader.isMultipleChoiceMatch(
                selectedChoice: userInput,
                expectedAnswer: question.answerText,
                allChoices: question.choices
            )
        } else {
            let grade = AnswerGrader.gradeShortAnswer(
                userInput: userInput,
                expectedAnswer: question.answerText,
                acceptedAnswers: question.acceptedAnswers
            )
            ok = grade.isCorrect
            needsAiRecheck = !grade.isCorrect && grade.shouldOfferAiRecheck
        }

        if ok {
            localCorrectCount += 1
        } else {
            collectedWrongItems.append(
                ExamWrongItemDto(
                    questionNumber: questionNumber,
                    prompt: question.prompt,
                    userAnswer: userInput,
                    correctAnswer: question.answerText,
                    explanation: question.explanation
                )
            )
            if needsAiRecheck {
                ambiguousQuestionNumbers.insert(questionNumber)
            }
        }

        if question.cardId > 0 {
            checkpointOutcomes.append(
                CheckpointQuestionOutcome(
                    cardId: question.cardId,
                    questionId: question.questionId,
                    questionType: question.type,
                    userInput: userInput,
                    isCorrect: ok
                )
            )
        }

        shortInput = ""
        if currentIndex + 1 < questions.count {
            currentIndex += 1
        } else {
            finalizeExam()
        }
    }

    private func finalizeExam() {
        guard let examType = activeExamType else { return }
        isLoading = true
        loadingStageText = "답안을 채점하고 AI 맞춤 피드백을 생성하고 있어요..."

        let totalQs = questions.count
        let initialCorrect = localCorrectCount
        let initialWrongs = collectedWrongItems
        let ambiguousSet = ambiguousQuestionNumbers
        let unitIdSnap = activeExamUnitId
        let cpSnap = checkpointOutcomes
        let qsSnap = questions

        Task {
            let (extraCorrect, finalWrongs) = await repo.recheckAmbiguousExamAnswers(
                subjectId: subjectId,
                wrongItems: initialWrongs,
                ambiguousQuestionNumbers: ambiguousSet
            )
            let finalCorrect = min(totalQs, initialCorrect + extraCorrect)

            // Sync promoted AI-rechecked short answers into checkpointOutcomes
            let remainingWrongNums = Set(finalWrongs.map(\.questionNumber))
            let adjustedCp: [CheckpointQuestionOutcome] = cpSnap.enumerated().map { idx, outcome in
                let qNum = idx + 1
                if idx < qsSnap.count && ambiguousSet.contains(qNum) && !remainingWrongNums.contains(qNum) {
                    var copy = outcome
                    copy.isCorrect = true
                    return copy
                }
                return outcome
            }

            let session = await repo.completeExam(
                subjectId: subjectId,
                unitId: unitIdSnap,
                examType: examType,
                totalQuestions: totalQs,
                correctCount: finalCorrect,
                wrongItems: finalWrongs,
                checkpointOutcomes: adjustedCp
            )

            activeExamType = nil
            questions = []
            finishedResult = session
            isLoading = false
            repo.soundManager.playExamResult(passed: session.passed, scorePercent: session.scorePercent)
        }
    }

    private func labelForExamType(_ raw: String) -> String {
        switch raw {
        case ExamType.levelTest: return "수준 진단"
        case ExamType.unitCheckpoint: return "단원 체크포인트"
        case ExamType.advancedChallenge: return "AI 심화 응용"
        default: return "AI 모의시험"
        }
    }

    private func formatExamDate(_ millis: Int64) -> String {
        let d = Date(timeIntervalSince1970: Double(millis) / 1000.0)
        let fmt = DateFormatter()
        fmt.dateFormat = "MM/dd HH:mm"
        return fmt.string(from: d)
    }
}
