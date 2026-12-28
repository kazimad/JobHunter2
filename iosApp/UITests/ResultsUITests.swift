import XCTest

/// Spec 003, FR-3, FR-5, FR-7 and FR-8: a vacancy without an analysis says why, and there is a way on.
final class ResultsUITests: AppTestCase {
    /// AC-3, AC-4, AC-39.
    func testEveryResultHasItsWordsAndItsWaysOn() {
        let results: [(status: String, words: String, buttons: [String])] = [
            ("not_a_vacancy", "Это не похоже на вакансию", ["Вставить другой текст", "Удалить"]),
            ("unsupported_language", "Разбираю только английский и польский", ["Вставить другой текст", "Удалить"]),
            ("failed", "Разбор не удался", ["Повторить", "Удалить"]),
            ("a_status_from_the_future", "Обновите приложение, чтобы увидеть результат", ["Удалить"]),
        ]
        for result in results { server.add(result.status, ["status": "failed", "title": "Vacancy \(result.status)", "text": FakeServer.text]) }
        server.add("nameless", FakeServer.clarify)
        server.change("nameless", ["title": nil, "company": nil])
        open()
        see("Вакансия без названия")
        see("jobs.example.com")
        for result in results {
            server.change(result.status, ["status": result.status, "a_field_from_the_future": ["x": 1]])
            element("Vacancy \(result.status)").tap()
            see(result.words)
            for button in result.buttons { XCTAssert(app.buttons[button].exists, "\(button) of \(result.status)") }
            back()
        }
        element("Вакансия без названия").tap()
        see("Что сказано в вакансии")
        XCTAssert(app.staticTexts["Вакансия без названия"].exists)
        see("jobs.example.com")

        // A failed analysis starts again with the same text.
        back()
        server.answerNew(FakeServer.clarify, afterQuestions: 0)
        element("Vacancy failed").tap()
        tap("Повторить")
        see("Нужно уточнить", within: 15)
        XCTAssertEqual(server.requests("PUT", "/vacancies/failed/text").first?.json["text"] as? String, FakeServer.text)
    }

    /// AC-8, AC-9.
    func testEveryReasonOfAPageHasItsWords() {
        let reasons = [
            ("blocked", "Сайт не отдал страницу"), ("forbidden_by_site", "Сайт запрещает программам читать эту страницу"),
            ("not_found", "Страницы нет. Вакансия, скорее всего, закрыта"), ("site_error", "Сайт не ответил"), ("bad_link", "Такого адреса нет"),
            ("unsupported_content", "По ссылке файл, а не страница"), ("too_large", "Страница слишком большая"),
            ("no_text", "На странице нет текста вакансии"), ("a_reason_from_the_future", "Не получилось прочитать страницу"),
        ]
        server.add("page", FakeServer.blocked)
        open()
        for (reason, words) in reasons {
            server.change("page", ["reason": reason])
            element("jobs.example.com").tap()
            see(words)
            XCTAssert(app.textViews["Текст вакансии"].exists, reason)
            XCTAssert(app.buttons["Открыть страницу"].exists, reason)
            XCTAssertEqual(app.buttons["Попробовать ещё раз"].exists, reason == "site_error", reason)
            back()
        }
        server.change("page", ["reason": "site_error"])
        element("jobs.example.com").tap()
        // The real server finds the same vacancy by its link and loads the page again.
        let page = Flag()
        server.answer { request in
            if request.method == "POST" {
                page.isUp = true
                return (202, ["id": "page"], [:])
            }
            return page.isUp && request.path == "/vacancies/page" ? (200, FakeServer.clarify.merging(["id": "page"]) { $1 }, [:]) : nil
        }
        tap("Попробовать ещё раз")
        see("Нужно уточнить", within: 15)
        XCTAssertEqual(server.requests("POST", "/vacancies").first?.json["text"] as? String, "https://jobs.example.com/android")
        XCTAssertEqual(server.ids, ["page"])
    }

    /// AC-49: the text stays in the field until the server takes it.
    func testATextInsteadOfAPageWaitsForTheServer() {
        server.answerNew(FakeServer.clarify, afterQuestions: 0)
        server.add("page", FakeServer.blocked)
        open()
        element("Сайт не отдал страницу").tap()
        see("Откройте вакансию, скопируйте описание")
        type(FakeServer.text, into: "Текст вакансии")
        server.stop()
        tap("Разобрать текст")
        see("Сервер не отвечает. Проверьте интернет.")
        XCTAssertEqual(app.textViews["Текст вакансии"].value as? String, FakeServer.text)
        XCTAssertEqual(server.vacancy("page")?["status"] as? String, "page_unavailable")
        XCTAssertNoThrow(try server.start(port: server.port))
        tap("Разобрать текст")
        see("Нужно уточнить", within: 15)
    }

    /// AC-6: nobody has compared the skills, and the app says so.
    func testAFitWithoutTheSkills() {
        server.add("v1", FakeServer.fit)
        server.change("v1", ["cv_match": nil])
        open()
        openTheVacancy()
        see("Стоп-факторов нет")
        see("Проверены только ваши критерии. Навыки с CV ещё не сравнены.")
        XCTAssertFalse(element("одходит").exists)
    }

    /// AC-4, AC-12: the text stays on the phone, and the user can send it again.
    func testALimitKeepsTheVacancy() {
        open()
        server.answer { $0.method == "POST" ? (429, ["code": "limit_reached"], [:]) : nil }
        tap("Вставить текст")
        type(FakeServer.text, into: "Ссылка или текст вакансии")
        tap("Разобрать")
        see("Лимит на сегодня исчерпан")
        see("Вакансия сохранена на телефоне")
        XCTAssert(app.buttons["Удалить"].exists)
        server.answer(nil)
        tap("Отправить ещё раз")
        see("Нужно уточнить", within: 15)
        let sent = server.requests("POST", "/vacancies").map { $0.json["text"] as? String }
        XCTAssertGreaterThan(sent.count, 1)
        XCTAssertEqual(Set(sent), [FakeServer.text])
    }

    /// AC-14: the server knows this link.
    func testAKnownLinkShowsWhatTheUserDecided() {
        server.add("v1", FakeServer.stop.merging(["application": FakeServer.application("applied", step: FakeServer.day(3))]) { $1 })
        server.answer { $0.method == "POST" ? (200, ["id": "v1"], [:]) : nil }
        open()
        app.buttons["Добавить"].tap()
        type("https://jobs.example.com/android", into: "Ссылка или текст вакансии")
        tap("Разобрать")
        see("Стоп-факторы: 2", within: 15)
        XCTAssertLessThan(element("Отклик отправлен").frame.minY, element("Стоп-факторы: 2").frame.minY)
        XCTAssertEqual(server.ids, ["v1"])
    }

    /// AC-4, AC-57 and FR-25: the phone itself has no network.
    func testWithoutANetwork() {
        server.save(criteria: FakeServer.criteria)
        server.add("v1", FakeServer.clarify.merging(["application": FakeServer.application("applied")]) { $1 })
        open()
        see("Nordic Pay")
        server.stop()
        openAgain(isOffline: true)
        element("Nordic Pay").tap()
        see("Загрузится, когда появится сеть")
        app.buttons["Сменить"].tap()
        app.buttons["Оффер"].tap()
        see("Оффер")
        tap("Добавить заметку")
        type("Salary first", into: "Заметка")
        tap("Сохранить")
        see("Salary first")
        back()
        app.buttons["Добавить"].tap()
        type("https://jobs.example.com/other", into: "Ссылка или текст вакансии")
        tap("Разобрать")
        see("Отправлю, когда появится сеть")
        XCTAssert(app.buttons["Удалить"].exists)
        XCTAssertNoThrow(try server.start(port: server.port))
        openAgain()
        waitUntil("The server has everything") {
            let application = self.server.vacancy("v1")?["application"] as? [String: Any]
            return application?["status"] as? String == "offer" && application?["note"] as? String == "Salary first" && self.server.ids.count == 2
        }
    }
}
