import Client
import Contract
import SwiftUI

/// The comparison with the CV (spec 006, FR-28). The app counts the answers, but it never changes or sorts them.
struct Skills: View {
    let match: CvMatch
    let state: AnalysisState
    let actions: AnalysisActions

    var body: some View {
        TitledCard(title: .skillsTitle) {
            news
            if match.outdated, match.requirements != nil { Hint(.skillsOutdated) }
            if let action {
                if let failure = state.matchFailure { FailureMessage(failure: failure, onSignIn: actions.ways?.onSignIn) }
                if match.reason == .NO_CV {
                    // The window "Share" has no form for it.
                    if let ways = actions.ways { WideButton(action, action: ways.onCv) }
                } else {
                    WideButton(action, kind: .soft, isBusy: state.isBusy) { actions.onIntent(AnalysisIntent.Compare.shared) }
                }
            }
            if let rows = match.requirements { Requirements(rows: rows, hasCvQuotes: state.hasCvQuotes) }
        }
        .foregroundStyle(Color.ink)
    }

    @ViewBuilder private var news: some View {
        switch match.status {
        case .PROCESSING:
            if state.matchFailure?.isServerSilent == true {
                News(text: words(.analysisWaits))
            } else {
                HStack(spacing: 12) {
                    News(text: words(.skillsProcessing))
                    // Any other failure is at the top of the screen, and nobody asks the server any more.
                    if state.matchFailure == nil { ProgressView() }
                }
            }
        case .NOT_STARTED: News(text: match.reason == .LIMIT_REACHED ? limitWords(match.limitOpensAt) : words(title(match.reason)))
        case .FAILED: News(text: words(.skillsFailed))
        case .DONE: EmptyView()
        }
    }

    private var action: LocalizedStringResource? {
        switch match.status {
        case .PROCESSING: nil
        case .NOT_STARTED: match.reason == .NO_CV ? .skillsAddCv : .skillsCompare
        case .FAILED: .analysisRepeat
        case .DONE: match.outdated ? .skillsAgain : nil
        }
    }

    /// Nil is a reason that this version of the app does not know (spec 006, section 6).
    private func title(_ reason: NoMatchReason?) -> LocalizedStringResource {
        switch reason {
        case .NO_CV: .skillsNoCv
        case .STOP_FACTOR: .skillsStopFactor
        case .LIMIT_REACHED, .NO_CRITERIA, .NOT_REQUESTED, nil: .skillsNotCompared
        }
    }
}

/// VoiceOver reads it when it changes: the user waits for it.
private struct News: View {
    let text: String

    var body: some View { Text(verbatim: text).fontWeight(.semibold).announced(text) }
}

/// First what the vacancy requires, the pluses are folded (FR-29, FR-30).
private struct Requirements: View {
    let rows: [Requirement]
    let hasCvQuotes: Bool
    @State private var isOpen = false

    var body: some View {
        let must = rows.filter { $0.importance == .MUST }
        let nice = rows.filter { $0.importance != .MUST }
        if rows.isEmpty { News(text: words(.skillsNoRequirements)) }
        if !must.isEmpty { News(text: words(.skillsMust(counts(must)))) }
        if !nice.isEmpty { News(text: words(.skillsNice(count(nice, .HAVE), nice.count))) }
        list(must)
        if !nice.isEmpty {
            Divider()
            Fold(isOpen: $isOpen) { Text(.skillsNiceList).fontWeight(.semibold) }
            if isOpen { list(nice) }
        }
    }

    // An open row stays open when the others come and go.
    private func list(_ rows: [Requirement]) -> some View {
        ForEach(rows, id: \.vacancyQuote) { row in
            Divider()
            RequirementRow(row: row, hasCvQuotes: hasCvQuotes)
        }
    }

    private func counts(_ rows: [Requirement]) -> String {
        let all: [(Int, (Int) -> LocalizedStringResource)] = [
            (count(rows, .HAVE), { .skillsCountHave($0) }),
            (count(rows, .PARTIAL), { .skillsCountPartial($0) }),
            (count(rows, .MISSING), { .skillsCountMissing($0) }),
        ]
        return all.filter { $0.0 > 0 }.map { words($0.1($0.0)) }.joined(separator: ", ")
    }

    private func count(_ rows: [Requirement], _ answer: MatchAnswer) -> Int { rows.count { $0.answer == answer } }
}

/// The words and the icon are enough without the colour (FR-31). A gap is not red: it is not a dealbreaker (FR-17).
private struct RequirementRow: View {
    let row: Requirement
    let hasCvQuotes: Bool
    @State private var isOpen = false

    var body: some View {
        let hasCvWords = row.answer != .MISSING
        VStack(alignment: .leading, spacing: 10) {
            if hasCvWords || row.vacancyPhrase != nil {
                Fold(isOpen: $isOpen) { title }
            } else {
                title.frame(minHeight: 44).accessibilityElement(children: .combine)
            }
            if isOpen {
                if let phrase = row.vacancyPhrase { labelled(.stopInVacancy) { Quote(words: phrase) } }
                if hasCvWords {
                    labelled(.skillsInCv) {
                        if let quote = row.cvQuote {
                            Quote(words: quote)
                        } else {
                            Text(hasCvQuotes ? .skillsQuoteGone : .analysisWaits)
                        }
                    }
                }
            }
        }
    }

    private var title: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Image(systemName: icon).foregroundStyle(ink).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: row.vacancyQuote).fontWeight(.semibold)
                Text(word).font(.subheadline).foregroundStyle(ink)
                if row.unverified { Hint(.skillsUnverified) }
            }
        }
    }

    private func labelled(_ label: LocalizedStringResource, @ViewBuilder _ words: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Hint(label)
            words()
        }
    }

    private var icon: String {
        switch row.answer {
        case .HAVE: "checkmark.circle"
        case .PARTIAL: "circle.lefthalf.filled"
        case .MISSING: "minus.circle"
        }
    }

    private var word: LocalizedStringResource {
        switch row.answer {
        case .HAVE: .skillsHave
        case .PARTIAL: .skillsPartial
        case .MISSING: .skillsMissing
        }
    }

    private var ink: Color {
        switch row.answer {
        case .HAVE: .fit
        case .PARTIAL: .ask
        case .MISSING: .muted
        }
    }
}

/// A row that opens and closes what is under it.
struct Fold<Title: View>: View {
    @Binding var isOpen: Bool
    @ViewBuilder let title: Title

    var body: some View {
        Button { isOpen.toggle() } label: {
            HStack(spacing: 12) {
                title.frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: isOpen ? "chevron.up" : "chevron.down")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Color.brand)
                    .accessibilityHidden(true)
            }
            .frame(minHeight: 44)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityValue(Text(isOpen ? .sectionIsOpen : .sectionIsClosed))
        .accessibilityHint(Text(isOpen ? .sectionClose : .sectionOpen))
    }
}
