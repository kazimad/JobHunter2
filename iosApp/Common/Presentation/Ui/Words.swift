import Foundation
import Phone

extension PhoneWords {
    /// In the language of the app.
    static let own = PhoneWords(bundle: .main, locale: .current)

    /// The recruiter reads English, so the copy does not depend on the language of the screen (spec 003, FR-6).
    static let english = PhoneWords(
        bundle: Bundle.main.path(forResource: "en", ofType: "lproj").flatMap(Bundle.init(path:)) ?? .main,
        locale: Locale(identifier: "en")
    )

    private convenience init(bundle: Bundle, locale: Locale) {
        self.init(
            text: { key, arguments in
                String(format: bundle.localizedString(forKey: key, value: nil, table: nil), locale: locale, arguments: arguments)
            },
            number: { $0.formatted(.number.precision(.fractionLength(0 ... 2)).locale(locale)) }
        )
    }
}

extension PhoneWords: @unchecked @retroactive Sendable {}

/// A text of the catalog in the language of the app.
func words(_ text: LocalizedStringResource) -> String { String(localized: text) }

/// The words of spec 003, FR-8.
func words(_ failure: any ApiFailure) -> String {
    switch failure.sealedType() {
    case .signedOut: words(.failureSignedOut)
    case .sessionEnded: words(.failureSessionEnded)
    case .notInvited: words(.signInNotInvited)
    case .tooManyAttempts: words(.signInTooManyAttempts)
    case .textTooShort: words(.failureTextTooShort)
    case .textTooLong: words(.failureTextTooLong)
    case let .limitReached(it): limitWords(it.value.opensAt)
    case .notFound: words(.failureNotFound)
    case .serverSilent: words(.failureServerSilent)
    case .appOutdated: words(.failureAppOutdated)
    case let .unknown(it): words(.failureUnknown(it.value.requestId))
    }
}

/// The money for today is spent. The server says when the next day begins, the phone shows it in its own time (spec 005, FR-26).
/// An answer of yesterday can still be on the phone, so the time can be over.
func limitWords(_ opensAt: Instant?, now: Date = .now) -> String {
    guard let opensAt else { return words(.limitReached) }
    return Date(opensAt) <= now ? words(.limitIsOver) : words(.limitReachedUntil(Dates.dayAndTime(opensAt)))
}

/// What happened, in the words of spec 003, FR-3 and FR-8. The time is only for a reached limit.
func words(_ status: OutgoingStatus, opensAt: Instant?) -> String {
    switch status {
    case .NEW, .SENT: words(.sendingNew)
    case .NO_NETWORK: words(.sendingNoNetwork)
    case .SERVER_SILENT: words(.sendingServerSilent)
    case .NOT_CONNECTED: words(.failureSignedOut)
    case .WRONG_TOKEN: words(.failureSessionEnded)
    case .LIMIT_REACHED: limitWords(opensAt)
    case .TEXT_TOO_SHORT: words(.failureTextTooShort)
    case .TEXT_TOO_LONG: words(.failureTextTooLong)
    case .APP_OUTDATED: words(.failureAppOutdated)
    case .UNKNOWN: words(.sendingUnknown)
    }
}

extension ApplicationStatus {
    /// The words of spec 003, section 3.
    var title: LocalizedStringResource {
        switch self {
        case .DECIDING: .statusDeciding
        case .APPLIED: .statusApplied
        case .INTERVIEW: .statusInterview
        case .OFFER: .statusOffer
        case .REJECTED: .statusRejected
        case .SKIPPED: .statusSkipped
        }
    }
}

/// The words of spec 003, FR-5. Nil is a reason that this version of the app does not know.
func title(_ problem: PageProblem?) -> LocalizedStringResource {
    switch problem {
    case .BLOCKED: .pageBlocked
    case .FORBIDDEN_BY_SITE: .pageForbiddenBySite
    case .NOT_FOUND: .pageNotFound
    case .SITE_ERROR: .pageSiteError
    case .BAD_LINK: .pageBadLink
    case .UNSUPPORTED_CONTENT: .pageUnsupportedContent
    case .TOO_LARGE: .pageTooLarge
    case .NO_TEXT: .pageNoText
    case nil: .pageUnknown
    }
}

extension PasteProblem {
    var text: LocalizedStringResource {
        switch self {
        case .TOO_SHORT: .failureTextTooShort
        case .TOO_LONG: .failureTextTooLong
        case .NOTHING_SHARED: .shareNothing
        case .SHARED_TOO_LONG: .shareTooLong
        }
    }
}

/// A link that the app may open. It came from the text of a vacancy, so it can be anything (spec 003, FR-9).
struct WebLink {
    let url: URL
    let site: String

    init?(_ text: String?) {
        guard let text, let url = URL(string: text), let site = url.host(), !site.isEmpty,
              ["http", "https"].contains(url.scheme?.lowercased())
        else { return nil }
        self.url = url
        self.site = site
    }
}

/// How long a text may be.
enum TextLimits {
    static let vacancy = Int(Ios.presentation.Limits.shared.shortestVacancy) ... Int(Ios.presentation.Limits.shared.longestVacancy)
    static let cv = Int(Ios.presentation.Limits.shared.cv)
    static let note = Int(Ios.presentation.Limits.shared.note)
}
