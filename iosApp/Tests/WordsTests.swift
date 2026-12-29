import Client
import Contract
import Foundation
@testable import JobHunter2
import Phone
import Testing

/// What Android checks in FactWordsTest, OutgoingTextTest and AnalysisScreenTest, for the words that iOS puts together itself.
@MainActor
struct WordsTests {
    private let now = Date(timeIntervalSince1970: 1_798_455_600) // 2026-12-28 11:00 UTC

    @Test func aDateHasAYearOnlyWhenItIsAnotherOne() {
        let russian = Locale(identifier: "ru_RU")
        #expect(Dates.day(now, now: now, locale: russian) == "28 декабря")
        #expect(Dates.day(now.addingTimeInterval(86400 * 7), now: now, locale: russian).hasPrefix("4 января 2027"))
        #expect(Dates.day(now, now: now, locale: Locale(identifier: "en_US")) == "December 28")
        #expect(Dates.dayAndTime(now, now: now, locale: russian).contains("28 декабря"))
    }

    @Test func aDayStaysTheSameInKotlinAndInSwift() {
        let day = LocalDate(year: 2026, month: Int32(12), day: 31)
        #expect(LocalDate.of(Date(day)) == day)
        #expect(LocalDate.of(.now).isToday)
    }

    @Test func theLimitSaysWhenItOpens() {
        #expect(limitWords(nil) == words(.limitReached))
        let time = Instant.Companion.shared.fromEpochMilliseconds(epochMilliseconds: Int64(now.timeIntervalSince1970 * 1000))
        #expect(limitWords(time, now: now.addingTimeInterval(-60)) == words(.limitReachedUntil(Dates.dayAndTime(time))))
        #expect(limitWords(time, now: now.addingTimeInterval(60)) == words(.limitIsOver))
    }

    /// Spec 003, FR-9: the link came from a text of a stranger.
    @Test(arguments: [
        "javascript:alert(1)", "file:///etc/passwd", "tel:112", "intent://scan", "https://", "jobs.example.com", "", "http:///path",
    ])
    func onlyWebPagesCanBeOpened(_ link: String) { #expect(WebLink(link) == nil) }

    @Test func aWebPageHasItsSite() {
        #expect(WebLink("https://jobs.example.com/android?id=1")?.site == "jobs.example.com")
        #expect(WebLink("HTTP://jobs.example.com")?.site == "jobs.example.com")
        #expect(WebLink(nil) == nil)
    }

    /// The recruiter reads English, whatever the language of the app is (FR-6).
    @Test func theQuestionsAreInEnglishForTheRecruiter() async throws {
        let phone = try TestPhone()
        phone.server.add("v1", FakeServer.clarify)
        let analysis = Live(phone.client().analysis(vacancyId: "v1")) { $0.state }
        analysis.model.onIntent(intent: AnalysisIntent.Shown.shared)
        #expect(await wait { analysis.state.vacancy != nil })
        let vacancy = try #require(analysis.state.vacancy)
        let questions = PhoneWords.english.questions(vacancy: vacancy)
        #expect(questions.count == 2)
        #expect(questions.allSatisfy { $0.hasSuffix("?") && $0.canBeConverted(to: .ascii) })
    }

    /// Every fact, every criterion and every number goes through the border between Kotlin and Swift.
    @Test func factsAndStopsHaveWords() async throws {
        let phone = try TestPhone()
        phone.server.add("v1", FakeServer.stop)
        let analysis = Live(phone.client().analysis(vacancyId: "v1")) { $0.state }
        analysis.model.onIntent(intent: AnalysisIntent.Shown.shared)
        #expect(await wait { analysis.state.vacancy != nil })
        let vacancy = try #require(analysis.state.vacancy)
        let facts = try #require(vacancy.facts)
        let lines = PhoneWords.english.facts(facts: facts)
        #expect(lines.count == 8)
        #expect(lines.allSatisfy { !$0.title.isEmpty && !$0.value.isEmpty && !$0.value.contains("_") && !$0.value.contains("%") })
        #expect(lines.first { $0.field == .WORKLOAD }?.value.contains("40") == true)
        #expect(lines.first { $0.field == .ENGLISH }?.isConfirmed == false)
        #expect(lines.first { $0.field == .RATE }?.isStated == false)
        let stops = PhoneWords.english.stops(stops: vacancy.stopFactors ?? [], facts: facts)
        #expect(stops.map(\.fact.field) == [.WORK_MODE, .WORKLOAD])
        #expect(stops.allSatisfy { !$0.criterion.isEmpty && !$0.criterion.contains("%") })
    }
}
