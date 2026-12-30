import AndroidxLifecycleLifecycleViewmodel
import Client
import Contract
import ExportedKotlinPackages
import KotlinStdlib
import OrgJetbrainsKotlinxKotlinxDatetime
import Phone

// Swift export keeps the packages of Kotlin. Two modules have a package with the name `analysis`, so the short names are here.

typealias App = ExportedKotlinPackages.com.jobhunter2.app
typealias Ios = ExportedKotlinPackages.com.jobhunter2.ios

typealias Instant = ExportedKotlinPackages.kotlin.time.Instant
typealias LocalDate = ExportedKotlinPackages.kotlinx.datetime.LocalDate
typealias ViewModel = ExportedKotlinPackages.androidx.lifecycle.ViewModel

typealias Vacancy = ExportedKotlinPackages.com.jobhunter2.api.Vacancy
typealias VacancySummary = ExportedKotlinPackages.com.jobhunter2.api.VacancySummary
typealias VacancyStatus = ExportedKotlinPackages.com.jobhunter2.api.VacancyStatus
typealias PageProblem = ExportedKotlinPackages.com.jobhunter2.api.PageProblem
typealias Application = ExportedKotlinPackages.com.jobhunter2.api.Application
typealias ApplicationStatus = ExportedKotlinPackages.com.jobhunter2.api.ApplicationStatus
typealias ApplicationSummary = ExportedKotlinPackages.com.jobhunter2.api.ApplicationSummary
typealias CvMatch = ExportedKotlinPackages.com.jobhunter2.api.CvMatch
typealias NoMatchReason = ExportedKotlinPackages.com.jobhunter2.api.NoMatchReason
typealias ContactKind = ExportedKotlinPackages.com.jobhunter2.api.ContactKind

typealias Field = ExportedKotlinPackages.com.jobhunter2.analysis.Field
typealias Facts = ExportedKotlinPackages.com.jobhunter2.analysis.Facts
typealias Verdict = ExportedKotlinPackages.com.jobhunter2.analysis.Verdict
typealias Requirement = ExportedKotlinPackages.com.jobhunter2.analysis.Requirement
typealias MatchAnswer = ExportedKotlinPackages.com.jobhunter2.analysis.MatchAnswer
typealias WorkMode = ExportedKotlinPackages.com.jobhunter2.analysis.WorkMode
typealias ContractType = ExportedKotlinPackages.com.jobhunter2.analysis.ContractType
typealias LanguageSkill = ExportedKotlinPackages.com.jobhunter2.analysis.LanguageSkill
typealias Period = ExportedKotlinPackages.com.jobhunter2.analysis.Period

typealias ApiFailure = App.domain.api.ApiFailure
typealias PasteProblem = App.presentation.paste.PasteProblem
typealias OutgoingStatus = App.domain.outbox.OutgoingStatus
typealias Unsent = App.domain.account.Unsent

typealias PhoneClient = Phone.PhoneClient
typealias PhoneWords = Ios.presentation.PhoneWords
typealias FactLine = Ios.presentation.FactLine
typealias StopLine = Ios.presentation.StopLine

typealias AnalysisState = App.presentation.analysis.AnalysisState
typealias AnalysisIntent = App.presentation.analysis.AnalysisIntent
typealias ApplicationsIntent = App.presentation.applications.ApplicationsIntent
typealias ListRow = App.presentation.applications.ListRow
typealias SectionKind = App.presentation.applications.SectionKind
typealias CriteriaIntent = App.presentation.profile.CriteriaIntent
typealias CriteriaForm = App.presentation.profile.CriteriaForm
typealias CvIntent = App.presentation.profile.CvIntent
typealias ProfileIntent = App.presentation.profile.ProfileIntent

// Kotlin objects can go to any thread, and the states never change. Swift cannot know it.
extension PhoneClient: @unchecked @retroactive Sendable {}
