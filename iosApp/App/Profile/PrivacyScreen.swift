import SwiftUI

/// The privacy policy (spec 004, FR-26 and FR-27). The texts are its only source. They change together with the code: a new kind of data,
/// a new receiver, or another time that something is kept.
struct PrivacyScreen: View {
    private static let sections: [(title: LocalizedStringResource, text: LocalizedStringResource)] = [
        (.privacyServer, .privacyServerText),
        (.privacyPhone, .privacyPhoneText),
        (.privacyGoogle, .privacyGoogleText),
        (.privacyClaude, .privacyClaudeText),
        (.privacySites, .privacySitesText),
        (.privacyLogs, .privacyLogsText),
        (.privacyCrashes, .privacyCrashesText),
        (.privacyDeletion, .privacyDeletionText),
    ]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(.privacyText)
                    Hint(.privacyDate)
                }
                ForEach(Self.sections, id: \.title.key) { section in
                    VStack(alignment: .leading, spacing: 8) {
                        SectionTitle(title: section.title, ink: .ink)
                        Text(section.text)
                    }
                }
            }
            .foregroundStyle(Color.ink)
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(Color.ground)
        .navigationTitle(Text(.privacyTitle))
        .navigationBarTitleDisplayMode(.inline)
    }
}
