import Client
import Contract
import SwiftUI

/// A field for a link or a text of a vacancy (spec 002, FR-1). `key` is a saved vacancy whose text needs a correction.
struct PasteForm: View {
    let client: PhoneClient
    var key: String?
    var problem: PasteProblem?
    let onSaved: (_ key: String) -> Void
    var onDeleted: () -> Void = {}

    var body: some View {
        Keeping {
            Live(client.paste(key: key, problem: problem)) { $0.state }
        } content: { live in
            Group {
                if let draft = live.state.draft {
                    PasteFields(state: live.state, draft: draft, onIntent: live.model.onIntent(intent:))
                } else {
                    Color.ground
                }
            }
            .onChange(of: live.state.savedKey) { _, saved in if let saved { onSaved(saved) } }
            .onChange(of: live.state.isDeleted) { _, isDeleted in if isDeleted { onDeleted() } }
        }
    }
}

private struct PasteFields: View {
    let state: App.presentation.paste.PasteState
    let onIntent: (any App.presentation.paste.PasteIntent) -> Void
    private let draft: String
    @State private var text: String

    init(state: App.presentation.paste.PasteState, draft: String, onIntent: @escaping (any App.presentation.paste.PasteIntent) -> Void) {
        self.state = state
        self.draft = draft
        self.onIntent = onIntent
        _text = State(initialValue: draft)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                LongTextField(
                    text: $text, label: .pasteLabel, hint: .pasteHint(TextLimits.vacancy.lowerBound, TextLimits.vacancy.upperBound),
                    // The text that is saved must stay the text on the screen.
                    isReadOnly: state.isSaving
                )
                if let problem = state.problem { ErrorText(words(problem.text)) }
                WideButton(.pasteSubmit, isBusy: state.isSaving) { onIntent(App.presentation.paste.PasteIntent.Submit(text: text)) }
                    .disabled(text.isBlank)
                // The corrected vacancy is still in the list of the unsent ones.
                if !draft.isEmpty {
                    DeleteButton(warning: .deleteUnsentText) { onIntent(App.presentation.paste.PasteIntent.Delete.shared) }
                }
            }
            .padding(16)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Color.ground)
        .onChange(of: text) { onIntent(App.presentation.paste.PasteIntent.Edit.shared) }
    }
}

extension String {
    var isBlank: Bool { allSatisfy(\.isWhitespace) }
}
