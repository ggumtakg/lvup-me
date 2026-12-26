import SwiftUI

public struct HomeView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public let onNavigate: (AppRoute) -> Void

    @State private var theoryModalSubjectId: Int64?
    @State private var theoryUnit: CurriculumUnitEntity?
    @State private var theoryCards: [LearningCardEntity] = []
    @State private var isTheoryLoading = false
    @State private var theoryError: String?

    @State private var unitsModalSubjectId: Int64?
    @State private var expansionModalSubjectId: Int64?
    @State private var subjectPendingDelete: SubjectEntity?
    @State private var showApiKeySheet = false

    public init(onNavigate: @escaping (AppRoute) -> Void) {
        self.onNavigate = onNavigate
    }

    public var body: some View {
        let dashboards = repo.subjectDashboards
        let today = repo.todayCount
        let goal = repo.settings.dailyGoalQuestions
        let streak = repo.streakDays
        let acc = repo.recentAccuracy
        let accPct = acc.total > 0 ? Int((Double(acc.correct) / Double(acc.total)) * 100.0) : 0

        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                // Header
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("LvUp Me")
                            .font(.system(size: 28, weight: .black, design: .rounded))
                        Text("AI 마이크로 러닝 & 잠금화면 학습")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(g.textSecondary)
                    }
                    Spacer()
                    HStack(spacing: 8) {
                        GamePillBadge(
                            text: "🔥 \(streak)일",
                            containerColor: g.goldSoft,
                            contentColor: g.gold
                        )
                        if acc.total > 0 {
                            GamePillBadge(
                                text: "정답률 \(accPct)%",
                                containerColor: g.skySoft,
                                contentColor: g.sky
                            )
                        }
                    }
                }

                // Missing API key gentle banner
                if repo.apiKey.isEmpty {
                    GamifiedCard(borderColor: g.gold, lipColor: g.goldLip) {
                        HStack(spacing: 12) {
                            Image(systemName: "key.fill")
                                .font(.system(size: 20, weight: .bold))
                                .foregroundStyle(g.gold)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("Gemini API 키를 먼저 설정해 주세요")
                                    .font(.system(size: 14.5, weight: .heavy))
                                Text("AI 과목 설계와 문제 생성에 필요합니다.")
                                    .font(.system(size: 12.5))
                                    .foregroundStyle(g.textSecondary)
                            }
                            Spacer()
                            Button {
                                showApiKeySheet = true
                            } label: {
                                Text("키 입력")
                                    .font(.system(size: 13, weight: .heavy))
                                    .foregroundStyle(.white)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 7)
                                    .background(g.sky, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(14)
                    }
                }

                // Daily Quest Card
                GamifiedCard(
                    borderColor: today >= goal ? g.emerald : g.cardBorder,
                    lipColor: today >= goal ? g.emeraldLip : g.cardLip
                ) {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            GamePillBadge(
                                text: today >= goal ? "오늘의 퀘스트 달성! 🎉" : "오늘의 퀘스트",
                                containerColor: today >= goal ? g.emeraldSoft : g.skySoft,
                                contentColor: today >= goal ? g.emerald : g.sky,
                                systemImage: "bolt.fill"
                            )
                            Spacer()
                            Text("\(today) / \(goal) 문제")
                                .font(.system(size: 14, weight: .black, design: .rounded))
                                .foregroundStyle(today >= goal ? g.emerald : g.sky)
                        }
                        ChunkyProgressBar(
                            progress: goal > 0 ? Float(today) / Float(goal) : 0,
                            fillColor: today >= goal ? g.emerald : g.sky,
                            height: 13
                        )
                    }
                    .padding(16)
                }

                // Subject List or Empty State
                if dashboards.isEmpty {
                    GamifiedCard(borderColor: g.emerald, lipColor: g.emeraldLip) {
                        VStack(spacing: 14) {
                            Image(systemName: "sparkles")
                                .font(.system(size: 38, weight: .bold))
                                .foregroundStyle(g.emerald)
                                .padding(14)
                                .background(g.emeraldSoft, in: RoundedRectangle(cornerRadius: 18))

                            Text("첫 맞춤 과목을 설계해 볼까요?")
                                .font(.system(size: 20, weight: .black))
                                .multilineTextAlignment(.center)

                            Text("AI 튜터와 2~3마디 대화하고 6문제 수준 진단을 풀면 나만의 단계별 커리큘럼과 iOS 홈·잠금화면 위젯 카드가 즉시 준비됩니다.")
                                .font(.system(size: 14))
                                .foregroundStyle(g.textSecondary)
                                .multilineTextAlignment(.center)

                            TactileButton(style: .emerald, action: {
                                onNavigate(.onboarding)
                            }) {
                                Label("AI와 첫 학습 과목 만들기", systemImage: "plus.circle.fill")
                            }
                        }
                        .padding(22)
                    }
                } else {
                    HStack {
                        Text("내 학습 과목 (\(dashboards.count))")
                            .font(.system(size: 18, weight: .black))
                        Spacer()
                        Button {
                            onNavigate(.onboarding)
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "plus.circle.fill")
                                Text("과목 추가")
                            }
                            .font(.system(size: 14, weight: .heavy))
                            .foregroundStyle(g.emerald)
                        }
                        .buttonStyle(.plain)
                    }

                    ForEach(dashboards) { item in
                        subjectCard(item)
                    }

                    TactileButton(style: .sky, height: 48, action: {
                        onNavigate(.onboarding)
                    }) {
                        Label("새 과목 AI 설계하기", systemImage: "sparkles")
                    }
                }
            }
            .padding(16)
        }
        .sheet(isPresented: $showApiKeySheet) {
            QuickApiKeySheet()
        }
        .sheet(isPresented: Binding(
            get: { theoryModalSubjectId != nil },
            set: { if !$0 { theoryModalSubjectId = nil } }
        )) {
            if let sid = theoryModalSubjectId {
                UnitTheorySheet(
                    subject: repo.subject(by: sid),
                    unit: theoryUnit,
                    cards: theoryCards,
                    isLoading: isTheoryLoading,
                    errorMessage: theoryError,
                    onRetry: { openTheory(subjectId: sid, unitId: theoryUnit?.id) }
                )
            }
        }
        .sheet(isPresented: Binding(
            get: { unitsModalSubjectId != nil },
            set: { if !$0 { unitsModalSubjectId = nil } }
        )) {
            if let sid = unitsModalSubjectId {
                CurriculumUnitsSheet(
                    subjectId: sid,
                    onSelectUnitStudy: { u in
                        onNavigate(.study(subjectId: sid, focusUnitId: u.id))
                    },
                    onSelectUnitTheory: { u in
                        openTheory(subjectId: sid, unitId: u.id)
                    },
                    onSelectUnitExam: { u in
                        onNavigate(.exam(subjectId: sid, unitId: u.id))
                    },
                    onOpenEditCurriculum: {
                        onNavigate(.curriculumEdit(subjectId: sid))
                    },
                    onOpenExpandCurriculum: {
                        expansionModalSubjectId = sid
                    }
                )
            }
        }
        .sheet(isPresented: Binding(
            get: { expansionModalSubjectId != nil },
            set: { if !$0 { expansionModalSubjectId = nil } }
        )) {
            if let sid = expansionModalSubjectId {
                CurriculumExpansionSheet(
                    subjectId: sid,
                    onStartNewStageStudy: {
                        onNavigate(.study(subjectId: sid))
                    }
                )
            }
        }
        .alert(
            "과목 삭제",
            isPresented: Binding(
                get: { subjectPendingDelete != nil },
                set: { if !$0 { subjectPendingDelete = nil } }
            ),
            presenting: subjectPendingDelete
        ) { subj in
            Button("삭제", role: .destructive) {
                Task { await repo.deleteSubject(subj) }
                subjectPendingDelete = nil
            }
            Button("취소", role: .cancel) {
                subjectPendingDelete = nil
            }
        } message: { subj in
            Text("'\(subj.name)' 과목의 모든 단원, 카드, 시험 기록이 영구 삭제됩니다.")
        }
    }

    @ViewBuilder
    private func subjectCard(_ item: SubjectDashboardItem) -> some View {
        let subj = item.subject
        let allCompleted = item.totalUnits > 0 && item.completedUnits >= item.totalUnits

        GamifiedCard(
            borderColor: subj.isMainForWidget ? g.emerald : g.cardBorder,
            lipColor: subj.isMainForWidget ? g.emeraldLip : g.cardLip
        ) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            GamePillBadge(
                                text: subj.userLevel,
                                containerColor: g.violetSoft,
                                contentColor: g.violet
                            )
                            if subj.isMainForWidget {
                                GamePillBadge(
                                    text: "위젯 대표",
                                    containerColor: g.emeraldSoft,
                                    contentColor: g.emerald,
                                    systemImage: "star.fill"
                                )
                            }
                            if item.weakCardsCount > 0 {
                                GamePillBadge(
                                    text: "약점 \(item.weakCardsCount)",
                                    containerColor: g.coralSoft,
                                    contentColor: g.coral
                                )
                            }
                        }
                        Text(subj.name)
                            .font(.system(size: 20, weight: .black))
                        Text(subj.subTopic)
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(g.textSecondary)
                    }

                    Spacer()

                    Menu {
                        if !subj.isMainForWidget {
                            Button {
                                Task { await repo.setMainWidgetSubject(subj.id) }
                            } label: {
                                Label("홈·잠금화면 대표 위젯으로 설정", systemImage: "star.fill")
                            }
                        }
                        Button {
                            unitsModalSubjectId = subj.id
                        } label: {
                            Label("전체 단원 목록 보기", systemImage: "list.number")
                        }
                        Button {
                            onNavigate(.curriculumEdit(subjectId: subj.id))
                        } label: {
                            Label("AI와 대화로 커리큘럼 수정", systemImage: "sparkles")
                        }
                        Divider()
                        Button(role: .destructive) {
                            subjectPendingDelete = subj
                        } label: {
                            Label("과목 삭제", systemImage: "trash")
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle.fill")
                            .font(.system(size: 22))
                            .foregroundStyle(g.textSecondary)
                            .padding(4)
                    }
                }

                // Unit progress row
                Button {
                    unitsModalSubjectId = subj.id
                } label: {
                    VStack(alignment: .leading, spacing: 7) {
                        HStack {
                            Text("현재: \(item.activeUnitTitle)")
                                .font(.system(size: 13.5, weight: .heavy))
                                .foregroundStyle(allCompleted ? g.emerald : g.sky)
                                .lineLimit(1)
                            Spacer()
                            Text("\(item.completedUnits)/\(item.totalUnits) 단원")
                                .font(.system(size: 12.5, weight: .heavy))
                                .foregroundStyle(g.textSecondary)
                        }
                        let overallProgress: Float = allCompleted
                            ? 1.0
                            : (item.activeUnitTotalCards > 0
                                ? item.activeUnitReadiness
                                : (item.totalUnits > 0 ? Float(item.completedUnits) / Float(item.totalUnits) : 0))
                        ChunkyProgressBar(
                            progress: overallProgress,
                            fillColor: allCompleted ? g.emerald : g.sky,
                            height: 10
                        )
                    }
                    .padding(11)
                    .background(g.subtleSurface, in: RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(.plain)

                // Action Buttons
                HStack(spacing: 8) {
                    TactileButton(style: .neutral, height: 42, action: {
                        openTheory(subjectId: subj.id, unitId: nil)
                    }) {
                        Text("📖 이론")
                            .font(.system(size: 13.5, weight: .heavy))
                    }

                    TactileButton(style: .emerald, height: 42, action: {
                        onNavigate(.study(subjectId: subj.id))
                    }) {
                        Text(allCompleted ? "⚡ 전체 복습" : "⚡ 학습")
                            .font(.system(size: 14, weight: .heavy))
                    }

                    TactileButton(style: .sky, height: 42, action: {
                        onNavigate(.exam(subjectId: subj.id))
                    }) {
                        Text("🏆 시험")
                            .font(.system(size: 13.5, weight: .heavy))
                    }
                }

                if allCompleted {
                    TactileButton(style: .violet, height: 42, action: {
                        expansionModalSubjectId = subj.id
                    }) {
                        Label("다음 상위 단계로 커리큘럼 확장하기", systemImage: "arrow.up.right.circle.fill")
                            .font(.system(size: 13.5, weight: .heavy))
                    }
                }
            }
            .padding(16)
        }
    }

    private func openTheory(subjectId: Int64, unitId: Int64?) {
        theoryModalSubjectId = subjectId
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
