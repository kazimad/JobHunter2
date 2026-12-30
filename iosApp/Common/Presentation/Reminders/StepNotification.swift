import Client
import Contract
import KotlinRuntime
import Phone
import Synchronization
import UserNotifications

typealias StepDay = App.domain.reminders.StepDay

/// The real notifications (spec 003, FR-20…FR-24). iOS shows them by itself, the app does not run then. So all of them are planned ahead,
/// one for a day, and every change of the list makes the plan again. Kotlin calls it from its own threads, and the only state has a lock.
final class StepNotification: KotlinBase, App.domain.reminders.StepNotice, @unchecked Sendable {
    /// iOS keeps no more, and it would drop the others without a word.
    static let limit = 64
    static let steps = "steps"
    private static let category = "step"

    /// One work after another: the last plan must be about the last list.
    private let last = Mutex<Task<Void, Never>?>(nil)

    /// iOS has shown it already.
    func show(steps _: [ApplicationSummary]) {}

    /// The notification loses the steps that need no action any more, or leaves when nothing is left.
    func keep(steps: [ApplicationSummary]) {
        let texts = steps.map(StepText.init)
        run { center in
            for shown in await center.deliveredNotifications() where shown.request.content.categoryIdentifier == Self.category {
                let ids = shown.request.content.userInfo[Self.steps] as? [String] ?? []
                let left = texts.filter { ids.contains($0.id) }
                if left.isEmpty {
                    center.removeDeliveredNotifications(withIdentifiers: [shown.request.identifier])
                } else if left.count < ids.count {
                    let content = Self.content(left, previews: await center.notificationSettings().showPreviewsSetting)
                    content.sound = nil
                    content.interruptionLevel = .passive
                    try? await center.add(UNNotificationRequest(identifier: shown.request.identifier, content: content, trigger: nil))
                }
            }
        }
    }

    /// Everything that waits, the nearest day first. A time that is over is not planned: iOS has shown it, or it was too late for it.
    func plan(_ days: [StepDay]) {
        let days = days.map { (time: Date($0.time), steps: $0.steps.map(StepText.init)) }.filter { $0.time > .now }.prefix(Self.limit)
        run { center in
            center.setNotificationCategories([Self.stepCategory])
            let previews = await center.notificationSettings().showPreviewsSetting
            let requests = days.map { Self.request($0.time, $0.steps, previews: previews) }
            let names = Set(requests.map(\.identifier))
            let old = await center.pendingNotificationRequests().map(\.identifier).filter { !names.contains($0) }
            center.removePendingNotificationRequests(withIdentifiers: old)
            for request in requests { try? await center.add(request) }
        }
    }

    /// Everything that was asked for before is done.
    func settled() async { await last.withLock { $0 }?.value }

    private func run(_ work: @escaping @Sendable (UNUserNotificationCenter) async -> Void) {
        last.withLock { last in
            let previous = last
            last = Task {
                await previous?.value
                await work(.current())
            }
        }
    }

    static func request(_ time: Date, _ steps: [StepText], previews: UNShowPreviewsSetting) -> UNNotificationRequest {
        // Without a time zone here it is nine o'clock where the phone is.
        let parts = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day, .hour, .minute], from: time)
        return UNNotificationRequest(
            identifier: "step \(parts.year!)-\(parts.month!)-\(parts.day!)",
            content: content(steps, previews: previews),
            trigger: UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
        )
    }

    /// A locked phone must not show the companies. iOS hides them itself, but not when the user has chosen to see all texts always. It does
    /// not say if the phone is locked at that moment, so the companies are not there at all then (FR-24).
    static func content(_ steps: [StepText], previews: UNShowPreviewsSetting) -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        content.categoryIdentifier = category
        content.sound = .default
        content.userInfo = [Self.steps: steps.map(\.id)]
        if previews == .always {
            content.body = words(.reminderLocked)
        } else if let only = steps.first, steps.count == 1 {
            content.title = words(.reminderTitle(words(only.status), only.name))
            content.body = only.title.map { words(.reminderText($0)) } ?? words(.reminderToday)
        } else {
            content.title = words(.reminderTitles(steps.count))
            content.body = steps.map(\.name).joined(separator: ", ")
        }
        return content
    }

    /// The words on a locked phone.
    private static var stepCategory: UNNotificationCategory {
        UNNotificationCategory(
            identifier: category, actions: [], intentIdentifiers: [], hiddenPreviewsBodyPlaceholder: words(.reminderLocked)
        )
    }
}

/// What a notification says about one step.
struct StepText: Sendable {
    let id: String
    let status: LocalizedStringResource
    let name: String
    /// It is here only when the company is above it.
    let title: String?

    init(_ step: ApplicationSummary) {
        self.init(id: step.id, status: step.application.status, company: step.vacancy.company, title: step.vacancy.title)
    }

    init(id: String, status: ApplicationStatus, company: String?, title: String?) {
        self.id = id
        self.status = status.title
        name = company ?? title ?? words(.analysisNoTitle)
        self.title = company == nil ? nil : title
    }
}
