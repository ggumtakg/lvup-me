import SwiftUI
import UniformTypeIdentifiers

public struct BackupJsonDocument: FileDocument {
    public static var readableContentTypes: [UTType] { [.json] }
    public var jsonText: String

    public init(jsonText: String) {
        self.jsonText = jsonText
    }

    public init(configuration: ReadConfiguration) throws {
        if let data = configuration.file.regularFileContents {
            self.jsonText = String(decoding: data, as: UTF8.self)
        } else {
            self.jsonText = ""
        }
    }

    public func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(jsonText.utf8))
    }
}

public enum SettingsCategory: String, CaseIterable, Identifiable, Hashable {
    case aiModel
    case learningSchedule
    case prefetch
    case widgetAndLock
    case dailyReminder
    case ttsAndSound
    case theme
    case backupRestore
    case versionAndGuide

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .aiModel: return "Gemini AI & 모델"
        case .learningSchedule: return "학습 비율 & 목표"
        case .prefetch: return "다음 단원 미리생성"
        case .widgetAndLock: return "홈·잠금화면 위젯 & 카드 알림"
        case .dailyReminder: return "일일 학습 리마인더"
        case .ttsAndSound: return "음성(TTS) & 효과음"
        case .theme: return "화면 테마"
        case .backupRestore: return "데이터 백업 & 복원 (Android 호환)"
        case .versionAndGuide: return "버전 정보 & 무료 사이드로딩 가이드"
        }
    }

    public var subtitle: String {
        switch self {
        case .aiModel: return "API 키(Keychain 보안 저장), 연결 테스트, 모델 선택"
        case .learningSchedule: return "일일 목표, 5:1 복습 주기, 70:30 객관식·주관식 비율"
        case .prefetch: return "단원당 카드 수 및 최대 1~5단원 선행 생성 슬라이더"
        case .widgetAndLock: return "iOS 홈/잠금화면 위젯 대표 과목, 카드 알림 간격·DND"
        case .dailyReminder: return "매일 정해진 시간 학습 리마인더 알림"
        case .ttsAndSound: return "단어 탭 발음 속도, 과목별 언어, 축하 효과음 미리듣기"
        case .theme: return "시스템 기본, Aurora Peaks(다크), Sunny Peaks(라이트)"
        case .backupRestore: return "Android ↔ iOS 100% 호환 JSON 내보내기·불러오기"
        case .versionAndGuide: return "최신 릴리즈 확인, Sideloadly/SideStore 갱신 안내"
        }
    }

    public var iconName: String {
        switch self {
        case .aiModel: return "key.fill"
        case .learningSchedule: return "slider.horizontal.3"
        case .prefetch: return "bolt.badge.clock.fill"
        case .widgetAndLock: return "platter.filled.top.iphone"
        case .dailyReminder: return "alarm.fill"
        case .ttsAndSound: return "speaker.wave.3.fill"
        case .theme: return "paintbrush.fill"
        case .backupRestore: return "externaldrive.fill.badge.icloud"
        case .versionAndGuide: return "arrow.triangle.2.circlepath.circle.fill"
        }
    }
}

public struct SettingsView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public init() {}

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("설정")
                    .font(.system(size: 26, weight: .black, design: .rounded))

                ForEach(SettingsCategory.allCases) { cat in
                    NavigationLink(value: cat) {
                        GamifiedCard {
                            HStack(spacing: 13) {
                                Image(systemName: cat.iconName)
                                    .font(.system(size: 18, weight: .bold))
                                    .foregroundStyle(accentColor(for: cat))
                                    .frame(width: 40, height: 40)
                                    .background(softColor(for: cat), in: RoundedRectangle(cornerRadius: 12))

                                VStack(alignment: .leading, spacing: 3) {
                                    Text(cat.title)
                                        .font(.system(size: 15.5, weight: .heavy))
                                        .foregroundStyle(g.textPrimary)
                                    Text(cat.subtitle)
                                        .font(.system(size: 12.5))
                                        .foregroundStyle(g.textSecondary)
                                        .lineLimit(1)
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 13, weight: .bold))
                                    .foregroundStyle(g.textSecondary)
                            }
                            .padding(14)
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(16)
        }
        .navigationDestination(for: SettingsCategory.self) { cat in
            SettingsCategoryDetailView(category: cat)
        }
    }

    private func accentColor(for cat: SettingsCategory) -> Color {
        switch cat {
        case .aiModel, .widgetAndLock, .backupRestore: return g.sky
        case .learningSchedule, .prefetch, .versionAndGuide: return g.emerald
        case .dailyReminder, .ttsAndSound: return g.gold
        case .theme: return g.violet
        }
    }

    private func softColor(for cat: SettingsCategory) -> Color {
        switch cat {
        case .aiModel, .widgetAndLock, .backupRestore: return g.skySoft
        case .learningSchedule, .prefetch, .versionAndGuide: return g.emeraldSoft
        case .dailyReminder, .ttsAndSound: return g.goldSoft
        case .theme: return g.violetSoft
        }
    }
}

public struct SettingsCategoryDetailView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public let category: SettingsCategory

    // AI key & model state
    @State private var apiKeyDraft: String = ""
    @State private var modelDraft: String = ""
    @State private var availableModels: [GeminiModelInfo] = []
    @State private var aiStatusMsg: String?
    @State private var aiStatusIsError = false
    @State private var isAiBusy = false

    // Prefetch state
    @State private var isRunningPrefetch = false
    @State private var prefetchStatusMsg: String?

    // Notification permission state
    @State private var notifStatusMsg: String?

    // Backup & Restore state
    @State private var exportDocument: BackupJsonDocument?
    @State private var isShowingExporter = false
    @State private var isShowingImporter = false
    @State private var pendingImportRawJson: String?
    @State private var backupStatusMsg: String?
    @State private var backupIsError = false

    public var body: some View {
        LvUpBackground(themeMode: repo.settings.themeMode) {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    switch category {
                    case .aiModel:
                        aiModelSection
                    case .learningSchedule:
                        learningScheduleSection
                    case .prefetch:
                        prefetchSection
                    case .widgetAndLock:
                        widgetAndLockSection
                    case .dailyReminder:
                        dailyReminderSection
                    case .ttsAndSound:
                        ttsAndSoundSection
                    case .theme:
                        themeSection
                    case .backupRestore:
                        backupRestoreSection
                    case .versionAndGuide:
                        versionAndGuideSection
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle(category.title)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            apiKeyDraft = repo.apiKey
            modelDraft = repo.settings.geminiModel
        }
        .fileExporter(
            isPresented: $isShowingExporter,
            document: exportDocument,
            contentType: .json,
            defaultFilename: "lvupme_backup.json"
        ) { result in
            switch result {
            case .success:
                backupIsError = false
                backupStatusMsg = "백업 파일(lvupme_backup.json) 내보내기가 완료되었습니다."
            case .failure(let err):
                backupIsError = true
                backupStatusMsg = "내보내기 실패: \(err.localizedDescription)"
            }
        }
        .fileImporter(
            isPresented: $isShowingImporter,
            allowedContentTypes: [.json],
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                guard let url = urls.first else { return }
                let accessed = url.startAccessingSecurityScopedResource()
                defer {
                    if accessed { url.stopAccessingSecurityScopedResource() }
                }
                do {
                    let data = try Data(contentsOf: url)
                    pendingImportRawJson = String(decoding: data, as: UTF8.self)
                } catch {
                    backupIsError = true
                    backupStatusMsg = "파일을 읽지 못했습니다: \(error.localizedDescription)"
                }
            case .failure(let err):
                backupIsError = true
                backupStatusMsg = "파일 선택 실패: \(err.localizedDescription)"
            }
        }
        .alert(
            "백업 데이터 복원",
            isPresented: Binding(
                get: { pendingImportRawJson != nil },
                set: { if !$0 { pendingImportRawJson = nil } }
            )
        ) {
            Button("복원 실행", role: .destructive) {
                guard let raw = pendingImportRawJson else { return }
                pendingImportRawJson = nil
                Task {
                    do {
                        try await repo.importBackupJson(raw)
                        backupIsError = false
                        backupStatusMsg = "백업 복원이 완료되었습니다! (학습 과목 \(repo.subjects.count)개)"
                    } catch {
                        backupIsError = true
                        backupStatusMsg = error.localizedDescription
                    }
                }
            }
            Button("취소", role: .cancel) {
                pendingImportRawJson = nil
            }
        } message: {
            Text("현재 기기의 학습 데이터가 선택한 백업 파일 데이터로 교체됩니다. (iOS Keychain에 저장된 API 키는 안전하게 유지됩니다.)")
        }
    }

    // MARK: - Sections

    private var aiModelSection: some View {
        GamifiedCard {
            VStack(alignment: .leading, spacing: 12) {
                GamePillBadge(text: "iOS Keychain 암호화 저장", containerColor: g.skySoft, contentColor: g.sky, systemImage: "lock.shield.fill")

                Text("Gemini API 키")
                    .font(.system(size: 15, weight: .heavy))
                SecureField("AIza... 형식의 API 키 입력", text: $apiKeyDraft)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(12)
                    .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))

                Text("Gemini 모델 ID")
                    .font(.system(size: 15, weight: .heavy))
                TextField("gemini-2.5-flash", text: $modelDraft)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(12)
                    .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))

                if !availableModels.isEmpty {
                    Picker("사용 가능한 모델 선택", selection: $modelDraft) {
                        ForEach(availableModels) { m in
                            Text("\(m.displayName) (\(m.id))").tag(m.id)
                        }
                    }
                    .pickerStyle(.menu)
                }

                if let aiStatusMsg {
                    Text(aiStatusMsg)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(aiStatusIsError ? g.coral : g.emerald)
                }

                HStack(spacing: 10) {
                    TactileButton(style: .sky, height: 44, enabled: !isAiBusy, action: fetchModels) {
                        Text("모델 목록 조회")
                            .font(.system(size: 13.5, weight: .heavy))
                    }
                    TactileButton(style: .emerald, height: 44, enabled: !isAiBusy, action: saveAndTestAi) {
                        Text(isAiBusy ? "확인 중..." : "저장 & 연결 테스트")
                            .font(.system(size: 13.5, weight: .heavy))
                    }
                }
            }
            .padding(16)
        }
    }

    private var learningScheduleSection: some View {
        let s = repo.settings
        return GamifiedCard {
            VStack(alignment: .leading, spacing: 16) {
                sliderRow(
                    title: "일일 학습 목표",
                    valueText: "\(s.dailyGoalQuestions)문제",
                    value: Double(s.dailyGoalQuestions),
                    range: 5...100,
                    step: 5
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.dailyGoalQuestions = Int(v); return c } }
                }

                sliderRow(
                    title: "현재 진도 : 과거 복습 비율",
                    valueText: "\(s.newToReviewRatio) : 1",
                    value: Double(s.newToReviewRatio),
                    range: 1...10,
                    step: 1
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.newToReviewRatio = Int(v); return c } }
                }

                sliderRow(
                    title: "객관식 : 단답형 주관식 비율",
                    valueText: "\(s.mcPercent) : \(100 - s.mcPercent)",
                    value: Double(s.mcPercent),
                    range: 30...100,
                    step: 10
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.mcPercent = Int(v); return c } }
                }

                sliderRow(
                    title: "취약 개념 등록 오답 횟수",
                    valueText: "\(s.weakWrongThreshold)회",
                    value: Double(s.weakWrongThreshold),
                    range: 1...6,
                    step: 1
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.weakWrongThreshold = Int(v); return c } }
                }

                sliderRow(
                    title: "단원 체크포인트 합격 기준",
                    valueText: "\(s.checkpointPassPercent)%",
                    value: Double(s.checkpointPassPercent),
                    range: 50...100,
                    step: 5
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.checkpointPassPercent = Int(v); return c } }
                }
            }
            .padding(16)
        }
    }

    private var prefetchSection: some View {
        let s = repo.settings
        return GamifiedCard {
            VStack(alignment: .leading, spacing: 16) {
                Toggle("백그라운드 미리생성 활성화", isOn: Binding(
                    get: { s.prefetchEnabled },
                    set: { val in Task { await repo.updateSettings { var c = $0; c.prefetchEnabled = val; return c } } }
                ))
                .font(.system(size: 15, weight: .heavy))
                .tint(g.emerald)

                sliderRow(
                    title: "단원당 생성 카드 수",
                    valueText: "\(s.prefetchBatchSize)장 (문제 \(s.prefetchBatchSize * 2)개)",
                    value: Double(s.prefetchBatchSize),
                    range: 4...16,
                    step: 2
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.prefetchBatchSize = Int(v); return c } }
                }

                sliderRow(
                    title: "다음 단원 미리생성 양 (최대 5단원)",
                    valueText: "앞으로 \(s.prefetchAheadUnitCount)단원",
                    value: Double(s.prefetchAheadUnitCount),
                    range: 1...5,
                    step: 1
                ) { v in
                    Task { await repo.updateSettings { var c = $0; c.prefetchAheadUnitCount = Int(v); return c } }
                }

                Text("현재 진행 단원 + 최대 \(s.prefetchAheadUnitCount)개 잠긴 다음 단원까지 미리 생성합니다. 과목의 최대 단원 수를 절대 초과해 생성하지 않습니다.")
                    .font(.system(size: 12.5))
                    .foregroundStyle(g.textSecondary)

                if let prefetchStatusMsg {
                    Text(prefetchStatusMsg)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(g.sky)
                }

                TactileButton(
                    style: .emerald,
                    enabled: !isRunningPrefetch,
                    action: runManualPrefetch
                ) {
                    if isRunningPrefetch {
                        ProgressView().tint(.white)
                        Text("선택 범위 단원 카드 미리생성 중...")
                    } else {
                        Text("⚡ 지금 다음 \(s.prefetchAheadUnitCount)단원 미리생성 실행")
                    }
                }
            }
            .padding(16)
        }
    }

    private var widgetAndLockSection: some View {
        let s = repo.settings
        return VStack(spacing: 14) {
            GamifiedCard(borderColor: g.sky) {
                VStack(alignment: .leading, spacing: 10) {
                    GamePillBadge(
                        text: "iOS 홈 화면 & 잠금화면 위젯 지원",
                        containerColor: g.skySoft,
                        contentColor: g.sky,
                        systemImage: "apps.iphone"
                    )
                    Text("iPhone 잠금화면 또는 홈 화면을 길게 눌러 '위젯 추가 → LvUp Me'를 선택하면 시계 아래 잠금화면과 홈 화면에서 핵심 개념 카드를 확인하고 '다음 ↻' 버튼으로 바로 넘길 수 있습니다.")
                        .font(.system(size: 13))
                        .foregroundStyle(g.textSecondary)

                    if !repo.subjects.isEmpty {
                        Text("대표 위젯 과목")
                            .font(.system(size: 14.5, weight: .heavy))
                            .padding(.top, 4)

                        ForEach(repo.subjects) { subj in
                            Button {
                                Task { await repo.setMainWidgetSubject(subj.id) }
                            } label: {
                                HStack {
                                    Image(systemName: subj.isMainForWidget ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(subj.isMainForWidget ? g.emerald : g.textSecondary)
                                    Text("\(subj.name) (\(subj.subTopic))")
                                        .font(.system(size: 14, weight: .bold))
                                        .foregroundStyle(g.textPrimary)
                                    Spacer()
                                }
                                .padding(10)
                                .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 10))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(16)
            }

            GamifiedCard {
                VStack(alignment: .leading, spacing: 14) {
                    Toggle("잠금화면·알림센터 학습 카드 알림", isOn: Binding(
                        get: { s.lockScreenNotifEnabled },
                        set: { val in
                            Task {
                                if val { _ = await NotificationScheduler.requestAuthorizationIfNeeded() }
                                await repo.updateSettings { var c = $0; c.lockScreenNotifEnabled = val; return c }
                            }
                        }
                    ))
                    .font(.system(size: 15, weight: .heavy))
                    .tint(g.emerald)

                    sliderRow(
                        title: "학습 카드 알림 주기",
                        valueText: "\(s.lockScreenIntervalMinutes)분마다",
                        value: Double(s.lockScreenIntervalMinutes),
                        range: 15...240,
                        step: 15
                    ) { v in
                        Task { await repo.updateSettings { var c = $0; c.lockScreenIntervalMinutes = Int(v); return c } }
                    }

                    HStack {
                        Stepper("방해금지 시작: \(s.dndStartHour)시", value: Binding(
                            get: { s.dndStartHour },
                            set: { val in Task { await repo.updateSettings { var c = $0; c.dndStartHour = val; return c } } }
                        ), in: 0...23)
                        .font(.system(size: 13.5, weight: .bold))
                    }

                    HStack {
                        Stepper("방해금지 종료: \(s.dndEndHour)시", value: Binding(
                            get: { s.dndEndHour },
                            set: { val in Task { await repo.updateSettings { var c = $0; c.dndEndHour = val; return c } } }
                        ), in: 0...23)
                        .font(.system(size: 13.5, weight: .bold))
                    }

                    if let notifStatusMsg {
                        Text(notifStatusMsg)
                            .font(.system(size: 12.5, weight: .bold))
                            .foregroundStyle(g.emerald)
                    }

                    TactileButton(style: .sky, height: 42, action: {
                        Task {
                            let granted = await NotificationScheduler.requestAuthorizationIfNeeded()
                            await repo.syncWidgetAndNotifications()
                            notifStatusMsg = granted
                                ? "알림 권한 확인 및 위젯·카드 스케줄 동기화가 완료되었습니다."
                                : "iOS 설정 앱 > 알림 > LvUp Me에서 알림을 허용해 주세요."
                        }
                    }) {
                        Text("알림 권한 확인 & 위젯 즉시 새로고침")
                    }
                }
                .padding(16)
            }
        }
    }

    private var dailyReminderSection: some View {
        let s = repo.settings
        return GamifiedCard {
            VStack(alignment: .leading, spacing: 14) {
                Toggle("매일 학습 리마인더 받기", isOn: Binding(
                    get: { s.reminderEnabled },
                    set: { val in
                        Task {
                            if val { _ = await NotificationScheduler.requestAuthorizationIfNeeded() }
                            await repo.updateSettings { var c = $0; c.reminderEnabled = val; return c }
                        }
                    }
                ))
                .font(.system(size: 15, weight: .heavy))
                .tint(g.emerald)

                Stepper("알림 시각(시): \(String(format: "%02d", s.reminderHour))시", value: Binding(
                    get: { s.reminderHour },
                    set: { val in Task { await repo.updateSettings { var c = $0; c.reminderHour = val; return c } } }
                ), in: 0...23)
                .font(.system(size: 14, weight: .bold))

                Stepper("알림 시각(분): \(String(format: "%02d", s.reminderMinute))분", value: Binding(
                    get: { s.reminderMinute },
                    set: { val in Task { await repo.updateSettings { var c = $0; c.reminderMinute = val; return c } } }
                ), in: 0...55, step: 5)
                .font(.system(size: 14, weight: .bold))
            }
            .padding(16)
        }
    }

    private var ttsAndSoundSection: some View {
        let s = repo.settings
        let locales = ["en-US", "ja-JP", "zh-CN", "es-ES", "fr-FR", "de-DE", "ko-KR"]
        return VStack(spacing: 14) {
            GamifiedCard {
                VStack(alignment: .leading, spacing: 14) {
                    Toggle("문제 진입 시 대표 발음 자동 재생", isOn: Binding(
                        get: { s.ttsAutoPlayDefault },
                        set: { val in Task { await repo.updateSettings { var c = $0; c.ttsAutoPlayDefault = val; return c } } }
                    ))
                    .font(.system(size: 15, weight: .heavy))
                    .tint(g.sky)

                    sliderRow(
                        title: "TTS 발음 속도",
                        valueText: String(format: "%.2fx", s.ttsSpeechRate),
                        value: Double(s.ttsSpeechRate),
                        range: 0.5...1.75,
                        step: 0.05
                    ) { v in
                        Task { await repo.updateSettings { var c = $0; c.ttsSpeechRate = Float(v); return c } }
                    }

                    TactileButton(style: .sky, height: 42, action: {
                        repo.ttsManager.speak(
                            text: "Welcome to LvUp Me! Tap any word to hear its pronunciation.",
                            localeTag: "en-US",
                            speechRate: s.ttsSpeechRate,
                            speakKey: "settings_tts_preview"
                        )
                    }) {
                        Text("🔊 영어 발음 속도 미리듣기")
                    }

                    if !repo.subjects.isEmpty {
                        Divider()
                        Text("과목별 단어 탭 TTS 사용 및 언어")
                            .font(.system(size: 14.5, weight: .heavy))

                        ForEach(repo.subjects) { subj in
                            VStack(alignment: .leading, spacing: 8) {
                                Toggle(subj.name, isOn: Binding(
                                    get: { subj.ttsEnabled },
                                    set: { val in
                                        Task { await repo.updateSubjectTts(subjectId: subj.id, enabled: val, locale: subj.ttsLocale) }
                                    }
                                ))
                                .font(.system(size: 14, weight: .bold))
                                .tint(g.sky)

                                if subj.ttsEnabled {
                                    Picker("발음 언어", selection: Binding(
                                        get: { subj.ttsLocale },
                                        set: { loc in
                                            Task { await repo.updateSubjectTts(subjectId: subj.id, enabled: true, locale: loc) }
                                        }
                                    )) {
                                        ForEach(locales, id: \.self) { loc in
                                            Text(loc).tag(loc)
                                        }
                                    }
                                    .pickerStyle(.segmented)
                                }
                            }
                            .padding(10)
                            .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 10))
                        }
                    }
                }
                .padding(16)
            }

            GamifiedCard {
                VStack(alignment: .leading, spacing: 12) {
                    Toggle("게임형 성취 효과음 사용", isOn: Binding(
                        get: { s.soundEffectsEnabled },
                        set: { val in Task { await repo.updateSettings { var c = $0; c.soundEffectsEnabled = val; return c } } }
                    ))
                    .font(.system(size: 15, weight: .heavy))
                    .tint(g.emerald)

                    Text("효과음 미리듣기 (배경 음악 재생을 끊지 않으며 무음 스위치를 존중합니다)")
                        .font(.system(size: 12.5))
                        .foregroundStyle(g.textSecondary)

                    WrappingFlowLayout(horizontalSpacing: 8, verticalSpacing: 8) {
                        GamePillBadge(text: "✓ 정답", containerColor: g.emeraldSoft, contentColor: g.emerald) {
                            repo.soundManager.play(.correct, forcePreview: true)
                        }
                        GamePillBadge(text: "🔥 3콤보", containerColor: g.goldSoft, contentColor: g.gold) {
                            repo.soundManager.play(.combo, forcePreview: true)
                        }
                        GamePillBadge(text: "🎯 일일 목표", containerColor: g.skySoft, contentColor: g.sky) {
                            repo.soundManager.play(.dailyGoal, forcePreview: true)
                        }
                        GamePillBadge(text: "💪 약점 극복", containerColor: g.violetSoft, contentColor: g.violet) {
                            repo.soundManager.play(.weakCleared, forcePreview: true)
                        }
                        GamePillBadge(text: "🎉 단원 완료", containerColor: g.emeraldSoft, contentColor: g.emerald) {
                            repo.soundManager.play(.unitComplete, forcePreview: true)
                        }
                        GamePillBadge(text: "🌟 시험 만점", containerColor: g.goldSoft, contentColor: g.gold) {
                            repo.soundManager.play(.examPerfect, forcePreview: true)
                        }
                    }
                }
                .padding(16)
            }
        }
    }

    private var themeSection: some View {
        let current = repo.settings.themeMode
        let options: [(id: String, label: String, desc: String)] = [
            ("SYSTEM", "시스템 설정 따르기", "iOS 다크/라이트 모드에 맞춰 자동 전환"),
            ("DARK", "다크 모드 (Aurora Peaks)", "밤하늘 오로라 봉우리 감성의 눈이 편안한 테마"),
            ("LIGHT", "라이트 모드 (Sunny Peaks)", "맑은 산봉우리 감성의 산뜻한 주간 테마")
        ]
        return GamifiedCard {
            VStack(alignment: .leading, spacing: 10) {
                ForEach(options, id: \.id) { opt in
                    Button {
                        Task { await repo.updateSettings { var c = $0; c.themeMode = opt.id; return c } }
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: current == opt.id ? "largecircle.fill.circle" : "circle")
                                .font(.system(size: 20, weight: .bold))
                                .foregroundStyle(current == opt.id ? g.violet : g.textSecondary)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(opt.label)
                                    .font(.system(size: 15, weight: .heavy))
                                    .foregroundStyle(g.textPrimary)
                                Text(opt.desc)
                                    .font(.system(size: 12.5))
                                    .foregroundStyle(g.textSecondary)
                            }
                            Spacer()
                        }
                        .padding(12)
                        .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(16)
        }
    }

    private var backupRestoreSection: some View {
        GamifiedCard {
            VStack(alignment: .leading, spacing: 12) {
                GamePillBadge(
                    text: "Android v1.7.x ↔ iOS 양방향 100% 호환",
                    containerColor: g.skySoft,
                    contentColor: g.sky,
                    systemImage: "arrow.left.arrow.right.circle.fill"
                )
                Text("Android 앱에서 내보낸 lvupme_backup.json 파일을 그대로 iPhone에서 불러오거나, iPhone 학습 기록을 Android로 옮길 수 있습니다.\n\n🛡️ 7일 무료 사이드로딩 안전 보호: 학습 진행 시마다 iPhone '파일(Files) 앱 → 나의 iPhone → LvUp Me → lvupme_auto_backup.json'에 최신 백업이 자동 미러링되어 서명 만료 시에도 데이터가 안전합니다.")
                    .font(.system(size: 13.5))
                    .foregroundStyle(g.textSecondary)

                if let backupStatusMsg {
                    Text(backupStatusMsg)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(backupIsError ? g.coral : g.emerald)
                }

                TactileButton(style: .emerald, action: {
                    Task {
                        do {
                            let json = try await repo.exportBackupJson()
                            exportDocument = BackupJsonDocument(jsonText: json)
                            isShowingExporter = true
                        } catch {
                            backupIsError = true
                            backupStatusMsg = error.localizedDescription
                        }
                    }
                }) {
                    Label("JSON 백업 파일 내보내기", systemImage: "square.and.arrow.up")
                }

                TactileButton(style: .sky, action: {
                    isShowingImporter = true
                }) {
                    Label("JSON 백업 파일에서 복원하기", systemImage: "square.and.arrow.down")
                }
            }
            .padding(16)
        }
    }

    private var versionAndGuideSection: some View {
        VStack(spacing: 14) {
            GamifiedCard {
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        Text("현재 버전")
                            .font(.system(size: 15, weight: .heavy))
                        Spacer()
                        GamePillBadge(
                            text: "v\(repo.updateManager.currentVersionName) (Build \(repo.updateManager.currentBuildNumber))",
                            containerColor: g.emeraldSoft,
                            contentColor: g.emerald
                        )
                    }

                    Toggle("앱 실행 시 최신 버전 자동 확인", isOn: Binding(
                        get: { repo.settings.autoCheckUpdatesOnLaunch },
                        set: { val in Task { await repo.updateSettings { var c = $0; c.autoCheckUpdatesOnLaunch = val; return c } } }
                    ))
                    .font(.system(size: 14.5, weight: .bold))
                    .tint(g.emerald)

                    switch repo.updateManager.uiState {
                    case .idle:
                        EmptyView()
                    case .checking:
                        HStack(spacing: 8) {
                            ProgressView().tint(g.sky)
                            Text("GitHub 최신 릴리즈를 확인하고 있어요...")
                                .font(.system(size: 13, weight: .bold))
                        }
                    case .upToDate(let ver):
                        Text("✓ 현재 최신 버전(v\(ver))을 사용 중입니다.")
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundStyle(g.emerald)
                    case .available(let info):
                        Text("🎉 새 버전(\(info.tagName))이 출시되었습니다!")
                            .font(.system(size: 13.5, weight: .heavy))
                            .foregroundStyle(g.sky)
                        TactileButton(style: .emerald, height: 44, action: {
                            repo.updateManager.openUpdateDialogIfAvailable()
                        }) {
                            Text("업데이트 내용 보기 & 다운로드")
                        }
                    case .error(let msg, _):
                        Text(msg)
                            .font(.system(size: 13, weight: .bold))
                            .foregroundStyle(g.coral)
                    }

                    TactileButton(style: .sky, height: 44, action: {
                        repo.updateManager.checkForUpdatesManual()
                    }) {
                        Text("지금 최신 버전 확인")
                    }

                    TactileButton(style: .neutral, height: 42, action: {
                        repo.updateManager.openActionsBuildsInBrowser()
                    }) {
                        Text("GitHub Actions 자동 빌드 IPA 목록 열기")
                    }

                    TactileButton(style: .neutral, height: 42, action: {
                        repo.updateManager.openReleasePageInBrowser()
                    }) {
                        Text("GitHub 공식 릴리즈 페이지 열기")
                    }
                }
                .padding(16)
            }

            GamifiedCard(borderColor: g.violet) {
                VStack(alignment: .leading, spacing: 8) {
                    GamePillBadge(
                        text: "무료 Apple ID 사이드로딩 & 잠금화면 팁",
                        containerColor: g.violetSoft,
                        contentColor: g.violet,
                        systemImage: "sparkles"
                    )
                    Text("1. 무료 계정 7일 서명 연장: 유료 개발자 계정 없이 무료 Apple ID로 설치한 경우 7일마다 서명을 갱신합니다. 이때 기존 앱을 절대 삭제하지 말고 Sideloadly / SideStore로 덮어쓰기 재설치하면 모든 학습 데이터가 그대로 유지됩니다.\n2. 자동 백업 이중 안전망: iPhone '파일' 앱 > 나의 iPhone > LvUp Me 폴더 안에 lvupme_auto_backup.json이 자동 저장되어 언제든 복원할 수 있습니다.\n3. 잠금화면 & 단축어 루틴: 카드 알림을 켜거나 iOS 기본 '단축어' 앱 > 자동화(충전기 연결 또는 특정 앱 실행 시 'LvUp Me 열기')를 설정하면 틈새 학습 효율이 극대화됩니다.")
                        .font(.system(size: 13))
                        .foregroundStyle(g.textSecondary)
                }
                .padding(16)
            }
        }
    }

    // MARK: - Helpers

    @ViewBuilder
    private func sliderRow(
        title: String,
        valueText: String,
        value: Double,
        range: ClosedRange<Double>,
        step: Double,
        onChanged: @escaping (Double) -> Void
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(title)
                    .font(.system(size: 14.5, weight: .heavy))
                Spacer()
                Text(valueText)
                    .font(.system(size: 13.5, weight: .black))
                    .foregroundStyle(g.sky)
            }
            Slider(
                value: Binding(
                    get: { value },
                    set: { onChanged($0) }
                ),
                in: range,
                step: step
            )
            .tint(g.emerald)
        }
    }

    private func fetchModels() {
        let trimmed = apiKeyDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            aiStatusIsError = true
            aiStatusMsg = "먼저 Gemini API 키를 입력해 주세요."
            return
        }
        isAiBusy = true
        aiStatusMsg = nil
        Task {
            do {
                let list = try await repo.geminiClient.listAvailableModels(overrideApiKey: trimmed)
                availableModels = list
                aiStatusIsError = false
                aiStatusMsg = "사용 가능한 Gemini 모델 \(list.count)개를 불러왔습니다."
            } catch {
                aiStatusIsError = true
                aiStatusMsg = error.localizedDescription
            }
            isAiBusy = false
        }
    }

    private func saveAndTestAi() {
        let trimmedKey = apiKeyDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanModel = AppSettings.sanitizeModel(modelDraft)
        modelDraft = cleanModel
        isAiBusy = true
        aiStatusMsg = nil
        Task {
            do {
                try repo.saveApiKey(trimmedKey)
                await repo.updateSettings { var c = $0; c.geminiModel = cleanModel; return c }
                guard !trimmedKey.isEmpty else {
                    aiStatusIsError = false
                    aiStatusMsg = "API 키가 초기화되었습니다."
                    isAiBusy = false
                    return
                }
                let msg = try await repo.geminiClient.testConnection(overrideApiKey: trimmedKey, overrideModel: cleanModel)
                aiStatusIsError = false
                aiStatusMsg = "✓ \(msg) (\(cleanModel))"
            } catch {
                aiStatusIsError = true
                aiStatusMsg = error.localizedDescription
            }
            isAiBusy = false
        }
    }

    private func runManualPrefetch() {
        isRunningPrefetch = true
        prefetchStatusMsg = nil
        Task {
            do {
                let summary = try await repo.prefetchUpcomingForAllSubjectsDetailed()
                if summary.targetUnitTotal == 0 {
                    prefetchStatusMsg = "현재 미리생성할 진행 중 단원이 없습니다."
                } else {
                    prefetchStatusMsg = "✓ \(summary.generatedUnits)개 단원 (\(summary.generatedCards)장 카드) 새로 생성 완료! (이미 준비된 단원: \(summary.alreadyReadyUnits)개)"
                }
            } catch {
                prefetchStatusMsg = "미리생성 오류: \(error.localizedDescription)"
            }
            isRunningPrefetch = false
        }
    }
}
