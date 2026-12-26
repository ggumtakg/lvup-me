import AppIntents
import SwiftUI
import WidgetKit

struct LvUpWidgetEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshotPayload?
}

struct LvUpWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> LvUpWidgetEntry {
        LvUpWidgetEntry(
            date: Date(),
            snapshot: WidgetSnapshotPayload(
                subjectId: 1,
                subjectName: "SQL 실무",
                subTopic: "JOIN & 서브쿼리",
                userLevel: "중급",
                currentIndex: 0,
                cards: [
                    WidgetCardItem(
                        cardId: 1,
                        unitOrderIndex: 1,
                        unitTitle: "JOIN 핵심",
                        cardTitle: "LEFT JOIN",
                        microSummary: "왼쪽 테이블의 모든 행을 유지하고 오른쪽 매칭이 없으면 NULL을 반환합니다.",
                        exampleText: "SELECT * FROM users u LEFT JOIN orders o ON u.id = o.user_id"
                    )
                ]
            )
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (LvUpWidgetEntry) -> Void) {
        let snap = SharedWidgetBridge.loadSnapshot()
        completion(LvUpWidgetEntry(date: Date(), snapshot: snap ?? (context.isPreview ? placeholder(in: context).snapshot : nil)))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<LvUpWidgetEntry>) -> Void) {
        let snap = SharedWidgetBridge.loadSnapshot()
        let now = Date()
        var entries: [LvUpWidgetEntry] = []

        if let rotatingSnap = snap, rotatingSnap.cards.count > 1 {
            // Rotate automatically every 30 minutes on Home & Lock Screen in addition to manual button taps
            for step in 0..<6 {
                let entryDate = Calendar.current.date(byAdding: .minute, value: step * 30, to: now) ?? now
                var stepSnap = rotatingSnap
                stepSnap.currentIndex = (max(0, rotatingSnap.currentIndex) + step) % rotatingSnap.cards.count
                entries.append(LvUpWidgetEntry(date: entryDate, snapshot: stepSnap))
            }
            let reloadAfter = Calendar.current.date(byAdding: .hour, value: 3, to: now) ?? now.addingTimeInterval(10800)
            completion(Timeline(entries: entries, policy: .after(reloadAfter)))
        } else {
            entries.append(LvUpWidgetEntry(date: now, snapshot: snap))
            let reloadAfter = Calendar.current.date(byAdding: .hour, value: 1, to: now) ?? now.addingTimeInterval(3600)
            completion(Timeline(entries: entries, policy: .after(reloadAfter)))
        }
    }
}

struct LvUpWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    let entry: LvUpWidgetEntry

    private var deepLinkUrl: URL? {
        guard let snap = entry.snapshot else {
            return URL(string: "lvupme://home")
        }
        if let card = snap.currentCard {
            return URL(string: "lvupme://study?subjectId=\(snap.subjectId)&cardId=\(card.cardId)")
        }
        return URL(string: "lvupme://study?subjectId=\(snap.subjectId)")
    }

    var body: some View {
        switch family {
        case .accessoryInline:
            inlineLockScreenView
                .containerBackground(.clear, for: .widget)

        case .accessoryRectangular:
            rectangularLockScreenView
                .widgetURL(deepLinkUrl)
                .containerBackground(.clear, for: .widget)

        case .systemSmall:
            smallHomeView
                .widgetURL(deepLinkUrl)
                .containerBackground(for: .widget) {
                    homeGradientBackground
                }

        default:
            mediumHomeView
                .widgetURL(deepLinkUrl)
                .containerBackground(for: .widget) {
                    homeGradientBackground
                }
        }
    }

    private var homeGradientBackground: some View {
        LinearGradient(
            colors: [
                Color(red: 0.08, green: 0.14, blue: 0.18),
                Color(red: 0.10, green: 0.18, blue: 0.22)
            ],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )
    }

    @ViewBuilder
    private var inlineLockScreenView: some View {
        if let snap = entry.snapshot, let card = snap.currentCard {
            Text("⚡ \(snap.subjectName): \(card.cardTitle)")
        } else {
            Text("⚡ LvUp Me: 오늘의 학습 시작")
        }
    }

    @ViewBuilder
    private var rectangularLockScreenView: some View {
        if let snap = entry.snapshot, let card = snap.currentCard {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Text("⚡ \(snap.subjectName)")
                        .font(.system(size: 11, weight: .heavy))
                        .widgetAccentable()
                    Spacer()
                    Text("\(card.unitOrderIndex)단원")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(.secondary)
                }
                Text(card.cardTitle)
                    .font(.system(size: 13, weight: .black))
                    .lineLimit(1)
                Text(card.microSummary)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }
        } else {
            VStack(alignment: .leading, spacing: 3) {
                Text("⚡ LvUp Me")
                    .font(.system(size: 13, weight: .black))
                Text("앱을 열어 첫 AI 학습 과목을 만들어 보세요!")
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }
        }
    }

    @ViewBuilder
    private var smallHomeView: some View {
        if let snap = entry.snapshot, let card = snap.currentCard {
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(snap.subjectName)
                        .font(.system(size: 11, weight: .heavy))
                        .foregroundStyle(Color(red: 0.35, green: 0.80, blue: 0.01))
                        .lineLimit(1)
                    Spacer()
                    if snap.cards.count > 1 {
                        Button(intent: NextWidgetCardIntent()) {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11, weight: .black))
                                .foregroundStyle(Color(red: 0.11, green: 0.69, blue: 0.96))
                        }
                        .buttonStyle(.plain)
                    }
                }
                Text(card.cardTitle)
                    .font(.system(size: 15, weight: .black))
                    .foregroundStyle(.white)
                    .lineLimit(2)
                Text(card.microSummary)
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(Color.white.opacity(0.82))
                    .lineLimit(3)
                Spacer(minLength: 0)
            }
        } else {
            emptyHomePrompt
        }
    }

    @ViewBuilder
    private var mediumHomeView: some View {
        if let snap = entry.snapshot, let card = snap.currentCard {
            VStack(alignment: .leading, spacing: 7) {
                HStack(spacing: 6) {
                    Text("⚡ \(snap.subjectName) · \(card.unitOrderIndex)단원")
                        .font(.system(size: 12, weight: .heavy))
                        .foregroundStyle(Color(red: 0.35, green: 0.80, blue: 0.01))
                        .lineLimit(1)

                    Spacer()

                    if snap.cards.count > 1 {
                        let pos = ((snap.currentIndex % snap.cards.count) + snap.cards.count) % snap.cards.count + 1
                        Text("\(pos)/\(snap.cards.count)")
                            .font(.system(size: 10.5, weight: .bold))
                            .foregroundStyle(Color.white.opacity(0.6))

                        Button(intent: NextWidgetCardIntent()) {
                            Text("다음 ↻")
                                .font(.system(size: 11.5, weight: .heavy))
                                .foregroundStyle(.white)
                                .padding(.horizontal, 9)
                                .padding(.vertical, 4)
                                .background(
                                    Capsule().fill(Color(red: 0.11, green: 0.69, blue: 0.96))
                                )
                        }
                        .buttonStyle(.plain)
                    }
                }

                Text(card.cardTitle)
                    .font(.system(size: 17, weight: .black))
                    .foregroundStyle(.white)
                    .lineLimit(1)

                Text(card.microSummary)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(Color.white.opacity(0.88))
                    .lineLimit(2)

                if !card.exampleText.isEmpty {
                    Text("예시: \(card.exampleText)")
                        .font(.system(size: 11.5, weight: .bold))
                        .foregroundStyle(Color(red: 0.35, green: 0.80, blue: 0.01))
                        .lineLimit(1)
                }
                Spacer(minLength: 0)
            }
        } else {
            emptyHomePrompt
        }
    }

    private var emptyHomePrompt: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("⚡ LvUp Me")
                .font(.system(size: 16, weight: .black))
                .foregroundStyle(Color(red: 0.35, green: 0.80, blue: 0.01))
            Text("탭하여 AI 튜터와 첫 맞춤 학습 과목을 설계해 보세요!")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(.white)
            Spacer(minLength: 0)
        }
    }
}

@main
struct LvUpMeWidgetBundle: WidgetBundle {
    var body: some Widget {
        LvUpMeCardWidget()
    }
}

struct LvUpMeCardWidget: Widget {
    let kind: String = "LvUpMeCardWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LvUpWidgetProvider()) { entry in
            LvUpWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("LvUp Me 학습 카드")
        .description("홈 화면과 잠금화면에서 핵심 개념 카드를 확인하고 바로 학습으로 이동합니다.")
        .supportedFamilies([
            .systemSmall,
            .systemMedium,
            .accessoryRectangular,
            .accessoryInline
        ])
    }
}
