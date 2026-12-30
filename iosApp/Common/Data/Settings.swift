import Foundation

/// What the project file and the launch say about this copy of the app.
enum Settings {
    static let group = "group.com.jobhunter2.app"

    static var keychainGroup: String { text("KeychainGroup") }

    /// With `http` the session would be readable on the way, so a release refuses to work.
    static var serverURL: String {
        #if DEBUG
            if let url = ProcessInfo.processInfo.environment["SERVER_URL"] { return url }
            return text("ServerURL")
        #else
            let url = text("ServerURL")
            precondition(url.hasPrefix("https://"), "The address of the server must be https")
            return url
        #endif
    }

    /// Both processes see this folder. Without it the entitlements are wrong, and nothing can work.
    static var folder: String {
        guard let url = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) else {
            fatalError("The app has no group folder")
        }
        return url.path
    }

    private static func text(_ key: String) -> String { Bundle.main.object(forInfoDictionaryKey: key) as? String ?? "" }
}
