import XCTest

/// Spec 006, the comparison with the CV on the screen of a vacancy.
final class SkillsUITests: AppTestCase {
    /// AC-35: the must first, every answer has its word, and a touch opens the quotes.
    func testTheSkills() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017. Compose in one app. KMP library")
        server.add("v1", FakeServer.fit)
        open()
        openTheVacancy()
        see("Обязательные: 1 есть, 1 частично, 1 нет")
        see("Желательные: 1 из 1")
        // AC-36.
        see("Стоп-факторов нет")
        for words in ["Навыки с CV ещё не сравнены", "одходит", "CV изменилось"] { XCTAssertFalse(element(words).exists, words) }
        scroll(to: "payments")
        let pluses = app.buttons.matching(NSPredicate(format: "label == %@", "Желательные")).firstMatch
        let rows = ["five years with Kotlin, Есть", "Jetpack Compose, Частично", "payments, Нет в CV"].map { element($0) } + [pluses]
        for (row, next) in zip(rows, rows.dropFirst()) {
            XCTAssert(row.exists && next.exists)
            XCTAssertLessThan(row.frame.minY, next.frame.minY)
        }
        rows[1].tap()
        see("Compose in one app")
        XCTAssertFalse(element("Kotlin Multiplatform").exists)
        pluses.tap()
        scroll(to: "Kotlin Multiplatform, Есть")
        element("Kotlin Multiplatform, Есть").tap()
        scroll(to: "Цитата: KMP library")
        see("Цитата: Experience with Kotlin Multiplatform is a plus")
    }

    /// AC-34, AC-37, AC-41.
    func testEveryStateHasItsWordsAndItsButton() {
        server.save(criteria: FakeServer.criteria)
        let done = FakeServer.fit["cv_match"] as? [String: Any] ?? [:]
        let requirements = done["requirements"] ?? []
        let missing = ["importance": "must", "answer": "missing", "vacancy_quote": "payments"]
        let states: [(match: [String: Any]?, words: [String], button: String?)] = [
            (["status": "processing"], ["Сравниваю с CV"], nil),
            (["status": "not_started", "reason": "limit_reached", "limit_opens_at": FakeServer.time(3600)], ["Он откроется"], "Сравнить с CV"),
            (["status": "not_started", "reason": "not_requested"], ["Сравнения с CV ещё не было"], "Сравнить с CV"),
            (["status": "not_started", "reason": "a_reason_from_the_future"], ["Сравнения с CV ещё не было"], "Сравнить с CV"),
            (["status": "failed"], ["Сравнить не получилось"], "Повторить"),
            // The old answers stay (AC-41).
            (["status": "failed", "outdated": true, "requirements": requirements],
             ["Сравнить не получилось", "CV изменилось после сравнения", "Обязательные: 1 есть, 1 частично, 1 нет"], "Повторить"),
            (done.merging(["outdated": true]) { $1 }, ["CV изменилось после сравнения"], "Сравнить заново"),
            (["status": "done", "requirements": [Any]()], ["Вакансия не называет требований"], nil),
            (["status": "done", "requirements": [missing]], ["Обязательные: 1 нет"], nil),
            (nil, [], nil),
            (["status": "not_started", "reason": "no_cv"], ["Добавьте CV, чтобы сравнить навыки"], "Добавить CV"),
        ]
        server.add("v1", FakeServer.fit)
        open()
        let buttons = ["Сравнить с CV", "Повторить", "Сравнить заново", "Добавить CV"]
        for (match, words, button) in states {
            server.change("v1", ["cv_match": match])
            openTheVacancy()
            words.forEach { see($0) }
            for name in buttons { XCTAssertEqual(app.buttons[name].exists, name == button, "\(name) of \(match ?? [:])") }
            if match == nil { XCTAssertFalse(element("Навыки").exists && !element("Навыки с CV").exists) }
            if button != "Добавить CV" { back() }
        }
        tap("Добавить CV")
        see("Текст без контактов уходит в Claude, модель компании Anthropic")
    }

    /// AC-38: it comes by itself, and a screen that nobody sees asks for nothing.
    func testTheResultComesByItself() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        server.add("v1", FakeServer.fit)
        server.change("v1", ["cv_match": ["status": "processing"]])
        open()
        openTheVacancy()
        see("Сравниваю с CV")
        let questions = { self.server.requests("GET", "/vacancies/v1").count }
        leave(for: 3)
        let before = questions()
        RunLoop.current.run(until: .now + 5)
        XCTAssertEqual(questions(), before)
        app.activate()
        see("Сравниваю с CV")
        server.change("v1", ["cv_match": FakeServer.fit["cv_match"]])
        see("Обязательные: 1 есть, 1 частично, 1 нет")
        seeNo("Сравниваю с CV")
        back()
        let last = questions()
        RunLoop.current.run(until: .now + 4)
        XCTAssertEqual(questions(), last)
    }

    /// AC-44: the reason is next to the button.
    func testWhyItDoesNotStart() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        server.add("v1", FakeServer.fit)
        server.change("v1", ["cv_match": ["status": "not_started", "reason": "not_requested"]])
        open()
        openTheVacancy()
        server.answer { $0.method == "POST" ? (429, ["code": "limit_reached"], [:]) : nil }
        tap("Сравнить с CV")
        see("Лимит на сегодня исчерпан")
        XCTAssertLessThan(element("Лимит на сегодня исчерпан").frame.minY, app.buttons["Сравнить с CV"].frame.minY)
        XCTAssertGreaterThan(element("Лимит на сегодня исчерпан").frame.minY, element("Навыки").frame.minY)
        server.stop()
        tap("Сравнить с CV")
        see("Сервер не отвечает. Проверьте интернет.")
        XCTAssertGreaterThan(element("Сервер не отвечает").frame.minY, element("Навыки").frame.minY)
        // Another phone has deleted the CV, and this one does not know it yet.
        var withoutCv = server.vacancy("v1") ?? [:]
        withoutCv["cv_match"] = ["status": "not_started", "reason": "no_cv"]
        let answer = withoutCv
        let isRefused = Flag()
        server.answer { request in
            if request.method == "POST" {
                isRefused.isUp = true
                return (400, ["code": "no_cv"], [:])
            }
            return isRefused.isUp && request.path == "/vacancies/v1" ? (200, answer, [:]) : nil
        }
        let asked = server.requests("GET", "/vacancies/v1").count
        XCTAssertNoThrow(try server.start(port: server.port))
        waitUntil("The server is back") { self.server.requests("GET", "/vacancies/v1").count > asked }
        tap("Сравнить с CV")
        see("Добавьте CV, чтобы сравнить навыки")
        XCTAssert(app.buttons["Добавить CV"].exists)
    }

    /// AC-39 and AC-46: the answers are there without a network, but the words of the CV are not, and a new CV takes the answers away.
    func testWithoutTheServer() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        server.add("v1", FakeServer.fit)
        open()
        openTheVacancy()
        see("Обязательные: 1 есть, 1 частично, 1 нет")
        back()
        server.stop()
        openAgain()
        openTheVacancy()
        see("Обязательные: 1 есть, 1 частично, 1 нет")
        scroll(to: "five years with Kotlin, Есть")
        element("five years with Kotlin, Есть").tap()
        see("Загрузится, когда появится сеть")
        XCTAssertFalse(element("Kotlin since 2017").exists)

        XCTAssertNoThrow(try server.start(port: server.port))
        openAgain()
        see("Nordic Pay")
        app.tabBars.buttons["Профиль"].tap()
        tap("CV, Сохранено")
        type("Swift. ", into: "Текст CV")
        app.buttons["Сохранить"].tap()
        see("CV сохранено")
        server.stop()
        openAgain()
        openTheVacancy()
        XCTAssertFalse(element("Обязательные").exists)
        XCTAssertFalse(element("five years with Kotlin, Есть").exists)
    }

    /// AC-45: what the user reads does not move when the comparison above it is over.
    func testTheFactsStayInTheirPlace() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        server.add("v1", FakeServer.fit)
        server.change("v1", ["cv_match": ["status": "processing"]])
        open()
        openTheVacancy()
        while element("Навыки").frame.maxY > app.navigationBars.firstMatch.frame.maxY { app.swipeUp(velocity: .slow) }
        let place = element("Занятость").frame.minY
        server.change("v1", ["cv_match": FakeServer.fit["cv_match"]])
        XCTAssert(element("Обязательные: 1 есть").waitForExistence(timeout: 8))
        XCTAssertEqual(element("Занятость").frame.minY, place, accuracy: 2)

        // The title of the skills is at the top, and the note about them goes away from the verdict above it.
        server.change("v1", ["cv_match": ["status": "processing"]])
        openAgain()
        openTheVacancy()
        let bar = app.navigationBars.firstMatch.frame.maxY
        let note = element("Навыки с CV ещё не сравнены")
        XCTAssert(note.exists)
        while note.frame.maxY > bar { app.swipeUp(velocity: 200) }
        let title = app.staticTexts["Навыки"]
        XCTAssertGreaterThan(title.frame.minY, bar)
        let top = title.frame.minY
        server.change("v1", ["cv_match": FakeServer.fit["cv_match"]])
        XCTAssert(element("Обязательные: 1 есть").waitForExistence(timeout: 8))
        XCTAssertFalse(note.exists)
        XCTAssertEqual(title.frame.minY, top, accuracy: 2)

        // The same under the text of the vacancy.
        server.change("v1", ["cv_match": ["status": "processing"]])
        openAgain()
        openTheVacancy()
        while element("Навыки").frame.maxY > app.navigationBars.firstMatch.frame.maxY { app.swipeUp(velocity: .slow) }
        scroll(to: "Прочитанный текст")
        let second = element("Занятость").frame.minY
        tap("Прочитанный текст")
        see("We build a payment app")
        let asked = server.requests("GET", "/vacancies/v1").count
        server.change("v1", ["cv_match": FakeServer.fit["cv_match"]])
        waitUntil("The app has the result") { self.server.requests("GET", "/vacancies/v1").count > asked }
        RunLoop.current.run(until: .now + 1)
        tap("Отмена")
        XCTAssert(element("Обязательные: 1 есть").waitForExistence(timeout: 8))
        XCTAssertEqual(element("Занятость").frame.minY, second, accuracy: 2)
    }
}
