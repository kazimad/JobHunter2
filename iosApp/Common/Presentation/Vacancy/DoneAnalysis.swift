import Client
import Contract
import SwiftUI

/// The parts of a finished analysis under its `Heading`, in the order of spec 003, FR-4. All words of the vacancy are plain text (FR-9).
struct DoneAnalysis: View {
    let vacancy: Vacancy
    let state: AnalysisState
    let link: WebLink?
    let actions: AnalysisActions

    var body: some View {
        let match = state.cvMatch
        if state.isOutdated {
            // The facts and the skills do not depend on the criteria, everything else does (spec 004, FR-10).
            HStack(spacing: 12) {
                Text(.updating).font(.headline).foregroundStyle(Color.ink)
                if state.failure == nil || state.failure?.isServerSilent == true { ProgressView() }
            }
        } else {
            VerdictCard(vacancy: vacancy, hasSkills: match?.requirements != nil, ways: actions.ways).keepsPlaceBelow(state)
            if let facts = vacancy.facts {
                ForEach(PhoneWords.own.stops(stops: vacancy.stopFactors ?? [], facts: facts), id: \.fact.field.rawValue) { stop in
                    StopCard(stop: stop)
                }
            }
            let questions = PhoneWords.own.questions(vacancy: vacancy)
            if !questions.isEmpty { Questions(questions: questions, vacancy: vacancy) }
        }
        // Why it has not started can depend on the criteria.
        if let match, !(state.isOutdated && match.status == .NOT_STARTED) {
            Skills(match: match, state: state, actions: actions).keepsPlaceBelow(state)
        }
        if let facts = vacancy.facts { FactList(facts: PhoneWords.own.facts(facts: facts)) }
        Source(vacancy: vacancy, link: link, actions: actions)
    }
}

struct Heading: View {
    let title: String?
    let company: String?
    let analyzedAt: Instant?
    let link: WebLink?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(verbatim: title ?? words(.analysisNoTitle))
                .font(.title2.bold())
                .foregroundStyle(Color.ink)
                .accessibilityAddTraits(.isHeader)
            if let company { Text(verbatim: company).foregroundStyle(Color.muted) }
            if let source { Hint(source) }
        }
        .padding(.horizontal, 4)
    }

    private var source: String? {
        guard let date = analyzedAt.map({ Dates.day($0) }) else { return link?.site }
        return words(link.map { .sourceLink($0.site, date) } ?? .sourceTextAdded(date))
    }
}

/// The words and the icon are enough without the colour (NFR-3).
private struct VerdictCard: View {
    let vacancy: Vacancy
    let hasSkills: Bool
    let ways: AppWays?

    var body: some View {
        switch vacancy.verdict {
        case .STOP:
            card("xmark.octagon", .verdictStop(vacancy.stopFactors?.count ?? 0), .verdictStopNote, .stopSoft, .stop)
        case .CLARIFY: card("questionmark.circle", .verdictClarify, .verdictClarifyNote, .askSoft, .ask)
        // The skills are on the screen then (spec 006, FR-32).
        case .FIT: card("checkmark.circle", .verdictFit, hasSkills ? nil : .verdictFitNote, .fitSoft, .fit)
        case nil:
            VStack(spacing: 0) {
                card("slider.horizontal.3", .verdictNone, ways == nil ? .shareNoCriteriaNote : .verdictNoneNote, .surface, .ink) {
                    if let ways { WideButton(.verdictNoneAction, action: ways.onCriteria).padding(.top, 8) }
                }
            }
        }
    }

    private func card(
        _ icon: String, _ title: LocalizedStringResource, _ note: LocalizedStringResource?, _ background: Color, _ ink: Color,
        @ViewBuilder action: () -> some View = { EmptyView() }
    ) -> some View {
        Card(background: background) {
            SideBySide(spacing: 14) {
                Image(systemName: icon).font(.system(size: 30)).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.title3.bold())
                    if let note { Text(note).font(.subheadline) }
                }
            }
            .foregroundStyle(ink)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            action()
        }
    }
}

private struct StopCard: View {
    let stop: StopLine

    var body: some View {
        Card {
            Text(verbatim: stop.fact.title).font(.headline)
            SideBySide(spacing: 12) {
                labelled(.stopInVacancy, stop.fact.value)
                labelled(.stopCriterion, stop.criterion)
            }
            Proof(fact: stop.fact)
        }
        .foregroundStyle(Color.ink)
        .accessibilityElement(children: .combine)
    }

    private func labelled(_ label: LocalizedStringResource, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Hint(label)
            Text(verbatim: value).fontWeight(.semibold)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct Questions: View {
    let questions: [String]
    let vacancy: Vacancy
    @State private var isCopied = false

    var body: some View {
        TitledCard(title: .questionsTitle) {
            ForEach(Array(questions.enumerated()), id: \.offset) { index, question in
                if index > 0 { Divider() }
                Text(verbatim: question).foregroundStyle(Color.ink)
            }
            WideButton(isCopied ? .questionsCopied : .questionsCopy, icon: isCopied ? "checkmark" : "doc.on.doc", kind: .soft) {
                UIPasteboard.general.string = PhoneWords.english.questions(vacancy: vacancy).joined(separator: "\n")
                AccessibilityNotification.Announcement(words(.questionsCopied)).post()
                isCopied = true
            }
            .task(id: isCopied) {
                guard isCopied, (try? await Task.sleep(for: .seconds(2))) != nil else { return }
                isCopied = false
            }
        }
    }
}

private struct FactList: View {
    let facts: [FactLine]

    var body: some View {
        TitledCard(title: .factsTitle) {
            ForEach(Array(facts.enumerated()), id: \.offset) { index, fact in
                if index > 0 { Divider() }
                VStack(alignment: .leading, spacing: 6) {
                    ViewThatFits(in: .horizontal) {
                        HStack(alignment: .firstTextBaseline, spacing: 12) {
                            Hint(fact.title)
                            Spacer(minLength: 0)
                            value(fact)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Hint(fact.title)
                            value(fact)
                        }
                    }
                    Proof(fact: fact)
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func value(_ fact: FactLine) -> some View {
        Text(verbatim: fact.value).fontWeight(.semibold).foregroundStyle(fact.isStated ? Color.ink : Color.muted)
    }
}

/// The quote, or a warning when the server did not find it in the text (FR-4).
private struct Proof: View {
    let fact: FactLine

    var body: some View {
        if fact.isStated {
            if fact.isConfirmed {
                Quote(words: fact.quote)
            } else {
                Label { Text(.factUnverified) } icon: { Image(systemName: "exclamationmark.triangle").accessibilityHidden(true) }
                    .font(.subheadline)
                    .foregroundStyle(Color.ask)
            }
        }
    }
}

/// Words of a vacancy or of the CV, as they are there.
struct Quote: View {
    let words: String

    var body: some View {
        Text(verbatim: words)
            .font(.system(.subheadline, design: .serif))
            .foregroundStyle(Color.onMark)
            .padding(.horizontal, 6)
            .padding(.vertical, 3)
            .background(Color.mark, in: .rect(cornerRadius: 5))
            .accessibilityLabel(Text(.factQuote(words)))
    }
}

private struct Source: View {
    let vacancy: Vacancy
    let link: WebLink?
    let actions: AnalysisActions

    var body: some View {
        VStack(spacing: 4) {
            // The page is under the window "Share".
            if actions.ways != nil, let link { PageButton(link: link) }
            if vacancy.text != nil { TextButton(.textRead, icon: "doc.text") { actions.open(.text) } }
            if let time = vacancy.analyzedAt { Hint(.sourceAnalyzed(Dates.dayAndTime(time))).padding(.top, 4) }
        }
        .frame(maxWidth: .infinity)
    }
}
