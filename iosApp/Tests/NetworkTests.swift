import Client
import Foundation
@testable import JobHunter2
import Testing

/// The real network code of iOS against a server on this Mac.
@MainActor
struct NetworkTests {
    @Test func theListComesFromTheServer() async throws {
        let phone = try TestPhone()
        phone.server.add("v1", FakeServer.clarify)
        let list = phone.list()
        #expect(await wait { list.state.sections?.first?.rows.first?.key == "v1" })
        #expect(phone.server.requests("GET", "/applications").first?.headers["authorization"] == "Bearer \(FakeServer.session)")
    }

    /// Spec 003, NFR-1 and AC-46.
    @Test func aLongListOpensWithoutANetworkInASecond() async throws {
        let phone = try TestPhone()
        for index in 1 ... 500 { phone.server.add("v\(index)", FakeServer.clarify) }
        let first = phone.list()
        #expect(await wait { first.state.sections?.first?.rows.count == 500 })
        phone.server.stop()
        phone.isOnline = false
        let start = ContinuousClock.now
        let second = phone.list()
        #expect(await wait { second.state.sections?.first?.rows.count == 500 })
        #expect(ContinuousClock.now - start < .seconds(1))
    }

    /// The login page of a Wi-Fi network answers with a redirect. URLSession would follow it, and would take the session along.
    @Test func aRedirectDoesNotTakeTheSessionAway() async throws {
        let phone = try TestPhone()
        let stranger = FakeServer()
        try stranger.start()
        defer { stranger.stop() }
        phone.server.answer { _ in (302, nil, ["Location": stranger.url + "/applications"]) }
        let list = phone.list()
        #expect(await wait { list.state.failure?.isServerSilent == true })
        #expect(phone.server.requests.count == 1)
        #expect(stranger.requests.isEmpty)
    }

    /// Spec 004, AC-53.
    @Test func anAnswerLeavesNothingInTheFilesOfTheSystem() async throws {
        let phone = try TestPhone()
        let secret = "secret-\(UUID().uuidString)"
        phone.server.answer { _ in
            (200, ["cv": secret, "updated_at": FakeServer.now], ["Cache-Control": "max-age=3600", "Set-Cookie": "name=\(secret); Max-Age=3600"])
        }
        let cv = Live(phone.client().cv()) { $0.state }
        cv.model.onIntent(intent: CvIntent.Load.shared)
        #expect(await wait { cv.state.saved == secret })
        #expect(HTTPCookieStorage.shared.cookies?.contains { $0.value == secret } != true)
        #expect(try FilesOfApp.with(secret).isEmpty)
    }
}

@MainActor
extension TestPhone {
    /// The list, as if its screen were visible.
    func list(_ client: PhoneClient? = nil) -> Live<App.presentation.applications.ApplicationsViewModel, App.presentation.applications.ApplicationsState> {
        let list = Live((client ?? self.client()).applications()) { $0.state }
        list.model.onIntent(intent: ApplicationsIntent.Shown.shared)
        return list
    }
}

/// Everything that the app has written on this phone.
enum FilesOfApp {
    static func with(_ text: String, in folders: [String] = [NSHomeDirectory(), Settings.folder]) throws -> [String] {
        let pattern = Data(text.utf8)
        var found: [String] = []
        for folder in folders {
            let files = FileManager.default.enumerator(atPath: folder)
            while let file = files?.nextObject() as? String {
                // A socket or a folder has no content.
                guard let content = FileManager.default.contents(atPath: folder + "/" + file) else { continue }
                if content.range(of: pattern) != nil { found.append(file) }
            }
        }
        return found
    }
}
