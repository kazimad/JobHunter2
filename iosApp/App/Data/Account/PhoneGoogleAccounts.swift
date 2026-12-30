import Client
import GoogleSignIn
import KotlinRuntime
import UIKit

/// The window of Google (spec 005, section 10). The keys of Google are not needed after it: the session is ours.
final class PhoneGoogleAccounts: KotlinBase, App.domain.account.GoogleAccounts {
    private enum Answer {
        case token(String)
        case closed
        case nothing
    }

    func ask(nonce: String) async throws -> any App.domain.account.GoogleAnswer {
        switch await Self.show(nonce) {
        case let .token(token): App.domain.account.GoogleAnswer.Token(idToken: token)
        case .closed: App.domain.account.GoogleAnswer.Closed.shared
        case .nothing: App.domain.account.GoogleAnswer.NoAnswer.shared
        }
    }

    func forget() async throws { await MainActor.run { GIDSignIn.sharedInstance.signOut() } }

    @MainActor
    private static func show(_ nonce: String) async -> Answer {
        // Without the number of the client GoogleSignIn stops the app.
        guard let client = Bundle.main.object(forInfoDictionaryKey: "GIDClientID") as? String, !client.isEmpty, let screen = topScreen
        else { return .nothing }
        defer { GIDSignIn.sharedInstance.signOut() }
        do {
            let result = try await GIDSignIn.sharedInstance.signIn(
                withPresenting: screen, hint: nil, additionalScopes: nil, nonce: nonce
            )
            return result.user.idToken.map { .token($0.tokenString) } ?? .nothing
        } catch let error as GIDSignInError where error.code == .canceled {
            return .closed
        } catch {
            return .nothing
        }
    }

    @MainActor
    private static var topScreen: UIViewController? {
        let window = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first
        var top = window?.rootViewController
        while let next = top?.presentedViewController { top = next }
        return top
    }
}
