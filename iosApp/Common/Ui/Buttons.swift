import SwiftUI

enum ButtonKind {
    /// The one thing to do here.
    case main
    case soft
    /// Deletes everything.
    case danger

    var background: Color {
        switch self {
        case .main: .brand
        case .soft: .brandSoft
        case .danger: .stop
        }
    }

    var ink: Color {
        switch self {
        case .main: .onBrand
        case .soft: .onBrandSoft
        case .danger: .onStop
        }
    }
}

/// As wide as its place, and never lower than 50 points (spec 003, NFR-4). While it is busy, it does not react.
struct WideButton: View {
    private let title: LocalizedStringResource
    private let icon: String?
    private let kind: ButtonKind
    private let isBusy: Bool
    private let action: () -> Void
    @Environment(\.isEnabled) private var isEnabled

    init(
        _ title: LocalizedStringResource, icon: String? = nil, kind: ButtonKind = .main, isBusy: Bool = false,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.icon = icon
        self.kind = kind
        self.isBusy = isBusy
        self.action = action
    }

    var body: some View {
        Button {
            if !isBusy { action() }
        } label: {
            HStack(spacing: 8) {
                if isBusy { ProgressView().tint(kind.ink) }
                if let icon { Image(systemName: icon).accessibilityHidden(true) }
                Text(title).multilineTextAlignment(.center)
            }
            .font(.body.weight(.semibold))
            .foregroundStyle(isEnabled ? kind.ink : Color.muted)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 50)
            .background(isEnabled ? kind.background : Color.line, in: .rect(cornerRadius: 25))
            .contentShape(.rect(cornerRadius: 25))
        }
        .buttonStyle(SolidButtonStyle())
        .accessibilityValue(isBusy ? Text(.updating) : Text(verbatim: ""))
    }
}

/// The plain style makes a disabled button so pale that nobody can read it.
private struct SolidButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.opacity(configuration.isPressed ? 0.7 : 1)
    }
}

/// Only words. The place for a finger is higher than they are.
struct TextButton: View {
    private let title: LocalizedStringResource
    private let icon: String?
    private let ink: Color
    private let action: () -> Void
    @Environment(\.isEnabled) private var isEnabled

    init(_ title: LocalizedStringResource, icon: String? = nil, ink: Color = .brand, action: @escaping () -> Void) {
        self.title = title
        self.icon = icon
        self.ink = ink
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon { Image(systemName: icon).accessibilityHidden(true) }
                Text(title)
            }
            .foregroundStyle(ink)
            .frame(minHeight: 44)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .opacity(isEnabled ? 1 : 0.4)
    }
}

/// Asks before it deletes. The warning says what will be lost.
struct DeleteButton: View {
    var title: LocalizedStringResource = .delete
    var question: LocalizedStringResource = .deleteTitle
    let warning: LocalizedStringResource
    let onDelete: () -> Void
    @State private var isAsking = false

    var body: some View {
        TextButton(title, ink: .stop) { isAsking = true }
            .fontWeight(.semibold)
            .frame(maxWidth: .infinity)
            .deleteQuestion($isAsking, question, warning, onDelete)
    }
}

extension View {
    func deleteQuestion(
        _ isAsking: Binding<Bool>, _ question: LocalizedStringResource, _ warning: LocalizedStringResource,
        _ onDelete: @escaping () -> Void
    ) -> some View {
        alert(Text(question), isPresented: isAsking) {
            Button(role: .destructive, action: onDelete) { Text(.delete) }
            Button(role: .cancel) {} label: { Text(.cancel) }
        } message: {
            Text(warning)
        }
    }
}

/// Buttons at the bottom of a screen. The content goes under them.
struct BottomBar<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(spacing: 8) { content }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 8)
            .frame(maxWidth: .infinity)
            .background(Color.ground)
    }
}

/// Two things in one line, or one under another with a large font: half of the screen is too narrow for a word then.
struct SideBySide<Content: View>: View {
    var spacing: CGFloat = 10
    @ViewBuilder let content: Content
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: spacing))
            : AnyLayout(HStackLayout(alignment: .top, spacing: spacing))
        layout { content }
    }
}
