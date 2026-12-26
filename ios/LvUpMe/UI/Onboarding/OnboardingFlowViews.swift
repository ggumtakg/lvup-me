import SwiftUI

// MARK: - 1. Onboarding Chat View

public struct OnboardingChatView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public let onStartLevelTest: (OnboardingProposal) -> Void

    @State private var messages: [ChatMessageDto] = [
        ChatMessageDto(
            role: "assistant",
            content: "안녕하세요! 무엇을 공부하고 싶으신가요? (예: 비즈니스 영어 회화, SQL 실무 쿼리, 정보처리기사, 일본어 JLPT N3 등)"
        )
    ]
    @State private var inputText: String = ""
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?
    @State private var proposal: OnboardingProposal?
    @State private var showApiKeySheet: Bool = false

    private let quickStarters = [
        "비즈니스 영어 이메일 & 회화 핵심 표현",
        "SQL JOIN·서브쿼리·윈도우 함수 실무",
        "일본어 일상 회화 및 JLPT N3 필수 어휘",
        "파이썬 자료구조 & 코딩테스트 핵심 문법"
    ]

    public init(onStartLevelTest: @escaping (OnboardingProposal) -> Void) {
        self.onStartLevelTest = onStartLevelTest
    }

    public var body: some View {
        LvUpBackground(themeMode: repo.settings.themeMode) {
            VStack(spacing: 0) {
                ScrollViewReader { proxy in
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12) {
                            if messages.count <= 1 {
                                WrappingFlowLayout(horizontalSpacing: 8, verticalSpacing: 8) {
                                    ForEach(quickStarters, id: \.self) { chip in
                                        GamePillBadge(
                                            text: chip,
                                            containerColor: g.skySoft,
                                            contentColor: g.sky,
                                            systemImage: "sparkles",
                                            onClick: {
                                                guard !isLoading else { return }
                                                sendMessage(chip)
                                            }
                                        )
                                    }
                                }
                                .padding(.bottom, 4)
                            }

                            ForEach(Array(messages.enumerated()), id: \.offset) { idx, msg in
                                chatBubble(msg)
                                    .id("msg_\(idx)")
                            }

                            if isLoading {
                                HStack(spacing: 10) {
                                    ProgressView().tint(g.sky)
                                    Text("AI 튜터가 맞춤 학습 방향을 구상하고 있어요...")
                                        .font(.system(size: 13.5, weight: .bold))
                                        .foregroundStyle(g.textSecondary)
                                }
                                .padding(12)
                                .id("loading_row")
                            }

                            if let errorMessage {
                                GamifiedCard(borderColor: g.coral, lipColor: g.coralLip) {
                                    VStack(alignment: .leading, spacing: 10) {
                                        Text(errorMessage)
                                            .font(.system(size: 13.5, weight: .bold))
                                            .foregroundStyle(g.coral)
                                        if repo.apiKey.isEmpty {
                                            TactileButton(style: .sky, height: 40, action: {
                                                showApiKeySheet = true
                                            }) {
                                                Text("Gemini API 키 입력하기")
                                            }
                                        }
                                    }
                                    .padding(14)
                                }
                            }

                            if let prop = proposal {
                                GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
                                    VStack(alignment: .leading, spacing: 10) {
                                        GamePillBadge(
                                            text: "학습 주제 확정 완료!",
                                            containerColor: g.emeraldSoft,
                                            contentColor: g.emerald,
                                            systemImage: "checkmark.seal.fill"
                                        )
                                        Text("\(prop.subject) · \(prop.subTopic)")
                                            .font(.system(size: 18, weight: .black))
                                        if !prop.goalSummary.isEmpty {
                                            Text(prop.goalSummary)
                                                .font(.system(size: 13.5))
                                                .foregroundStyle(g.textSecondary)
                                        }
                                        Toggle(isOn: Binding(
                                            get: { prop.ttsEnabled },
                                            set: { val in
                                                proposal?.ttsEnabled = val
                                            }
                                        )) {
                                            Text("단어·문장 음성 발음(TTS) 사용 (\(prop.ttsLocale))")
                                                .font(.system(size: 13.5, weight: .bold))
                                        }
                                        .tint(g.emerald)

                                        TactileButton(style: .emerald, action: {
                                            if let latest = proposal {
                                                onStartLevelTest(latest)
                                            }
                                        }) {
                                            Text("🎯 6문제 수준 진단 테스트 시작")
                                        }
                                    }
                                    .padding(16)
                                }
                                .id("proposal_card")
                            }
                        }
                        .padding(16)
                    }
                    .onChange(of: messages.count) { _, _ in
                        withAnimation {
                            if proposal != nil {
                                proxy.scrollTo("proposal_card", anchor: .bottom)
                            } else {
                                proxy.scrollTo("msg_\(messages.count - 1)", anchor: .bottom)
                            }
                        }
                    }
                }

                Divider().overlay(g.cardBorder)

                HStack(spacing: 10) {
                    TextField("배우고 싶은 과목이나 목표를 입력하세요...", text: $inputText, axis: .vertical)
                        .lineLimit(1...3)
                        .padding(.horizontal, 13)
                        .padding(.vertical, 10)
                        .background(g.cardBg, in: RoundedRectangle(cornerRadius: 14))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14)
                                .strokeBorder(g.cardBorder, lineWidth: 1)
                        )
                        .disabled(isLoading)

                    Button {
                        sendMessage(inputText)
                    } label: {
                        Image(systemName: "arrow.up.circle.fill")
                            .font(.system(size: 36))
                            .foregroundStyle(
                                inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading
                                    ? g.textSecondary.opacity(0.4)
                                    : g.emerald
                            )
                    }
                    .disabled(inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading)
                }
                .padding(12)
                .background(g.subtleSurface)
            }
        }
        .navigationTitle("새 과목 AI 설계")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showApiKeySheet = true
                } label: {
                    Image(systemName: "key.fill")
                        .foregroundStyle(repo.apiKey.isEmpty ? g.gold : g.sky)
                }
            }
        }
        .sheet(isPresented: $showApiKeySheet) {
            QuickApiKeySheet()
        }
    }

    @ViewBuilder
    private func chatBubble(_ msg: ChatMessageDto) -> some View {
        let isUser = (msg.role == "user")
        HStack {
            if isUser { Spacer(minLength: 42) }
            Text(msg.content)
                .font(.system(size: 15, weight: isUser ? .bold : .medium))
                .foregroundStyle(isUser ? .white : g.textPrimary)
                .padding(.horizontal, 14)
                .padding(.vertical, 11)
                .background(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(isUser ? g.sky : g.cardBg)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .strokeBorder(isUser ? g.skyLip : g.cardBorder, lineWidth: 1)
                )
            if !isUser { Spacer(minLength: 42) }
        }
    }

    private func sendMessage(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isLoading else { return }
        if repo.apiKey.isEmpty {
            showApiKeySheet = true
            return
        }
        inputText = ""
        errorMessage = nil
        messages.append(ChatMessageDto(role: "user", content: trimmed))
        isLoading = true

        let historySnapshot = messages
        Task {
            do {
                let reply = try await repo.geminiClient.onboardingChat(history: historySnapshot)
                if !reply.assistantReply.isEmpty {
                    messages.append(ChatMessageDto(role: "assistant", content: reply.assistantReply))
                }
                if reply.readyForLevelTest && !reply.proposedSubject.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    proposal = OnboardingProposal(
                        subject: reply.proposedSubject.trimmingCharacters(in: .whitespacesAndNewlines),
                        subTopic: reply.proposedSubTopic.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            ? reply.proposedSubject.trimmingCharacters(in: .whitespacesAndNewlines)
                            : reply.proposedSubTopic.trimmingCharacters(in: .whitespacesAndNewlines),
                        goalSummary: reply.goalSummary.trimmingCharacters(in: .whitespacesAndNewlines),
                        ttsEnabled: reply.suggestedTtsEnabled,
                        ttsLocale: reply.suggestedTtsLocale.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            ? "en-US"
                            : reply.suggestedTtsLocale.trimmingCharacters(in: .whitespacesAndNewlines)
                    )
                }
                isLoading = false
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }
}

// MARK: - 2. Level Test View

public struct LevelTestView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public let proposal: OnboardingProposal
    public let onCreatedSubject: (Int64) -> Void

    @State private var introMessage: String = ""
    @State private var questions: [LevelTestQuestionDto] = []
    @State private var currentIndex: Int = 0
    @State private var shortInput: String = ""
    @State private var userRecords: [(question: LevelTestQuestionDto, userAns: String, correct: Bool)] = []
    @State private var isLoading: Bool = true
    @State private var loadingLabel: String = "AI가 6문제 수준 진단 테스트를 출제하고 있어요..."
    @State private var errorMessage: String?

    public init(proposal: OnboardingProposal, onCreatedSubject: @escaping (Int64) -> Void) {
        self.proposal = proposal
        self.onCreatedSubject = onCreatedSubject
    }

    public var body: some View {
        LvUpBackground(themeMode: repo.settings.themeMode) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if isLoading {
                        VStack(spacing: 14) {
                            ProgressView().tint(g.emerald)
                            Text(loadingLabel)
                                .font(.system(size: 15, weight: .bold))
                                .multilineTextAlignment(.center)
                                .foregroundStyle(g.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 64)
                    } else if let errorMessage {
                        GamifiedCard(borderColor: g.coral, lipColor: g.coralLip) {
                            VStack(alignment: .leading, spacing: 12) {
                                Text(errorMessage)
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundStyle(g.coral)
                                TactileButton(style: .sky, action: loadQuestions) {
                                    Text("다시 시도하기")
                                }
                            }
                            .padding(18)
                        }
                    } else if currentIndex < questions.count {
                        let q = questions[currentIndex]
                        let maxWords = AnswerGrader.maxAllowedWords(expectedAnswer: q.answerText, acceptedAnswers: q.acceptedAnswers)
                        let letters = ["A", "B", "C", "D"]

                        if !introMessage.isEmpty && currentIndex == 0 {
                            Text(introMessage)
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(g.textSecondary)
                        }

                        HStack {
                            GamePillBadge(
                                text: "\(proposal.subject) 수준 진단",
                                containerColor: g.emeraldSoft,
                                contentColor: g.emerald
                            )
                            Spacer()
                            GamePillBadge(
                                text: "\(currentIndex + 1) / \(questions.count)",
                                containerColor: g.skySoft,
                                contentColor: g.sky
                            )
                        }

                        ChunkyProgressBar(
                            progress: Float(currentIndex + 1) / Float(max(1, questions.count)),
                            fillColor: g.emerald,
                            height: 11
                        )

                        GamifiedCard {
                            VStack(alignment: .leading, spacing: 10) {
                                GamePillBadge(
                                    text: q.type == QuestionType.shortAnswer ? "주관식 (최대 \(maxWords)단어)" : "객관식",
                                    containerColor: q.type == QuestionType.shortAnswer ? g.violetSoft : g.skySoft,
                                    contentColor: q.type == QuestionType.shortAnswer ? g.violet : g.sky
                                )
                                Text(q.prompt)
                                    .font(.system(size: 19, weight: .heavy))
                            }
                            .padding(18)
                        }

                        if q.type == QuestionType.multipleChoice && !q.choices.isEmpty {
                            VStack(spacing: 10) {
                                ForEach(Array(q.choices.enumerated()), id: \.offset) { idx, choice in
                                    ChoiceTileCard(
                                        letter: idx < letters.count ? letters[idx] : "\(idx + 1)",
                                        text: choice,
                                        state: .idle,
                                        enabled: true,
                                        onClick: {
                                            repo.soundManager.playExamTap()
                                            let ok = AnswerGrader.isMultipleChoiceMatch(
                                                selectedChoice: choice,
                                                expectedAnswer: q.answerText,
                                                allChoices: q.choices
                                            )
                                            advanceWithAnswer(question: q, userAnswer: choice, isCorrect: ok)
                                        }
                                    )
                                }
                            }
                        } else {
                            GamifiedCard {
                                VStack(alignment: .leading, spacing: 12) {
                                    TextField("정답 입력 (최대 \(maxWords)단어 / 모르면 비워두고 넘기기)", text: $shortInput)
                                        .textInputAutocapitalization(.never)
                                        .autocorrectionDisabled()
                                        .padding(12)
                                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))

                                    HStack(spacing: 10) {
                                        TactileButton(style: .neutral, height: 46, action: {
                                            repo.soundManager.playExamTap()
                                            advanceWithAnswer(question: q, userAnswer: "(모름)", isCorrect: false)
                                        }) {
                                            Text("모르겠어요")
                                        }

                                        TactileButton(
                                            style: .emerald,
                                            height: 46,
                                            enabled: !shortInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                                            action: {
                                                repo.soundManager.playExamTap()
                                                let ans = shortInput.trimmingCharacters(in: .whitespacesAndNewlines)
                                                let res = AnswerGrader.gradeShortAnswer(
                                                    userInput: ans,
                                                    expectedAnswer: q.answerText,
                                                    acceptedAnswers: q.acceptedAnswers
                                                )
                                                advanceWithAnswer(question: q, userAnswer: ans, isCorrect: res.isCorrect)
                                            }
                                        ) {
                                            Text("제출")
                                        }
                                    }
                                }
                                .padding(16)
                            }
                        }
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle("수준 진단 테스트")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if questions.isEmpty {
                loadQuestions()
            }
        }
    }

    private func loadQuestions() {
        isLoading = true
        errorMessage = nil
        loadingLabel = "AI가 6문제 수준 진단 테스트를 출제하고 있어요..."
        Task {
            do {
                let dto = try await repo.geminiClient.generateLevelTest(
                    subject: proposal.subject,
                    subTopic: proposal.subTopic,
                    goalSummary: proposal.goalSummary
                )
                guard !dto.questions.isEmpty else {
                    throw GeminiApiException("출제된 진단 문항이 없습니다. 다시 시도해 주세요.")
                }
                introMessage = dto.introMessage
                questions = dto.questions
                currentIndex = 0
                userRecords = []
                isLoading = false
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }

    private func advanceWithAnswer(question: LevelTestQuestionDto, userAnswer: String, isCorrect: Bool) {
        userRecords.append((question, userAnswer, isCorrect))
        shortInput = ""
        if currentIndex + 1 < questions.count {
            currentIndex += 1
        } else {
            finalizeCurriculum()
        }
    }

    private func finalizeCurriculum() {
        isLoading = true
        errorMessage = nil
        loadingLabel = "진단 결과를 분석해 나만의 단계별 커리큘럼과 첫 단원 카드를 생성하고 있어요..."

        let recordsSnapshot = userRecords
        Task {
            do {
                let summaryLines = recordsSnapshot.enumerated().map { idx, rec in
                    "Q\(idx + 1) [\(rec.correct ? "정답" : "오답")]: \(rec.question.prompt) | 정답: \(rec.question.answerText) | 사용자: \(rec.userAns)"
                }.joined(separator: "\n")

                let eval = try await repo.geminiClient.evaluateLevelAndBuildCurriculum(
                    subject: proposal.subject,
                    subTopic: proposal.subTopic,
                    goalSummary: proposal.goalSummary,
                    resultsSummary: summaryLines
                )

                let correctCount = recordsSnapshot.filter(\.correct).count
                let newSubjectId = await repo.createSubjectFromEvaluation(
                    name: proposal.subject,
                    subTopic: proposal.subTopic,
                    goalSummary: proposal.goalSummary,
                    ttsEnabled: proposal.ttsEnabled,
                    ttsLocale: proposal.ttsLocale,
                    evaluation: eval,
                    levelTestCorrect: correctCount,
                    levelTestTotal: recordsSnapshot.count
                )
                repo.soundManager.playUnitComplete()
                onCreatedSubject(newSubjectId)
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }
}

// MARK: - 3. Conversational AI Curriculum Revision View

public struct CurriculumEditView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let subjectId: Int64

    @State private var snapshot: CurriculumRevisionSnapshot?
    @State private var messages: [ChatMessageDto] = []
    @State private var inputText: String = ""
    @State private var latestProposal: CurriculumRevisionReplyDto?
    @State private var isLoading: Bool = false
    @State private var isApplying: Bool = false
    @State private var errorMessage: String?
    @State private var showApiKeySheet: Bool = false

    private let quickRevisionChips = [
        "단원을 더 세분화해서 8~10단원 정도로 늘려줘",
        "실무 활용과 심화 예제 비중을 더 높여줘",
        "기초부터 차근차근 배우도록 난이도를 조금 낮춰줘",
        "핵심만 빠르게 끝내도록 남은 단원을 4단원으로 압축해줘"
    ]

    public init(subjectId: Int64) {
        self.subjectId = subjectId
    }

    public var body: some View {
        LvUpBackground(themeMode: repo.settings.themeMode) {
            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if let snap = snapshot {
                            GamifiedCard(borderColor: g.violet, lipColor: g.violetLip) {
                                VStack(alignment: .leading, spacing: 6) {
                                    HStack {
                                        GamePillBadge(
                                            text: "\(snap.subject.name) · \(snap.subject.userLevel)",
                                            containerColor: g.violetSoft,
                                            contentColor: g.violet
                                        )
                                        GamePillBadge(
                                            text: "완료 보존 \(snap.completedUnits.count)단원",
                                            containerColor: g.emeraldSoft,
                                            contentColor: g.emerald
                                        )
                                    }
                                    Text("완료한 단원과 학습 기록은 100% 보존되며, \(snap.nextStartOrderIndex)단원부터 남은 커리큘럼만 AI와 대화로 자유롭게 수정·확장할 수 있어요.")
                                        .font(.system(size: 13))
                                        .foregroundStyle(g.textSecondary)
                                }
                                .padding(14)
                            }
                        }

                        WrappingFlowLayout(horizontalSpacing: 8, verticalSpacing: 8) {
                            ForEach(quickRevisionChips, id: \.self) { chip in
                                GamePillBadge(
                                    text: chip,
                                    containerColor: g.skySoft,
                                    contentColor: g.sky,
                                    systemImage: "wand.and.stars",
                                    onClick: {
                                        guard !isLoading && !isApplying else { return }
                                        sendRevisionPrompt(chip)
                                    }
                                )
                            }
                        }

                        ForEach(Array(messages.enumerated()), id: \.offset) { _, msg in
                            let isUser = (msg.role == "user")
                            HStack {
                                if isUser { Spacer(minLength: 40) }
                                Text(msg.content)
                                    .font(.system(size: 14.5, weight: isUser ? .bold : .medium))
                                    .foregroundStyle(isUser ? .white : g.textPrimary)
                                    .padding(12)
                                    .background(isUser ? g.sky : g.cardBg, in: RoundedRectangle(cornerRadius: 15))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 15)
                                            .strokeBorder(isUser ? g.skyLip : g.cardBorder, lineWidth: 1)
                                    )
                                if !isUser { Spacer(minLength: 40) }
                            }
                        }

                        if isLoading {
                            HStack(spacing: 10) {
                                ProgressView().tint(g.violet)
                                Text("AI가 수정된 커리큘럼 안을 설계하고 있어요...")
                                    .font(.system(size: 13.5, weight: .bold))
                                    .foregroundStyle(g.textSecondary)
                            }
                            .padding(10)
                        }

                        if let errorMessage {
                            Text(errorMessage)
                                .font(.system(size: 13.5, weight: .bold))
                                .foregroundStyle(g.coral)
                        }

                        if let prop = latestProposal, prop.readyToApply, !prop.remainingUnits.isEmpty {
                            GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
                                VStack(alignment: .leading, spacing: 10) {
                                    GamePillBadge(
                                        text: "개편 커리큘럼 초안 (\(prop.remainingUnits.count)개 남은 단원)",
                                        containerColor: g.emeraldSoft,
                                        contentColor: g.emerald,
                                        systemImage: "sparkles"
                                    )
                                    if !prop.changeSummary.isEmpty {
                                        Text(prop.changeSummary)
                                            .font(.system(size: 14.5, weight: .heavy))
                                    }

                                    ForEach(Array(prop.remainingUnits.enumerated()), id: \.offset) { idx, u in
                                        let order = (snapshot?.nextStartOrderIndex ?? 1) + idx
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text("\(order)단원 · \(u.title)")
                                                .font(.system(size: 13.5, weight: .heavy))
                                                .foregroundStyle(g.sky)
                                            if !u.description.isEmpty {
                                                Text(u.description)
                                                    .font(.system(size: 12))
                                                    .foregroundStyle(g.textSecondary)
                                            }
                                        }
                                        .padding(9)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 9))
                                    }

                                    TactileButton(
                                        style: .emerald,
                                        enabled: !isApplying && !isLoading,
                                        action: applyProposal
                                    ) {
                                        if isApplying {
                                            ProgressView().tint(.white)
                                            Text("새 커리큘럼 적용 및 카드 생성 중...")
                                        } else {
                                            Text("✅ 이 커리큘럼으로 확정·적용하기")
                                        }
                                    }
                                }
                                .padding(16)
                            }
                        }
                    }
                    .padding(16)
                }

                Divider().overlay(g.cardBorder)

                HStack(spacing: 10) {
                    TextField("어떻게 커리큘럼을 바꾸고 싶으신가요?", text: $inputText, axis: .vertical)
                        .lineLimit(1...3)
                        .padding(.horizontal, 13)
                        .padding(.vertical, 10)
                        .background(g.cardBg, in: RoundedRectangle(cornerRadius: 14))
                        .disabled(isLoading || isApplying)

                    Button {
                        sendRevisionPrompt(inputText)
                    } label: {
                        Image(systemName: "arrow.up.circle.fill")
                            .font(.system(size: 36))
                            .foregroundStyle(
                                inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading || isApplying
                                    ? g.textSecondary.opacity(0.4)
                                    : g.violet
                            )
                    }
                    .disabled(inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading || isApplying)
                }
                .padding(12)
                .background(g.subtleSurface)
            }
        }
        .navigationTitle("AI 커리큘럼 대화 수정")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showApiKeySheet = true
                } label: {
                    Image(systemName: "key.fill")
                        .foregroundStyle(repo.apiKey.isEmpty ? g.gold : g.sky)
                }
            }
        }
        .sheet(isPresented: $showApiKeySheet) {
            QuickApiKeySheet()
        }
        .task {
            if snapshot == nil {
                snapshot = await repo.getCurriculumRevisionSnapshot(subjectId: subjectId)
                if let snap = snapshot {
                    messages = [
                        ChatMessageDto(
                            role: "assistant",
                            content: "'\(snap.subject.name)' 커리큘럼에서 추가하거나 바꾸고 싶은 주제, 난이도, 원하는 단원 수를 편하게 말씀해 주세요!"
                        )
                    ]
                }
            }
        }
    }

    private func sendRevisionPrompt(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isLoading, !isApplying else { return }
        if repo.apiKey.isEmpty {
            showApiKeySheet = true
            return
        }
        guard let snap = snapshot else { return }

        inputText = ""
        errorMessage = nil
        messages.append(ChatMessageDto(role: "user", content: trimmed))
        isLoading = true

        let historySnapshot = messages
        Task {
            do {
                let reply = try await repo.geminiClient.curriculumRevisionChat(
                    subjectName: snap.subject.name,
                    currentSubTopic: snap.subject.subTopic,
                    currentGoalSummary: snap.subject.goalSummary,
                    currentLevel: snap.subject.userLevel,
                    completedUnitTitles: snap.completedUnits.map { "\($0.orderIndex)단원: \($0.title)" },
                    remainingUnitTitles: snap.remainingUnits.map { "\($0.orderIndex)단원: \($0.title)" },
                    weakTopics: snap.weakTopics,
                    startOrderIndex: snap.nextStartOrderIndex,
                    history: historySnapshot
                )
                if !reply.assistantReply.isEmpty {
                    messages.append(ChatMessageDto(role: "assistant", content: reply.assistantReply))
                }
                if reply.readyToApply && !reply.remainingUnits.isEmpty {
                    latestProposal = reply
                }
                isLoading = false
            } catch {
                errorMessage = error.localizedDescription
                isLoading = false
            }
        }
    }

    private func applyProposal() {
        guard let prop = latestProposal, prop.readyToApply, !prop.remainingUnits.isEmpty else { return }
        isApplying = true
        errorMessage = nil
        Task {
            do {
                _ = try await repo.applyRevisedRemainingCurriculum(
                    subjectId: subjectId,
                    updatedSubTopic: prop.updatedSubTopic,
                    updatedGoalSummary: prop.updatedGoalSummary,
                    updatedLevel: prop.updatedLevel,
                    draftRemainingUnits: prop.remainingUnits
                )
                repo.soundManager.playUnitComplete()
                isApplying = false
                dismiss()
            } catch {
                errorMessage = error.localizedDescription
                isApplying = false
            }
        }
    }
}
