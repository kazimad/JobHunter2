import Foundation
@testable import JobHunter2
import Testing

/// WCAG 2.1 AA: 4.5 for text, 3 for the border of a field and for icons.
struct PaletteTests {
    private static let text: [(String, Shade, Shade)] = [
        ("ink on ground", .ink, .ground), ("ink on surface", .ink, .surface), ("muted on ground", .muted, .ground),
        ("muted on surface", .muted, .surface), ("brand on ground", .brand, .ground), ("brand on surface", .brand, .surface),
        ("onBrand on brand", .onBrand, .brand), ("onBrandSoft on brandSoft", .onBrandSoft, .brandSoft), ("stop on ground", .stop, .ground),
        ("stop on surface", .stop, .surface), ("stop on stopSoft", .stop, .stopSoft), ("onStop on stop", .onStop, .stop),
        ("ask on ground", .ask, .ground), ("ask on surface", .ask, .surface), ("ask on askSoft", .ask, .askSoft),
        ("fit on ground", .fit, .ground), ("fit on surface", .fit, .surface), ("fit on fitSoft", .fit, .fitSoft),
        ("onMark on mark", .onMark, .mark), ("onSnack on snack", .onSnack, .snack), ("snackAction on snack", .snackAction, .snack),
        ("a disabled button", .muted, .line),
    ]
    private static let shapes: [(String, Shade, Shade)] = [("field on ground", .field, .ground), ("field on surface", .field, .surface)]

    @Test func bothThemesAreReadable() {
        for theme in [\Shade.light, \Shade.dark] {
            for (name, ink, ground) in Self.text { #expect(contrast(ink[keyPath: theme], ground[keyPath: theme]) >= 4.5, "\(name)") }
            for (name, ink, ground) in Self.shapes { #expect(contrast(ink[keyPath: theme], ground[keyPath: theme]) >= 3, "\(name)") }
        }
    }

    private func contrast(_ one: UInt32, _ another: UInt32) -> Double {
        let bright = [luminance(one), luminance(another)].sorted()
        return (bright[1] + 0.05) / (bright[0] + 0.05)
    }

    private func luminance(_ rgb: UInt32) -> Double {
        let parts = [rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF].map { part in
            let value = Double(part) / 255
            return value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * parts[0] + 0.7152 * parts[1] + 0.0722 * parts[2]
    }
}
