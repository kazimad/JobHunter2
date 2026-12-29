import XCTest

/// Spec 002, section 10: the window "Share" over Safari, with a page of this test. The window gets no variables from a test, so the server
/// has the address from Debug.xcconfig.
final class ShareUITests: AppTestCase {
    override var port: UInt16 { 8080 }

    /// The window has the language of the phone, and a test cannot change it.
    private let isRussian = Locale.preferredLanguages.first?.hasPrefix("ru") == true
    private let safari = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")

    /// The process of the last window can be alive. It has the files of the last test open, and the clean start deletes them.
    override func setUp() async throws {
        safari.terminate()
        try await super.setUp()
    }

    /// AC-30, AC-46: two taps, then the browser again. The app sees the vacancy without a gesture.
    func testAVacancyFromSafariInTwoTaps() {
        server.save(criteria: FakeServer.criteria)
        open()
        see("Поделитесь первой вакансией")
        share()
        seeInTheWindow("Нужно уточнить", "Needs clarification", within: 20)
        XCTAssertEqual(server.ids.count, 1)
        // Without a selected text Safari adds the title of the page.
        XCTAssertEqual(server.requests("POST", "/vacancies").first?.json["text"] as? String, "Android at Nordic Pay\n" + server.url + "/jobs/android")
        // AC-47.
        tapInTheWindow("Отметить отклик", "Mark as applied")
        seeInTheWindow("Через 7 дней после отклика", "7 days after the application")
        let application = server.vacancy("vacancy-1")?["application"] as? [String: Any]
        XCTAssertEqual(application?["status"] as? String, "applied")
        XCTAssertEqual(application?["next_step_on"] as? String, FakeServer.day(7))
        closeTheWindow()
        XCTAssertEqual(safari.state, .runningForeground)
        app.activate()
        see("Nordic Pay")
        see("Отклик отправлен")
    }

    /// AC-42 and AC-45: the window is closed, the analysis goes on, and the next "Share" shows the next vacancy.
    func testTheAnalysisGoesOnAfterTheWindow() {
        server.save(criteria: FakeServer.criteria)
        open()
        see("Поделитесь первой вакансией")
        server.answerNew(FakeServer.clarify, afterQuestions: 1000)
        share()
        seeInTheWindow("Разбираю вакансию", "Reading the vacancy")
        closeTheWindow()
        server.change("vacancy-1", FakeServer.clarify.mapValues { $0 })
        app.activate()
        see("Нужно уточнить")
        XCTAssertEqual(server.requests("POST", "/vacancies").count, 1)

        server.answerNew(FakeServer.stop, afterQuestions: 0)
        share("second")
        seeInTheWindow("Стоп-факторы: 2", "2 dealbreakers", within: 20)
        seeInTheWindow("Bank Example", "Bank Example")
        closeTheWindow()
        app.activate()
        see("Bank Example")
        see("Nordic Pay")
        XCTAssertEqual(server.requests("POST", "/vacancies").count, 2)
    }

    /// AC-21, with the real menu of Safari. For a selection it gives only the text, without the link. One word is too short for a vacancy.
    func testASelectedText() {
        open()
        see("Поделитесь первой вакансией")
        openThePage()
        shareTheFirstWord()
        seeInTheWindow("Текст слишком короткий", "The text is too short", within: 20)
        XCTAssertEqual(safari.textViews.firstMatch.value as? String, "Senior")
        XCTAssertEqual(server.requests("POST", "/vacancies").map { $0.json["text"] as? String }, ["Senior"])
    }

    /// AC-40.
    func testATurnAndAnotherAppDoNotSendAgain() {
        defer { XCUIDevice.shared.orientation = .portrait }
        server.save(criteria: FakeServer.criteria)
        open()
        see("Поделитесь первой вакансией")
        share()
        seeInTheWindow("Нужно уточнить", "Needs clarification", within: 20)
        XCUIDevice.shared.orientation = .landscapeLeft
        waitUntil("The screen has turned") { self.safari.frame.width > self.safari.frame.height }
        seeInTheWindow("Нужно уточнить", "Needs clarification")
        XCUIDevice.shared.orientation = .portrait
        leave(for: 1)
        safari.activate()
        seeInTheWindow("Нужно уточнить", "Needs clarification")
        XCTAssertEqual(server.requests("POST", "/vacancies").count, 1)
    }

    /// AC-38: this page is one word of 40 001 characters.
    func testMoreThanAVacancyCanHave() {
        open()
        see("Поделитесь первой вакансией")
        openThePage("long")
        shareTheFirstWord()
        seeInTheWindow("Текст слишком длинный для вакансии", "The text is too long for a vacancy")
        let field = safari.textViews.firstMatch
        XCTAssert(field.exists)
        XCTAssertEqual(field.value as? String ?? "", "")
        XCTAssertEqual(server.requests("POST", "/vacancies").count, 0)
    }

    /// The server does not take the text, so the window has the field (spec 002, FR-1).
    func testATextThatTheServerRefuses() {
        open()
        see("Поделитесь первой вакансией")
        server.answer { $0.method == "POST" ? (400, ["code": "text_too_short"], [:]) : nil }
        share()
        seeInTheWindow("Текст слишком короткий", "The text is too short")
        XCTAssert(safari.textViews.firstMatch.exists)
    }

    /// AC-44.
    func testWithoutASignInTheVacancyWaits() {
        open(session: nil, google: "anna")
        see("Войдите в JobHunter")
        share()
        seeInTheWindow("Откройте JobHunter и войдите", "Open JobHunter and sign in")
        XCTAssertEqual(server.ids, [])
        closeTheWindow()
        app.activate()
        tap("Войти через Google")
        waitUntil("The vacancy is on the server") { self.server.ids.count == 1 }
    }

    /// AC-20, AC-37 and AC-45: the window is closed before the vacancy is on the server.
    func testAVacancyThatWaitedGoesOnce() {
        open()
        see("Поделитесь первой вакансией")
        openThePage()
        server.stop()
        shareThePage()
        seeInTheWindow("Сервер не отвечает", "The server does not answer")
        closeTheWindow()
        XCTAssertNoThrow(try server.start(port: port))
        app.activate()
        see("Nordic Pay", within: 25)
        XCTAssertEqual(server.ids.count, 1)
    }

    /// AC-35.
    func testTheWindowOfTheOldPersonCloses() {
        server.save(criteria: FakeServer.criteria)
        open(google: "boris")
        share()
        seeInTheWindow("Нужно уточнить", "Needs clarification", within: 20)
        app.activate()
        // iOS can lose a tap while one app takes the place of another.
        waitUntil("The profile is open") {
            self.app.tabBars.buttons["Профиль"].tap()
            return self.app.buttons["Выйти"].waitForExistence(timeout: 2)
        }
        tap("Выйти")
        tap("Войти через Google")
        waitUntil("Boris is here") { !self.server.requests("POST", "/sign-in").isEmpty }
        safari.activate()
        seeInTheWindow("Вы не вошли в аккаунт", "You are not signed in")
        XCTAssertFalse(inTheWindow(isRussian ? "Нужно уточнить" : "Needs clarification").exists)
    }

    /// AC-66 when the app is not in the memory. iOS starts it itself, without the language and the server of the
    /// test, so the app looks for the server at the same port as the window does. That is why this test is here.
    func testAStepOpensAClosedApp() {
        server.add("v1", FakeServer.clarify)
        open(notify: "v1")
        allow()
        see("Nordic Pay")
        tapOnTheReminder { app.terminate() }
        see("Nordic Pay")
        XCTAssertFalse(app.tabBars.firstMatch.exists, "It is the list")
        back()
        XCTAssert(app.tabBars.firstMatch.waitForExistence(timeout: 5))
        see("Nordic Pay")
    }

    private func share(_ page: String = "android") {
        openThePage(page)
        shareThePage()
    }

    private func openThePage(_ page: String = "android") {
        XCUIDevice.shared.system.open(URL(string: server.url + "/jobs/" + page)!)
        XCTAssert(safari.webViews.staticTexts.firstMatch.waitForExistence(timeout: 20))
    }

    private func shareThePage() {
        let share = safari.buttons["ShareButton"]
        if !share.waitForExistence(timeout: 3) { safari.buttons["MoreMenuButton"].firstMatch.tap() }
        XCTAssert(share.waitForExistence(timeout: 5), safari.debugDescription)
        share.tap()
        chooseTheApp()
    }

    /// Selects it with a long touch. "Share" is on the second page of the menu.
    private func shareTheFirstWord() {
        let corner = safari.webViews.firstMatch.coordinate(withNormalizedOffset: .zero)
        corner.withOffset(CGVector(dx: 40, dy: safari.webViews.staticTexts.firstMatch.frame.minY + 10)).press(forDuration: 1.5)
        let share = safari.buttons.matching(NSPredicate(format: "label IN {'Share…', 'Поделиться…'}")).firstMatch
        let next = safari.buttons.matching(NSPredicate(format: "label IN {'Next Page', 'Следующая страница'}")).firstMatch
        XCTAssert(next.waitForExistence(timeout: 10), "There is no menu")
        next.tap()
        XCTAssert(share.waitForExistence(timeout: 5), safari.debugDescription)
        share.tap()
        chooseTheApp()
    }

    private func chooseTheApp() {
        let ours = safari.cells["JobHunter"]
        XCTAssert(ours.waitForExistence(timeout: 10), safari.debugDescription)
        ours.tap()
    }

    private func inTheWindow(_ words: String) -> XCUIElement {
        safari.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", words)).firstMatch
    }

    private func seeInTheWindow(
        _ russian: String, _ english: String, within seconds: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line
    ) {
        let words = isRussian ? russian : english
        XCTAssert(inTheWindow(words).waitForExistence(timeout: seconds), "There is no «\(words)»", file: file, line: line)
    }

    private func tapInTheWindow(_ russian: String, _ english: String) { safari.buttons[isRussian ? russian : english].firstMatch.tap() }

    private func closeTheWindow() {
        tapInTheWindow("Готово", "Done")
        XCTAssert(inTheWindow(isRussian ? "Готово" : "Done").waitForNonExistence(timeout: 5))
    }
}
