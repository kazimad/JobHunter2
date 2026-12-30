import Observation
import UIKit

/// Where the user is. Every tab keeps its own way.
@MainActor
@Observable
final class Navigator {
    enum Tab: Hashable {
        case applications
        case profile
    }

    enum Place: Hashable {
        case vacancy(VacancyScreen.Stage)
        case criteria
        case cv
        case privacy
        case signIn

        /// It holds something of one person, so it closes when another one comes (spec 005, FR-14 and FR-17).
        var isPersonal: Bool {
            switch self {
            case .vacancy, .criteria, .cv: true
            case .privacy, .signIn: false
            }
        }
    }

    var tab = Tab.applications
    var paths: [Tab: [Place]] = [:]
    /// The window for a new vacancy.
    var isPasting = false
    private var owner: String?

    /// A quick second tap must not open the same screen twice.
    func open(_ place: Place) {
        if paths[tab]?.last != place { paths[tab, default: []].append(place) }
    }

    func back() {
        if paths[tab]?.isEmpty == false { paths[tab]?.removeLast() }
    }

    func replace(with place: Place) {
        back()
        open(place)
    }

    /// The first screen of a tab.
    func openTab(_ tab: Tab) {
        isPasting = false
        paths[tab] = []
        self.tab = tab
    }

    func openFromList(_ place: Place) {
        paths[.applications] = []
        openLater(in: .applications, place)
    }

    /// From a notification. "Back" leads to the screen that was open, so that nothing is lost of what the user has begun there. A window over
    /// the screens stays for the same reason (spec 003, FR-20).
    func openOver(_ place: Place) {
        let isRoot = paths[tab]?.isEmpty != false
        guard isRoot, tab != .applications else { return open(place) }
        openLater(in: .applications, place)
    }

    /// SwiftUI draws only the title of a new screen when its tab opens in the same step, or while a question over the old tab is closing. So
    /// first the question goes, then the hidden tab gets the screen, then the tab opens.
    private func openLater(in tab: Tab, _ place: Place) {
        Task {
            for _ in 1 ... 50 where Self.hasQuestion { try? await Task.sleep(for: .milliseconds(20)) }
            if paths[tab]?.last != place { paths[tab, default: []].append(place) }
            await Task.yield()
            self.tab = tab
        }
    }

    private static var hasQuestion: Bool {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        return windows.contains { window in
            sequence(first: window.rootViewController) { $0?.presentedViewController }.prefix { $0 != nil }.contains { $0 is UIAlertController }
        }
    }

    /// Another person has come, or nobody is here any more.
    func ownerIs(_ now: String?) {
        if owner != nil, owner != now {
            isPasting = false
            for tab in paths.keys { paths[tab]?.removeAll(where: \.isPersonal) }
        }
        owner = now
    }
}
