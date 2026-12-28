import XCTest

/// Spec 003, one vacancy.
final class AnalysisUITests: AppTestCase {
    func testAStopShowsTheCriterionTheFactAndTheQuote() {
        server.add("v1", FakeServer.stop)
        open()
        openTheVacancy("Senior Android Developer")
        see("Стоп-факторы: 2")
        see("Вакансия нарушает ваши критерии")
        // One card has the fact, the criterion and the quote of its stop.
        for card in [["Формат работы", "Удалённо", "Ваш критерий, Гибрид", "Цитата: You work remotely from Poland"],
                     ["Занятость", "40 ч в неделю", "до 20 ч в неделю", "Цитата: 40 hours a week"]] {
            let all = NSCompoundPredicate(andPredicateWithSubpredicates: card.map { NSPredicate(format: "label CONTAINS %@", $0) })
            XCTAssert(app.descendants(matching: .any).matching(all).firstMatch.exists, card[0])
        }
        scroll(to: "Есть стоп-фактор, поэтому сравнение не началось само")
        tap("Сравнить с CV")
        see("Сравниваю с CV")
        scroll(to: "Цитаты нет в тексте, проверьте сами")
        // AC-7: nobody has found it, so it is not shown as a quote.
        XCTAssertFalse(element("good English").exists)
        scroll(to: "Прочитанный текст")
        tap("Прочитанный текст")
        see("We build a payment app")
    }

    /// FR-10…FR-16.
    func testADecisionADateAndANote() {
        server.add("v1", FakeServer.clarify)
        open()
        openTheVacancy("Senior Android Developer")
        tap("Отметить отклик")
        see("Через 7 дней после отклика")
        tap("Вернуть")
        XCTAssert(app.buttons["Отметить отклик"].waitForExistence(timeout: 5))
        XCTAssertFalse(element("Через 7 дней после отклика").exists)
        tap("Отметить отклик")
        see("Через 7 дней после отклика")
        XCTAssertEqual(saved("status"), "applied")
        XCTAssertEqual(saved("next_step_on"), FakeServer.day(7))

        app.buttons["Следующий шаг, Изменить"].tap()
        XCTAssert(app.datePickers.firstMatch.waitForExistence(timeout: 5))
        tap("Отмена")
        app.buttons["Следующий шаг, Убрать"].tap()
        see("Выбрать дату следующего шага")
        waitUntil("The server has no date") { self.saved("next_step_on") == nil }

        // Every status can follow every other one.
        app.buttons["Сменить"].tap()
        app.buttons["Собеседование"].tap()
        waitUntil("The server has the status") { self.saved("status") == "interview" }
        tap("Выбрать дату следующего шага")
        app.navigationBars.buttons["Выбрать"].tap()
        see("сегодня")
        waitUntil("The server has the date") { self.saved("next_step_on") == FakeServer.day(0) }

        tap("Добавить заметку")
        type("They call on Monday", into: "Заметка")
        tap("Сохранить")
        see("They call on Monday")
        waitUntil("The server has the note") { self.saved("note") == "They call on Monday" }
    }

    func testTheAnalysisComesByItselfAndCanBeReplaced() {
        server.add("v1", FakeServer.fit)
        open()
        openTheVacancy("Senior Android Developer")
        see("Стоп-факторов нет")
        server.answerNew(FakeServer.stop, afterQuestions: 2)
        tap("Ещё")
        tap("Вставить другой текст")
        type("Too short", into: "Текст вакансии")
        tap("Разобрать текст")
        // The text stays until the server takes it.
        see("Текст слишком короткий")
        type(" " + FakeServer.text, into: "Текст вакансии")
        tap("Разобрать текст")
        see("Разбираю вакансию")
        see("Стоп-факторы: 2", within: 15)
    }

    func testAVacancyIsDeletedOnlyAfterAQuestion() {
        server.add("v1", FakeServer.clarify)
        open()
        openTheVacancy("Senior Android Developer")
        tap("Ещё")
        tap("Удалить")
        see("Удалятся разбор, отклик и заметка")
        app.alerts.buttons["Отмена"].tap()
        XCTAssertEqual(server.ids, ["v1"])
        tap("Ещё")
        tap("Удалить")
        app.alerts.buttons["Удалить"].tap()
        see("Поделитесь первой вакансией")
        XCTAssertEqual(server.ids, [])
    }

    /// Without criteria there is no verdict, and the way to them is here.
    func testWithoutCriteriaThereIsAWayToThem() {
        var vacancy = FakeServer.clarify
        for name in ["verdict", "stop_factors", "questions"] { vacancy[name] = nil }
        server.add("v1", vacancy)
        open()
        openTheVacancy("Senior Android Developer")
        see("Вердикта пока нет")
        tap("Заполнить критерии")
        see("Ваши критерии")
        back()
        see("Вердикта пока нет")
    }

    /// AC-16, AC-17: the user decides, whatever the verdict is.
    func testAStopCanBeSkippedAndAppliedFor() {
        server.add("v1", FakeServer.stop)
        open()
        openTheVacancy("Senior Android Developer")
        tap("Пропустить")
        see("Пропущено")
        waitUntil("The server has the status") { self.saved("status") == "skipped" }
        tap("Вернуть")
        waitUntil("The server has the old status") { self.saved("status") == "deciding" }
        tap("Отметить отклик")
        waitUntil("The server has the status") { self.saved("status") == "applied" }
        let changes = server.requests("PATCH", "/applications/v1").compactMap { $0.json["status"] as? String }
        XCTAssertEqual(changes, ["skipped", "deciding", "applied"])
    }

    /// AC-10: the recruiter reads English, in the order of the screen. The user pastes it, so iOS does not ask.
    func testTheQuestionsAreCopiedInEnglish() {
        server.add("v1", FakeServer.clarify.merging(["questions": ["contract", "rate"]]) { $1 })
        open()
        openTheVacancy()
        see("Какой тип контракта: B2B или трудовой договор?")
        scroll(to: "Скопировать на английском")
        XCTAssertLessThan(element("Какой тип контракта").frame.minY, element("Какая вилка ставки").frame.minY)
        tap("Скопировать на английском")
        see("Скопировано")
        back()
        app.buttons["Добавить"].tap()
        let field = app.textViews["Ссылка или текст вакансии"]
        XCTAssert(field.waitForExistence(timeout: 5))
        field.tap()
        field.press(forDuration: 1.2)
        let paste = app.menuItems.matching(NSPredicate(format: "label IN {'Вставить', 'Paste'}")).firstMatch
        XCTAssert(paste.waitForExistence(timeout: 5))
        paste.tap()
        waitUntil("The questions are in the field") { (field.value as? String)?.contains("?") == true }
        XCTAssertEqual(
            field.value as? String,
            "What type of contract do you offer: B2B or employment?\nWhat is the rate range, per hour or per month?"
        )
    }

    /// AC-13: the words of a stranger are only words.
    func testLinksAndTagsInAVacancyDoNothing() {
        let text = "Apply at https://evil.example.com now. <a href='https://evil.example.com'>Click</a> <script>alert(1)</script>"
        let quote = ["value": "remote", "quote": "<b>remote</b> https://evil.example.com"]
        server.add("v1", FakeServer.clarify.merging([
            "title": "<b>Android</b> https://evil.example.com", "text": text,
            "facts": FakeServer.facts.merging(["work_mode": quote]) { $1 },
        ]) { $1 })
        open()
        element("<b>Android</b>").tap()
        see("Что сказано в вакансии")
        XCTAssert(app.staticTexts["<b>Android</b> https://evil.example.com"].exists)
        XCTAssertEqual(app.links.count, 0)
        scroll(to: "Цитата: <b>remote</b>")
        element("Цитата: <b>remote</b>").tap()
        scroll(to: "Прочитанный текст")
        tap("Прочитанный текст")
        XCTAssert(app.staticTexts[text].waitForExistence(timeout: 5))
        XCTAssertEqual(app.links.count, 0)
        app.staticTexts[text].tap()
        XCTAssertEqual(app.state, .runningForeground)
        XCTAssertFalse(XCUIApplication(bundleIdentifier: "com.apple.mobilesafari").wait(for: .runningForeground, timeout: 2))
    }

    /// AC-11: nobody sees the screen, so there are no requests.
    func testAnAnalysisGoesOnWithoutTheApp() {
        server.add("v1", ["status": "processing", "text": FakeServer.text, "title": "Android"])
        open()
        element("Android").tap()
        see("Разбираю вакансию")
        leave(for: 3)
        let before = server.requests("GET", "/vacancies/v1").count
        RunLoop.current.run(until: .now + 5)
        XCTAssertEqual(server.requests("GET", "/vacancies/v1").count, before)
        server.change("v1", FakeServer.stop.mapValues { $0 })
        app.activate()
        see("Стоп-факторы: 2")
    }

    private func saved(_ name: String) -> String? { (server.vacancy("v1")?["application"] as? [String: Any])?[name] as? String }
}
