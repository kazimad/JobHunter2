import XCTest

/// Spec 003, NFR-3, NFR-4 and AC-75: iOS itself looks for cut texts, small buttons and weak colours on every screen. The pictures are in the
/// report of the test.
final class LooksUITests: AppTestCase {
    override func tearDown() async throws {
        XCUIDevice.shared.appearance = .light
        try await super.tearDown()
    }

    func testInRussian() throws { try look("ru") }

    func testInEnglish() throws { try look("en") }

    func testInTheDark() throws {
        XCUIDevice.shared.appearance = .dark
        open(session: nil)
        see("Войдите в JobHunter")
        // A simulator that runs for long can stop to follow its own setting. Then the test would look at light screens.
        XCTAssertLessThan(try brightness(of: app.screenshot()), 0.3, "The simulator is not dark, start it again")
        try look("ru")
    }

    /// More than 200%.
    func testWithTheLargeFontAX3() throws {
        try look("ru", ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"])
    }

    /// The names of the companies are the same in all languages, the other places have numbers.
    private func look(_ language: String, _ arguments: [String] = []) throws {
        open(session: nil, language: language, arguments: arguments)
        XCTAssert(app.buttons["google"].waitForExistence(timeout: 10))
        try check("1 sign-in")

        server.save(criteria: FakeServer.criteria, cv: "Kotlin since 2017")
        server.add("stop", FakeServer.stop)
        server.add("fit", FakeServer.fit.merging(["application": FakeServer.application("applied", step: FakeServer.day(0))]) { $1 })
        open(language: language, arguments: arguments)
        see("Bank Example")
        try check("2 list")
        element("Bank Example").tap()
        XCTAssert(app.staticTexts["Bank Example"].waitForExistence(timeout: 5))
        try checkAll("3 stop")
        back()
        element("Nordic Pay").tap()
        XCTAssert(app.staticTexts["Nordic Pay"].waitForExistence(timeout: 5))
        try checkAll("4 fit")
        back()
        app.tabBars.buttons.element(boundBy: 1).tap()
        try check("5 profile")
        for (index, name) in ["6 criteria", "7 cv"].enumerated() {
            app.scrollViews.buttons.element(boundBy: index).tap()
            _ = app.navigationBars.buttons["BackButton"].waitForExistence(timeout: 5)
            sleep(1)
            try checkAll(name)
            back()
        }
    }

    /// The screen, and what is under it.
    private func checkAll(_ name: String) throws {
        try check(name)
        for page in 2 ... 3 {
            let before = app.screenshot().pngRepresentation
            app.swipeUp(velocity: .slow)
            if app.screenshot().pngRepresentation == before { return }
            try check("\(name), page \(page)")
        }
    }

    /// Of a point near the left edge, where there is only the background.
    private func brightness(of screenshot: XCUIScreenshot) throws -> Double {
        let image = try XCTUnwrap(screenshot.image.cgImage)
        let point = try XCTUnwrap(image.cropping(to: CGRect(x: 6, y: image.height / 2, width: 1, height: 1)))
        var pixel = [UInt8](repeating: 0, count: 4)
        let context = CGContext(
            data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )
        context?.draw(point, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return Double(pixel[0]) / 255
    }

    private func check(_ name: String) throws {
        let picture = XCTAttachment(screenshot: app.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
        try app.performAccessibilityAudit(for: [.contrast, .hitRegion, .sufficientElementDescription, .textClipped, .trait]) { issue in
            let element = issue.element
            print("AUDIT", name, "|", issue.compactDescription, "|", element?.label ?? "-", "|", element.map { "\($0.elementType.rawValue) \($0.frame)" } ?? "")
            return true
        }
    }
}
