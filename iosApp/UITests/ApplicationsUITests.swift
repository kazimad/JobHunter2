import XCTest

/// Spec 003, the list.
final class ApplicationsUITests: AppTestCase {
    func testTheSectionsSayWhatToDoToday() {
        server.save(criteria: FakeServer.criteria)
        add("today", FakeServer.fit, "Today Company", FakeServer.application("applied", step: FakeServer.day(0)))
        add("stop", FakeServer.stop, "Stop Company")
        add("clarify", FakeServer.clarify, "Clarify Company")
        add("page", FakeServer.blocked, nil)
        add("active", FakeServer.fit, "Active Company", FakeServer.application("interview", step: FakeServer.day(3)))
        add("finished", FakeServer.fit, "Finished Company", FakeServer.application("rejected"))
        add("offer", FakeServer.stop, "Offer Company", FakeServer.application("offer", step: FakeServer.day(5)))
        open()
        see("Сегодня, 1")
        see("Решаю, 3")
        for words in ["сегодня", "Стоп-факторы: 2", "Нужно уточнить", "Сайт не отдал страницу", "jobs.example.com", "Собеседование"] { see(words) }
        // AC-43: after the decision the verdict is not news any more, the date is.
        let day = Calendar.current.date(byAdding: .day, value: 5, to: .now)!.formatted(.dateTime.day().month(.wide).locale(Locale(identifier: "ru_RU")))
        see("Оффер, \(day)")
        XCTAssertFalse(element("Finished Company").exists)
        element("Завершены").tap()
        see("Finished Company")
        see("Отказ")
    }

    func testWithoutApplicationsTheScreenExplainsWhatToDo() {
        open()
        see("Поделитесь первой вакансией")
        tap("Вставить текст")
        XCTAssert(app.navigationBars["Новая вакансия"].waitForExistence(timeout: 5))
        tap("Отмена")
        // A new vacancy from another phone.
        server.add("v1", FakeServer.clarify)
        openAgain()
        see("Nordic Pay")
        app.buttons["Добавить"].tap()
        XCTAssert(app.navigationBars["Новая вакансия"].waitForExistence(timeout: 5))
    }

    /// AC-42, AC-43 and FR-25: the train goes into a tunnel.
    func testWithoutANetworkTheListAndTheOpenedAnalysisAreThere() {
        server.save(criteria: FakeServer.criteria)
        add("opened", FakeServer.stop, "Opened Company")
        add("other", FakeServer.clarify, "Other Company")
        open()
        element("Opened Company").tap()
        see("Стоп-факторы: 2")
        server.stop()
        openAgain()
        see("Нет связи с сервером. Обновлено")
        // AC-44: a gesture without a network takes nothing away.
        element("Opened Company").press(forDuration: 0.05, thenDragTo: app.tabBars.firstMatch)
        see("Нет связи с сервером. Обновлено")
        see("Other Company")
        element("Opened Company").tap()
        see("Стоп-факторы: 2")
        see("Гибрид")
        back()
        element("Other Company").tap()
        // This Mac has a network, so the app sees a silent server here, and not a tunnel.
        see("Сервер не отвечает. Проверьте интернет.")
        back()
        // The network is back, and a gesture brings the news.
        XCTAssertNoThrow(try server.start(port: server.port))
        server.remove("other")
        add("news", FakeServer.fit, "News Company")
        element("Opened Company").press(forDuration: 0.05, thenDragTo: app.tabBars.firstMatch)
        see("News Company")
        seeNo("Other Company")
        seeNo("Нет связи с сервером")
    }

    /// AC-56: the app does not know if there are applications.
    func testAListThatWasNeverLoaded() {
        server.stop()
        open()
        see("Сервер не отвечает")
        XCTAssertFalse(element("Поделитесь первой вакансией").exists)
        XCTAssertNoThrow(try server.start(port: server.port))
        tap("Попробовать ещё раз")
        see("Поделитесь первой вакансией")
    }

    /// AC-52.
    func testAVacancyThatTheServerHasIsInTheList() {
        open()
        server.answerNew(FakeServer.clarify, afterQuestions: 100)
        tap("Вставить текст")
        type(FakeServer.text, into: "Ссылка или текст вакансии")
        tap("Разобрать")
        see("Разбираю вакансию")
        server.stop()
        back()
        see("Решаю, 1")
        XCTAssert(app.buttons.matching(NSPredicate(format: "label ENDSWITH %@", "Разбираю")).firstMatch.waitForExistence(timeout: 5))
    }

    /// AC-38.
    func testAnotherLanguageOfThePhoneMeansEnglish() {
        open(session: nil, language: "de")
        see("Sign in to JobHunter")
    }

    /// NFR-2: a long list opens and scrolls.
    func testFiveHundredApplications() {
        for index in 1 ... 500 { add("v\(index)", FakeServer.clarify, "Company \(index).") }
        open()
        see("Решаю, 500")
        for _ in 1 ... 3 { app.swipeUp(velocity: .fast) }
        XCTAssertFalse(element("Company 500.").exists)
    }

    private func add(_ id: String, _ vacancy: [String: Any], _ company: String?, _ application: [String: Any]? = nil) {
        let more: [String: Any?] = ["company": company, "application": application]
        server.add(id, vacancy.merging(more.compactMapValues { $0 }) { $1 })
    }
}
