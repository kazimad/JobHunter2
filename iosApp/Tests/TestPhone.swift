import Client
import Contract
import Foundation
import KotlinCoroutineSupport
import KotlinRuntime
@testable import JobHunter2
import Phone

/// The common code of the app with a server and files of its own. Kotlin calls it from its own threads.
final class TestPhone: @unchecked Sendable {
    let server = FakeServer()
    let vault = MemoryVault()
    let folder = NSTemporaryDirectory() + UUID().uuidString
    private let lock = NSLock()
    private var online = true
    private var allPlans: [[StepDay]] = []
    private var requests = 0

    var isOnline: Bool {
        get { lock.withLock { online } }
        set { lock.withLock { online = newValue } }
    }

    var plans: [[StepDay]] { lock.withLock { allPlans } }

    /// How often the app has asked iOS to start it later.
    var sendingRequests: Int { lock.withLock { requests } }

    /// On a new phone the app was never open.
    init(isSignedIn: Bool = true, isNew: Bool = false) throws {
        try server.start()
        // Without the folder it would be the first start, and the session would be wiped.
        try FileManager.default.createDirectory(atPath: folder + (isNew ? "" : "/Data"), withIntermediateDirectories: true)
        if isSignedIn { vault.write(value: "\(FakeServer.session)\n\(FakeServer.owner)") }
    }

    deinit {
        server.stop()
        try? FileManager.default.removeItem(atPath: folder)
    }

    /// With `notice` the plan goes to iOS too. `person` is who signs in with Google.
    func client(isWindow: Bool = false, notice: StepNotification? = nil, person: String? = nil) -> PhoneClient {
        PhoneClient(
            serverUrl: server.url, groupFolder: folder, isWindow: isWindow, vault: vault, google: TestGoogle(person),
            stepNotice: notice ?? NoNotice(),
            isOnline: { [weak self] in self?.isOnline ?? true },
            scheduleSending: { [weak self] in self?.lock.withLock { self?.requests += 1 } },
            scheduleReminders: { [weak self] days in
                self?.lock.withLock { self?.allPlans.append(days) }
                notice?.plan(days)
            }
        )
    }
}

final class MemoryVault: KotlinBase, Ios.data.SessionVault, @unchecked Sendable {
    private let lock = NSLock()
    private var value: String?

    override init() { super.init() }

    func read() -> String? { lock.withLock { value } }

    func write(value: String?) { lock.withLock { self.value = value } }
}

final class TestGoogle: KotlinBase, App.domain.account.GoogleAccounts {
    private let person: String?

    init(_ person: String?) {
        self.person = person
        super.init()
    }

    func ask(nonce _: String) async throws -> any App.domain.account.GoogleAnswer {
        person.map { App.domain.account.GoogleAnswer.Token(idToken: $0) } ?? App.domain.account.GoogleAnswer.Closed.shared
    }

    func forget() async throws {}
}

final class NoNotice: KotlinBase, App.domain.reminders.StepNotice {
    override init() { super.init() }

    func show(steps _: [ApplicationSummary]) {}

    func keep(steps _: [ApplicationSummary]) {}
}

/// Waits until it is true, but not longer than ten seconds.
@MainActor
func wait(_ isTrue: () -> Bool) async -> Bool {
    for _ in 0 ..< 200 {
        if isTrue() { return true }
        try? await Task.sleep(for: .milliseconds(50))
    }
    return isTrue()
}
