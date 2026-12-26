import SwiftUI
import UserNotifications

private final class NotificationTapDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationTapDelegate()

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let info = response.notification.request.content.userInfo
        if let subjectId = (info["subjectId"] as? NSNumber)?.int64Value ?? (info["subjectId"] as? Int64) {
            let cardId = (info["cardId"] as? NSNumber)?.int64Value ?? (info["cardId"] as? Int64)
            var urlStr = "lvupme://study?subjectId=\(subjectId)"
            if let cardId, cardId > 0 {
                urlStr += "&cardId=\(cardId)"
            }
            if let url = URL(string: urlStr) {
                Task { @MainActor in
                    UIApplication.shared.open(url)
                }
            }
        }
        completionHandler()
    }
}

@main
struct LvUpMeApp: App {
    @StateObject private var repository = LearningRepository()
    @Environment(\.scenePhase) private var scenePhase

    init() {
        UNUserNotificationCenter.current().delegate = NotificationTapDelegate.shared
    }

    var body: some Scene {
        WindowGroup {
            RootContentView()
                .environmentObject(repository)
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        Task {
                            await repository.syncWidgetAndNotifications()
                        }
                    }
                }
        }
    }
}
