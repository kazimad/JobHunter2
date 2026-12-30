import KotlinCoroutineSupport
import Observation
import Phone
import SwiftUI

/// A ViewModel of the common code on a screen. It follows the state, and ends the work of the ViewModel together with the screen.
@MainActor
@Observable
final class Live<Model: ViewModel, State> {
    private(set) var state: State

    @ObservationIgnored nonisolated(unsafe) let model: Model
    @ObservationIgnored private var following: Task<Void, Never>?

    init(_ model: Model, _ states: (Model) -> any KotlinTypedStateFlow<State>) {
        self.model = model
        let states = states(model)
        state = states.value
        following = Task { [weak self] in
            do {
                for try await state in states.asAsyncSequence() {
                    guard let self else { return }
                    self.state = state
                }
            } catch {}
        }
    }

    deinit {
        following?.cancel()
        nonisolated(unsafe) let model = model
        Task { @MainActor in Phone.close(viewModel: model) }
    }
}

/// Creates [Live] once, when the screen appears. It lives as long as the screen is in the stack.
struct Keeping<Model: ViewModel, State, Content: View>: View {
    private let make: @MainActor () -> Live<Model, State>
    private let content: (Live<Model, State>) -> Content
    @SwiftUI.State private var live: Live<Model, State>?

    init(_ make: @escaping @MainActor () -> Live<Model, State>, @ViewBuilder content: @escaping (Live<Model, State>) -> Content) {
        self.make = make
        self.content = content
    }

    var body: some View {
        if let live {
            content(live)
        } else {
            Color.ground.ignoresSafeArea().onAppear { live = make() }
        }
    }
}

extension EnvironmentValues {
    /// False in the background. The window "Share" gets it from its host, `scenePhase` says nothing there.
    @Entry var isInFront = true
}

extension View {
    /// Android calls it "started": the screen is visible, and the app is not in the background.
    func onVisible(_ action: @escaping (Bool) -> Void) -> some View { modifier(Visibility(action: action)) }
}

private struct Visibility: ViewModifier {
    let action: (Bool) -> Void
    @Environment(\.isInFront) private var isInFront
    @State private var isOnScreen = false

    func body(content: Content) -> some View {
        content
            .onAppear { isOnScreen = true }
            .onDisappear { isOnScreen = false }
            .onChange(of: isOnScreen && isInFront) { _, isVisible in action(isVisible) }
    }
}
