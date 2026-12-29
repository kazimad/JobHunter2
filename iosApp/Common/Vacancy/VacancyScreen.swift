import Client
import SwiftUI

/// What only the app can do. The window "Share" cannot open the app, so it has none of them (spec 002, section 10).
struct AppWays {
    let onSignIn: () -> Void
    let onCriteria: () -> Void
    let onCv: () -> Void
}

/// One vacancy from the moment when it is on the phone. For the user the way to the server and the analysis are the same screen.
struct VacancyScreen: View {
    enum Stage: Hashable {
        case pasting(PasteProblem?)
        case editing(key: String)
        case sending(key: String)
        case analysis(id: String)
    }

    let client: PhoneClient
    let ways: AppWays?
    let onBack: () -> Void
    @State private var stage: Stage

    init(client: PhoneClient, start: Stage, ways: AppWays?, onBack: @escaping () -> Void) {
        self.client = client
        self.ways = ways
        self.onBack = onBack
        _stage = State(initialValue: start)
    }

    var body: some View {
        Group {
            switch stage {
            case let .pasting(problem):
                PasteForm(client: client, problem: problem, onSaved: { stage = .sending(key: $0) }, onDeleted: onBack)
            case let .editing(key):
                PasteForm(client: client, key: key, onSaved: { stage = .sending(key: $0) }, onDeleted: onBack)
            case let .sending(key):
                SendingView(
                    client: client, key: key, ways: ways, onBack: onBack,
                    onEdit: { stage = .editing(key: key) }, onSent: { stage = .analysis(id: $0) }
                )
            case let .analysis(id):
                AnalysisScreen(client: client, id: id, ways: ways, onBack: onBack)
            }
        }
        .id(stage)
        .background(Color.ground)
    }
}
