import Foundation
@testable import JobHunter2
import Phone
import Testing
import UniformTypeIdentifiers

/// Spec 002, section 10, FR-1.
@MainActor
struct SharedTextTests {
    private static let link = "https://jobs.example.com/android"

    @Test func ac43_theLinkGoesAfterTheText() {
        #expect(SharedText.join(text: "Android developer", link: Self.link) == "Android developer\n\(Self.link)")
        #expect(SharedText.join(text: nil, link: Self.link) == Self.link)
        #expect(SharedText.join(text: Self.link, link: Self.link) == Self.link)
        #expect(SharedText.join(text: " \n", link: Self.link) == Self.link)
        #expect(SharedText.join(text: "Android developer", link: nil) == "Android developer")
        #expect(SharedText.join(text: " ", link: nil) == nil)
    }

    @Test func ac21_oneTextStaysAsItIs() async {
        let text = " Android developer\n\(Self.link)\n"
        let item = NSExtensionItem()
        item.attachments = [NSItemProvider(item: text as NSString, typeIdentifier: UTType.plainText.identifier)]
        #expect(await SharedText.read([item]) == text)
    }

    @Test func whatSafariGives() async throws {
        let item = NSExtensionItem()
        item.attachments = try [
            NSItemProvider(item: "Android developer" as NSString, typeIdentifier: UTType.plainText.identifier),
            NSItemProvider(item: #require(NSURL(string: Self.link)), typeIdentifier: UTType.url.identifier),
        ]
        #expect(await SharedText.read([item]) == "Android developer\n\(Self.link)")
    }

    @Test func aFileIsNotAVacancy() async {
        let item = NSExtensionItem()
        item.attachments = [NSItemProvider(item: NSURL(fileURLWithPath: "/tmp/cv.pdf"), typeIdentifier: UTType.fileURL.identifier)]
        #expect(await SharedText.read([item]) == nil)
        #expect(await SharedText.read([]) == nil)
    }

    @Test func ac38_whatCannotBeAVacancyOpensTheField() {
        #expect(Phone.shareProblem(text: nil) == .NOTHING_SHARED)
        #expect(Phone.shareProblem(text: "  ") == .NOTHING_SHARED)
        #expect(Phone.shareProblem(text: String(repeating: "a", count: 40001)) == .SHARED_TOO_LONG)
        #expect(Phone.shareProblem(text: String(repeating: "a", count: 40000)) == nil)
        #expect(Phone.shareProblem(text: "short") == nil)
    }
}
