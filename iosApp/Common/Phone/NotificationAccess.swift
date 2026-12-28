import Observation
import SwiftUI
import UserNotifications

/// May the app show notifications? The user can change it in the settings of the phone and come back.
@MainActor
@Observable
final class NotificationAccess {
    private(set) var isAllowed = true

    func look() async {
        let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        // Before the question of iOS nothing is forbidden: it comes with the first date.
        isAllowed = status != .denied
    }
}

extension EnvironmentValues {
    @Entry var canRemind = true
}
