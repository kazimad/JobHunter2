import SwiftUI

/// Colours of the mockups, the same as on Android. A verdict has its own pair, a text on a background: `stop`, `ask` ("check it") and
/// `fit`. `mark` is behind a quote from the vacancy. PaletteTests checks the contrast.
struct Shade {
    let light: UInt32
    let dark: UInt32

    static let ground = Shade(light: 0xF2F4F7, dark: 0x101419)
    static let surface = Shade(light: 0xFFFFFF, dark: 0x1B2129)
    static let ink = Shade(light: 0x14181F, dark: 0xEDF1F5)
    static let muted = Shade(light: 0x525D6B, dark: 0xA9B4C1)
    static let line = Shade(light: 0xD5DBE3, dark: 0x303A45)
    static let field = Shade(light: 0x7C8795, dark: 0x8793A1)
    static let brand = Shade(light: 0x1F3FD0, dark: 0xB4C3FF)
    static let onBrand = Shade(light: 0xFFFFFF, dark: 0x0C1B5E)
    static let brandSoft = Shade(light: 0xDFE5FF, dark: 0x2A3873)
    static let onBrandSoft = Shade(light: 0x142A8F, dark: 0xDCE3FF)
    static let stop = Shade(light: 0xA3211A, dark: 0xFFB9AE)
    static let onStop = Shade(light: 0xFFFFFF, dark: 0x3B0D08)
    static let stopSoft = Shade(light: 0xFBDFDB, dark: 0x571F19)
    static let ask = Shade(light: 0x6E4300, dark: 0xFFD28A)
    static let askSoft = Shade(light: 0xFFE6B8, dark: 0x4B3400)
    static let fit = Shade(light: 0x0A5563, dark: 0x98E0EB)
    static let fitSoft = Shade(light: 0xCDEBF0, dark: 0x0C414C)
    static let mark = Shade(light: 0xFFF0A3, dark: 0x574800)
    static let onMark = Shade(light: 0x2A2400, dark: 0xFFF3BF)
    static let snack = Shade(light: 0x262C35, dark: 0xE4E9EF)
    static let onSnack = Shade(light: 0xF2F4F7, dark: 0x171B21)
    static let snackAction = Shade(light: 0xB9C7FF, dark: 0x1F3FD0)

    var color: Color { Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: dark) : UIColor(rgb: light) }) }
}

extension Color {
    static let ground = Shade.ground.color
    static let surface = Shade.surface.color
    static let ink = Shade.ink.color
    static let muted = Shade.muted.color
    static let line = Shade.line.color
    static let field = Shade.field.color
    static let brand = Shade.brand.color
    static let onBrand = Shade.onBrand.color
    static let brandSoft = Shade.brandSoft.color
    static let onBrandSoft = Shade.onBrandSoft.color
    static let stop = Shade.stop.color
    static let onStop = Shade.onStop.color
    static let stopSoft = Shade.stopSoft.color
    static let ask = Shade.ask.color
    static let askSoft = Shade.askSoft.color
    static let fit = Shade.fit.color
    static let fitSoft = Shade.fitSoft.color
    static let mark = Shade.mark.color
    static let onMark = Shade.onMark.color
    static let snack = Shade.snack.color
    static let onSnack = Shade.onSnack.color
    static let snackAction = Shade.snackAction.color
}

private extension UIColor {
    convenience init(rgb: UInt32) {
        self.init(
            red: CGFloat(rgb >> 16 & 0xFF) / 255, green: CGFloat(rgb >> 8 & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: 1
        )
    }
}
