import XCTest

/// The first start and spec 005 on an iPhone. The window of Google is not here: it needs a real account.
final class SignInUITests: AppTestCase {
    /// Spec 004, the first start. Then the session is on the phone, and the next start needs no sign-in.
    func testANewPersonSignsInAndFillsTheCriteria() {
        open(session: nil, google: "anna")
        see("Войдите в JobHunter")
        tap("Войти через Google")
        see("Ваши критерии")
        fillTheCriteria()
        app.buttons["Сохранить"].tap()
        // AC-35: the first form closes itself.
        see("Поделитесь первой вакансией")
        XCTAssertNotNil(server.savedProfile?["criteria"])
        server.add("v1", FakeServer.clarify)
        openAgain()
        see("Nordic Pay")
        XCTAssertFalse(element("Войдите в JobHunter").exists)
    }

    /// AC-36: closing the window is not an error.
    func testAClosedWindowOfGoogleIsNotAnError() {
        open(session: nil, google: "")
        tap("Войти через Google")
        XCTAssert(app.buttons["google"].waitForExistence(timeout: 5))
        XCTAssertFalse(element("Войти не получилось").exists)
        XCTAssert(app.buttons["google"].isEnabled)
    }

    /// AC-11: every reason has its words, and the button works after it.
    func testEveryRefusalHasItsWords() {
        open(session: nil, google: "anna")
        for (status, code, words) in [
            (403, "not_invited", "Этого аккаунта нет в списке приглашённых"), (429, "too_many_requests", "Слишком много попыток"),
            (503, "unavailable", "Войти не получилось. Проверьте сеть"), (401, "unauthorized", "Войти не получилось. Попробуйте ещё раз"),
        ] {
            server.answer { $0.path == "/sign-in" ? (status, ["code": code], [:]) : nil }
            tap("Войти через Google")
            see(words)
        }
        server.answer(nil)
        tap("Войти через Google")
        see("Ваши критерии")
    }

    /// AC-14…AC-16: what is not sent yet is not lost without a question.
    func testASignOutAsksAboutTheUnsent() {
        server.save(criteria: FakeServer.criteria)
        server.add("v1", FakeServer.clarify)
        open(google: "anna")
        element("Nordic Pay").tap()
        see("Нужно уточнить")
        server.stop()
        tap("Отметить отклик")
        see("Отклик отправлен")
        back()
        for number in 1 ... 2 {
            app.buttons["Добавить"].tap()
            type("https://jobs.example.com/\(number)", into: "Ссылка или текст вакансии")
            tap("Разобрать")
            see("Сервер не отвечает")
            back()
        }
        app.tabBars.buttons["Профиль"].tap()
        tap("Выйти")
        see("Отправлено не всё")
        // AC-17.
        see("Это есть только на телефоне: 2 вакансии, 1 изменение.")
        app.alerts.buttons["Отмена"].tap()
        tap("Выйти")
        app.alerts.buttons["Выйти и удалить"].tap()
        see("Войдите в JobHunter")
        back()
        see("Вы не вошли в аккаунт")
        XCTAssertFalse(element("Nordic Pay").exists)
    }

    /// Not only the first time, and also from the question about what is not sent.
    func testEverySignOutOpensTheSignIn() {
        server.save(criteria: FakeServer.criteria)
        server.answer { $0.method == "POST" && $0.path == "/vacancies" ? (503, nil, [:]) : nil }
        open(google: "anna")
        for _ in 1 ... 2 {
            tap("Вставить текст")
            type("https://jobs.example.com/android", into: "Ссылка или текст вакансии")
            tap("Разобрать")
            see("Сервер не отвечает")
            back()
            for isAsked in [true, false] {
                app.tabBars.buttons["Профиль"].tap()
                tap("Выйти")
                if isAsked { app.alerts.buttons["Выйти и удалить"].tap() }
                see("Войдите в JobHunter")
                tap("Войти через Google")
                see("Поделитесь первой вакансией")
            }
        }
    }

    /// AC-20: another person, and something of the first one is still on the phone.
    func testAnotherPersonSeesWhatWillBeLost() {
        server.save(criteria: FakeServer.criteria)
        server.add("v1", FakeServer.clarify)
        open(google: "boris")
        element("Nordic Pay").tap()
        see("Нужно уточнить")
        server.answer { $0.headers["authorization"] == "Bearer session-of-anna" ? (401, ["code": "unauthorized"], [:]) : nil }
        tap("Отметить отклик")
        back()
        see("Вход закончился")
        app.buttons["Войти"].tap()
        tap("Войти через Google")
        see("Это другой аккаунт")
        app.alerts.buttons["Отмена"].tap()
        waitUntil("The session of the other person is closed") { !self.server.requests("POST", "/sign-out").isEmpty }
        tap("Войти через Google")
        server.remove("v1")
        server.add("v2", FakeServer.stop)
        app.alerts.buttons["Войти и удалить"].tap()
        // The analysis of the first person is closed, and the list is of the second one.
        see("Bank Example")
        XCTAssertFalse(element("Nordic Pay").exists)
        XCTAssertFalse(app.navigationBars["Вход"].exists)
    }
}
