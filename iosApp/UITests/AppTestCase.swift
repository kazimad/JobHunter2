import XCTest

/// The whole app on the simulator against the fake server. Every class has a server of its own, so they can run at the same time.
@MainActor
class AppTestCase: XCTestCase {
    let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    let server = FakeServer()
    let app = XCUIApplication()

    /// Zero is any free one.
    var port: UInt16 { 0 }

    override func setUp() async throws {
        continueAfterFailure = false
        try server.start(port: port)
    }

    override func tearDown() async throws {
        app.terminate()
        server.stop()
    }

    /// A clean start is a new phone. Without a session nobody has signed in, `google` is who will.
    func open(
        session: String? = FakeServer.session, isClean: Bool = true, google: String? = nil, notify: String? = nil, isOffline: Bool = false,
        language: String = "ru", arguments: [String] = []
    ) {
        app.launchEnvironment = [
            "SERVER_URL": server.url, "SESSION": session, "OWNER": FakeServer.owner, "GOOGLE_ACCOUNT": google, "NOTIFY": notify,
            "CLEAN_START": isClean ? "1" : nil, "OFFLINE": isOffline ? "1" : nil,
        ].compactMapValues { $0 }
        let locale = ["ru": "ru_RU", "en": "en_US", "de": "de_DE"][language]!
        app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", locale] + arguments
        app.launch()
    }

    /// The same phone, as if the user had opened the app again.
    func openAgain(google: String? = nil, isOffline: Bool = false) {
        open(session: nil, isClean: false, google: google, isOffline: isOffline)
    }

    func openTheVacancy(_ company: String = "Nordic Pay") {
        element(company).tap()
        see("Что сказано в вакансии")
    }

    func back() { app.navigationBars.buttons.firstMatch.tap() }

    /// Everything that a form of a new person needs.
    func fillTheCriteria() {
        for name in ["Удалённо", "B2B"] { app.buttons[name].tap() }
        app.buttons.matching(identifier: "До B1").element(boundBy: 0).tap()
        app.swipeUp(velocity: .slow)
        app.buttons.matching(NSPredicate(format: "label == %@", "B2")).element(boundBy: 1).tap()
    }

    /// Something on the screen with these words, whatever it is.
    func element(_ words: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", words)).firstMatch
    }

    func see(_ words: String, within seconds: TimeInterval = 8, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssert(element(words).waitForExistence(timeout: seconds), "There is no «\(words)»", file: file, line: line)
    }

    /// Not only on the screen: the parts under it are there too.
    func scroll(to words: String, file: StaticString = #filePath, line: UInt = #line) {
        for _ in 1 ... 8 {
            // The buttons at the bottom are over the content.
            let element = element(words)
            if element.exists, element.frame.maxY < app.frame.height * 0.8 { return }
            app.swipeUp(velocity: .slow)
        }
        see(words, file: file, line: line)
    }

    /// The app is not on the screen for a while.
    func leave(for seconds: TimeInterval) {
        XCUIDevice.shared.press(.home)
        RunLoop.current.run(until: .now + seconds)
    }

    func seeNo(_ words: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssert(element(words).waitForNonExistence(timeout: 5), "There is still «\(words)»", file: file, line: line)
    }

    func tap(_ name: String, file: StaticString = #filePath, line: UInt = #line) {
        let button = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
        XCTAssert(button.waitForExistence(timeout: 8), "There is no button «\(name)»", file: file, line: line)
        button.tap()
    }

    func type(_ text: String, into field: String) {
        let field = app.textViews[field].firstMatch
        XCTAssert(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText(text)
    }

    func waitUntil(_ words: String, file: StaticString = #filePath, line: UInt = #line, _ isTrue: () -> Bool) {
        let end = Date.now + 10
        while !isTrue(), Date.now < end { RunLoop.current.run(until: .now + 0.1) }
        XCTAssert(isTrue(), words, file: file, line: line)
    }

    /// The second button allows it. A phone that has said yes does not ask again.
    func allow() {
        let question = springboard.alerts.firstMatch
        if question.waitForExistence(timeout: 2) { question.buttons.element(boundBy: 1).tap() }
    }

    func tapOnTheReminder(before: () -> Void = {}) {
        let banner = springboard.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Reminder of a test'")).firstMatch
        // A simulator that has just started can lose the question and the first notifications.
        for _ in 1 ... 3 where !banner.exists {
            app.activate()
            allow()
            XCUIDevice.shared.press(.home)
            _ = banner.waitForExistence(timeout: 8)
        }
        XCTAssert(banner.exists, "There is no notification")
        before()
        banner.tap()
        XCTAssert(app.wait(for: .runningForeground, timeout: 10))
    }
}

/// Something that an answer of the server remembers. All answers come one after another.
final class Flag: @unchecked Sendable {
    var isUp = false
}
