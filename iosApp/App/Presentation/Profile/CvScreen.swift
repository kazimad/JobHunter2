import Client
import Contract
import Phone
import SwiftUI

struct CvScreen: View {
    let client: PhoneClient
    let navigator: Navigator
    @Environment(\.scenePhase) private var phase

    var body: some View {
        Keeping {
            Live(client.cv()) { $0.state }
        } content: { live in
            CvContent(state: live.state, onIntent: live.model.onIntent(intent:)) { navigator.open(.signIn) }
                .onVisible { if $0 { live.model.onIntent(intent: CvIntent.Load.shared) } }
        }
        .overlay {
            // iOS keeps a picture of the screen in a file when the app goes to the background (spec 004, FR-16).
            if phase != .active { Color.ground.ignoresSafeArea() }
        }
        .navigationTitle(Text(.cvTitle))
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct CvContent: View {
    let state: App.presentation.profile.CvState
    let onIntent: (any CvIntent) -> Void
    let onSignIn: () -> Void
    /// Only here, in the memory. A saved state of the screen would be a CV with contacts in a file of the system.
    @State private var text = ""

    var body: some View {
        Group {
            if state.isLoaded {
                form
            } else if let failure = state.failure {
                LoadFailure(failure: failure, onRetry: { onIntent(CvIntent.Load.shared) }, onSignIn: onSignIn)
            } else {
                Waiting().frame(maxHeight: .infinity, alignment: .top)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.ground)
        .onChange(of: state.texts, initial: true) { _, texts in if texts > 0 { text = state.saved ?? "" } }
    }

    private var form: some View {
        // After the first change it is not the text that the server keeps.
        let isEdited = text != state.saved ?? ""
        return ScrollViewReader { page in
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(.cvText).foregroundStyle(Color.muted).id("top")
                    if let answer = state.answer, !isEdited { CvAnswerCard(answer: answer) }
                    LongTextField(
                        text: $text, label: .cvLabel, hint: .cvHint(TextLimits.cv), isReadOnly: state.isBusy, height: 220 ... 420
                    )
                    if let failure = state.failure { FailureMessage(failure: failure, onSignIn: onSignIn) }
                    if state.saved != nil {
                        DeleteButton(title: .cvDelete, question: .cvDeleteTitle, warning: .cvDeleteText) { onIntent(CvIntent.Delete.shared) }
                            .disabled(state.isBusy)
                    }
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
            // The answer is above the field.
            .onChange(of: state.texts) { withAnimation { page.scrollTo("top", anchor: .top) } }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            BottomBar { WideButton(.save, isBusy: state.isBusy) { onIntent(CvIntent.Save(text: text)) }.disabled(!isEdited) }
        }
    }
}

/// The server cannot find every address, and it never looks for a name, so the user has to check (FR-15).
private struct CvAnswerCard: View {
    let answer: any App.presentation.profile.CvAnswer

    var body: some View {
        switch answer.sealedType() {
        case .deleted: SuccessCard(title: words(.cvDeleted), text: nil)
        case let .saved(it):
            let removed = ContactKind.allCases
                .filter { Ios.presentation.hasRemoved(it.value, kind: $0) }
                .map { words(name($0)) }
                .joined(separator: ", ")
            SuccessCard(title: words(removed.isEmpty ? .cvNothingRemoved : .cvRemoved(removed)), text: .cvCheck)
        }
    }

    private func name(_ contact: ContactKind) -> LocalizedStringResource {
        switch contact {
        case .PHONE: .contactPhone
        case .EMAIL: .contactEmail
        case .ADDRESS: .contactAddress
        case .LINK: .contactLink
        }
    }
}
