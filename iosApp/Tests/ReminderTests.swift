import Contract
import Foundation
@testable import JobHunter2
import Testing
import UserNotifications

/// Spec 003, section 10: iOS keeps the plan and shows the notifications by itself.
@Suite(.serialized)
@MainActor
struct ReminderTests {
    private static let one = StepText(id: "v1", status: .APPLIED, company: "Nordic Pay", title: "Android Developer")
    private static let two = StepText(id: "v2", status: .INTERVIEW, company: "Bank Example", title: "Kotlin Developer")

    /// AC-71.
    @Test func oneStepSaysTheCompanyAndTheTitle() {
        let content = StepNotification.content([Self.one], previews: .whenAuthenticated)
        #expect(content.title == words(.reminderTitle(words(.statusApplied), "Nordic Pay")))
        #expect(content.body == words(.reminderText("Android Developer")))
        #expect(content.userInfo[StepNotification.steps] as? [String] == ["v1"])
        // The words for a locked phone are in the category.
        #expect(!content.categoryIdentifier.isEmpty)
    }

    @Test func aStepWithoutACompanyOrATitle() {
        let titled = StepNotification.content([StepText(id: "v", status: .OFFER, company: nil, title: "Android Developer")], previews: .never)
        #expect(titled.title == words(.reminderTitle(words(.statusOffer), "Android Developer")))
        #expect(titled.body == words(.reminderToday))
        let empty = StepNotification.content([StepText(id: "v", status: .OFFER, company: nil, title: nil)], previews: .never)
        #expect(empty.title == words(.reminderTitle(words(.statusOffer), words(.analysisNoTitle))))
    }

    @Test func severalStepsAreOneNotification() {
        let content = StepNotification.content([Self.one, Self.two], previews: .whenAuthenticated)
        #expect(content.title == words(.reminderTitles(2)))
        #expect(content.body == "Nordic Pay, Bank Example")
    }

    /// AC-70: a locked phone would show everything then.
    @Test func whenTextsAreAlwaysVisibleThereIsNoCompany() {
        for steps in [[Self.one], [Self.one, Self.two]] {
            let content = StepNotification.content(steps, previews: .always)
            #expect(content.title.isEmpty)
            #expect(content.body == words(.reminderLocked))
        }
    }

    /// Nine o'clock is where the phone is on that day, so the plan has no time zone (FR-21).
    @Test func aDayHasOneRequestAtNine() throws {
        let day = try #require(Calendar.current.date(from: DateComponents(year: 2027, month: 3, day: 4, hour: 9)))
        let request = StepNotification.request(day, [Self.one], previews: .never)
        let trigger = try #require(request.trigger as? UNCalendarNotificationTrigger)
        #expect(trigger.dateComponents == DateComponents(year: 2027, month: 3, day: 4, hour: 9, minute: 0))
        #expect(!trigger.repeats)
        #expect(request.identifier == "step 2027-3-4")
    }
}
