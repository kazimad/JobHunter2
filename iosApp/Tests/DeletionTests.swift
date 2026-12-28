import Client
import Foundation
@testable import JobHunter2
import Phone
import Testing

/// Spec 004, FR-22 and section 9. The files are real here: a table can be empty, and the file can still have its rows.
@MainActor
struct DeletionTests {
    private let secret = "secret-\(UUID().uuidString)"

    @Test func ac51_nothingIsLeftOnThePhone() async throws {
        let phone = try TestPhone()
        for index in 1 ... 60 {
            var vacancy = FakeServer.clarify
            vacancy["text"] = "\(secret) \(index) " + String(repeating: "words of a vacancy ", count: 60)
            vacancy["application"] = FakeServer.application("applied", step: FakeServer.day(index), note: "\(secret) note")
            phone.server.add("v\(index)", vacancy)
        }
        let app = phone.client()
        // The window "Share" has the same files open.
        let window = phone.client(isWindow: true)
        let windowList = phone.list(window)
        let list = phone.list(app)
        #expect(await wait { list.state.sections?.isEmpty == false && windowList.state.sections?.isEmpty == false })
        for index in 1 ... 10 {
            let analysis = Live(app.analysis(vacancyId: "v\(index)")) { $0.state }
            analysis.model.onIntent(intent: AnalysisIntent.Shown.shared)
            #expect(await wait { analysis.state.vacancy != nil })
        }
        try await app.share(text: "\(secret) that waits", key: UUID().uuidString)
        #expect(try !FilesOfApp.with(secret, in: [phone.folder]).isEmpty)
        #expect(await wait { phone.plans.last?.isEmpty == false })

        let profile = Live(app.profile()) { $0.state }
        profile.model.onIntent(intent: ProfileIntent.Shown.shared)
        #expect(await wait { profile.state.isSignedIn == true })
        profile.model.onIntent(intent: ProfileIntent.AskToDelete.shared)
        profile.model.onIntent(intent: ProfileIntent.DeleteEverything.shared)
        #expect(await wait { if case .done = profile.state.deletion?.sealedType() { true } else { false } })

        #expect(try FilesOfApp.with(secret, in: [phone.folder]) == [])
        #expect(phone.vault.read() == nil)
        #expect(await wait { phone.plans.last?.isEmpty == true })
        #expect(phone.server.ids.isEmpty)
        #expect(await wait { list.state.sections?.isEmpty == true })
    }

    /// Without an answer the server can have everything still, so the phone keeps it too (FR-24).
    @Test func aFailureDeletesNothing() async throws {
        let phone = try TestPhone()
        phone.server.add("v1", FakeServer.clarify)
        let app = phone.client()
        let list = phone.list(app)
        #expect(await wait { list.state.sections?.isEmpty == false })
        phone.server.answer { $0.method == "DELETE" ? (500, nil, [:]) : nil }
        let profile = Live(app.profile()) { $0.state }
        profile.model.onIntent(intent: ProfileIntent.Shown.shared)
        profile.model.onIntent(intent: ProfileIntent.AskToDelete.shared)
        profile.model.onIntent(intent: ProfileIntent.DeleteEverything.shared)
        #expect(await wait { if case let .asking(it) = profile.state.deletion?.sealedType() { it.value.failure != nil } else { false } })
        #expect(phone.vault.read() != nil)
        #expect(list.state.sections?.isEmpty == false)
    }

    /// AC-52: the server is busy with the deletion, and in the browser somebody taps "Share".
    @Test func theWindowSavesNothingWhileTheAppDeletes() async throws {
        let phone = try TestPhone()
        phone.server.add("v1", FakeServer.clarify)
        let app = phone.client()
        let window = phone.client(isWindow: true)
        let deletion = DispatchSemaphore(value: 0)
        phone.server.answer { request in
            if request.method == "DELETE" { _ = deletion.wait(timeout: .now() + 10) }
            return nil
        }
        let profile = Live(app.profile()) { $0.state }
        profile.model.onIntent(intent: ProfileIntent.Shown.shared)
        #expect(await wait { profile.state.isSignedIn == true })
        profile.model.onIntent(intent: ProfileIntent.AskToDelete.shared)
        profile.model.onIntent(intent: ProfileIntent.DeleteEverything.shared)
        #expect(await wait { window.isDeletingElsewhere })
        window.beginWindow()
        try await window.share(text: "\(secret) from a browser", key: UUID().uuidString)
        #expect(try FilesOfApp.with(secret, in: [phone.folder]) == [])
        deletion.signal()
        #expect(await wait { if case .done = profile.state.deletion?.sealedType() { true } else { false } })
        #expect(await SendingTask.run(app))
        #expect(phone.server.requests("POST", "/vacancies").isEmpty)
        #expect(phone.server.ids.isEmpty)
        #expect(!window.isDeletingElsewhere)
    }

    /// Spec 005, AC-15 and AC-16: a sign-out leaves nothing of this person either.
    @Test func aSignOutLeavesNothing() async throws {
        let phone = try TestPhone()
        var vacancy = FakeServer.clarify
        vacancy["text"] = secret
        vacancy["application"] = FakeServer.application("applied", step: FakeServer.day(3))
        phone.server.add("v1", vacancy)
        let app = phone.client()
        let list = phone.list(app)
        #expect(await wait { phone.plans.last?.count == 1 })
        try await app.share(text: "\(secret) that waits", key: UUID().uuidString)
        let analysis = Live(app.analysis(vacancyId: "v1")) { $0.state }
        analysis.model.onIntent(intent: AnalysisIntent.Shown.shared)
        #expect(await wait { analysis.state.vacancy?.text == secret })
        #expect(try !FilesOfApp.with(secret, in: [phone.folder]).isEmpty)
        let profile = Live(app.profile()) { $0.state }
        profile.model.onIntent(intent: ProfileIntent.SignOut.shared)
        #expect(await wait { profile.state.isSignedOut || profile.state.unsent != nil })
        if profile.state.unsent != nil { profile.model.onIntent(intent: ProfileIntent.LoseUnsent.shared) }
        #expect(await wait { profile.state.isSignedOut })
        #expect(await wait { phone.plans.last?.isEmpty == true })
        #expect(await wait { list.state.sections?.isEmpty == true })
        #expect(try FilesOfApp.with(secret, in: [phone.folder]) == [])
        #expect(phone.vault.read() == nil)
        #expect(await wait { !phone.server.requests("POST", "/sign-out").isEmpty })
    }
}
