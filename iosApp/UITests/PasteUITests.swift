import XCTest

/// Spec 002 without the window "Share".
final class PasteUITests: AppTestCase {
    private static let link = "https://jobs.example.com/android"

    func testATextBecomesAnAnalysis() {
        server.save(criteria: FakeServer.criteria)
        open()
        paste(FakeServer.text)
        see("Нужно уточнить", within: 15)
        XCTAssertEqual(server.requests("POST", "/vacancies").first?.json["text"] as? String, FakeServer.text)
        back()
        see("Nordic Pay")
    }

    /// AC-20 and AC-37: the vacancy waits on the phone, also when the app is closed, and goes once.
    func testAVacancyWaitsForTheServer() {
        open()
        see("Поделитесь первой вакансией")
        server.stop()
        paste(Self.link)
        see("Сервер не отвечает")
        see("Приложение повторит само")
        openAgain()
        see(Self.link)
        XCTAssertNoThrow(try server.start(port: server.port))
        openAgain()
        see("Nordic Pay", within: 20)
        XCTAssertEqual(server.ids.count, 1)
    }

    /// AC-21: only the user can correct the text.
    func testAShortTextComesBackToTheField() {
        open()
        paste("Android developer")
        see("Текст слишком короткий. Его можно дополнить.")
        XCTAssertEqual(app.textViews.firstMatch.value as? String, "Android developer")
        tap("Удалить")
        see("Вернуть её текст нельзя")
        app.alerts.buttons["Удалить"].tap()
        see("Поделитесь первой вакансией")
        XCTAssertEqual(server.ids, [])
    }

    /// Spec 005, FR-14: nothing is lost without a session.
    func testAVacancyWaitsForTheSignIn() {
        open(session: nil, google: "anna")
        see("Войдите в JobHunter")
        back()
        app.buttons["Добавить"].tap()
        type(Self.link, into: "Ссылка или текст вакансии")
        tap("Разобрать")
        see("Она уйдёт сразу после входа")
        XCTAssertEqual(server.requests("POST", "/vacancies").count, 0)
        app.buttons["Войти"].tap()
        tap("Войти через Google")
        see("Ваши критерии")
        waitUntil("The vacancy is on the server") { self.server.ids.count == 1 }
    }

    private func paste(_ text: String) {
        tap("Вставить текст")
        type(text, into: "Ссылка или текст вакансии")
        tap("Разобрать")
    }
}
