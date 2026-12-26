import Foundation
#if canImport(WidgetKit)
import WidgetKit
#endif

public struct WidgetCardItem: Codable, Equatable, Hashable, Sendable {
    public var cardId: Int64
    public var unitOrderIndex: Int
    public var unitTitle: String
    public var cardTitle: String
    public var microSummary: String
    public var exampleText: String

    public init(
        cardId: Int64,
        unitOrderIndex: Int,
        unitTitle: String,
        cardTitle: String,
        microSummary: String,
        exampleText: String
    ) {
        self.cardId = cardId
        self.unitOrderIndex = unitOrderIndex
        self.unitTitle = unitTitle
        self.cardTitle = cardTitle
        self.microSummary = microSummary
        self.exampleText = exampleText
    }
}

public struct WidgetSnapshotPayload: Codable, Equatable, Sendable {
    public var subjectId: Int64
    public var subjectName: String
    public var subTopic: String
    public var userLevel: String
    public var currentIndex: Int
    public var cards: [WidgetCardItem]
    public var updatedAtMillis: Int64

    public init(
        subjectId: Int64,
        subjectName: String,
        subTopic: String,
        userLevel: String,
        currentIndex: Int,
        cards: [WidgetCardItem],
        updatedAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.subjectId = subjectId
        self.subjectName = subjectName
        self.subTopic = subTopic
        self.userLevel = userLevel
        self.currentIndex = currentIndex
        self.cards = cards
        self.updatedAtMillis = updatedAtMillis
    }

    public var currentCard: WidgetCardItem? {
        guard !cards.isEmpty else { return nil }
        let safeIdx = ((currentIndex % cards.count) + cards.count) % cards.count
        return cards[safeIdx]
    }
}

/// Bridges widget card snapshots between the main LvUpMe app and LvUpMeWidget extension.
/// Gracefully falls back to `UserDefaults.standard` when App Group entitlements are unavailable
/// (e.g. unsigned / free Apple ID sideloading via Sideloadly or SideStore).
public enum SharedWidgetBridge {
    public static let appGroupIdentifier = "group.com.lvupme.ios"
    private static let snapshotKey = "lvupme.widget.snapshot.v1"

    private static var sharedDefaults: UserDefaults {
        if let groupDefaults = UserDefaults(suiteName: appGroupIdentifier) {
            return groupDefaults
        }
        return .standard
    }

    public static func loadSnapshot() -> WidgetSnapshotPayload? {
        if let groupDefaults = UserDefaults(suiteName: appGroupIdentifier),
           let data = groupDefaults.data(forKey: snapshotKey),
           let decoded = try? JSONDecoder().decode(WidgetSnapshotPayload.self, from: data) {
            return decoded
        }
        if let fallbackData = UserDefaults.standard.data(forKey: snapshotKey),
           let decoded = try? JSONDecoder().decode(WidgetSnapshotPayload.self, from: fallbackData) {
            return decoded
        }
        return nil
    }

    public static func saveSnapshot(_ payload: WidgetSnapshotPayload?) {
        if let payload, let encoded = try? JSONEncoder().encode(payload) {
            sharedDefaults.set(encoded, forKey: snapshotKey)
            UserDefaults.standard.set(encoded, forKey: snapshotKey)
        } else {
            sharedDefaults.removeObject(forKey: snapshotKey)
            UserDefaults.standard.removeObject(forKey: snapshotKey)
        }
        reloadTimelines()
    }

    @discardableResult
    public static func advanceCard() -> WidgetSnapshotPayload? {
        guard var snapshot = loadSnapshot(), !snapshot.cards.isEmpty else { return nil }
        snapshot.currentIndex = (max(0, snapshot.currentIndex) + 1) % snapshot.cards.count
        snapshot.updatedAtMillis = Int64(Date().timeIntervalSince1970 * 1000)
        saveSnapshot(snapshot)
        return snapshot
    }

    public static func reloadTimelines() {
        #if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }
}
