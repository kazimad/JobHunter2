import Client
import Foundation
@testable import JobHunter2
import Phone
import Testing
import UserNotifications

/// The way from a date on the server to the plan inside iOS.
@Suite(.serialized)
@MainActor
struct ReminderPlanTests {
    private let phone: TestPhone
    private let notice = StepNotification()
    private let center = UNUserNotificationCenter.current()

    init() async throws {
        phone = try TestPhone()
        // Without a permission iOS takes nothing. This kind needs no answer of the user.
        _ = try await center.requestAuthorization(options: [.alert, .sound, .provisional])
        center.removeAllPendingNotificationRequests()
    }

    /// AC-72.
    @Test func iosGetsTheNearestDaysOnly() async throws {
        for index in 1 ... 70 { add("v\(index)", day: index) }
        let list = phone.list(phone.client(notice: notice))
        #expect(await planned { $0.count == StepNotification.limit })
        // AC-32, AC-71: what a locked phone shows instead of the company.
        let categories = await center.notificationCategories()
        let kinds = await Set(center.pendingNotificationRequests().map(\.content.categoryIdentifier))
        #expect(kinds.count == 1)
        #expect(categories.first { kinds.contains($0.identifier) }?.hiddenPreviewsBodyPlaceholder == words(.reminderLocked))
        let days = await center.pendingNotificationRequests().compactMap { ($0.trigger as? UNCalendarNotificationTrigger)?.nextTriggerDate() }
        #expect(days.count == StepNotification.limit)
        #expect(try #require(days.max()) < .now + 86400 * 65)

        // Some of them are over, and the app is open again: the next days come into the plan.
        for index in 1 ... 6 { phone.server.remove("v\(index)") }
        list.model.onIntent(intent: ApplicationsIntent.Refresh.shared)
        #expect(await planned { requests in
            requests.count == StepNotification.limit && requests.contains { Self.ids($0) == ["v70"] }
        })
    }

    /// AC-73.
    @Test func ofTwoStepsOneIsLeft() async throws {
        add("v1", day: 1)
        add("v2", day: 1)
        let client = phone.client(notice: notice)
        let list = phone.list(client)
        #expect(await planned { $0.count == 1 && Set(Self.ids($0[0])) == ["v1", "v2"] })
        let analysis = Live(client.analysis(vacancyId: "v1")) { $0.state }
        #expect(await wait { analysis.state.summary != nil })
        analysis.model.onIntent(intent: AnalysisIntent.Delete.shared)
        #expect(await planned { $0.count == 1 && Self.ids($0[0]) == ["v2"] })
        withExtendedLifetime(list) {}
    }

    /// AC-74.
    @Test func aDateThatIsGoneOnTheServerIsGoneHere() async throws {
        add("v1", day: 3)
        let list = phone.list(phone.client(notice: notice))
        #expect(await planned { $0.count == 1 })
        phone.server.remove("v1")
        phone.server.add("v1", FakeServer.clarify)
        list.model.onIntent(intent: ApplicationsIntent.Refresh.shared)
        #expect(await planned(\.isEmpty))
    }

    /// AC-74: the same for a notification that is on the screen already.
    @Test func aDateThatIsGoneTakesItsNotificationAway() async throws {
        add("v1", day: 0)
        let list = phone.list(phone.client(notice: notice))
        #expect(await wait { list.state.sections?.first?.kind == .TODAY })
        let show = ShowInTheList()
        center.delegate = show
        defer { withExtendedLifetime(show) { center.delegate = nil } }
        center.removeAllDeliveredNotifications()
        let step = StepText(id: "v1", status: .APPLIED, company: "Nordic Pay", title: nil)
        let content = StepNotification.content([step], previews: .whenAuthenticated)
        try await center.add(UNNotificationRequest(identifier: "step today", content: content, trigger: nil))
        #expect(await shown { $0.count == 1 })
        phone.server.remove("v1")
        phone.server.add("v1", FakeServer.clarify)
        list.model.onIntent(intent: ApplicationsIntent.Refresh.shared)
        #expect(await shown(\.isEmpty))
    }

    /// AC-30.
    @Test func aMovedDateLeavesNothingOnTheOldDay() async throws {
        add("v1", day: 2)
        let client = phone.client(notice: notice)
        let list = phone.list(client)
        #expect(await planned { $0.count == 1 })
        let old = await center.pendingNotificationRequests().first?.identifier
        let analysis = Live(client.analysis(vacancyId: "v1")) { $0.state }
        #expect(await wait { analysis.state.summary != nil })
        let day = LocalDate.of(.now + 86400 * 9)
        analysis.model.onIntent(intent: AnalysisIntent.ChangeStep(date: day))
        #expect(await planned { $0.count == 1 && $0[0].identifier != old })
        withExtendedLifetime(list) {}
    }

    /// AC-64: nine o'clock is over today.
    @Test func aStepForTodayComesWithoutANotification() async throws {
        add("v1", day: 0)
        let list = phone.list(phone.client(notice: notice))
        #expect(await wait { list.state.sections?.first?.kind == .TODAY })
        try await Task.sleep(for: .milliseconds(300))
        await notice.settled()
        let isMorning = Calendar.current.component(.hour, from: .now) < 9
        #expect(await center.pendingNotificationRequests().count == (isMorning ? 1 : 0))
    }

    /// AC-63: what is on the screen of the phone already.
    @Test func aNotificationLosesTheStepsThatAreOver() async throws {
        add("v1", day: 0)
        add("v2", day: 0)
        let list = phone.list(phone.client())
        #expect(await wait { list.state.sections?.first?.rows.count == 2 })
        let steps = (list.state.sections?.first?.rows ?? []).compactMap { row in
            if case let .saved(it) = row.sealedType() { it.value.summary } else { nil }
        }
        // The app is open during a test, and iOS asks it what to do.
        let show = ShowInTheList()
        center.delegate = show
        defer { withExtendedLifetime(show) { center.delegate = nil } }
        center.removeAllDeliveredNotifications()
        let content = StepNotification.content(steps.map(StepText.init), previews: .whenAuthenticated)
        try await center.add(UNNotificationRequest(identifier: "step today", content: content, trigger: nil))
        #expect(await shown { $0.count == 1 })
        notice.keep(steps: steps.filter { $0.id == "v2" })
        #expect(await shown { $0.count == 1 && Self.ids($0[0]) == ["v2"] })
        notice.keep(steps: [])
        #expect(await shown(\.isEmpty))
    }

    private func shown(_ isRight: ([UNNotificationRequest]) -> Bool) async -> Bool {
        for _ in 0 ..< 60 {
            await notice.settled()
            if await isRight(center.deliveredNotifications().map(\.request)) { return true }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return false
    }

    private func add(_ id: String, day: Int) {
        phone.server.add(id, FakeServer.clarify.merging(["application": FakeServer.application("applied", step: FakeServer.day(day))]) { $1 })
    }

    private func planned(_ isRight: ([UNNotificationRequest]) -> Bool) async -> Bool {
        for _ in 0 ..< 100 {
            await notice.settled()
            if await isRight(center.pendingNotificationRequests()) { return true }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return false
    }

    private static func ids(_ request: UNNotificationRequest) -> [String] { request.content.userInfo[StepNotification.steps] as? [String] ?? [] }
}

private final class ShowInTheList: NSObject, UNUserNotificationCenterDelegate {
    func userNotificationCenter(_: UNUserNotificationCenter, willPresent _: UNNotification) async -> UNNotificationPresentationOptions { [.list] }
}
