import SwiftUI

public struct StatsView: View {
    @EnvironmentObject private var repo: LearningRepository
    @Environment(\.gamePalette) private var g

    public let onJumpToWeakCard: (Int64, Int64) -> Void

    @State private var wrongSheetPayload: (title: String, subject: SubjectEntity?, items: [ExamWrongItemDto])?

    public init(onJumpToWeakCard: @escaping (Int64, Int64) -> Void) {
        self.onJumpToWeakCard = onJumpToWeakCard
    }

    public var body: some View {
        let streak = repo.streakDays
        let today = repo.todayCount
        let acc = repo.recentAccuracy
        let accPct = acc.total > 0 ? Int((Double(acc.correct) / Double(acc.total)) * 100.0) : 0
        let totalCompletedUnits = repo.store.units.filter { $0.status == UnitStatus.completed }.count
        let weaks = repo.weakCards
        let exams = repo.allExamsSorted
        let subjectsById = Dictionary(uniqueKeysWithValues: repo.subjects.map { ($0.id, $0) })

        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("학습 통계 & 약점 레이더")
                    .font(.system(size: 26, weight: .black, design: .rounded))

                // KPI 2x2 Grid
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                    kpiTile(
                        title: "연속 학습",
                        value: "\(streak)일",
                        badge: "🔥 스트릭",
                        accent: g.gold,
                        soft: g.goldSoft
                    )
                    kpiTile(
                        title: "오늘 해결",
                        value: "\(today)문제",
                        badge: "목표 \(repo.settings.dailyGoalQuestions)",
                        accent: g.emerald,
                        soft: g.emeraldSoft
                    )
                    kpiTile(
                        title: "최근 정답률",
                        value: acc.total > 0 ? "\(accPct)%" : "-",
                        badge: "최근 \(acc.total)문항",
                        accent: g.sky,
                        soft: g.skySoft
                    )
                    kpiTile(
                        title: "마스터 단원",
                        value: "\(totalCompletedUnits)단원",
                        badge: "\(repo.subjects.count)개 과목",
                        accent: g.violet,
                        soft: g.violetSoft
                    )
                }

                // Weak Cards Section
                HStack {
                    Text("집중 공략 취약 개념 (\(weaks.count))")
                        .font(.system(size: 18, weight: .black))
                    Spacer()
                }
                .padding(.top, 4)

                if weaks.isEmpty {
                    GamifiedCard(borderColor: g.emerald) {
                        HStack(spacing: 12) {
                            Image(systemName: "checkmark.seal.fill")
                                .font(.system(size: 24))
                                .foregroundStyle(g.emerald)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("현재 등록된 취약 개념이 없어요!")
                                    .font(.system(size: 15, weight: .heavy))
                                Text("문제를 2회 이상 연속 정답 처리하면 약점 태그가 자동 해제됩니다.")
                                    .font(.system(size: 12.5))
                                    .foregroundStyle(g.textSecondary)
                            }
                        }
                        .padding(16)
                    }
                } else {
                    ForEach(weaks.prefix(25)) { item in
                        Button {
                            onJumpToWeakCard(item.card.subjectId, item.card.id)
                        } label: {
                            GamifiedCard(borderColor: g.coral.opacity(0.65)) {
                                VStack(alignment: .leading, spacing: 8) {
                                    HStack {
                                        GamePillBadge(
                                            text: item.subjectName,
                                            containerColor: g.skySoft,
                                            contentColor: g.sky
                                        )
                                        GamePillBadge(
                                            text: "오답 \(item.state.wrongCount)회",
                                            containerColor: g.coralSoft,
                                            contentColor: g.coral
                                        )
                                        Spacer()
                                        Text("바로 복습 →")
                                            .font(.system(size: 12.5, weight: .black))
                                            .foregroundStyle(g.emerald)
                                    }
                                    Text(item.card.title)
                                        .font(.system(size: 16.5, weight: .heavy))
                                        .foregroundStyle(g.textPrimary)
                                    Text(item.card.microSummary)
                                        .font(.system(size: 13.5))
                                        .foregroundStyle(g.textSecondary)
                                        .lineLimit(2)
                                }
                                .padding(14)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }

                // Recent Exams
                if !exams.isEmpty {
                    Text("전체 시험 이력 (\(exams.count))")
                        .font(.system(size: 18, weight: .black))
                        .padding(.top, 4)

                    ForEach(exams.prefix(20)) { ex in
                        let subj = subjectsById[ex.subjectId]
                        let wrongs = repo.parseExamWrongItems(ex.wrongItemsJson)
                        GamifiedCard {
                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    GamePillBadge(
                                        text: subj?.name ?? "과목",
                                        containerColor: g.violetSoft,
                                        contentColor: g.violet
                                    )
                                    GamePillBadge(
                                        text: examLabel(ex.examType),
                                        containerColor: ex.passed ? g.emeraldSoft : g.coralSoft,
                                        contentColor: ex.passed ? g.emerald : g.coral
                                    )
                                    Spacer()
                                    Text("\(ex.scorePercent)%")
                                        .font(.system(size: 16, weight: .black))
                                        .foregroundStyle(ex.passed ? g.emerald : g.coral)
                                }
                                if !ex.aiFeedback.isEmpty {
                                    Text(ex.aiFeedback)
                                        .font(.system(size: 13))
                                        .foregroundStyle(g.textSecondary)
                                        .lineLimit(2)
                                }
                                if !wrongs.isEmpty {
                                    Button {
                                        wrongSheetPayload = ("\(subj?.name ?? "") 오답 (\(wrongs.count)문항)", subj, wrongs)
                                    } label: {
                                        Text("📝 틀린 문제 확인하기 (\(wrongs.count)문항) →")
                                            .font(.system(size: 12.5, weight: .heavy))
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
            .padding(16)
        }
        .sheet(isPresented: Binding(
            get: { wrongSheetPayload != nil },
            set: { if !$0 { wrongSheetPayload = nil } }
        )) {
            if let payload = wrongSheetPayload {
                ExamWrongAnswersSheet(
                    title: payload.title,
                    subject: payload.subject,
                    wrongItems: payload.items
                )
            }
        }
    }

    @ViewBuilder
    private func kpiTile(title: String, value: String, badge: String, accent: Color, soft: Color) -> some View {
        GamifiedCard {
            VStack(alignment: .leading, spacing: 8) {
                GamePillBadge(text: badge, containerColor: soft, contentColor: accent)
                Text(value)
                    .font(.system(size: 24, weight: .black, design: .rounded))
                    .foregroundStyle(accent)
                Text(title)
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(g.textSecondary)
            }
            .padding(14)
        }
    }

    private func examLabel(_ raw: String) -> String {
        switch raw {
        case ExamType.levelTest: return "수준 진단"
        case ExamType.unitCheckpoint: return "체크포인트"
        case ExamType.advancedChallenge: return "AI 심화"
        default: return "AI 모의시험"
        }
    }
}
