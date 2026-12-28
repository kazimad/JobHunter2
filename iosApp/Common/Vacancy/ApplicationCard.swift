import Client
import Contract
import SwiftUI

/// What the user has already done about this vacancy (spec 003, FR-10).
struct ApplicationCard: View {
    let application: Application
    /// The phone has not reminded of the next step yet.
    let isReminderAhead: Bool
    let actions: AnalysisActions

    var body: some View {
        Card {
            SideBySide(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(application.status.title).font(.headline)
                    Hint(Dates.day(application.statusChangedAt))
                }
                .accessibilityElement(children: .combine)
                .frame(maxWidth: .infinity, alignment: .leading)
                StatusMenu(current: application.status) { actions.onIntent(AnalysisIntent.ChangeStatus(status: $0)) }
            }
            if !application.status.isFinal {
                Divider()
                NextStep(application: application, isReminderAhead: isReminderAhead, actions: actions)
            }
            Divider()
            if let note = application.note {
                SideBySide(spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Hint(.noteTitle)
                        Text(verbatim: note)
                    }
                    .accessibilityElement(children: .combine)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    TextButton(.change) { actions.open(.note) }.accessibilityLabel(Text(verbatim: words(.noteTitle) + ", " + words(.change)))
                }
            } else {
                TextButton(.noteAdd, icon: "square.and.pencil") { actions.open(.note) }
            }
        }
        .foregroundStyle(Color.ink)
    }
}

/// Any status can follow any other: the user corrects mistakes here (FR-13).
private struct StatusMenu: View {
    let current: ApplicationStatus
    let onChoose: (ApplicationStatus) -> Void

    var body: some View {
        Menu {
            Picker(selection: Binding(get: { current }, set: { if $0 != current { onChoose($0) } })) {
                ForEach(ApplicationStatus.allCases, id: \.self) { Text($0.title).tag($0) }
            } label: { Text(.statusChange) }
                .pickerStyle(.inline)
        } label: {
            HStack(spacing: 6) {
                Text(.statusChange)
                Image(systemName: "chevron.down").font(.footnote.weight(.semibold)).accessibilityHidden(true)
            }
            .fontWeight(.semibold)
            .foregroundStyle(Color.onBrandSoft)
            .padding(.horizontal, 14)
            .frame(minHeight: 44)
            .background(Color.brandSoft, in: .rect(cornerRadius: 22))
        }
    }
}

private struct NextStep: View {
    let application: Application
    let isReminderAhead: Bool
    let actions: AnalysisActions
    @Environment(\.canRemind) private var canRemind
    @Environment(\.openURL) private var openURL
    @State private var isChoosing = false

    var body: some View {
        Group {
            if let date = application.nextStepOn {
                let isAhead = isReminderAhead && canRemind
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: isAhead ? "bell" : "calendar").foregroundStyle(Color.brand).padding(.top, 2).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(isAhead ? .stepRemind(day(date)) : .stepNext(day(date))).fontWeight(.semibold)
                            if application.isAfterAWeek { Hint(.stepAfterAWeek) }
                        }
                        .accessibilityElement(children: .combine)
                        if isReminderAhead, !canRemind { turnOn }
                        SideBySide(spacing: 24) {
                            TextButton(.change) { isChoosing = true }
                                .accessibilityLabel(Text(verbatim: words(.stepTitle) + ", " + words(.change)))
                            TextButton(.stepRemove) { choose(nil) }
                                .accessibilityLabel(Text(verbatim: words(.stepTitle) + ", " + words(.stepRemove)))
                        }
                    }
                }
            } else {
                TextButton(.stepChoose, icon: "calendar") { isChoosing = true }
            }
        }
        .sheet(isPresented: $isChoosing) { StepDate(date: application.nextStepOn, onChoose: choose) }
    }

    /// iOS asks only once. After a refusal there are only the settings of the phone (FR-23).
    private var turnOn: some View {
        SideBySide(spacing: 12) {
            Hint(.notificationsOff).frame(minHeight: 44)
            if actions.ways != nil {
                TextButton(.notificationsTurnOn) {
                    if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                }
            }
        }
    }

    private func day(_ date: LocalDate) -> String { date.isToday ? words(.stepToday) : Dates.day(date) }

    private func choose(_ date: LocalDate?) { actions.onIntent(AnalysisIntent.ChangeStep(date: date)) }
}

/// A step in the past makes no sense, so those days cannot be chosen (FR-14).
private struct StepDate: View {
    let onChoose: (LocalDate) -> Void
    @State private var day: Date
    @Environment(\.dismiss) private var dismiss

    init(date: LocalDate?, onChoose: @escaping (LocalDate) -> Void) {
        self.onChoose = onChoose
        _day = State(initialValue: max(date.map(Date.init) ?? .now, .now))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                DatePicker(selection: $day, in: Calendar.current.startOfDay(for: .now)..., displayedComponents: .date) { Text(.stepTitle) }
                    .datePickerStyle(.graphical)
                    .tint(Color.brand)
                    .padding(.horizontal, 16)
            }
            .scrollBounceBehavior(.basedOnSize)
            .background(Color.surface)
            .navigationTitle(Text(.stepTitle))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button { dismiss() } label: { Text(.cancel) } }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        onChoose(.of(day))
                        dismiss()
                    } label: { Text(.choose) }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

extension LocalDate {
    var isToday: Bool { Calendar.current.isDateInToday(Date(self)) }
}
