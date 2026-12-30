import SwiftUI

/// A field for a vacancy, a CV or a note.
struct LongTextField: View {
    @Binding var text: String
    let label: LocalizedStringResource
    let hint: LocalizedStringResource
    var isReadOnly = false
    var isWrong = false
    var height: ClosedRange<CGFloat> = 160 ... 280
    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(label).font(.headline).foregroundStyle(Color.muted).padding(.horizontal, 16).accessibilityHidden(true)
            TextEditor(text: $text)
                .scrollContentBackground(.hidden)
                .focused($isFocused)
                .disabled(isReadOnly)
                .frame(minHeight: height.lowerBound, maxHeight: height.upperBound)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(Color.surface, in: .rect(cornerRadius: 24))
                .overlay { RoundedRectangle(cornerRadius: 24).strokeBorder(border, lineWidth: isWrong || isFocused ? 2 : 1) }
                .accessibilityLabel(Text(label))
                .accessibilityHint(Text(hint))
            Text(hint)
                .font(.footnote)
                .foregroundStyle(isWrong ? Color.stop : Color.muted)
                .padding(.horizontal, 16)
                .accessibilityHidden(true)
        }
    }

    private var border: Color { isWrong ? .stop : isFocused ? .brand : .field }
}
