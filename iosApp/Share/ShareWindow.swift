import Client
import Phone
import SwiftUI

struct ShareWindow: View {
    private enum Content {
        case reading
        case vacancy(VacancyScreen.Stage)
        /// Another person has signed in, or the app deletes everything now.
        case closed
    }

    /// One for a process: iOS can open the next window in the same one.
    private static let client = PhoneClient.make(isWindow: true, google: NoGoogle(), notice: StepNotification())

    let items: [NSExtensionItem]
    let onDone: () -> Void
    @State private var content = Content.reading
    @State private var owner: String?
    @State private var isInFront = true
    @State private var notifications = NotificationAccess()

    var body: some View {
        NavigationStack {
            Group {
                switch content {
                case .reading: Waiting().frame(maxHeight: .infinity)
                case let .vacancy(stage): VacancyScreen(client: Self.client, start: stage, ways: nil, onBack: onDone)
                case .closed:
                    Centred { Message(icon: "person", title: words(.failureSignedOut), text: .shareSignInNote) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.ground)
            .navigationTitle(Text(.analysisTitle))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(action: onDone) { Text(.shareDone) } } }
        }
        .tint(Color.brand)
        .environment(\.isInFront, isInFront)
        .environment(\.canRemind, notifications.isAllowed)
        .task { await start() }
        .onReceive(NotificationCenter.default.publisher(for: .NSExtensionHostDidEnterBackground)) { _ in isInFront = false }
        .onReceive(NotificationCenter.default.publisher(for: .NSExtensionHostWillEnterForeground)) { _ in
            Task {
                await look()
                isInFront = true
            }
        }
    }

    private func start() async {
        let client = Self.client
        askAboutNotifications()
        // The last window can have been of another person.
        client.beginWindow()
        try? await client.resume()
        owner = await (try? client.ownerNow()) ?? nil
        guard !client.isDeletingElsewhere else { return content = .closed }
        let text = await SharedText.read(items)
        if let problem = Phone.shareProblem(text: text) { return content = .vacancy(.pasting(problem)) }
        let key = UUID().uuidString.lowercased()
        // iOS gives a few seconds more when the user closes the window at once.
        ProcessInfo.processInfo.performExpiringActivity(withReason: "Saves the vacancy") { isExpired in
            guard !isExpired else { return }
            let saved = DispatchSemaphore(value: 0)
            Task {
                try? await client.share(text: text ?? "", key: key)
                saved.signal()
            }
            _ = saved.wait(timeout: .now() + 10)
        }
        content = .vacancy(.sending(key: key))
    }

    /// A busy iOS can leave this question without an answer, and the vacancy must be saved all the same (ADR-021).
    private func askAboutNotifications() {
        Task { await notifications.look() }
    }

    /// The app was open meanwhile. The window works for one person only (spec 005, FR-17).
    private func look() async {
        askAboutNotifications()
        try? await Self.client.resume()
        let now = await (try? Self.client.ownerNow()) ?? nil
        if Self.client.isDeletingElsewhere || now != owner { content = .closed }
    }
}
