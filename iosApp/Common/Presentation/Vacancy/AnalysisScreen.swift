import Client
import Contract
import SwiftUI

/// What the server decided and what the user decided about one vacancy (spec 003, FR-4).
struct AnalysisScreen: View {
    let client: PhoneClient
    let id: String
    let ways: AppWays?
    let onBack: () -> Void

    var body: some View {
        Keeping {
            Live(client.analysis(vacancyId: id)) { $0.state }
        } content: { live in
            AnalysisContent(state: live.state, ways: ways, onIntent: live.model.onIntent(intent:))
                .onVisible { live.model.onIntent(intent: $0 ? AnalysisIntent.Shown.shared : AnalysisIntent.Hidden.shared) }
                .onChange(of: live.state.isDeleted) { _, isDeleted in if isDeleted { onBack() } }
        }
    }
}

/// What the parts of the screen can do.
struct AnalysisActions {
    let onIntent: (any AnalysisIntent) -> Void
    let ways: AppWays?
    let open: (AnalysisContent.Part) -> Void
}

struct AnalysisContent: View {
    /// They need the same vacancy, so they are over the screen and not screens of their own.
    enum Part: Identifiable {
        /// The text that the server read.
        case text
        /// A field for another text of the same vacancy.
        case anotherText
        case note

        var id: Self { self }
    }

    let state: AnalysisState
    let ways: AppWays?
    let onIntent: (any AnalysisIntent) -> Void
    @State private var part: Part?
    /// It stays here until the server takes it (spec 003, FR-8).
    @State private var anotherText = ""
    @State private var isDeleting = false
    @State private var place = ReadingPlace()

    var body: some View {
        let actions = AnalysisActions(onIntent: onIntent, ways: ways) { part = $0 }
        ScrollView {
            AnalysisResult(state: state, text: $anotherText, actions: actions)
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
                .coordinateSpace(ReadingPlace.space)
        }
        .keeps(place)
        .scrollDismissesKeyboard(.interactively)
        .background(Color.ground)
        .safeAreaInset(edge: .bottom, spacing: 0) { bottom }
        .toolbar { if ways != nil, state.vacancy != nil || state.application != nil { ToolbarItem(placement: .primaryAction) { menu } } }
        .deleteQuestion($isDeleting, .deleteTitle, .deleteSavedText) { onIntent(AnalysisIntent.Delete.shared) }
        .sheet(item: $part) { part in
            switch part {
            case .text: ReadText(text: state.vacancy?.text ?? "")
            case .anotherText: AnotherText(text: $anotherText, state: state, actions: actions)
            case .note: NoteForm(note: state.application?.note ?? "") { onIntent(AnalysisIntent.ChangeNote(text: $0)) }
            }
        }
        .onChange(of: state.vacancy) { _, vacancy in
            // The server has the new text. A quick analysis can be over before the app sees that it runs.
            guard let vacancy, vacancy.status == .PROCESSING || vacancy.text == anotherText else { return }
            // A note is not about the text, and it must not be lost.
            if part != .note { part = nil }
            anotherText = ""
        }
    }

    @ViewBuilder private var bottom: some View {
        if let decision = state.decision {
            UndoOffer(decision: decision, onIntent: onIntent)
        } else if state.vacancy?.status == .DONE, state.application?.status == .DECIDING {
            DecisionBar(onIntent: onIntent)
        }
    }

    private var menu: some View {
        Menu {
            // The other results have a button for it.
            if state.vacancy?.status == .DONE { Button { part = .anotherText } label: { Label(words(.textAnother), systemImage: "doc.text") } }
            if state.application?.hasCard == false { Button { part = .note } label: { Label(words(.noteAdd), systemImage: "square.and.pencil") } }
            Button(role: .destructive) { isDeleting = true } label: { Label(words(.delete), systemImage: "trash") }
        } label: {
            Label(words(.more), systemImage: "ellipsis")
        }
        .disabled(state.isBusy)
    }
}

/// The user decides, whatever the verdict is (spec 003, FR-12).
private struct DecisionBar: View {
    let onIntent: (any AnalysisIntent) -> Void

    var body: some View {
        BottomBar {
            SideBySide {
                WideButton(.decideSkipped, kind: .soft) { onIntent(AnalysisIntent.Decide(status: .SKIPPED)) }
                WideButton(.decideApplied) { onIntent(AnalysisIntent.Decide(status: .APPLIED)) }
            }
        }
    }
}

/// After a quick decision (FR-12).
private struct UndoOffer: View {
    static let time = Duration.seconds(10)

    let decision: App.presentation.analysis.Decision
    let onIntent: (any AnalysisIntent) -> Void

    var body: some View {
        HStack {
            Text(decision.status.title).foregroundStyle(Color.onSnack)
            Spacer()
            TextButton(.undo, ink: .snackAction) { onIntent(AnalysisIntent.Undo.shared) }.fontWeight(.semibold)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 4)
        .background(Color.snack, in: .rect(cornerRadius: 26))
        .padding(16)
        .announced(words(decision.status.title))
        .task {
            do { try await Task.sleep(for: Self.time) } catch { return }
            onIntent(AnalysisIntent.KeepDecision.shared)
        }
    }
}

private struct AnalysisResult: View {
    let state: AnalysisState
    @Binding var text: String
    let actions: AnalysisActions

    var body: some View {
        let vacancy = state.vacancy
        let row = state.summary?.vacancy
        let link = WebLink(vacancy?.sourceUrl ?? row?.sourceUrl)
        // Without a network an analysis that was never opened is not an error (FR-25).
        let isWaiting = vacancy == nil && state.isOffline && state.failure?.isServerSilent == true
        VStack(alignment: .leading, spacing: 16) {
            // The form of an unavailable page has its own place for it, next to the button.
            if let failure = state.failure, !isWaiting, vacancy?.status != .PAGE_UNAVAILABLE {
                FailureMessage(failure: failure, onSignIn: actions.ways?.onSignIn)
            }
            if let vacancy, vacancy.status == .DONE {
                Heading(title: vacancy.title, company: vacancy.company, analyzedAt: vacancy.analyzedAt, link: link)
            } else if vacancy == nil, let row {
                Heading(title: row.title, company: row.company, analyzedAt: row.analyzedAt, link: link)
            }
            if let application = state.application, application.hasCard {
                ApplicationCard(application: application, isReminderAhead: state.isReminderAhead, actions: actions)
            }
            switch vacancy?.status {
            case nil: nothing(isWaiting)
            case .PROCESSING: Processing(isLate: state.isLate, isWindow: actions.ways == nil, link: link)
            case .DONE: if let vacancy { DoneAnalysis(vacancy: vacancy, state: state, link: link, actions: actions) }
            case .NOT_A_VACANCY:
                NotAnalysed(icon: "doc.text", title: .analysisNotAVacancy, note: .analysisNotAVacancyNote, state: state, actions: actions)
            case .UNSUPPORTED_LANGUAGE:
                NotAnalysed(
                    icon: "globe", title: .analysisUnsupportedLanguage, note: .analysisUnsupportedLanguageNote, state: state, actions: actions
                )
            case .FAILED:
                NotAnalysed(
                    icon: "exclamationmark.triangle", title: .analysisFailed, note: .analysisFailedNote, isFailed: true,
                    state: state, actions: actions
                )
            case .PAGE_UNAVAILABLE: PageUnavailable(reason: vacancy?.reason, link: link, state: state, text: $text, actions: actions)
            }
        }
    }

    @ViewBuilder private func nothing(_ isWaiting: Bool) -> some View {
        if isWaiting {
            Text(.analysisWaits).font(.headline).foregroundStyle(Color.ink)
        } else if state.failure == nil {
            Waiting()
        } else if state.failure?.isAppOutdated == true {
            DeleteAnalysis(state: state, actions: actions)
        }
    }
}

private struct Processing: View {
    let isLate: Bool
    let isWindow: Bool
    let link: WebLink?

    var body: some View {
        Message(icon: "clock", title: words(isLate ? .analysisLate : .analysisProcessing), text: note) {
            Waiting()
            if let link { Hint(link.site) }
        }
        .containerRelativeFrame(.vertical, count: 10, span: 7, spacing: 0)
    }

    private var note: LocalizedStringResource {
        if isLate { return .analysisLateNote }
        return isWindow ? .shareProcessingNote : .analysisProcessingNote
    }
}

/// The text is on the server, but there is no analysis.
private struct NotAnalysed: View {
    let icon: String
    let title: LocalizedStringResource
    let note: LocalizedStringResource
    var isFailed = false
    let state: AnalysisState
    let actions: AnalysisActions

    var body: some View {
        Message(icon: icon, tint: isFailed ? .stop : .ask, title: words(title), text: note).padding(.vertical, 32)
        if isFailed {
            WideButton(.analysisRepeat, isBusy: state.isBusy) { actions.onIntent(AnalysisIntent.Repeat.shared) }
        } else {
            WideButton(.textAnother) { actions.open(.anotherText) }.disabled(state.isBusy)
        }
        DeleteAnalysis(state: state, actions: actions)
    }
}

/// Not in the window "Share": there is a list in the app for it.
private struct DeleteAnalysis: View {
    let state: AnalysisState
    let actions: AnalysisActions

    var body: some View {
        if actions.ways != nil {
            DeleteButton(warning: .deleteSavedText) { actions.onIntent(AnalysisIntent.Delete.shared) }.disabled(state.isBusy)
        }
    }
}

private struct PageUnavailable: View {
    let reason: PageProblem?
    let link: WebLink?
    let state: AnalysisState
    @Binding var text: String
    let actions: AnalysisActions

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Image(systemName: "globe").font(.title3).foregroundStyle(Color.ask).accessibilityHidden(true)
                Text(title(reason)).font(.title3.bold()).foregroundStyle(Color.ink).accessibilityAddTraits(.isHeader)
            }
            // The page is under the window "Share", so nobody has to open it from there.
            Text(actions.ways == nil ? .sharePageNote : .pageNote).foregroundStyle(Color.muted)
        }
        .announced(words(title(reason)))
        if reason == .SITE_ERROR {
            WideButton(.tryAgain, kind: .soft) { actions.onIntent(AnalysisIntent.Repeat.shared) }.disabled(state.isBusy)
        }
        if actions.ways != nil, let link { PageButton(link: link) }
        TextForm(text: $text, state: state, actions: actions)
    }
}

/// Opens the page of the vacancy in the browser.
struct PageButton: View {
    let link: WebLink
    @Environment(\.openURL) private var openURL
    @State private var isRefused = false

    var body: some View {
        VStack(spacing: 4) {
            TextButton(.pageOpen, icon: "globe") { openURL(link.url) { isRefused = !$0 } }.fontWeight(.semibold)
            if isRefused { ErrorText(words(.pageNoBrowser)) }
        }
        .frame(maxWidth: .infinity)
    }
}

struct TextForm: View {
    @Binding var text: String
    let state: AnalysisState
    let actions: AnalysisActions

    var body: some View {
        LongTextField(
            text: $text, label: .textLabel, hint: .textHint(TextLimits.vacancy.lowerBound, TextLimits.vacancy.upperBound),
            isReadOnly: state.isBusy
        )
        if let failure = state.failure { FailureMessage(failure: failure, onSignIn: actions.ways?.onSignIn) }
        WideButton(.textSubmit, isBusy: state.isBusy) { actions.onIntent(AnalysisIntent.Replace(text: text)) }.disabled(text.isBlank)
    }
}

private struct AnotherText: View {
    @Binding var text: String
    let state: AnalysisState
    let actions: AnalysisActions

    var body: some View {
        Sheet(title: .textAnother) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) { TextForm(text: $text, state: state, actions: actions) }.padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
        }
    }
}

private struct NoteForm: View {
    let onSave: (String) -> Void
    @State private var text: String
    @Environment(\.dismiss) private var dismiss

    init(note: String, onSave: @escaping (String) -> Void) {
        self.onSave = onSave
        _text = State(initialValue: note)
    }

    var body: some View {
        let isTooLong = text.trimmingCharacters(in: .whitespacesAndNewlines).utf16.count > TextLimits.note
        Sheet(title: .noteTitle) {
            ScrollView {
                VStack(spacing: 16) {
                    LongTextField(text: $text, label: .noteTitle, hint: .noteHint(TextLimits.note), isWrong: isTooLong)
                    WideButton(.save) {
                        onSave(text)
                        dismiss()
                    }
                    .disabled(isTooLong)
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
        }
    }
}

/// Plain text: links and tags in it do nothing (spec 003, FR-9). Lines are apart because one text of 20,000 characters is slow.
private struct ReadText: View {
    let text: String

    var body: some View {
        Sheet(title: .textRead) {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(text.components(separatedBy: .newlines).enumerated()), id: \.offset) { Text(verbatim: $1) }
                }
                .foregroundStyle(Color.ink)
                .padding(16)
            }
        }
    }
}

/// A window over the screen. It closes with a button or a swipe down.
struct Sheet<Content: View>: View {
    let title: LocalizedStringResource
    @ViewBuilder let content: Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            content
                .background(Color.ground)
                .navigationTitle(Text(title))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button { dismiss() } label: { Text(.cancel) } } }
        }
    }
}

extension ApiFailure {
    var isServerSilent: Bool { if case .serverSilent = sealedType() { true } else { false } }
    var isAppOutdated: Bool { if case .appOutdated = sealedType() { true } else { false } }
}

extension Application {
    /// Before the decision there is nothing to say, only a note or a date (FR-10). Without a card a note starts from the menu.
    var hasCard: Bool { status != .DECIDING || nextStepOn != nil || note != nil }
}
