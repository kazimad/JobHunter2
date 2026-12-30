import Client
import SwiftUI

/// A vacancy that is still on the phone (spec 003, FR-3).
struct SendingView: View {
    let client: PhoneClient
    let key: String
    let ways: AppWays?
    let onBack: () -> Void
    let onEdit: () -> Void
    let onSent: (_ vacancyId: String) -> Void

    var body: some View {
        Keeping {
            Live(client.sending(key: key)) { $0.state }
        } content: { live in
            SendingContent(state: live.state, ways: ways, onIntent: live.model.onIntent(intent:))
                .onChange(of: live.state, initial: true) { _, state in
                    if let id = state.vacancyId {
                        onSent(id)
                    } else if state.isDeleted {
                        onBack()
                    } else if state.status?.needsAnotherText == true {
                        onEdit()
                    }
                }
        }
    }
}

struct SendingContent: View {
    let state: App.presentation.sending.SendingState
    let ways: AppWays?
    let onIntent: (any App.presentation.sending.SendingIntent) -> Void

    var body: some View {
        Centred {
            if state.isGone {
                Message(icon: "tray", tint: .muted, title: words(.sendingGone))
            } else if let status = state.status {
                Message(icon: status.icon, tint: status.tint, title: words(status, opensAt: state.opensAt), text: note(status)) {
                    if status.isOnItsWay { Waiting() }
                    if status == .UNKNOWN, !state.requestId.isEmpty {
                        Text(.sendingRequest(state.requestId)).foregroundStyle(Color.muted).textSelection(.enabled)
                    }
                }
                VStack(spacing: 8) {
                    if status.needsSignIn, let ways {
                        WideButton(.signIn, action: ways.onSignIn)
                    } else if status.canGoAgain {
                        WideButton(.sendingAgain) { onIntent(App.presentation.sending.SendingIntent.Again.shared) }
                    }
                    if !status.isOnItsWay {
                        DeleteButton(warning: .deleteUnsentText) { onIntent(App.presentation.sending.SendingIntent.Delete.shared) }
                    }
                }
                .padding(.horizontal, 16)
            } else {
                Waiting()
            }
        }
    }

    /// What the app will do now.
    private func note(_ status: OutgoingStatus) -> LocalizedStringResource? {
        switch status {
        case .NO_NETWORK: ways == nil ? .shareNoNetworkNote : .sendingNoNetworkNote
        case .SERVER_SILENT: .sendingServerSilentNote
        case .NOT_CONNECTED, .WRONG_TOKEN: ways == nil ? .shareSignInNote : .sendingSignInNote
        case .LIMIT_REACHED, .APP_OUTDATED, .UNKNOWN: .sendingSavedNote
        default: nil
        }
    }
}

private extension OutgoingStatus {
    var isOnItsWay: Bool { self == .NEW || self == .SENT }
    var needsSignIn: Bool { self == .NOT_CONNECTED || self == .WRONG_TOKEN }
    var canGoAgain: Bool { [.SERVER_SILENT, .LIMIT_REACHED, .APP_OUTDATED, .UNKNOWN].contains(self) }

    var icon: String {
        switch self {
        case .NEW, .SENT: "clock"
        case .NO_NETWORK: "icloud.slash"
        case .NOT_CONNECTED, .WRONG_TOKEN: "person"
        default: "exclamationmark.triangle"
        }
    }

    var tint: Color {
        switch self {
        case .NEW, .SENT, .NOT_CONNECTED, .WRONG_TOKEN: .brand
        case .NO_NETWORK: .muted
        default: .ask
        }
    }
}
