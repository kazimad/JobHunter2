import Foundation
import Network
import Synchronization

/// Has the phone a network? It says nothing about the server.
final class PhoneNetwork: Sendable {
    static let shared = PhoneNetwork()

    private let monitor = NWPathMonitor()
    /// Until the first answer nobody knows, and a request finds it out.
    private let isThere = Atomic(true)

    var isOnline: Bool {
        #if DEBUG
            // A simulator has the network of the Mac, and a test cannot switch it off.
            if ProcessInfo.processInfo.environment["OFFLINE"] != nil { return false }
        #endif
        return isThere.load(ordering: .relaxed)
    }

    private init() {
        monitor.pathUpdateHandler = { [weak self] path in self?.isThere.store(path.status == .satisfied, ordering: .relaxed) }
        monitor.start(queue: .global(qos: .utility))
    }
}
