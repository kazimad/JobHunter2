import Client
import Contract
import SwiftUI

struct ProfileScreen: View {
    let client: PhoneClient
    let navigator: Navigator
    /// This screen is always there, and the next person must not get what it knows about the last one.
    @State private var person = 0

    var body: some View {
        Keeping {
            Live(client.profile()) { $0.state }
        } content: { live in
            ProfileContent(state: live.state, onIntent: live.model.onIntent(intent:), onOpen: navigator.open)
                .onVisible { if $0 { live.model.onIntent(intent: ProfileIntent.Shown.shared) } }
                .onChange(of: live.state.isSignedOut) { _, isSignedOut in
                    guard isSignedOut else { return }
                    navigator.openFromList(.signIn)
                    person += 1
                }
        }
        .id(person)
        .navigationTitle(Text(.profileTitle))
    }
}

struct ProfileContent: View {
    let state: App.presentation.profile.ProfileState
    let onIntent: (any ProfileIntent) -> Void
    let onOpen: (Navigator.Place) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if case .done = state.deletion?.sealedType() { SuccessCard(title: words(.deletionDone), text: .deletionDoneText) }
                if let failure = state.failure { FailureMessage(failure: failure) { onOpen(.signIn) } }
                Rows {
                    ProfileRow(icon: "slider.horizontal.3", title: .criteriaTitle, detail: state.saved.map(criteria)) { onOpen(.criteria) }
                    RowDivider()
                    ProfileRow(icon: "doc.text", title: .cvTitle, detail: state.saved.map { words($0.hasCv ? .cvSaved : .cvNone) }) {
                        onOpen(.cv)
                    }
                    if state.isSignedIn == false {
                        RowDivider()
                        ProfileRow(icon: "key", title: .signInTitle, detail: words(.profileSignedOut)) { onOpen(.signIn) }
                    }
                }
                Rows {
                    ProfileRow(icon: "hand.raised", title: .privacyTitle, detail: words(.privacyDetail)) { onOpen(.privacy) }
                }
                if state.isSignedIn == true {
                    Rows {
                        ProfileRow(icon: "rectangle.portrait.and.arrow.right", title: .signOut, isPlace: false) {
                            onIntent(ProfileIntent.SignOut.shared)
                        }
                    }
                }
                // Without a session the server has nothing to delete, and a vacancy that waits can be deleted in the list.
                if state.isSignedIn != false {
                    Rows {
                        ProfileRow(icon: "trash", title: .deletionRow, ink: .stop, isPlace: false) {
                            onIntent(ProfileIntent.AskToDelete.shared)
                        }
                    }
                }
            }
            .padding(16)
        }
        .background(Color.ground)
        .sheet(isPresented: Binding(get: { isAsking }, set: { if !$0 { onIntent(ProfileIntent.KeepEverything.shared) } })) {
            DeletionQuestion(state: state, onIntent: onIntent) {
                onIntent(ProfileIntent.KeepEverything.shared)
                onOpen(.signIn)
            }
        }
        .unsentQuestion(
            state.unsent, title: .signOutTitle, text: { .signOutText($0) }, confirm: .signOutConfirm,
            onConfirm: { onIntent(ProfileIntent.LoseUnsent.shared) }, onCancel: { onIntent(ProfileIntent.KeepUnsent.shared) }
        )
    }

    private var isAsking: Bool {
        switch state.deletion?.sealedType() {
        case .asking, .running: true
        case .done, nil: false
        }
    }

    private func criteria(_ saved: App.presentation.profile.ProfileState.Saved) -> String {
        saved.criteria.map { PhoneWords.own.criteria(criteria: $0) } ?? words(.criteriaNone)
    }
}

/// Spec 004, FR-22 and FR-23. While the server works, the question stays: another tap must not get in the way.
private struct DeletionQuestion: View {
    let state: App.presentation.profile.ProfileState
    let onIntent: (any ProfileIntent) -> Void
    let onSignIn: () -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(.deletionTitle).font(.title2.bold()).foregroundStyle(Color.ink).accessibilityAddTraits(.isHeader)
                Text(.deletionText(vacancies)).foregroundStyle(Color.ink)
                if let failure {
                    FailureMessage(failure: failure, onSignIn: onSignIn)
                    Text(.deletionFailed).foregroundStyle(Color.ink)
                }
                if failure?.needsSignIn != true {
                    WideButton(failure == nil ? .deletionConfirm : .tryAgain, kind: .danger, isBusy: isRunning) {
                        onIntent(ProfileIntent.DeleteEverything.shared)
                    }
                }
                WideButton(.deletionKeep, kind: .soft) { onIntent(ProfileIntent.KeepEverything.shared) }.disabled(isRunning)
            }
            .padding(24)
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(Color.surface)
        .presentationDetents([.medium, .large])
        .interactiveDismissDisabled(isRunning)
    }

    private var vacancies: String {
        words(state.vacancies == 0 ? .deletionAllVacancies : .deletionVacancies(Int(state.vacancies)))
    }

    private var failure: (any ApiFailure)? {
        if case let .asking(it) = state.deletion?.sealedType() { it.value.failure } else { nil }
    }

    private var isRunning: Bool { if case .running = state.deletion?.sealedType() { true } else { false } }
}

private struct Rows<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View { VStack(spacing: 0) { content }.background(Color.surface, in: .rect(cornerRadius: 24)) }
}

private struct RowDivider: View {
    var body: some View { Divider().padding(.leading, 56) }
}

/// An unknown detail keeps its place, so the rows do not jump when it comes.
private struct ProfileRow: View {
    let icon: String
    let title: LocalizedStringResource
    let detail: String?
    var ink: Color = .ink
    /// It opens a screen, and does not do something here.
    var isPlace = true
    let action: () -> Void

    init(icon: String, title: LocalizedStringResource, detail: String?, action: @escaping () -> Void) {
        self.icon = icon
        self.title = title
        self.detail = detail ?? " "
        self.action = action
    }

    init(icon: String, title: LocalizedStringResource, ink: Color = .ink, isPlace: Bool, action: @escaping () -> Void) {
        self.icon = icon
        self.title = title
        detail = nil
        self.ink = ink
        self.isPlace = isPlace
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: icon)
                    .font(.title3)
                    .foregroundStyle(ink == .ink ? Color.brand : ink)
                    .frame(width: 24)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(ink)
                    if let detail { Hint(detail) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if isPlace {
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.muted).accessibilityHidden(true)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(minHeight: 52)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
    }
}
