import SwiftUI

// MARK: - 1. Unit Theory Sheet

public struct UnitTheorySheet: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let subject: SubjectEntity?
    public let unit: CurriculumUnitEntity?
    public let cards: [LearningCardEntity]
    public let isLoading: Bool
    public let errorMessage: String?
    public let onRetry: () -> Void

    public init(
        subject: SubjectEntity?,
        unit: CurriculumUnitEntity?,
        cards: [LearningCardEntity],
        isLoading: Bool,
        errorMessage: String?,
        onRetry: @escaping () -> Void
    ) {
        self.subject = subject
        self.unit = unit
        self.cards = cards
        self.isLoading = isLoading
        self.errorMessage = errorMessage
        self.onRetry = onRetry
    }

    public var body: some View {
        NavigationStack {
            LvUpBackground(themeMode: repo.settings.themeMode) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        if let unit {
                            GamifiedCard(borderColor: g.violet, lipColor: g.violetLip) {
                                VStack(alignment: .leading, spacing: 6) {
                                    GamePillBadge(
                                        text: "\(unit.orderIndex)단원 핵심 이론 요약",
                                        containerColor: g.violetSoft,
                                        contentColor: g.violet,
                                        systemImage: "book.fill"
                                    )
                                    Text(unit.title)
                                        .font(.system(size: 20, weight: .black))
                                    if !unit.description.isEmpty {
                                        Text(unit.description)
                                            .font(.system(size: 14, weight: .medium))
                                            .foregroundStyle(g.textSecondary)
                                    }
                                    if subject?.ttsEnabled == true {
                                        Text("💡 본문이나 예문의 단어를 탭하면 개별 단어 발음을 들을 수 있어요.")
                                            .font(.system(size: 12, weight: .bold))
                                            .foregroundStyle(g.sky)
                                            .padding(.top, 2)
                                    }
                                }
                                .padding(16)
                            }
                        }

                        if isLoading {
                            VStack(spacing: 14) {
                                ProgressView()
                                    .tint(g.violet)
                                Text("AI가 이 단원의 핵심 이론 카드를 준비하고 있어요...")
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundStyle(g.textSecondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 48)
                        } else if let errorMessage {
                            GamifiedCard(borderColor: g.coral, lipColor: g.coralLip) {
                                VStack(alignment: .leading, spacing: 12) {
                                    Text(errorMessage)
                                        .font(.system(size: 14, weight: .bold))
                                        .foregroundStyle(g.coral)
                                    TactileButton(style: .sky, height: 44, action: onRetry) {
                                        Text("다시 불러오기")
                                    }
                                }
                                .padding(16)
                            }
                        } else {
                            let ttsEnabled = (subject?.ttsEnabled == true)
                            let locale = subject?.ttsLocale ?? "en-US"
                            let rate = repo.settings.ttsSpeechRate

                            ForEach(Array(cards.enumerated()), id: \.element.id) { idx, card in
                                GamifiedCard {
                                    VStack(alignment: .leading, spacing: 10) {
                                        HStack {
                                            GamePillBadge(
                                                text: card.isAiReinforced ? "AI 약점 보강" : "개념 \(idx + 1)",
                                                containerColor: card.isAiReinforced ? g.violetSoft : g.skySoft,
                                                contentColor: card.isAiReinforced ? g.violet : g.sky
                                            )
                                            Spacer()
                                            if ttsEnabled {
                                                let fullText = card.ttsText.isEmpty ? card.title : card.ttsText
                                                let fullKey = "theory_full_\(card.id)"
                                                let isPlayingFull = (repo.ttsManager.activeSpeakKey == fullKey)
                                                Button {
                                                    repo.ttsManager.speak(
                                                        text: fullText,
                                                        localeTag: locale,
                                                        speechRate: rate,
                                                        speakKey: fullKey
                                                    )
                                                } label: {
                                                    Image(systemName: "speaker.wave.2.fill")
                                                        .font(.system(size: 14, weight: .bold))
                                                        .foregroundStyle(isPlayingFull ? .white : g.sky)
                                                        .frame(width: 34, height: 34)
                                                        .background(
                                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                                .fill(isPlayingFull ? g.sky : g.skySoft)
                                                        )
                                                }
                                                .buttonStyle(.plain)
                                            }
                                        }

                                        TappableTtsText(
                                            text: card.title,
                                            keyPrefix: "theory_title_\(card.id)",
                                            ttsEnabled: ttsEnabled,
                                            activeSpeakKey: repo.ttsManager.activeSpeakKey,
                                            onSpeakWord: { w, k in
                                                repo.ttsManager.speak(text: w, localeTag: locale, speechRate: rate, speakKey: k)
                                            },
                                            fontSize: 18,
                                            isBold: true
                                        )

                                        TappableTtsText(
                                            text: card.microSummary,
                                            keyPrefix: "theory_sum_\(card.id)",
                                            ttsEnabled: ttsEnabled,
                                            activeSpeakKey: repo.ttsManager.activeSpeakKey,
                                            onSpeakWord: { w, k in
                                                repo.ttsManager.speak(text: w, localeTag: locale, speechRate: rate, speakKey: k)
                                            },
                                            fontSize: 15,
                                            isBold: true,
                                            textColor: g.sky
                                        )

                                        if !card.detailExplanation.isEmpty {
                                            TappableTtsText(
                                                text: card.detailExplanation,
                                                keyPrefix: "theory_det_\(card.id)",
                                                ttsEnabled: ttsEnabled,
                                                activeSpeakKey: repo.ttsManager.activeSpeakKey,
                                                onSpeakWord: { w, k in
                                                    repo.ttsManager.speak(text: w, localeTag: locale, speechRate: rate, speakKey: k)
                                                },
                                                fontSize: 14,
                                                isBold: false,
                                                textColor: g.textSecondary
                                            )
                                        }

                                        if !card.exampleText.isEmpty {
                                            let prefix = "예시: "
                                            TappableTtsText(
                                                text: "\(prefix)\(card.exampleText)",
                                                keyPrefix: "theory_ex_\(card.id)",
                                                ttsEnabled: ttsEnabled,
                                                activeSpeakKey: repo.ttsManager.activeSpeakKey,
                                                onSpeakWord: { w, k in
                                                    repo.ttsManager.speak(text: w, localeTag: locale, speechRate: rate, speakKey: k)
                                                },
                                                nonTappablePrefixUtf16Length: (prefix as NSString).length,
                                                fontSize: 13.5,
                                                isBold: true,
                                                textColor: g.emerald
                                            )
                                            .padding(10)
                                            .frame(maxWidth: .infinity, alignment: .leading)
                                            .background(
                                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                    .fill(g.emeraldSoft)
                                            )
                                        }
                                    }
                                    .padding(16)
                                }
                            }

                            if !cards.isEmpty {
                                TactileButton(style: .emerald, action: {
                                    repo.ttsManager.stop()
                                    dismiss()
                                }) {
                                    Text("이론 확인 완료 · 문제 풀이로 돌아가기")
                                }
                                .padding(.top, 4)
                            }
                        }
                    }
                    .padding(16)
                }
            }
            .navigationTitle("단원 핵심 이론")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("닫기") {
                        repo.ttsManager.stop()
                        dismiss()
                    }
                    .fontWeight(.bold)
                }
            }
        }
    }
}

// MARK: - 2. Curriculum Units Overview Sheet

public struct CurriculumUnitsSheet: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let subjectId: Int64
    public let onSelectUnitStudy: (CurriculumUnitEntity) -> Void
    public let onSelectUnitTheory: (CurriculumUnitEntity) -> Void
    public let onSelectUnitExam: (CurriculumUnitEntity) -> Void
    public let onOpenEditCurriculum: () -> Void
    public let onOpenExpandCurriculum: () -> Void

    public var body: some View {
        let subject = repo.subject(by: subjectId)
        let items = repo.unitProgressList(for: subjectId)
        let allDone = !items.isEmpty && items.allSatisfy { $0.unit.status == UnitStatus.completed }

        NavigationStack {
            LvUpBackground(themeMode: repo.settings.themeMode) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack(spacing: 10) {
                            TactileButton(style: .violet, height: 42, action: {
                                dismiss()
                                onOpenEditCurriculum()
                            }) {
                                Label("AI 커리큘럼 대화 수정", systemImage: "sparkles")
                                    .font(.system(size: 13.5, weight: .heavy))
                            }

                            if allDone {
                                TactileButton(style: .emerald, height: 42, action: {
                                    dismiss()
                                    onOpenExpandCurriculum()
                                }) {
                                    Label("다음 단계 확장", systemImage: "arrow.up.forward.circle.fill")
                                        .font(.system(size: 13.5, weight: .heavy))
                                }
                            }
                        }

                        ForEach(items) { item in
                            let u = item.unit
                            let isLocked = (u.status == UnitStatus.locked)
                            let isCompleted = (u.status == UnitStatus.completed)
                            let borderColor: Color = isCompleted ? g.emerald : (!isLocked ? g.sky : g.cardBorder)

                            GamifiedCard(borderColor: borderColor) {
                                VStack(alignment: .leading, spacing: 10) {
                                    HStack {
                                        GamePillBadge(
                                            text: "\(u.orderIndex)단원",
                                            containerColor: isCompleted ? g.emeraldSoft : (!isLocked ? g.skySoft : g.trackBg),
                                            contentColor: isCompleted ? g.emerald : (!isLocked ? g.sky : g.textSecondary)
                                        )
                                        GamePillBadge(
                                            text: isCompleted ? "완료 ✓" : (!isLocked ? "진행 중" : "잠김 🔒"),
                                            containerColor: isCompleted ? g.emeraldSoft : (!isLocked ? g.goldSoft : g.trackBg),
                                            contentColor: isCompleted ? g.emerald : (!isLocked ? g.gold : g.textSecondary)
                                        )
                                        if item.weakCards > 0 {
                                            GamePillBadge(
                                                text: "약점 \(item.weakCards)",
                                                containerColor: g.coralSoft,
                                                contentColor: g.coral
                                            )
                                        }
                                        Spacer()
                                        if item.totalCards > 0 {
                                            Text("\(item.practicedCards)/\(item.totalCards)")
                                                .font(.system(size: 12.5, weight: .heavy))
                                                .foregroundStyle(g.textSecondary)
                                        }
                                    }

                                    Text(u.title)
                                        .font(.system(size: 17, weight: .heavy))
                                        .foregroundStyle(isLocked ? g.textSecondary : g.textPrimary)

                                    if !u.description.isEmpty {
                                        Text(u.description)
                                            .font(.system(size: 13.5))
                                            .foregroundStyle(g.textSecondary)
                                    }

                                    if !isLocked && item.totalCards > 0 {
                                        ChunkyProgressBar(
                                            progress: isCompleted ? 1.0 : item.readiness,
                                            fillColor: isCompleted ? g.emerald : g.sky,
                                            height: 9
                                        )
                                    }

                                    if !isLocked {
                                        HStack(spacing: 8) {
                                            TactileButton(style: .neutral, height: 38, action: {
                                                dismiss()
                                                onSelectUnitTheory(u)
                                            }) {
                                                Text("📖 이론")
                                                    .font(.system(size: 13, weight: .heavy))
                                            }

                                            TactileButton(style: isCompleted ? .violet : .emerald, height: 38, action: {
                                                dismiss()
                                                onSelectUnitStudy(u)
                                            }) {
                                                Text(isCompleted ? "복습하기" : "학습하기")
                                                    .font(.system(size: 13, weight: .heavy))
                                            }

                                            if !isCompleted {
                                                TactileButton(style: .sky, height: 38, action: {
                                                    dismiss()
                                                    onSelectUnitExam(u)
                                                }) {
                                                    Text("시험")
                                                        .font(.system(size: 13, weight: .heavy))
                                                }
                                            }
                                        }
                                    }
                                }
                                .padding(15)
                            }
                        }
                    }
                    .padding(16)
                }
            }
            .navigationTitle("\(subject?.name ?? "커리큘럼") (\(items.count)단원)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("닫기") { dismiss() }
                        .fontWeight(.bold)
                }
            }
        }
    }
}

// MARK: - 3. Exam Wrong Answers Sheet

public struct ExamWrongAnswersSheet: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let title: String
    public let subject: SubjectEntity?
    public let wrongItems: [ExamWrongItemDto]

    public var body: some View {
        let ttsEnabled = (subject?.ttsEnabled == true)
        let locale = subject?.ttsLocale ?? "en-US"
        let rate = repo.settings.ttsSpeechRate

        NavigationStack {
            LvUpBackground(themeMode: repo.settings.themeMode) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        ForEach(wrongItems, id: \.questionNumber) { item in
                            GamifiedCard(borderColor: g.coral.opacity(0.6)) {
                                VStack(alignment: .leading, spacing: 10) {
                                    HStack {
                                        GamePillBadge(
                                            text: "문항 \(item.questionNumber)",
                                            containerColor: g.coralSoft,
                                            contentColor: g.coral
                                        )
                                        Spacer()
                                        if ttsEnabled {
                                            let key = "wrong_full_\(item.questionNumber)"
                                            Button {
                                                repo.ttsManager.speak(
                                                    text: item.prompt,
                                                    localeTag: locale,
                                                    speechRate: rate,
                                                    speakKey: key
                                                )
                                            } label: {
                                                Image(systemName: "speaker.wave.2.fill")
                                                    .font(.system(size: 13, weight: .bold))
                                                    .foregroundStyle(g.sky)
                                                    .padding(7)
                                                    .background(g.skySoft, in: RoundedRectangle(cornerRadius: 8))
                                            }
                                            .buttonStyle(.plain)
                                        }
                                    }

                                    TappableTtsText(
                                        text: item.prompt,
                                        keyPrefix: "wrong_q_\(item.questionNumber)",
                                        ttsEnabled: ttsEnabled,
                                        activeSpeakKey: repo.ttsManager.activeSpeakKey,
                                        onSpeakWord: { w, k in
                                            repo.ttsManager.speak(text: w, localeTag: locale, speechRate: rate, speakKey: k)
                                        },
                                        fontSize: 16,
                                        isBold: true
                                    )

                                    VStack(alignment: .leading, spacing: 6) {
                                        HStack(alignment: .top, spacing: 6) {
                                            Text("내 답안:")
                                                .font(.system(size: 13, weight: .bold))
                                                .foregroundStyle(g.coral)
                                            Text(item.userAnswer.isEmpty ? "(미입력)" : item.userAnswer)
                                                .font(.system(size: 13.5, weight: .bold))
                                                .foregroundStyle(g.coral)
                                        }
                                        HStack(alignment: .top, spacing: 6) {
                                            Text("정답:")
                                                .font(.system(size: 13, weight: .bold))
                                                .foregroundStyle(g.emerald)
                                            TappableTtsText(
                                                text: item.correctAnswer,
                                                keyPrefix: "wrong_ans_\(item.questionNumber)",
                                                ttsEnabled: ttsEnabled,
                                                activeSpeakKey: repo.ttsManager.activeSpeakKey,
                                                onSpeakWord: { w, k in
                                                    repo.ttsManager.speak(text: w, localeTag: locale, speechRate: rate, speakKey: k)
                                                },
                                                fontSize: 13.5,
                                                isBold: true,
                                                textColor: g.emerald
                                            )
                                        }
                                    }
                                    .padding(10)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 10))

                                    if !item.explanation.isEmpty {
                                        Text("💡 \(item.explanation)")
                                            .font(.system(size: 13.5, weight: .medium))
                                            .foregroundStyle(g.textSecondary)
                                    }
                                }
                                .padding(15)
                            }
                        }
                    }
                    .padding(16)
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("닫기") {
                        repo.ttsManager.stop()
                        dismiss()
                    }
                    .fontWeight(.bold)
                }
            }
        }
    }
}

// MARK: - 4. Curriculum Next-Stage Expansion Sheet

public struct CurriculumExpansionSheet: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    public let subjectId: Int64
    public var onStartNewStageStudy: (() -> Void)?

    public var body: some View {
        let state = repo.expansionState(for: subjectId)

        NavigationStack {
            LvUpBackground(themeMode: repo.settings.themeMode) {
                ScrollView {
                    VStack(spacing: 16) {
                        switch state {
                        case .idle:
                            GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
                                VStack(alignment: .leading, spacing: 12) {
                                    GamePillBadge(
                                        text: "다음 단계 커리큘럼 확장",
                                        containerColor: g.emeraldSoft,
                                        contentColor: g.emerald,
                                        systemImage: "sparkles"
                                    )
                                    Text("모든 단원을 마스터하셨군요! 🎉")
                                        .font(.system(size: 20, weight: .black))
                                    Text("AI가 지금까지 완료한 단원과 취약 개념을 분석해 중복 없는 상위 레벨의 심화 커리큘럼(5~6개 단원)을 이어서 설계합니다.")
                                        .font(.system(size: 14.5))
                                        .foregroundStyle(g.textSecondary)

                                    TactileButton(style: .emerald, action: {
                                        repo.startCurriculumExpansion(subjectId: subjectId)
                                    }) {
                                        Text("🚀 다음 단계 커리큘럼 생성하기")
                                    }
                                    .padding(.top, 4)
                                }
                                .padding(18)
                            }

                        case .loading:
                            VStack(spacing: 14) {
                                ProgressView()
                                    .tint(g.emerald)
                                Text("AI가 다음 상위 단계 커리큘럼과 첫 단원 카드를 생성하고 있어요...")
                                    .font(.system(size: 14.5, weight: .bold))
                                    .multilineTextAlignment(.center)
                                    .foregroundStyle(g.textSecondary)
                            }
                            .padding(.vertical, 52)

                        case .success(let result):
                            GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
                                VStack(alignment: .leading, spacing: 12) {
                                    GamePillBadge(
                                        text: "\(result.previousLevel) → \(result.nextLevel) 레벨업!",
                                        containerColor: g.goldSoft,
                                        contentColor: g.gold,
                                        systemImage: "trophy.fill"
                                    )
                                    Text(result.summaryMessage)
                                        .font(.system(size: 16, weight: .heavy))

                                    ForEach(result.addedUnits) { u in
                                        VStack(alignment: .leading, spacing: 3) {
                                            Text("\(u.orderIndex)단원 · \(u.title)")
                                                .font(.system(size: 14, weight: .heavy))
                                                .foregroundStyle(g.sky)
                                            if !u.description.isEmpty {
                                                Text(u.description)
                                                    .font(.system(size: 12.5))
                                                    .foregroundStyle(g.textSecondary)
                                            }
                                        }
                                        .padding(10)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 10))
                                    }

                                    TactileButton(style: .emerald, action: {
                                        repo.soundManager.playUnitComplete()
                                        repo.clearCurriculumExpansionState(subjectId: subjectId)
                                        dismiss()
                                        onStartNewStageStudy?()
                                    }) {
                                        Text("새 단계 첫 단원 학습 시작하기 ⚡")
                                    }
                                }
                                .padding(18)
                            }

                        case .error(let msg):
                            GamifiedCard(borderColor: g.coral, lipColor: g.coralLip) {
                                VStack(alignment: .leading, spacing: 12) {
                                    Text("생성 실패: \(msg)")
                                        .font(.system(size: 14, weight: .bold))
                                        .foregroundStyle(g.coral)
                                    TactileButton(style: .sky, action: {
                                        repo.clearCurriculumExpansionState(subjectId: subjectId)
                                        repo.startCurriculumExpansion(subjectId: subjectId)
                                    }) {
                                        Text("다시 시도하기")
                                    }
                                }
                                .padding(18)
                            }
                        }
                    }
                    .padding(16)
                }
            }
            .navigationTitle("커리큘럼 확장")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("닫기") {
                        repo.clearCurriculumExpansionState(subjectId: subjectId)
                        dismiss()
                    }
                    .fontWeight(.bold)
                }
            }
        }
    }
}

// MARK: - 5. Update Available Sheet & Quick API Key Sheet

public struct UpdateAvailableSheet: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public let info: ReleaseUpdateInfo
    public let onDismiss: () -> Void

    public var body: some View {
        NavigationStack {
            LvUpBackground(themeMode: repo.settings.themeMode) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        GamifiedCard(borderColor: g.sky, lipColor: g.skyLip) {
                            VStack(alignment: .leading, spacing: 10) {
                                GamePillBadge(
                                    text: "새 버전 출시 · \(info.tagName)",
                                    containerColor: g.skySoft,
                                    contentColor: g.sky,
                                    systemImage: "arrow.down.circle.fill"
                                )
                                Text(info.title)
                                    .font(.system(size: 20, weight: .black))

                                let sizeStr = AppUpdateManager.formatMegabytes(info.ipaSizeBytes)
                                Text("현재 버전: v\(repo.updateManager.currentVersionName) → 최신: v\(info.latestVersion)\(sizeStr.isEmpty ? "" : " (\(sizeStr))")")
                                    .font(.system(size: 13.5, weight: .bold))
                                    .foregroundStyle(g.emerald)

                                if !info.releaseNotes.isEmpty {
                                    Divider()
                                    Text(info.releaseNotes)
                                        .font(.system(size: 13.5))
                                        .foregroundStyle(g.textSecondary)
                                }

                                if !info.ipaDownloadUrl.isEmpty && repo.updateManager.canOpenSideStore {
                                    TactileButton(style: .violet, action: {
                                        repo.updateManager.openInSideStore(info)
                                        onDismiss()
                                    }) {
                                        Text("⚡ SideStore로 바로 업데이트")
                                    }
                                    .padding(.top, 4)
                                } else if !info.ipaDownloadUrl.isEmpty && repo.updateManager.canOpenAltStore {
                                    TactileButton(style: .violet, action: {
                                        repo.updateManager.openInAltStore(info)
                                        onDismiss()
                                    }) {
                                        Text("⚡ AltStore로 바로 업데이트")
                                    }
                                    .padding(.top, 4)
                                }

                                TactileButton(style: .emerald, action: {
                                    repo.updateManager.openDownloadInBrowser(info)
                                    onDismiss()
                                }) {
                                    Text(info.ipaDownloadUrl.isEmpty ? "Safari에서 GitHub 릴리즈 열기" : "Safari에서 무료 사이드로딩 IPA 다운로드")
                                }
                                .padding(.top, 6)

                                TactileButton(style: .neutral, height: 44, action: onDismiss) {
                                    Text("나중에 하기")
                                }
                            }
                            .padding(18)
                        }
                    }
                    .padding(16)
                }
            }
            .navigationTitle("업데이트 안내")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

public struct QuickApiKeySheet: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g
    @Environment(\.dismiss) private var dismiss

    @State private var draftKey: String = ""
    @State private var statusMessage: String?
    @State private var isError: Bool = false
    @State private var isTesting: Bool = false

    public init() {}

    public var body: some View {
        NavigationStack {
            LvUpBackground(themeMode: repo.settings.themeMode) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        GamifiedCard(borderColor: g.sky, lipColor: g.skyLip) {
                            VStack(alignment: .leading, spacing: 12) {
                                GamePillBadge(
                                    text: "iOS Keychain 암호화 보관",
                                    containerColor: g.skySoft,
                                    contentColor: g.sky,
                                    systemImage: "key.fill"
                                )
                                Text("Gemini API 키 입력")
                                    .font(.system(size: 19, weight: .black))
                                Text("Google AI Studio(aistudio.google.com)에서 무료로 발급받은 API 키를 입력하면 iOS 보안 키체인에 안전하게 저장됩니다.")
                                    .font(.system(size: 13.5))
                                    .foregroundStyle(g.textSecondary)

                                SecureField("AIza... 형식의 Gemini API 키", text: $draftKey)
                                    .textInputAutocapitalization(.never)
                                    .autocorrectionDisabled()
                                    .padding(12)
                                    .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 12)
                                            .strokeBorder(g.cardBorder, lineWidth: 1)
                                    )

                                if let statusMessage {
                                    Text(statusMessage)
                                        .font(.system(size: 13, weight: .bold))
                                        .foregroundStyle(isError ? g.coral : g.emerald)
                                }

                                TactileButton(
                                    style: .emerald,
                                    enabled: !draftKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isTesting,
                                    action: saveAndTest
                                ) {
                                    if isTesting {
                                        ProgressView().tint(.white)
                                        Text("연결 확인 중...")
                                    } else {
                                        Text("저장 및 연결 확인")
                                    }
                                }
                            }
                            .padding(18)
                        }
                    }
                    .padding(16)
                }
            }
            .navigationTitle("Gemini API 설정")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("닫기") { dismiss() }
                        .fontWeight(.bold)
                }
            }
            .onAppear {
                draftKey = repo.apiKey
            }
        }
    }

    private func saveAndTest() {
        let trimmed = draftKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        isTesting = true
        statusMessage = nil
        Task {
            do {
                try repo.saveApiKey(trimmed)
                _ = try await repo.geminiClient.testConnection(overrideApiKey: trimmed)
                isError = false
                statusMessage = "연결 성공! 이제 AI 기능을 바로 사용할 수 있어요."
                isTesting = false
                try? await Task.sleep(nanoseconds: 600_000_000)
                dismiss()
            } catch {
                isError = true
                statusMessage = error.localizedDescription
                isTesting = false
            }
        }
    }
}
