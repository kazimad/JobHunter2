import SwiftUI

struct Card<Content: View>: View {
    var background: Color = .surface
    var spacing: CGFloat = 12
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: spacing) { content }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(background, in: .rect(cornerRadius: 24))
    }
}

/// A title above a card.
struct TitledCard<Content: View>: View {
    let title: LocalizedStringResource
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle(title: title).padding(.horizontal, 16)
            Card { content }
        }
    }
}

struct SectionTitle: View {
    let title: LocalizedStringResource
    var ink: Color = .muted

    var body: some View { Text(title).font(.headline).foregroundStyle(ink).accessibilityAddTraits(.isHeader) }
}

struct Hint: View {
    private let text: String

    init(_ text: String) { self.text = text }

    init(_ text: LocalizedStringResource) { self.text = words(text) }

    var body: some View { Text(verbatim: text).font(.subheadline).foregroundStyle(Color.muted) }
}

/// Something has worked. VoiceOver reads it when it appears.
struct SuccessCard: View {
    let title: String
    let text: LocalizedStringResource?

    var body: some View {
        Card(background: .fitSoft) {
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: "checkmark.circle").font(.title3).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: title).font(.headline)
                    if let text { Text(text).font(.subheadline) }
                }
            }
            .foregroundStyle(Color.fit)
        }
        .accessibilityElement(children: .combine)
        .announced(title)
    }
}

/// One thing that happened, in words. The colour only helps (spec 003, NFR-3).
struct Message<Content: View>: View {
    let icon: String
    var tint: Color = .brand
    let title: String
    var text: LocalizedStringResource?
    @ViewBuilder let content: Content

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: icon).font(.system(size: 36)).foregroundStyle(tint).padding(.bottom, 4).accessibilityHidden(true)
            Text(verbatim: title).font(.title3.bold()).foregroundStyle(Color.ink).accessibilityAddTraits(.isHeader)
            if let text { Text(text).foregroundStyle(Color.muted) }
            content
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 16)
        .announced(title)
    }
}

extension Message where Content == EmptyView {
    init(icon: String, tint: Color = .brand, title: String, text: LocalizedStringResource? = nil) {
        self.init(icon: icon, tint: tint, title: title, text: text) {}
    }
}

/// In the middle of the screen, and it scrolls: with a large font it can be higher than the screen (spec 003, NFR-4).
struct Centred<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        GeometryReader { place in
            ScrollView {
                VStack(spacing: 16) { content }.frame(maxWidth: .infinity, minHeight: place.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background(Color.ground)
    }
}

/// The time of the work is not known.
struct Waiting: View {
    var body: some View { ProgressView().controlSize(.large).frame(maxWidth: .infinity).padding(16) }
}

struct ErrorText: View {
    private let text: String

    init(_ text: String) { self.text = text }

    var body: some View { Text(verbatim: text).foregroundStyle(Color.stop).announced(text) }
}

/// The words of a failure. Without a session there is a way to sign in, but not from the window "Share".
struct FailureMessage: View {
    let failure: any ApiFailure
    let onSignIn: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ErrorText(words(failure))
            if failure.needsSignIn, let onSignIn { TextButton(.signIn, action: onSignIn) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Instead of a screen that has nothing to show.
struct LoadFailure: View {
    let failure: any ApiFailure
    let onRetry: () -> Void
    let onSignIn: () -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                FailureMessage(failure: failure, onSignIn: onSignIn)
                if !failure.needsSignIn { WideButton(.tryAgain, kind: .soft, action: onRetry) }
            }
            .padding(16)
        }
        .background(Color.ground)
    }
}

extension View {
    /// The user waits for these words, or does not expect them, so VoiceOver reads them when they come and when they change.
    func announced(_ text: String) -> some View {
        onChange(of: text, initial: true) { AccessibilityNotification.Announcement(text).post() }
    }
}
