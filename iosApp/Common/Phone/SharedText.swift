import Foundation
import UniformTypeIdentifiers

/// What another app shares. iOS gives a text and a link apart from each other (spec 002, section 10, FR-1).
enum SharedText {
    /// Without the link a vacancy would have no source, so it goes after the text. A text alone stays as it is.
    static func join(text: String?, link: String?) -> String? {
        let words = text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard let link, !link.isEmpty else { return words.isEmpty ? nil : text }
        return words.isEmpty || words == link ? link : words + "\n" + link
    }

    @MainActor
    static func read(_ items: [NSExtensionItem]) async -> String? {
        var text: String?
        var link: String?
        for provider in items.flatMap({ $0.attachments ?? [] }) {
            if link == nil, provider.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
                let url = try? await provider.loadItem(forTypeIdentifier: UTType.url.identifier) as? URL
                // A file is also a link, but nobody outside this phone can open it.
                if let url, !url.isFileURL { link = url.absoluteString }
            } else if text == nil, provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
                text = try? await provider.loadItem(forTypeIdentifier: UTType.plainText.identifier) as? String
            }
        }
        return join(text: text ?? items.lazy.compactMap(\.attributedContentText?.string).first, link: link)
    }
}
