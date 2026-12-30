import Client
import KotlinCoroutineSupport
import SwiftUI
import UserNotifications

struct RootView: View {
    let client: PhoneClient
    @Bindable var navigator: Navigator
    /// The app leaves the screen, so something else has to send what waits.
    let onSleep: () -> Void
    @Environment(\.scenePhase) private var phase
    @State private var notifications = NotificationAccess()
    @State private var isStarted = false

    var body: some View {
        TabView(selection: $navigator.tab) {
            SwiftUI.Tab(value: Navigator.Tab.applications) {
                stack(.applications) { ApplicationsScreen(client: client, navigator: navigator) }
            } label: { Label(words(.applicationsTitle), systemImage: "list.bullet") }
            SwiftUI.Tab(value: Navigator.Tab.profile) {
                stack(.profile) { ProfileScreen(client: client, navigator: navigator) }
            } label: { Label(words(.profileTitle), systemImage: "person") }
        }
        .tint(Color.brand)
        .environment(\.isInFront, phase != .background)
        .environment(\.canRemind, notifications.isAllowed)
        .sheet(isPresented: $navigator.isPasting) {
            Sheet(title: .pasteTitle) {
                PasteForm(client: client) { key in
                    navigator.isPasting = false
                    navigator.open(.vacancy(.sending(key: key)))
                }
            }
            .tint(Color.brand)
        }
        .task {
            // Without a sign-in the app can do nothing, so it asks for it first (spec 004, the first start).
            guard !isStarted else { return }
            isStarted = true
            if await (try? client.isSignedInNow()) == false { navigator.open(.signIn) }
        }
        .task {
            // Another process cannot change the person here, but the sign-in and the deletion do.
            do { for try await owner in client.owner.asAsyncSequence() { navigator.ownerIs(owner) } } catch {}
        }
        .task(id: phase) {
            switch phase {
            case .active:
                // The window "Share" can have saved something.
                try? await client.resume()
                await notifications.look()
                await askForNotifications()
            case .background:
                onSleep()
                await finishWork()
            default: break
            }
        }
    }

    /// iOS puts the app to sleep in a moment. A write that has begun must end before: its lock on the shared database would stop the window
    /// "Share", and iOS ends an app that sleeps with one.
    private func finishWork() async {
        let time = UIApplication.shared.beginBackgroundTask()
        try? await Task.sleep(for: .seconds(5))
        UIApplication.shared.endBackgroundTask(time)
    }

    private func stack(_ tab: Navigator.Tab, @ViewBuilder root: () -> some View) -> some View {
        NavigationStack(path: Binding(get: { navigator.paths[tab] ?? [] }, set: { navigator.paths[tab] = $0 })) {
            root().navigationDestination(for: Navigator.Place.self) { place in
                screen(place).toolbar(.hidden, for: .tabBar)
            }
        }
    }

    @ViewBuilder private func screen(_ place: Navigator.Place) -> some View {
        switch place {
        case let .vacancy(stage):
            VacancyScreen(
                client: client, start: stage,
                ways: AppWays(
                    onSignIn: { navigator.open(.signIn) }, onCriteria: { navigator.open(.criteria) }, onCv: { navigator.open(.cv) }
                ),
                onBack: navigator.back
            )
            .navigationBarTitleDisplayMode(.inline)
        case .criteria: CriteriaScreen(client: client, navigator: navigator)
        case .cv: CvScreen(client: client, navigator: navigator)
        case .privacy: PrivacyScreen()
        case .signIn: SignInScreen(client: client, navigator: navigator)
        }
    }

    /// iOS asks only once, and only with the first date the user knows what it is for (spec 003, FR-23).
    private func askForNotifications() async {
        do {
            for try await hasSteps in client.hasSteps.asAsyncSequence() where hasSteps {
                let center = UNUserNotificationCenter.current()
                guard await center.notificationSettings().authorizationStatus == .notDetermined else { return }
                _ = try? await center.requestAuthorization(options: [.alert, .sound])
                await notifications.look()
                return
            }
        } catch {}
    }
}
