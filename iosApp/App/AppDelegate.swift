import BackgroundTasks
import Client
import SwiftUI
import UserNotifications

/// Work that comes from iOS and not from a screen.
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate {
    static var isUnderUnitTest: Bool { NSClassFromString("XCTestCase") != nil }

    lazy var client = PhoneClient.make(isWindow: false, google: google, notice: StepNotification())
    let navigator = Navigator()

    func application(_: UIApplication, didFinishLaunchingWithOptions _: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        guard !Self.isUnderUnitTest else { return true }
        #if DEBUG
            DebugLaunch.prepare()
        #endif
        UNUserNotificationCenter.current().delegate = self
        // iOS wants to know the work of every name before the end of the start.
        for name in [SendingTask.withNetwork, SendingTask.soon] {
            BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: .main) { [client] task in
                nonisolated(unsafe) let task = task
                let work = Task {
                    let isDone = await SendingTask.run(client)
                    if !isDone { SendingTask.schedule() }
                    task.setTaskCompleted(success: isDone)
                }
                // A request that is cut off is repeated safely: it has a key (spec 002, FR-3).
                task.expirationHandler = { work.cancel() }
            }
        }
        return true
    }

    private var google: any App.domain.account.GoogleAccounts {
        #if DEBUG
            if let google = DebugLaunch.google { return google }
        #endif
        return PhoneGoogleAccounts()
    }
}

/// Both answers go back on the main thread. The `async` forms of these functions answer from any thread, and then iOS closes the app.
extension AppDelegate: UNUserNotificationCenterDelegate {
    /// The app is on the screen. The notification comes as usual, and the application gets its mark.
    nonisolated func userNotificationCenter(
        _: UNUserNotificationCenter,
        willPresent _: UNNotification,
        withCompletionHandler answer: @escaping @Sendable (UNNotificationPresentationOptions) -> Void
    ) {
        Task { @MainActor in
            try? await client.resume()
            answer([.banner, .list, .sound])
        }
    }

    /// One step opens its analysis, several open the list (spec 003, FR-20). The application can be deleted already.
    nonisolated func userNotificationCenter(
        _: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler answer: @escaping @Sendable () -> Void
    ) {
        let steps = response.notification.request.content.userInfo[StepNotification.steps] as? [String] ?? []
        Task { @MainActor in
            await openSteps(steps)
            answer()
        }
    }

    private func openSteps(_ steps: [String]) async {
        if let only = steps.first, steps.count == 1, await (try? client.has(vacancyId: only)) == true {
            navigator.openOver(.vacancy(.analysis(id: only)))
        } else {
            navigator.openTab(.applications)
        }
    }
}
