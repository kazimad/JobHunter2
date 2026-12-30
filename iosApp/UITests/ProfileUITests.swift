import XCTest

/// Spec 004: criteria, CV, policy and the deletion of everything.
final class ProfileUITests: AppTestCase {
    func testTheCriteria() {
        server.add("v1", FakeServer.stop)
        openTheProfile()
        see("Не заполнены, поэтому вердиктов нет")
        tap("Критерии")
        see("Ваши критерии")
        see("Выберите формат, контракт и уровни языков")
        XCTAssertFalse(app.buttons["Сохранить"].isEnabled)
        // AC-2: nobody has chosen anything for the user.
        XCTAssertEqual(app.scrollViews.buttons.matching(NSPredicate(format: "selected == true")).count, 0)
        for name in ["Удалённо", "Гибрид", "B2B"] { app.buttons[name].tap() }
        app.buttons.matching(identifier: "До B1").element(boundBy: 0).tap()
        app.swipeUp(velocity: .slow)
        app.buttons.matching(NSPredicate(format: "label == %@", "B2")).element(boundBy: 1).tap()
        XCTAssert(app.buttons["Сохранить"].isEnabled)
        write("400", into: "Часов в неделю, не больше")
        see("От 1 до 80 часов")
        XCTAssertFalse(app.buttons["Сохранить"].isEnabled)
        app.textFields["Часов в неделю, не больше"].typeText(XCUIKeyboardKey.delete.rawValue)
        write("0", into: "Ставка на B2B, от")
        see("Число больше нуля")
        XCTAssertFalse(app.buttons["Сохранить"].isEnabled)
        app.textFields["Ставка на B2B, от"].typeText(XCUIKeyboardKey.delete.rawValue)
        write("130,50", into: "Ставка на B2B, от")
        app.buttons["Сохранить"].tap()
        // The first form closes itself.
        see("Удалённо, Гибрид")
        let saved = server.savedProfile?["criteria"] as? [String: Any]
        XCTAssertEqual(Set(saved?["work_modes"] as? [String] ?? []), ["remote", "hybrid"])
        XCTAssertEqual(saved?["contracts"] as? [String], ["b2b"])
        XCTAssertEqual(saved?["polish"] as? String, "up_to_b1")
        XCTAssertEqual(saved?["english"] as? String, "b2")
        XCTAssertEqual(saved?["max_hours_per_week"] as? Double, 40)
        XCTAssertEqual((saved?["min_rate"] as? [String: Any])?["amount"] as? Double, 130.5)

        // The next time the form shows what is saved, and says what has changed.
        tap("Критерии")
        XCTAssert(app.buttons["Гибрид"].waitForExistence(timeout: 5))
        XCTAssert(app.buttons["Гибрид"].isSelected)
        XCTAssertFalse(app.buttons["Офис"].isSelected)
        app.buttons["Гибрид"].tap()
        app.buttons["Сохранить"].tap()
        see("Вердикт изменился у 1 вакансии")
        app.buttons["Список"].tap()
        see("Bank Example")
    }

    func testTheCv() {
        openTheProfile()
        tap("CV, Не добавлено")
        type("Anna, Kotlin since 2017, anna@example.com, +48 600 100 200", into: "Текст CV")
        app.buttons["Сохранить"].tap()
        see("Убрано: телефон, почта")
        // AC-31: the server cannot find everything.
        see("Проверьте, не остались ли в нём адрес и имя")
        XCTAssertEqual(app.textViews["Текст CV"].value as? String, "Anna, Kotlin since 2017, [email], [phone]")
        XCTAssertEqual(server.savedProfile?["cv"] as? String, "Anna, Kotlin since 2017, [email], [phone]")
        tap("Удалить CV")
        see("Сервер удалит текст")
        app.alerts.buttons["Удалить"].tap()
        see("CV удалено")
        XCTAssertNil(server.savedProfile?["cv"])
    }

    /// AC-13, AC-20: a CV is never on the phone, and what the user has entered stays.
    func testWithoutTheServerNothingIsLost() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        openTheProfile()
        see("Сохранено, без контактов")
        tap("Критерии")
        XCTAssert(app.buttons["Гибрид"].waitForExistence(timeout: 5))
        server.stop()
        app.buttons["Гибрид"].tap()
        app.buttons["Сохранить"].tap()
        see("Сервер не отвечает")
        XCTAssertFalse(app.buttons["Гибрид"].isSelected)
        XCTAssertEqual((server.savedProfile?["criteria"] as? [String: Any])?["work_modes"] as? [String], ["remote", "hybrid"])
        back()
        tap("CV")
        see("Сервер не отвечает")
        XCTAssertFalse(app.textViews.firstMatch.exists)
        XCTAssertNoThrow(try server.start(port: server.port))
        tap("Попробовать ещё раз")
        XCTAssert(app.textViews["Текст CV"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.textViews["Текст CV"].value as? String, "Kotlin since 2017")
        // The user has seen it, and it is still not on the phone.
        server.stop()
        openAgain()
        app.tabBars.buttons["Профиль"].tap()
        tap("CV")
        see("Сервер не отвечает")
        XCTAssertFalse(app.textViews.firstMatch.exists)
    }

    /// AC-10, AC-36, AC-40: new criteria, and the server is silent before the app has the new verdicts.
    func testOldVerdictsAreGoneWithTheOldCriteria() {
        server.save(criteria: FakeServer.criteria)
        server.add("v1", FakeServer.stop)
        open()
        openTheVacancy("Bank Example")
        back()
        app.tabBars.buttons["Профиль"].tap()
        tap("Критерии")
        XCTAssert(app.buttons["Гибрид"].waitForExistence(timeout: 5))
        server.answer { $0.method == "GET" ? (503, nil, [:]) : nil }
        app.buttons["Гибрид"].tap()
        app.buttons["Сохранить"].tap()
        see("Вердикт изменился у 1 вакансии")
        app.buttons["Список"].tap()
        checkThatTheVerdictIsOld()
        server.stop()
        openAgain()
        checkThatTheVerdictIsOld()

        server.answer(nil)
        server.change("v1", FakeServer.clarify.mapValues { $0 })
        XCTAssertNoThrow(try server.start(port: server.port))
        see("Нужно уточнить", within: 20)
        seeNo("Обновляю")
        back()
        see("Нужно уточнить")
    }

    /// In the list and in the analysis. The analysis stays open.
    private func checkThatTheVerdictIsOld() {
        see("Обновляю")
        XCTAssertFalse(element("Стоп-факторы").exists)
        openTheVacancy("Senior Android Developer")
        see("Обновляю")
        see("Сервер не отвечает")
        for words in ["Стоп-факторы", "Ваш критерий", "Спросите рекрутера"] { XCTAssertFalse(element(words).exists, words) }
    }

    /// AC-39.
    func testATurnOfThePhoneLosesNothing() {
        defer { XCUIDevice.shared.orientation = .portrait }
        openTheProfile()
        tap("CV, Не добавлено")
        type("Kotlin since 2017", into: "Текст CV")
        XCUIDevice.shared.orientation = .landscapeLeft
        waitUntil("The screen has turned") { self.app.frame.width > self.app.frame.height }
        XCTAssertEqual(app.textViews["Текст CV"].value as? String, "Kotlin since 2017")
        XCUIDevice.shared.orientation = .portrait
        waitUntil("The screen has turned") { self.app.frame.width < self.app.frame.height }
        XCTAssertEqual(app.textViews["Текст CV"].value as? String, "Kotlin since 2017")
        back()
        tap("Критерии")
        app.buttons["Гибрид"].tap()
        write("37,5", into: "Часов в неделю, не больше")
        XCUIDevice.shared.orientation = .landscapeLeft
        waitUntil("The screen has turned") { self.app.frame.width > self.app.frame.height }
        XCUIDevice.shared.orientation = .portrait
        waitUntil("The screen has turned") { self.app.frame.width < self.app.frame.height }
        XCTAssertEqual(app.textFields["Часов в неделю, не больше"].value as? String, "37,5")
        XCTAssert(app.buttons["Гибрид"].isSelected)
    }

    /// AC-49: neither the text nor a picture of it is in a file. iOS makes the picture when the app leaves the screen, and shows it when the
    /// app comes back, so the test looks at the files of the whole phone.
    func testTheCvIsInNoFile() throws {
        let secret = "secret-\(UUID().uuidString)"
        openTheProfile()
        tap("CV, Не добавлено")
        type(secret, into: "Текст CV")
        leave(for: 3)
        XCTAssertEqual(try filesOfThePhone(with: secret), [])
        app.activate()
        XCTAssertEqual(app.textViews["Текст CV"].value as? String, secret)
    }

    /// The test is an app of the same simulator, and there the folders of the apps are open to each other.
    private func filesOfThePhone(with text: String) throws -> [String] {
        let containers = URL(filePath: NSHomeDirectory()).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let pattern = Data(text.utf8)
        var found: [String] = []
        var count = 0
        for kind in ["Data/Application", "Shared/AppGroup"] {
            let files = FileManager.default.enumerator(at: containers.appending(path: kind), includingPropertiesForKeys: nil)
            while let file = files?.nextObject() as? URL {
                guard let content = try? Data(contentsOf: file, options: .alwaysMapped) else { continue }
                count += 1
                if content.range(of: pattern) != nil { found.append(file.lastPathComponent) }
            }
        }
        XCTAssertGreaterThan(count, 10, "These are not the files of the apps: \(containers.path)")
        return found
    }

    func testThePolicyWorksWithoutASessionAndANetwork() {
        server.stop()
        open(session: nil)
        see("Войдите в JobHunter")
        back()
        app.tabBars.buttons["Профиль"].tap()
        see("Вы не вошли")
        tap("Приватность")
        XCTAssert(app.navigationBars["Приватность"].waitForExistence(timeout: 5))
        for title in [
            "Что хранит сервер", "Что хранит телефон", "Вход через Google", "Что уходит в Claude", "Сайты с вакансиями", "Логи сервера",
            "Отчёты о падениях", "Как удалить данные",
        ] { XCTAssert(app.staticTexts[title].exists, title) }
        see("Ключ лежит в Keychain")
        see("Приложение для iPhone не отправляет отчёты о падениях")
        XCTAssertFalse(element("Firebase").exists)
        scroll(to: "Кнопка «Выйти» стирает всё только с телефона")
    }

    /// AC-38…AC-42, AC-51.
    func testEverythingIsDeleted() {
        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        for index in 1 ... 21 { server.add("v\(index)", FakeServer.clarify) }
        open()
        see("Nordic Pay")
        app.tabBars.buttons["Профиль"].tap()
        tap("Удалить все данные")
        see("С сервера и с телефона исчезнут критерии, CV, 21 вакансия с разбором, отклики, заметки и напоминания.")
        tap("Оставить")
        seeNo("21 вакансия с разбором")
        XCTAssertEqual(server.ids.count, 21)

        server.stop()
        tap("Удалить все данные")
        tap("Удалить всё")
        see("На телефоне всё осталось на месте")
        XCTAssertNoThrow(try server.start(port: server.port))
        tap("Попробовать ещё раз")
        see("Все данные удалены")
        XCTAssertEqual(server.ids, [])
        XCTAssertNil(server.savedProfile)
        app.tabBars.buttons["Отклики"].tap()
        XCTAssertFalse(element("Nordic Pay").exists)
        // AC-44: as on the first day.
        openAgain(google: "anna")
        see("Войдите в JobHunter")
        tap("Войти через Google")
        see("Ваши критерии")
    }

    private func openTheProfile() {
        open()
        app.tabBars.buttons["Профиль"].tap()
    }

    private func write(_ text: String, into name: String) {
        let field = app.textFields[name]
        // The button at the bottom is over the content, and the keyboard lifts it.
        let button = app.buttons["Сохранить"]
        for _ in 1 ... 5 where !field.isHittable || field.frame.maxY > button.frame.minY {
            // A swipe of the whole app would start on the keyboard and scroll nothing.
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)))
        }
        field.tap()
        field.typeText(text)
    }
}
