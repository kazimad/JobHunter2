@testable import JobHunter2
import Testing

@MainActor
struct NavigatorTests {
    private let navigator = Navigator()

    private var path: [Navigator.Place] { navigator.paths[navigator.tab] ?? [] }

    @Test func aQuickSecondTapOpensOneScreen() {
        navigator.open(.cv)
        navigator.open(.cv)
        #expect(path == [.cv])
        navigator.back()
        navigator.back()
        #expect(path.isEmpty)
    }

    @Test func everyTabKeepsItsWay() {
        navigator.open(.vacancy(.analysis(id: "v1")))
        navigator.tab = .profile
        navigator.open(.privacy)
        #expect(path == [.privacy])
        navigator.tab = .applications
        #expect(path == [.vacancy(.analysis(id: "v1"))])
        navigator.openTab(.applications)
        #expect(path.isEmpty)
        #expect(navigator.paths[.profile] == [.privacy])
    }

    @Test func theFormTakesThePlaceOfTheSignIn() {
        navigator.open(.criteria)
        navigator.open(.signIn)
        navigator.replace(with: .criteria)
        #expect(path == [.criteria])
    }

    /// Spec 003, FR-20 and AC-66.
    @Test func aNotificationKeepsWhatIsOpen() async {
        let step = Navigator.Place.vacancy(.analysis(id: "v1"))
        navigator.tab = .profile
        navigator.isPasting = true
        navigator.openOver(step)
        #expect(await wait { navigator.tab == .applications })
        #expect(path == [step])
        #expect(navigator.isPasting)

        navigator.tab = .profile
        navigator.open(.criteria)
        navigator.openOver(step)
        #expect(navigator.tab == .profile)
        #expect(path == [.criteria, step])
        navigator.back()
        #expect(path == [.criteria])
    }

    /// Spec 005, FR-14 and FR-17.
    @Test func theScreensOfTheOldPersonCloseWhenAnotherOneComes() {
        navigator.ownerIs("anna")
        navigator.open(.vacancy(.analysis(id: "v1")))
        navigator.open(.signIn)
        navigator.isPasting = true
        navigator.tab = .profile
        navigator.open(.privacy)
        navigator.open(.cv)
        navigator.ownerIs("anna")
        #expect(path == [.privacy, .cv])
        navigator.ownerIs("boris")
        #expect(path == [.privacy])
        #expect(navigator.paths[.applications] == [.signIn])
        #expect(!navigator.isPasting)
    }

    @Test func theFirstPersonClosesNothing() {
        navigator.open(.criteria)
        navigator.ownerIs(nil)
        navigator.ownerIs("anna")
        #expect(path == [.criteria])
        navigator.ownerIs(nil)
        #expect(path.isEmpty)
    }
}
