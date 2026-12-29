import XCTest

/// Spec 003, FR-20 and FR-23. When a notification comes and what it says is in the unit tests: iOS shows it by itself, at nine o'clock.
final class ReminderUITests: AppTestCase {
    /// iOS asks once for a phone, so the question is only there on a new one.
    func testTheFirstDateAsksForNotifications() {
        server.add("v1", FakeServer.clarify)
        open()
        element("Nordic Pay").tap()
        see("Нужно уточнить")
        XCTAssertFalse(springboard.alerts.firstMatch.waitForExistence(timeout: 1), "There is no date yet")
        tap("Отметить отклик")
        allow()
        let day = Calendar.current.date(byAdding: .day, value: 7, to: .now)!
        see("Напомню \(day.formatted(.dateTime.day().month(.wide).locale(Locale(identifier: "ru_RU"))))")

        // AC-67: nine o'clock is over, so there is nothing to wait for today.
        app.buttons["Следующий шаг, Убрать"].tap()
        tap("Выбрать дату следующего шага")
        app.navigationBars.buttons["Выбрать"].tap()
        see(Calendar.current.component(.hour, from: .now) < 9 ? "Напомню сегодня" : "Следующий шаг сегодня")
    }

    /// AC-66, and nothing is lost of what the user was doing.
    func testOneStepOpensItsAnalysisOverTheOpenScreen() {
        server.add("v1", FakeServer.clarify)
        open(notify: "v1")
        allow()
        see("Nordic Pay")
        app.tabBars.buttons["Профиль"].tap()
        tap("Приватность")
        tapOnTheReminder()
        see("Спросите рекрутера")
        back()
        XCTAssert(app.navigationBars["Приватность"].waitForExistence(timeout: 5))
    }

    func testSeveralStepsOpenTheList() {
        server.add("v1", FakeServer.clarify)
        server.add("v2", FakeServer.stop)
        open(notify: "v1,v2")
        allow()
        element("Nordic Pay").tap()
        see("Спросите рекрутера")
        tapOnTheReminder()
        see("Bank Example")
    }
}
