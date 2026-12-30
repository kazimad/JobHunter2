import Client
import SwiftUI

/// What the user reads stays where it is when a part above it changes by itself (spec 006, FR-34 and AC-45). What the user opens grows down, as
/// always.
@MainActor
@Observable
final class ReadingPlace {
    static let space = NamedCoordinateSpace.named("result")

    fileprivate var position = ScrollPosition()
    /// Where the screen is now. Nothing is drawn from it.
    @ObservationIgnored private var offset: CGFloat = 0
    /// Two parts can change at the same time, and any of them can say it first. So both compare themselves with the same place.
    @ObservationIgnored private var shift: CGFloat = 0

    fileprivate func scrolled(to offset: CGFloat) {
        self.offset = offset
        shift = 0
    }

    fileprivate func changed(_ part: Part, from old: Part) {
        let change = part.height - old.height
        guard part.state != old.state, change != 0, old.top < offset else { return }
        shift += change
        position.scrollTo(y: offset + shift)
    }

    /// Where a part is, and the state that it was drawn for.
    fileprivate struct Part: Equatable {
        let top: CGFloat
        let height: CGFloat
        let state: Int
    }
}

extension View {
    /// For the view that scrolls.
    func keeps(_ place: ReadingPlace) -> some View {
        @Bindable var place = place
        return scrollPosition($place.position)
            .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { place.scrolled(to: $1) }
            .environment(place)
    }

    /// For a part that can change by itself: the start of the part is above the screen, and what is under it does not move.
    func keepsPlaceBelow(_ state: AnalysisState) -> some View { modifier(KeepsPlaceBelow(state: state.hashValue)) }
}

private struct KeepsPlaceBelow: ViewModifier {
    let state: Int
    @Environment(ReadingPlace.self) private var place

    func body(content: Content) -> some View {
        content.onGeometryChange(for: ReadingPlace.Part.self) { [state] in
            let frame = $0.frame(in: ReadingPlace.space)
            return ReadingPlace.Part(top: frame.minY, height: frame.height, state: state)
        } action: { old, new in
            place.changed(new, from: old)
        }
    }
}
