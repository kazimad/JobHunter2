import Client
import SwiftUI

struct SignInScreen: View {
    let client: PhoneClient
    let navigator: Navigator

    var body: some View {
        Keeping {
            Live(client.signIn()) { $0.state }
        } content: { live in
            SignInContent(state: live.state, onIntent: live.model.onIntent(intent:))
                .onChange(of: live.state.entered != nil) { _, hasEntered in
                    guard hasEntered, let entered = live.state.entered else { return }
                    Task {
                        // First the screens of the old person, so that the form of the new one stays.
                        await navigator.ownerIs((try? client.ownerNow()) ?? nil)
                        if entered.needsCriteria { navigator.replace(with: .criteria) } else { navigator.back() }
                    }
                }
        }
        .navigationTitle(Text(.signInTitle))
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct SignInContent: View {
    let state: App.presentation.account.SignInState
    let onIntent: (any App.presentation.account.SignInIntent) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Image(systemName: "key").font(.system(size: 36)).foregroundStyle(Color.brand).accessibilityHidden(true)
                Text(.signInHeading).font(.title.bold()).foregroundStyle(Color.ink).accessibilityAddTraits(.isHeader)
                Text(.signInText).foregroundStyle(Color.muted)
                if let failure = state.failure { ErrorText(words(failure.text)) }
                // After a success the screen closes, so the button must not react any more.
                GoogleButton(isBusy: state.isBusy || state.entered != nil) { onIntent(App.presentation.account.SignInIntent.SignIn.shared) }
                    .padding(.top, 8)
            }
            .padding(24)
        }
        .background(Color.ground)
        .unsentQuestion(
            state.unsent, title: .signInOtherTitle, text: { .signInOtherText($0) }, confirm: .signInOtherConfirm,
            onConfirm: { onIntent(App.presentation.account.SignInIntent.Enter.shared) }, onCancel: { onIntent(App.presentation.account.SignInIntent.Refuse.shared) }
        )
    }
}

private extension App.domain.account.SignInFailure {
    var text: LocalizedStringResource {
        switch self {
        case .NO_GOOGLE_ACCOUNT: .signInNoGoogleAccount
        case .NOT_INVITED: .signInNotInvited
        case .NO_ANSWER: .signInNoAnswer
        case .REJECTED: .signInRejected
        case .TOO_MANY_ATTEMPTS: .signInTooManyAttempts
        }
    }
}

/// The colours and the logo are from the rules of Google for this button, not from our palette.
private struct GoogleButton: View {
    let isBusy: Bool
    let action: () -> Void

    private static let ink = Shade(light: 0x1F1F1F, dark: 0xE3E3E3).color

    var body: some View {
        Button { if !isBusy { action() } } label: {
            HStack(spacing: 12) {
                if isBusy {
                    ProgressView().tint(Self.ink)
                } else {
                    Image(.google).resizable().frame(width: 20, height: 20).accessibilityHidden(true)
                }
                Text(.signInGoogle).fontWeight(.medium)
            }
            .foregroundStyle(Self.ink)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 50)
            .background(Shade(light: 0xFFFFFF, dark: 0x131314).color, in: .rect(cornerRadius: 25))
            .overlay { RoundedRectangle(cornerRadius: 25).strokeBorder(Shade(light: 0x747775, dark: 0x8E918F).color) }
            .contentShape(.rect(cornerRadius: 25))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("google")
    }
}

extension View {
    /// Asks before the phone loses what the server does not have (spec 005, FR-15 and FR-17). The text has a place for the numbers.
    func unsentQuestion(
        _ unsent: Unsent?, title: LocalizedStringResource, text: (String) -> LocalizedStringResource,
        confirm: LocalizedStringResource, onConfirm: @escaping () -> Void, onCancel: @escaping () -> Void
    ) -> some View {
        var lost: [String] = []
        if let unsent, unsent.vacancies > 0 { lost.append(words(.unsentVacancies(Int(unsent.vacancies)))) }
        if let unsent, unsent.changes > 0 { lost.append(words(.unsentChanges(Int(unsent.changes)))) }
        // The buttons decide. The binding only has to say that the question is over.
        return alert(Text(title), isPresented: .constant(unsent != nil)) {
            Button(role: .destructive, action: onConfirm) { Text(confirm) }
            Button(role: .cancel, action: onCancel) { Text(.cancel) }
        } message: {
            Text(text(lost.joined(separator: ", ")))
        }
    }
}
