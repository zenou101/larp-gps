import SwiftUI

enum ThemeId: String, Codable, CaseIterable, Sendable {
    case amethyst, obsidian, glacier, emerald, crimson, midnight, pearl, custom
    var label: String { rawValue.capitalized }
}

/// The same colours as the Android app, as 0xRRGGBB values.
struct Palette: Equatable, Sendable {
    var bg: UInt32 = 0x08080C
    var bg2: UInt32 = 0x101016
    var surface: UInt32 = 0x17161D
    var accent: UInt32
    var accentDeep: UInt32
    var accentLight: UInt32
    var onAccent: UInt32 = 0xFFFFFF
    var ink: UInt32 = 0xF5F5F7
    var muted: UInt32 = 0x9A98A8
    var line: UInt32 = 0x2C2B36
    var light = false

    static func make(_ theme: ThemeId, custom: UInt32, amoled: Bool) -> Palette {
        var p: Palette
        switch theme {
        case .amethyst: p = Palette(surface: 0x17131F, accent: 0xA855F7, accentDeep: 0x7C3AED, accentLight: 0xC084FC, ink: 0xF5F3FF, muted: 0x9994AA, line: 0x30283D)
        case .obsidian: p = Palette(bg: 0x000000, bg2: 0x0B0B0C, surface: 0x141416, accent: 0xC9CDD6, accentDeep: 0x9CA3AF, accentLight: 0xE5E7EB, onAccent: 0x0A0A0C, line: 0x2A2A2E)
        case .glacier: p = Palette(surface: 0x121920, accent: 0x7DD3FC, accentDeep: 0x38BDF8, accentLight: 0xBAE6FD, onAccent: 0x04131C, line: 0x243440)
        case .emerald: p = Palette(bg: 0x050807, bg2: 0x0B110F, surface: 0x121A17, accent: 0x34D399, accentDeep: 0x10B981, accentLight: 0x6EE7B7, onAccent: 0x03140E, line: 0x22332C)
        case .crimson: p = Palette(surface: 0x1B1215, accent: 0xDC2F4B, accentDeep: 0x9F1239, accentLight: 0xFB7185, line: 0x3A242A)
        case .midnight: p = Palette(bg: 0x070B17, bg2: 0x0D1324, surface: 0x131B31, accent: 0x6C8CFF, accentDeep: 0x4F6BE8, accentLight: 0xA5B8FF, line: 0x26324F)
        case .pearl: p = Palette(bg: 0xF4F4F6, bg2: 0xFFFFFF, surface: 0xFFFFFF, accent: 0x4B5563, accentDeep: 0x374151, accentLight: 0x4B5563, ink: 0x17171C, muted: 0x62626E, line: 0xD9D9E0, light: true)
        case .custom:
            // Perceived brightness decides whether text on the accent should be dark.
            let r = Double(custom >> 16 & 255), g = Double(custom >> 8 & 255), b = Double(custom & 255)
            let bright = 0.299 * r + 0.587 * g + 0.114 * b > 160
            p = Palette(accent: custom, accentDeep: blend(custom, 0x000000, 0.25), accentLight: blend(custom, 0xFFFFFF, 0.3), onAccent: bright ? 0x0A0A0C : 0xFFFFFF)
        }
        if amoled, !p.light, theme != .midnight { p.bg = 0 }
        return p
    }

    static func blend(_ a: UInt32, _ b: UInt32, _ t: Double) -> UInt32 {
        func mix(_ shift: UInt32) -> UInt32 {
            let from = Double((a >> shift) & 255), to = Double((b >> shift) & 255)
            let mixed: Double = from * (1 - t) + to * t
            return UInt32(min(max(mixed, 0), 255)) << shift
        }
        return mix(16) | mix(8) | mix(0)
    }
}

extension Color {
    init(rgb: UInt32) {
        self.init(.sRGB, red: Double(rgb >> 16 & 255) / 255, green: Double(rgb >> 8 & 255) / 255, blue: Double(rgb & 255) / 255)
    }
}

/// Palette plus the user's appearance choices, handed down through the environment.
struct Look: Equatable {
    var palette = Palette.make(.amethyst, custom: 0xF59E0B, amoled: true)
    var glow = 1.0
    var glass = 0.8
    var motion = 1.0
    var haptics = true
    var compact = false

    var bg: Color { Color(rgb: palette.bg) }
    var bg2: Color { Color(rgb: palette.bg2) }
    var surface: Color { Color(rgb: palette.surface) }
    var accent: Color { Color(rgb: palette.accent) }
    var accentDeep: Color { Color(rgb: palette.accentDeep) }
    var accentLight: Color { Color(rgb: palette.accentLight) }
    var onAccent: Color { Color(rgb: palette.onAccent) }
    var ink: Color { Color(rgb: palette.ink) }
    var muted: Color { Color(rgb: palette.muted) }
    var line: Color { Color(rgb: palette.line) }
    var danger: Color { Color(rgb: palette.light ? 0xB91C1C : 0xF87171) }
    var success: Color { Color(rgb: palette.light ? 0x047857 : 0x34D399) }
    var warning: Color { Color(rgb: palette.light ? 0x92600A : 0xFBBF24) }

    /// Nil turns an animation off.
    func animation(_ duration: Double = 0.35) -> Animation? { motion > 0 ? .spring(duration: duration * max(motion, 0.4)) : nil }
}

private struct LookKey: EnvironmentKey { static let defaultValue = Look() }
extension EnvironmentValues {
    var look: Look {
        get { self[LookKey.self] }
        set { self[LookKey.self] = newValue }
    }
}
