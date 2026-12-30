import Client
import Foundation
@testable import JobHunter2
import Phone
import Testing

/// Spec 002, FR-3 and section 10: a vacancy without a network.
@MainActor
struct SendingTests {
    private let phone: TestPhone

    init() throws { phone = try TestPhone() }

    /// AC-20: iOS starts the app in the background when there is a network. When it does so, only a real iPhone can show.
    @Test func theTaskInTheBackgroundSendsWhatWaits() async throws {
        phone.isOnline = false
        phone.server.stop()
        let client = phone.client()
        try await client.share(text: FakeServer.text, key: Self.key)
        #expect(await wait { phone.sendingRequests > 0 })
        #expect(phone.server.requests.isEmpty)

        // Nobody answers yet: the task asks for another try.
        #expect(await SendingTask.run(client) == false)

        try phone.server.start(port: phone.server.port)
        phone.isOnline = true
        #expect(await SendingTask.run(client))
        #expect(phone.server.requests("POST", "/vacancies").map { $0.headers["idempotency-key"] } == [Self.key])
        #expect(phone.server.requests("POST", "/vacancies").first?.json["text"] as? String == FakeServer.text)
    }

    /// AC-37: the app and iOS can send at the same time, and the next start sends again. The server still gets one vacancy.
    @Test func whatIsSentIsNotSentAgain() async throws {
        let client = phone.client()
        try await client.share(text: FakeServer.text, key: Self.key)
        #expect(await wait { phone.server.ids.count == 1 })
        async let one = SendingTask.run(client)
        async let two = SendingTask.run(client)
        #expect(await [one, two] == [true, true])
        #expect(await SendingTask.run(phone.client()))
        #expect(phone.server.ids.count == 1)
    }

    /// AC-20: the user opens the app, and that is enough.
    @Test func openingTheAppSendsWhatWaits() async throws {
        phone.isOnline = false
        phone.server.stop()
        try await phone.client().share(text: FakeServer.text, key: Self.key)
        try phone.server.start(port: phone.server.port)
        phone.isOnline = true
        let client = phone.client()
        try await client.resume()
        #expect(await wait { phone.server.ids.count == 1 })
    }

    /// Spec 004, AC-24: "Share" is the first thing that happens after the installation.
    @Test func theFirstShareWaitsForTheFirstSignIn() async throws {
        let phone = try TestPhone(isNew: true)
        let window = phone.client(isWindow: true)
        // The session of the last installation is not of this one (AC-50).
        #expect(phone.vault.read() == nil)
        window.beginWindow()
        try await window.share(text: FakeServer.text, key: Self.key)
        let app = phone.client(person: "anna")
        #expect(phone.server.requests.isEmpty)
        let signIn = Live(app.signIn()) { $0.state }
        signIn.model.onIntent(intent: App.presentation.account.SignInIntent.SignIn.shared)
        #expect(await wait { phone.server.ids.count == 1 })
        #expect(phone.server.requests("POST", "/vacancies").first?.headers["authorization"] == "Bearer session-of-anna")
    }

    /// Without a session another try is useless, and iOS must not start the app again and again.
    @Test func withoutASessionTheTaskIsOver() async throws {
        phone.vault.write(value: nil)
        let client = phone.client()
        try await client.share(text: FakeServer.text, key: Self.key)
        #expect(await SendingTask.run(client))
        #expect(phone.server.requests.isEmpty)
    }

    private static let key = "0b7a3b3e-7c1c-4f52-9b0a-6d6f6a0e5b11"
}
