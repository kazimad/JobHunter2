import Foundation

/// Dates in words. `Locale.current` has the language of the app: with a German system the words are English, and the dates must be too.
enum Dates {
    /// The year is there only when it is not the current one.
    static func day(_ date: Date, now: Date = .now, locale: Locale = .current) -> String { date.formatted(style(date, now, locale)) }

    static func day(_ time: Instant) -> String { day(Date(time)) }

    static func day(_ date: LocalDate) -> String { day(Date(date)) }

    static func dayAndTime(_ time: Instant) -> String { dayAndTime(Date(time)) }

    static func dayAndTime(_ date: Date, now: Date = .now, locale: Locale = .current) -> String {
        date.formatted(style(date, now, locale).hour().minute())
    }

    private static func style(_ date: Date, _ now: Date, _ locale: Locale) -> Date.FormatStyle {
        let style = Date.FormatStyle(locale: locale).day().month(.wide)
        let calendar = Calendar(identifier: .gregorian)
        return calendar.component(.year, from: date) == calendar.component(.year, from: now) ? style : style.year()
    }
}

extension Date {
    init(_ time: Instant) { self.init(timeIntervalSince1970: Double(time.toEpochMilliseconds()) / 1000) }

    /// The middle of the day where the phone is: there is no such moment as a day.
    init(_ date: LocalDate) {
        let parts = DateComponents(year: Int(date.year), month: Int(date.month.rawValue) + 1, day: Int(date.day), hour: 12)
        self = Calendar(identifier: .gregorian).date(from: parts) ?? .now
    }
}

extension LocalDate {
    static func of(_ date: Date) -> LocalDate {
        let parts = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day], from: date)
        return LocalDate(year: Int32(parts.year!), month: Int32(parts.month!), day: Int32(parts.day!))
    }
}
