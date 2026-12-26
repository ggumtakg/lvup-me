import SwiftUI
import UserNotifications

public enum MainTab: Hashable {
    case home
    case stats
    case settings
}

public struct RootContentView: View {
    @EnvironmentObject private var repo: LearningRepository

    @State private var selectedTab: MainTab = .home
    @State private var homePath: [AppRoute] = []
    @State private var settingsPath = NavigationPath()
    @State private var pendingDeepLinkRoute: AppRoute?

    public init() {}

    private var preferredScheme: ColorScheme? {
        switch repo.settings.themeMode {
        case "DARK": return .dark
        case "LIGHT": return .light
        default: return nil
        }
    }

    public var body: some View {
        TabView(selection: $selectedTab) {
            NavigationStack(path: $homePath) {
                LvUpBackground(themeMode: repo.settings.themeMode) {
                    HomeView { route in
                        homePath.append(route)
                    }
                }
                .navigationDestination(for: AppRoute.self) { route in
                    destinationView(for: route)
                }
            }
            .tabItem {
                Label("홈", systemImage: "house.fill")
            }
            .tag(MainTab.home)

            NavigationStack {
                LvUpBackground(themeMode: repo.settings.themeMode) {
                    StatsView { subjectId, cardId in
                        selectedTab = .home
                        homePath = [.study(subjectId: subjectId, pinnedCardId: cardId)]
                    }
                }
            }
            .tabItem {
                Label("통계", systemImage: "chart.bar.fill")
            }
            .tag(MainTab.stats)

            NavigationStack(path: $settingsPath) {
                LvUpBackground(themeMode: repo.settings.themeMode) {
                    SettingsView()
                }
            }
            .tabItem {
                Label("설정", systemImage: "gearshape.fill")
            }
            .tag(MainTab.settings)
        }
        .tint(Color(hex: 0x58CC02))
        .preferredColorScheme(preferredScheme)
        .onAppear {
            repo.updateManager.checkForUpdatesOnStartupIfEnabled()
        }
        .onOpenURL { url in
            handleIncomingDeepLink(url)
        }
        .alert(
            "위젯 학습 카드로 이동할까요?",
            isPresented: Binding(
                get: { pendingDeepLinkRoute != nil },
                set: { if !$0 { pendingDeepLinkRoute = nil } }
            ),
            presenting: pendingDeepLinkRoute
        ) { route in
            Button("이동하기") {
                selectedTab = .home
                homePath = [route]
                pendingDeepLinkRoute = nil
            }
            Button("현재 화면 유지", role: .cancel) {
                pendingDeepLinkRoute = nil
            }
        } message: { _ in
            Text("현재 진행 중인 화면을 닫고 선택한 학습 카드로 이동합니다.")
        }
        .sheet(isPresented: Binding(
            get: { repo.updateManager.showStartupDialog },
            set: { if !$0 { repo.updateManager.dismissStartupDialog() } }
        )) {
            if case .available(let info) = repo.updateManager.uiState {
                UpdateAvailableSheet(info: info) {
                    repo.updateManager.dismissStartupDialog()
                }
            } else if case .error(_, let fallback?) = repo.updateManager.uiState {
                UpdateAvailableSheet(info: fallback) {
                    repo.updateManager.dismissStartupDialog()
                }
            }
        }
    }

    @ViewBuilder
    private func destinationView(for route: AppRoute) -> some View {
        switch route {
        case .onboarding:
            OnboardingChatView { proposal in
                homePath.append(.levelTest(proposal))
            }

        case .levelTest(let proposal):
            LevelTestView(proposal: proposal) { createdSubjectId in
                homePath = [.study(subjectId: createdSubjectId)]
            }

        case .study(let subjectId, let pinnedCardId, let focusUnitId, let extraPractice):
            StudyView(
                subjectId: subjectId,
                initialPinnedCardId: pinnedCardId,
                initialFocusUnitId: focusUnitId,
                initialExtraPractice: extraPractice,
                onOpenExam: { sid, uid in
                    homePath.append(.exam(subjectId: sid, unitId: uid))
                },
                onEditCurriculum: { sid in
                    homePath.append(.curriculumEdit(subjectId: sid))
                }
            )

        case .exam(let subjectId, let unitId):
            ExamView(
                subjectId: subjectId,
                initialUnitId: unitId,
                onGoStudy: { sid, uid, extra in
                    homePath = [.study(subjectId: sid, focusUnitId: uid, extraPractice: extra)]
                },
                onEditCurriculum: { sid in
                    homePath.append(.curriculumEdit(subjectId: sid))
                }
            )

        case .curriculumEdit(let subjectId):
            CurriculumEditView(subjectId: subjectId)
        }
    }

    private func handleIncomingDeepLink(_ url: URL) {
        guard url.scheme?.lowercased() == "lvupme" else { return }
        let comps = URLComponents(url: url, resolvingAgainstBaseURL: false)
        let queryMap = Dictionary(
            uniqueKeysWithValues: (comps?.queryItems ?? []).compactMap { item -> (String, String)? in
                guard let val = item.value else { return nil }
                return (item.name, val)
            }
        )
        guard let sidStr = queryMap["subjectId"],
              let subjectId = Int64(sidStr),
              repo.subject(by: subjectId) != nil else {
            return
        }
        let cardId = queryMap["cardId"].flatMap { Int64($0) }
        let targetRoute = AppRoute.study(subjectId: subjectId, pinnedCardId: cardId)

        // Guard active exam / onboarding / level-test sessions against accidental deep-link wipe
        if let top = homePath.last {
            switch top {
            case .exam, .levelTest, .onboarding, .curriculumEdit:
                pendingDeepLinkRoute = targetRoute
                return
            case .study:
                break
            }
        }
        selectedTab = .home
        homePath = [targetRoute]
    }
}
