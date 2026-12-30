#if DEBUG
    import Client
    import Foundation
    import KotlinRuntime
    import UIKit
    import UserNotifications

    /// Only in a debug build: tests and the author start the app without the window of Google. `./gradlew -q :server:run --args=session` makes
    /// a session for the server on this Mac. The address of the server is in `Settings.serverURL`.
    enum DebugLaunch {
        private static var environment: [String: String] { ProcessInfo.processInfo.environment }

        @MainActor
        static func prepare() {
            if environment["CLEAN_START"] != nil {
                try? FileManager.default.removeItem(atPath: Settings.folder + "/Data")
                UNUserNotificationCenter.current().removeAllPendingNotificationRequests()
                UNUserNotificationCenter.current().removeAllDeliveredNotifications()
            }
            if let steps = environment["NOTIFY"] { notify(steps.components(separatedBy: ",")) }
            guard let session = environment["SESSION"] else { return }
            // The client takes the first start for a new phone and wipes the session, so the folder must be there.
            try? FileManager.default.createDirectory(atPath: Settings.folder + "/Data", withIntermediateDirectories: true)
            SessionKeychain().write(value: session + "\n" + (environment["OWNER"] ?? "debug"))
        }

        /// A reminder when the app goes to the background and not at nine o'clock, so that a test can tap on it.
        @MainActor
        private static func notify(_ ids: [String]) {
            Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) }
            Task {
                for await _ in NotificationCenter.default.notifications(named: UIApplication.didEnterBackgroundNotification) {
                    let content = UNMutableNotificationContent()
                    content.body = "Reminder of a test"
                    content.userInfo = [StepNotification.steps: ids]
                    try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "test", content: content, trigger: nil))
                }
            }
        }

        /// Answers instead of the window of Google. An empty name means that the user has closed it.
        static var google: (any App.domain.account.GoogleAccounts)? { environment["GOOGLE_ACCOUNT"].map(Google.init) }

        private final class Google: KotlinBase, App.domain.account.GoogleAccounts {
            private let person: String

            init(_ person: String) {
                self.person = person
                super.init()
            }

            func ask(nonce _: String) async throws -> any App.domain.account.GoogleAnswer {
                person.isEmpty ? App.domain.account.GoogleAnswer.Closed.shared : App.domain.account.GoogleAnswer.Token(idToken: person)
            }

            func forget() async throws {}
        }
    }
#endif
