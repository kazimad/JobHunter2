import Client
import Contract
import Phone
import SwiftUI

typealias Currency = ExportedKotlinPackages.com.jobhunter2.analysis.Currency

struct CriteriaScreen: View {
    let client: PhoneClient
    let navigator: Navigator

    var body: some View {
        Keeping {
            Live(client.criteria()) { $0.state }
        } content: { live in
            CriteriaContent(
                state: live.state, onIntent: live.model.onIntent(intent:),
                onSignIn: { navigator.open(.signIn) }, onList: { navigator.openTab(.applications) }
            )
            .onVisible { if $0 { live.model.onIntent(intent: CriteriaIntent.Load.shared) } }
            .onChange(of: live.state.isDone) { _, isDone in if isDone { navigator.back() } }
        }
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct CriteriaContent: View {
    let state: App.presentation.profile.CriteriaState
    let onIntent: (any CriteriaIntent) -> Void
    let onSignIn: () -> Void
    let onList: () -> Void

    var body: some View {
        Group {
            if state.isLoaded {
                CriteriaFields(state: state, onIntent: onIntent, onSignIn: onSignIn, onList: onList)
            } else if let failure = state.failure {
                LoadFailure(failure: failure, onRetry: { onIntent(CriteriaIntent.Load.shared) }, onSignIn: onSignIn)
            } else {
                Waiting().frame(maxHeight: .infinity, alignment: .top)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.ground)
        .navigationTitle(Text(state.isLoaded && state.saved == nil ? .criteriaFirstTitle : .criteriaTitle))
    }
}

/// What the user has entered. `CriteriaForm` of the common code checks it.
struct CriteriaDraft: Equatable {
    var workModes: Set<WorkMode>
    var contracts: Set<ContractType>
    var polish: LanguageSkill?
    var english: LanguageSkill?
    var hours: String
    var rate: String
    var currency: Currency
    var period: Period
    var needsParallelWork: Bool

    init(_ form: CriteriaForm) {
        workModes = Set(WorkMode.allCases.filter { Ios.presentation.has(form, mode: $0) })
        contracts = Set(ContractType.allCases.filter { Ios.presentation.has(form, contract: $0) })
        polish = form.polish
        english = form.english
        hours = form.hours
        rate = form.rate
        currency = form.currency
        period = form.period
        needsParallelWork = form.needsParallelWork
    }

    var form: CriteriaForm {
        Ios.presentation.criteriaForm(
            workModes: workModes.map(\.description), contracts: contracts.map(\.description), polish: polish, english: english, hours: hours, rate: rate,
            currency: currency, period: period, needsParallelWork: needsParallelWork
        )
    }
}

private struct CriteriaFields: View {
    /// The longest one is the last: so they take fewer lines.
    private static let workModes: [WorkMode] = [.REMOTE, .HYBRID, .OFFICE, .REMOTE_WITH_VISITS]

    let state: App.presentation.profile.CriteriaState
    let onIntent: (any CriteriaIntent) -> Void
    let onSignIn: () -> Void
    let onList: () -> Void
    @State private var draft: CriteriaDraft

    init(
        state: App.presentation.profile.CriteriaState, onIntent: @escaping (any CriteriaIntent) -> Void, onSignIn: @escaping () -> Void,
        onList: @escaping () -> Void
    ) {
        self.state = state
        self.onIntent = onIntent
        self.onSignIn = onSignIn
        self.onList = onList
        _draft = State(initialValue: CriteriaDraft(Ios.presentation.criteriaForm(saved: state.saved)))
    }

    var body: some View {
        let form = draft.form
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                if state.saved == nil { Text(.criteriaFirstText).foregroundStyle(Color.muted) }
                many(.fieldWorkMode, Self.workModes, $draft.workModes) { PhoneWords.own.label(mode: $0) }
                many(.fieldContract, ContractType.allCases.filter { $0 != .NOT_STATED }, $draft.contracts) {
                    PhoneWords.own.label(contract: $0)
                }
                one(.criteriaPolish, $draft.polish)
                one(.criteriaEnglish, $draft.english)
                VStack(alignment: .leading, spacing: 8) {
                    VStack(alignment: .leading, spacing: 4) {
                        SectionTitle(title: .criteriaOptional)
                        Hint(.criteriaOptionalText)
                    }
                    .padding(.horizontal, 4)
                    Card {
                        NumberRow(text: $draft.hours, label: .criteriaHours, problem: form.isHoursWrong ? .criteriaHoursWrong : nil)
                        Divider()
                        NumberRow(text: $draft.rate, label: .criteriaRate, problem: form.isRateWrong ? .criteriaRateWrong : nil)
                        choice(.criteriaCurrency, Currency.allCases.filter { $0 != .OTHER }, $draft.currency) { $0.description }
                        choice(.criteriaPeriod, Array(Period.allCases), $draft.period) { PhoneWords.own.label(period: $0) }
                        Divider()
                        Toggle(isOn: $draft.needsParallelWork) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(.criteriaParallel).foregroundStyle(Color.ink)
                                Hint(.criteriaParallelText)
                            }
                        }
                        .tint(Color.brand)
                    }
                }
            }
            .padding(16)
            .disabled(state.isBusy)
        }
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom, spacing: 0) { saveBar(form) }
        .onChange(of: draft) { onIntent(CriteriaIntent.Edit.shared) }
    }

    private func saveBar(_ form: CriteriaForm) -> some View {
        BottomBar {
            if let failure = state.failure { FailureMessage(failure: failure, onSignIn: onSignIn) }
            if let changed = state.changedVerdicts {
                SideBySide {
                    let text = words(changed == 0 ? .criteriaSaved : .criteriaChanged(Int(changed)))
                    Text(verbatim: text)
                        .font(.headline)
                        .foregroundStyle(Color.fit)
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .announced(text)
                    if changed > 0 { TextButton(.criteriaList, action: onList) }
                }
            }
            if !form.isComplete { Hint(.criteriaIncomplete).frame(maxWidth: .infinity, alignment: .leading) }
            let criteria = form.toCriteria()
            WideButton(.save, isBusy: state.isBusy) { if let criteria { onIntent(CriteriaIntent.Save(criteria: criteria)) } }
                .disabled(criteria == nil)
        }
    }

    private func many<Value: Hashable>(
        _ title: LocalizedStringResource, _ values: [Value], _ chosen: Binding<Set<Value>>, _ label: @escaping (Value) -> String
    ) -> some View {
        Options(title: title, values: values, label: label, isChosen: chosen.wrappedValue.contains) {
            if chosen.wrappedValue.remove($0) == nil { chosen.wrappedValue.insert($0) }
        }
    }

    private func one(_ title: LocalizedStringResource, _ chosen: Binding<LanguageSkill?>) -> some View {
        Options(
            title: title, values: Array(LanguageSkill.allCases), label: { PhoneWords.own.label(skill: $0) },
            isChosen: { chosen.wrappedValue == $0 }, onTap: { chosen.wrappedValue = $0 }
        )
    }

    private func choice<Value: Hashable>(
        _ title: LocalizedStringResource, _ values: [Value], _ chosen: Binding<Value>, _ label: @escaping (Value) -> String
    ) -> some View {
        SideBySide {
            Text(title).foregroundStyle(Color.ink).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            Picker(selection: chosen) {
                ForEach(values, id: \.self) { Text(verbatim: label($0)).tag($0) }
            } label: { Text(title) }
                .labelsHidden()
                .tint(Color.brand)
                .frame(minHeight: 44)
        }
    }
}

private struct Options<Value: Hashable>: View {
    let title: LocalizedStringResource
    let values: [Value]
    let label: (Value) -> String
    let isChosen: (Value) -> Bool
    let onTap: (Value) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: title).padding(.horizontal, 4)
            Lines(spacing: 8) {
                ForEach(values, id: \.self) { value in chip(label(value), isChosen(value)) { onTap(value) } }
            }
        }
    }

    /// The check mark says "chosen" without the colour (spec 003, NFR-3).
    private func chip(_ text: String, _ isChosen: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if isChosen { Image(systemName: "checkmark").font(.footnote.weight(.bold)).accessibilityHidden(true) }
                Text(verbatim: text).fontWeight(isChosen ? .semibold : .regular)
            }
            .foregroundStyle(isChosen ? Color.onBrandSoft : Color.ink)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(minHeight: 44)
            .background(isChosen ? Color.brandSoft : Color.surface, in: .rect(cornerRadius: 22))
            .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(isChosen ? Color.brand : Color.field) }
            .contentShape(.rect(cornerRadius: 22))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }
}

/// Puts things one after another, and begins a new line when there is no place.
struct Lines: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache _: inout ()) -> CGSize {
        let places = places(proposal.width ?? .infinity, subviews)
        return CGSize(width: proposal.width ?? places.map(\.maxX).max() ?? 0, height: places.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal _: ProposedViewSize, subviews: Subviews, cache _: inout ()) {
        for (view, place) in zip(subviews, places(bounds.width, subviews)) {
            view.place(at: CGPoint(x: bounds.minX + place.minX, y: bounds.minY + place.minY), proposal: ProposedViewSize(place.size))
        }
    }

    private func places(_ width: CGFloat, _ views: Subviews) -> [CGRect] {
        var next = CGPoint.zero
        var line: CGFloat = 0
        return views.map { view in
            var size = view.sizeThatFits(.unspecified)
            if size.width > width { size = view.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
            if next.x > 0, next.x + size.width > width {
                next = CGPoint(x: 0, y: next.y + line + spacing)
                line = 0
            }
            defer {
                next.x += size.width + spacing
                line = max(line, size.height)
            }
            return CGRect(origin: next, size: size)
        }
    }
}

private struct NumberRow: View {
    @Binding var text: String
    let label: LocalizedStringResource
    let problem: LocalizedStringResource?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            SideBySide {
                Text(label).foregroundStyle(Color.ink).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).accessibilityHidden(true)
                TextField(text: $text) { Text(verbatim: "—") }
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .frame(minWidth: 90, maxWidth: 160, minHeight: 44)
                    .foregroundStyle(Color.ink)
                    .accessibilityLabel(Text(label))
            }
            if let problem { Text(problem).font(.footnote).foregroundStyle(Color.stop).announced(words(problem)) }
        }
    }
}
