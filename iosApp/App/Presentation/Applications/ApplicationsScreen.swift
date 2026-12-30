import Client
import Contract
import SwiftUI

struct ApplicationsScreen: View {
    let client: PhoneClient
    let navigator: Navigator

    var body: some View {
        Keeping {
            Live(client.applications()) { $0.state }
        } content: { live in
            ApplicationsContent(
                state: live.state, onIntent: live.model.onIntent(intent:), onRefresh: { await refresh(live) },
                onPaste: { navigator.isPasting = true },
                onSignIn: { navigator.open(.signIn) },
                onOpen: { row in
                    switch row.sealedType() {
                    case .unsent: navigator.open(.vacancy(.sending(key: row.key)))
                    case .saved: navigator.open(.vacancy(.analysis(id: row.key)))
                    }
                }
            )
            .onVisible { live.model.onIntent(intent: $0 ? ApplicationsIntent.Shown.shared : ApplicationsIntent.Hidden.shared) }
        }
        .navigationTitle(Text(.applicationsTitle))
    }

    /// The circle of iOS turns until the server has answered.
    private func refresh(_ live: Live<App.presentation.applications.ApplicationsViewModel, App.presentation.applications.ApplicationsState>) async {
        live.model.onIntent(intent: ApplicationsIntent.Refresh.shared)
        repeat { try? await Task.sleep(for: .milliseconds(200)) } while live.state.isRefreshing && !Task.isCancelled
    }
}

struct ApplicationsContent: View {
    let state: App.presentation.applications.ApplicationsState
    let onIntent: (any ApplicationsIntent) -> Void
    let onRefresh: @MainActor () async -> Void
    let onPaste: () -> Void
    let onSignIn: () -> Void
    let onOpen: (any ListRow) -> Void

    var body: some View {
        // Without the first answer nobody knows if there are applications (FR-27).
        let isFirstUse = state.sections?.isEmpty == true && state.refreshedAt != nil && state.failure?.needsSignIn != true
        Group {
            if let sections = state.sections {
                if isFirstUse {
                    Centred {
                        Message(icon: "square.and.arrow.up", title: words(.applicationsEmptyTitle), text: .applicationsEmptyText)
                        WideButton(.applicationsPaste, icon: "plus", kind: .soft, action: onPaste).padding(.horizontal, 32)
                    }
                } else if !sections.isEmpty {
                    ApplicationList(state: state, sections: sections, onSignIn: onSignIn, onOpen: onOpen)
                        .refreshable { await onRefresh() }
                } else if let failure = state.failure, !state.isRefreshing {
                    LoadFailure(failure: failure, onRetry: { onIntent(ApplicationsIntent.Refresh.shared) }, onSignIn: onSignIn)
                } else {
                    Waiting().frame(maxHeight: .infinity, alignment: .top)
                }
            } else {
                Color.clear
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.ground)
        .toolbar {
            if state.sections != nil, !isFirstUse {
                ToolbarItem(placement: .primaryAction) {
                    Button(action: onPaste) { Label(words(.applicationsAdd), systemImage: "plus") }
                }
            }
        }
    }
}

private struct ApplicationList: View {
    let state: App.presentation.applications.ApplicationsState
    let sections: [App.presentation.applications.Section]
    let onSignIn: () -> Void
    let onOpen: (any ListRow) -> Void
    @SceneStorage("isFinishedOpen") private var isFinishedOpen = false

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if let failure = state.failure { OldList(failure: failure, refreshedAt: state.refreshedAt, onSignIn: onSignIn) }
                ForEach(sections, id: \.kind) { section in
                    let isFoldable = section.kind == .FINISHED
                    SectionHeader(kind: section.kind, count: section.rows.count, isOpen: isFoldable ? $isFinishedOpen : nil)
                    if !isFoldable || isFinishedOpen { rows(section.rows) }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
    }

    /// The rows of one section look like one card, but every row is apart: a long list draws only what is visible.
    private func rows(_ rows: [any ListRow]) -> some View {
        ForEach(Array(rows.enumerated()), id: \.element.key) { index, row in
            let top: CGFloat = index == 0 ? 24 : 0
            let bottom: CGFloat = index == rows.count - 1 ? 24 : 0
            Button { onOpen(row) } label: {
                ApplicationRow(row: row, today: state.today)
                    .overlay(alignment: .bottom) { if bottom == 0 { Divider().padding(.leading, 16) } }
                    .background(
                        Color.surface,
                        in: .rect(topLeadingRadius: top, bottomLeadingRadius: bottom, bottomTrailingRadius: bottom, topTrailingRadius: top)
                    )
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
        }
    }
}

/// Why the list can be old. Without a network it is not an error: the app works on.
private struct OldList: View {
    let failure: any ApiFailure
    let refreshedAt: Instant?
    let onSignIn: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            let time = refreshedAt.map { Dates.dayAndTime($0) }
            if failure.isServerSilent, let time {
                Hint(.applicationsOffline(time))
            } else {
                FailureMessage(failure: failure, onSignIn: onSignIn)
                if let time { Hint(.applicationsRefreshed(time)) }
            }
        }
        .padding(4)
    }
}

private struct SectionHeader: View {
    let kind: SectionKind
    let count: Int
    /// Nil for a section that is always open.
    let isOpen: Binding<Bool>?

    var body: some View {
        Group {
            if let isOpen {
                Fold(isOpen: isOpen) { title }
            } else {
                title.frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        .padding(.horizontal, 16)
        .padding(.top, 12)
    }

    private var title: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(name).font(.headline).foregroundStyle(kind == .TODAY ? Color.stop : Color.muted)
            Text(verbatim: "\(count)").foregroundStyle(Color.muted)
        }
    }

    private var name: LocalizedStringResource {
        switch kind {
        case .TODAY: .sectionToday
        case .DECIDING: .statusDeciding
        case .ACTIVE: .sectionActive
        case .FINISHED: .sectionFinished
        }
    }
}

private struct ApplicationRow: View {
    let row: any ListRow
    let today: LocalDate

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 10) {
                switch row.sealedType() {
                case let .unsent(it):
                    names(it.value.title, place: nil)
                    IconText(icon: "clock", text: words(it.value.status, opensAt: it.value.opensAt))
                case let .saved(it):
                    let vacancy = it.value.summary.vacancy
                    names(vacancy.title ?? words(.analysisNoTitle), place: place(vacancy))
                    status(it.value.summary, isOutdated: it.value.isOutdated)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.muted).accessibilityHidden(true)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .accessibilityElement(children: .combine)
    }

    private func names(_ title: String, place: String?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: title).font(.headline).foregroundStyle(Color.ink).lineLimit(3)
            if let place { Hint(place) }
        }
    }

    /// Without a company the site or the date helps to recognise the vacancy (FR-2).
    private func place(_ vacancy: VacancySummary) -> String? {
        vacancy.company ?? WebLink(vacancy.sourceUrl)?.site ?? (vacancy.title == nil ? Dates.day(vacancy.createdAt) : nil)
    }

    private func status(_ summary: ApplicationSummary, isOutdated: Bool) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                stage(summary, isOutdated)
                Spacer(minLength: 0)
                step(summary.application)
            }
            VStack(alignment: .leading, spacing: 6) {
                stage(summary, isOutdated)
                step(summary.application)
            }
        }
    }

    @ViewBuilder private func stage(_ summary: ApplicationSummary, _ isOutdated: Bool) -> some View {
        if summary.application.status == .DECIDING {
            AnalysisBadge(vacancy: summary.vacancy, isOutdated: isOutdated)
        } else {
            Text(summary.application.status.title).font(.subheadline.weight(.semibold)).foregroundStyle(Color.ink)
        }
    }

    @ViewBuilder private func step(_ application: Application) -> some View {
        if let date = application.nextStepOn {
            if date == today {
                Text(.stepToday).font(.subheadline.weight(.semibold)).foregroundStyle(Color.stop)
            } else {
                Hint(Dates.day(date))
            }
        } else if application.status != .DECIDING, !application.status.isFinal {
            Hint(.stepNone)
        }
    }
}

/// The words and the icon are enough without the colour (NFR-3).
private struct AnalysisBadge: View {
    let vacancy: VacancySummary
    let isOutdated: Bool

    var body: some View {
        switch vacancy.status {
        case .PROCESSING: IconText(icon: "clock", text: words(.rowProcessing))
        case .DONE: if isOutdated { IconText(icon: "clock", text: words(.updating)) } else { verdict }
        case .NOT_A_VACANCY: IconText(icon: "doc.text", text: words(.analysisNotAVacancy))
        case .UNSUPPORTED_LANGUAGE: IconText(icon: "globe", text: words(.analysisUnsupportedLanguage))
        case .FAILED: IconText(icon: "exclamationmark.triangle", text: words(.analysisFailed))
        case .PAGE_UNAVAILABLE: IconText(icon: "globe", text: words(title(vacancy.reason)))
        }
    }

    @ViewBuilder private var verdict: some View {
        switch vacancy.verdict {
        case .STOP: badge("xmark.octagon", .verdictStop(Int(vacancy.stopCount)), .stopSoft, .stop)
        case .CLARIFY: badge("questionmark.circle", .verdictClarify, .askSoft, .ask)
        case .FIT: badge("checkmark.circle", .verdictFit, .fitSoft, .fit)
        case nil: IconText(icon: "slider.horizontal.3", text: words(.verdictNone))
        }
    }

    private func badge(_ icon: String, _ text: LocalizedStringResource, _ background: Color, _ ink: Color) -> some View {
        IconText(icon: icon, text: words(text), ink: ink)
            .fontWeight(.semibold)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(background, in: .rect(cornerRadius: 14))
    }
}

private struct IconText: View {
    let icon: String
    let text: String
    var ink: Color = .muted

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: icon).accessibilityHidden(true)
            Text(verbatim: text)
        }
        .font(.subheadline)
        .foregroundStyle(ink)
    }
}
