import Client
import KotlinRuntime

/// Nobody signs in inside the window "Share" (spec 005, section 10).
final class NoGoogle: KotlinBase, App.account.GoogleAccounts {
    func ask(nonce _: String) async throws -> any App.account.GoogleAnswer { App.account.GoogleAnswer.NoAnswer.shared }

    func forget() async throws {}
}
