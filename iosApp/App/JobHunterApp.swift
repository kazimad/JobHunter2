import SwiftUI

@main
struct JobHunterApp: SwiftUI.App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            // The unit tests run inside the app and make their own objects.
            if !AppDelegate.isUnderUnitTest {
                RootView(client: delegate.client, navigator: delegate.navigator, onSleep: SendingTask.schedule)
            }
        }
    }
}
