import Foundation
import UserNotifications

/// Schedules daily study reminders and rotating Lock Screen / Notification Center study cards
/// while respecting the user's configured Do-Not-Disturb hours.
public enum NotificationScheduler {
    private static let dailyReminderIdentifier = "com.lvupme.ios.daily_reminder"
    private static let cardNotificationPrefix = "com.lvupme.ios.lockcard."

    public static func requestAuthorizationIfNeeded() async -> Bool {
        let center = UNUserNotificationCenter.current()
        let settings = await center.notificationSettings()
        switch settings.authorizationStatus {
        case .authorized, .provisional, .ephemeral:
            return true
        case .notDetermined:
            return (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        default:
            return false
        }
    }

    public static func isWithinDnd(hour: Int, dndStart: Int, dndEnd: Int) -> Bool {
        if dndStart == dndEnd { return false }
        if dndStart < dndEnd {
            return hour >= dndStart && hour < dndEnd
        } else {
            return hour >= dndStart || hour < dndEnd
        }
    }

    public static func syncSchedules(
        settings: AppSettings,
        widgetSnapshot: WidgetSnapshotPayload?
    ) async {
        let center = UNUserNotificationCenter.current()
        let auth = await center.notificationSettings()
        guard auth.authorizationStatus == .authorized ||
              auth.authorizationStatus == .provisional ||
              auth.authorizationStatus == .ephemeral else {
            return
        }

        // 1. Daily study reminder
        center.removePendingNotificationRequests(withIdentifiers: [dailyReminderIdentifier])
        if settings.reminderEnabled {
            let content = UNMutableNotificationContent()
            content.title = "LvUp Me 오늘의 학습 시간 🎯"
            content.body = "하루 \(settings.dailyGoalQuestions)문제로 실력을 한 단계 레벨업해 보세요!"
            content.sound = .default
            var comps = DateComponents()
            comps.hour = settings.reminderHour
            comps.minute = settings.reminderMinute
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: true)
            let req = UNNotificationRequest(identifier: dailyReminderIdentifier, content: content, trigger: trigger)
            try? await center.add(req)
        }

        // 2. Rotating study card notifications on iOS Lock Screen / Notification Center
        let pending = await center.pendingNotificationRequests()
        let oldCardIds = pending.map(\.identifier).filter { $0.hasPrefix(cardNotificationPrefix) }
        if !oldCardIds.isEmpty {
            center.removePendingNotificationRequests(withIdentifiers: oldCardIds)
        }

        guard settings.lockScreenNotifEnabled,
              let snapshot = widgetSnapshot,
              !snapshot.cards.isEmpty else {
            return
        }

        let intervalSec = max(15, settings.lockScreenIntervalMinutes) * 60
        let now = Date()
        let cal = Calendar.current
        var scheduledCount = 0

        for step in 1...8 {
            let fireDate = now.addingTimeInterval(TimeInterval(step * intervalSec))
            let hour = cal.component(.hour, from: fireDate)
            if isWithinDnd(hour: hour, dndStart: settings.dndStartHour, dndEnd: settings.dndEndHour) {
                continue
            }
            let cardIdx = (max(0, snapshot.currentIndex) + step - 1) % snapshot.cards.count
            let card = snapshot.cards[cardIdx]

            let content = UNMutableNotificationContent()
            content.title = "📚 \(snapshot.subjectName) · \(card.cardTitle)"
            if !card.exampleText.isEmpty {
                content.body = "\(card.microSummary)\n예시: \(card.exampleText)"
            } else {
                content.body = card.microSummary
            }
            content.userInfo = [
                "subjectId": snapshot.subjectId,
                "cardId": card.cardId
            ]
            let trigger = UNTimeIntervalNotificationTrigger(
                timeInterval: max(60, fireDate.timeIntervalSince(now)),
                repeats: false
            )
            let req = UNNotificationRequest(
                identifier: "\(cardNotificationPrefix)\(step)",
                content: content,
                trigger: trigger
            )
            try? await center.add(req)
            scheduledCount += 1
            if scheduledCount >= 6 { break }
        }
    }
}
