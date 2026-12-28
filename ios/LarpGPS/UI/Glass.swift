import SwiftUI
import UIKit

/// Translucent panel with a soft sheen and a bright upper edge, as on Android, over the system blur.
private struct Glass: ViewModifier {
    @Environment(\.look) private var look
    @Environment(\.accessibilityReduceTransparency) private var opaque
    let radius: CGFloat
    let strong: Bool

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        let tint = opaque ? 1 : 1 - (strong ? 0.2 : 0.45) * look.glass
        content
            .background {
                shape.fill(.ultraThinMaterial)
                shape.fill(look.surface.opacity(tint))
                shape.fill(LinearGradient(colors: [.white.opacity(look.palette.light ? 0.5 : 0.07), .clear], startPoint: .top, endPoint: .center))
            }
            .overlay {
                shape.strokeBorder(LinearGradient(colors: [look.palette.light ? .white : look.accentLight.opacity(min(0.16 + 0.16 * look.glow, 0.5)), look.line.opacity(0.75)],
                                                  startPoint: .top, endPoint: .center))
            }
            .contentShape(shape)
    }
}

extension View {
    func glass(_ radius: CGFloat = 24, strong: Bool = false) -> some View { modifier(Glass(radius: radius, strong: strong)) }
}

/// Page background with one dim light source behind the title.
struct Ambient: View {
    @Environment(\.look) private var look
    var body: some View {
        look.bg.overlay(alignment: .topLeading) {
            RadialGradient(colors: [look.accent.opacity((look.palette.light ? 0.07 : 0.13) * min(look.glow, 1.6)), .clear], center: UnitPoint(x: 0.18, y: -0.05), startRadius: 0, endRadius: 400)
        }.ignoresSafeArea()
    }
}

struct Card<Content: View>: View {
    @Environment(\.look) private var look
    var padding: CGFloat = 16
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(look.bg2, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(look.line.opacity(0.6)) }
    }
}

enum Haptic {
    @MainActor static func tap(_ look: Look) { if look.haptics { UIImpactFeedbackGenerator(style: .light).impactOccurred() } }
    @MainActor static func result(_ good: Bool, _ look: Look) { if look.haptics { UINotificationFeedbackGenerator().notificationOccurred(good ? .success : .error) } }
}

struct PillStyle: ButtonStyle {
    enum Kind { case primary, secondary, danger }
    @Environment(\.look) private var look
    @Environment(\.isEnabled) private var enabled
    var kind = Kind.secondary
    var wide = true

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.subheadline.weight(.semibold))
            .multilineTextAlignment(.center)
            .foregroundStyle(kind == .primary ? look.onAccent : kind == .danger ? look.danger : look.ink)
            .padding(.horizontal, 18).padding(.vertical, 6)
            .frame(maxWidth: wide ? .infinity : nil, minHeight: look.compact ? 44 : 50)
            .background {
                if kind == .primary {
                    Capsule().fill(LinearGradient(colors: [look.accentLight.mix(look.accent, 0.65), look.accentDeep.mix(look.accent, 0.25)], startPoint: .top, endPoint: .bottom))
                        .shadow(color: enabled ? look.accent.opacity(0.35 * min(look.glow, 2)) : .clear, radius: 10, y: 3)
                } else {
                    Capsule().fill(look.surface)
                }
            }
            .overlay { Capsule().strokeBorder(kind == .primary ? .white.opacity(0.2) : look.line) }
            .opacity(enabled ? 1 : 0.4)
            .scaleEffect(configuration.isPressed ? 1 - 0.05 * look.motion : 1)
            .animation(look.animation(0.25), value: configuration.isPressed)
            .contentShape(Capsule())
    }
}

extension Color {
    /// `amount` 0 keeps this colour, 1 gives `other`.
    func mix(_ other: Color, _ amount: Double) -> Color {
        var a = (r: CGFloat(0), g: CGFloat(0), b: CGFloat(0), o: CGFloat(0)), b = a
        UIColor(self).getRed(&a.r, green: &a.g, blue: &a.b, alpha: &a.o)
        UIColor(other).getRed(&b.r, green: &b.g, blue: &b.b, alpha: &b.o)
        return Color(.sRGB, red: a.r + (b.r - a.r) * amount, green: a.g + (b.g - a.g) * amount, blue: a.b + (b.b - a.b) * amount, opacity: 1)
    }
}

struct Pill: View {
    @Environment(\.look) private var look
    let text: String
    var icon: String?
    var kind = PillStyle.Kind.secondary
    var wide = true
    /// The action gives its own haptic answer.
    var quiet = false
    let action: () -> Void

    var body: some View {
        Button { if !quiet { Haptic.tap(look) }; action() } label: {
            HStack(spacing: 8) {
                if let icon { Image(systemName: icon).accessibilityHidden(true) }
                Text(text)
            }
        }.buttonStyle(PillStyle(kind: kind, wide: wide))
    }
}

struct GlassButton: View {
    @Environment(\.look) private var look
    let icon: String
    let label: String
    var tint: Color?
    let action: () -> Void
    var body: some View {
        Button { Haptic.tap(look); action() } label: {
            Image(systemName: icon).font(.system(size: 18, weight: .medium)).foregroundStyle(tint ?? look.ink).frame(width: 46, height: 46).glass(23)
        }.buttonStyle(.plain).accessibilityLabel(label)
    }
}

/// Lays children out in rows and wraps, so no choice is ever cut off at the edge.
struct Flow: Layout {
    var spacing: CGFloat = 8

    private func arrange(_ width: CGFloat, _ subviews: Subviews) -> (frames: [CGRect], size: CGSize) {
        var frames: [CGRect] = [], x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            var size = view.sizeThatFits(.unspecified)
            if size.width > width { size = view.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
            // The width handed back when placing is the one measured before, give or take a rounding error.
            if x > 0, x + size.width > width + 0.5 { x = 0; y += row + spacing; row = 0 }
            frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + spacing
            row = max(row, size.height)
            widest = max(widest, x - spacing)
        }
        return (frames, CGSize(width: widest, height: y + row))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(proposal.width ?? .infinity, subviews).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, frame) in zip(subviews, arrange(bounds.width, subviews).frames) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: ProposedViewSize(frame.size))
        }
    }
}

struct Chip: View {
    @Environment(\.look) private var look
    let text: String
    var selected = false
    let action: () -> Void
    var body: some View {
        Button { Haptic.tap(look); action() } label: {
            Text(text).font(.footnote.weight(.medium)).foregroundStyle(selected ? look.ink : look.muted)
                .padding(.horizontal, 14).frame(minHeight: 44)
                .background(selected ? look.accent.opacity(0.22) : look.ink.opacity(0.05), in: Capsule())
                .overlay { Capsule().strokeBorder(selected ? look.accent : look.line) }
        }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
    }
}

struct Chips<T: Hashable>: View {
    let options: [T]
    let selected: T?
    let label: (T) -> String
    let action: (T) -> Void
    var body: some View {
        Flow { ForEach(options, id: \.self) { o in Chip(text: label(o), selected: o == selected) { action(o) } } }
    }
}

struct SliderRow: View {
    @Environment(\.look) private var look
    let title: String
    let shown: String
    var range: ClosedRange<Double> = 0...1
    @Binding var value: Double
    var body: some View {
        VStack(spacing: 2) {
            HStack {
                Text(title)
                Spacer()
                Text(shown).font(.footnote.weight(.medium)).monospacedDigit().foregroundStyle(look.accentLight)
            }.accessibilityHidden(true)
            Slider(value: $value, in: range).tint(look.accent).accessibilityLabel(title).accessibilityValue(shown)
        }
    }
}

struct SpeedSlider: View {
    let title: String
    let speed: Double
    let unit: SpeedUnit
    let change: (Double) -> Void
    var body: some View {
        SliderRow(title: title, shown: unit.format(speed), value: Binding(get: { Speed.toSlider(speed) }, set: { change(Speed.fromSlider($0)) }))
    }
}

struct LinkRow: View {
    @Environment(\.look) private var look
    let title: String
    var subtitle: String?
    var icon: String?
    var role: ButtonRole?
    let action: () -> Void
    var body: some View {
        Button(role: role) { Haptic.tap(look); action() } label: { RowLabel(title: title, subtitle: subtitle, icon: icon, danger: role == .destructive) }.buttonStyle(.plain)
    }
}

struct RowLabel: View {
    @Environment(\.look) private var look
    let title: String
    var subtitle: String?
    var icon: String?
    var danger = false
    var body: some View {
        HStack(spacing: 14) {
            if let icon { Image(systemName: icon).frame(width: 24).foregroundStyle(danger ? look.danger : look.accentLight).accessibilityHidden(true) }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(danger ? look.danger : look.ink)
                if let subtitle { Text(subtitle).font(.footnote).foregroundStyle(look.muted) }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.footnote).foregroundStyle(look.muted).accessibilityHidden(true)
        }
        .multilineTextAlignment(.leading).frame(minHeight: 50).contentShape(Rectangle())
    }
}

struct EmptyState: View {
    @Environment(\.look) private var look
    let icon: String
    let title: String
    let message: String
    var action: String?
    var run: () -> Void = {}
    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: icon).font(.largeTitle).foregroundStyle(look.accent).accessibilityHidden(true)
            Text(title).font(.headline)
            Text(message).font(.subheadline).foregroundStyle(look.muted).multilineTextAlignment(.center)
            if let action { Pill(text: action, wide: false, action: run).padding(.top, 8) }
        }.frame(maxWidth: .infinity).padding(.vertical, 40).padding(.horizontal, 24)
    }
}

struct Notice: View {
    @Environment(\.look) private var look
    let text: String
    let dismiss: () -> Void
    var body: some View {
        HStack {
            Image(systemName: "exclamationmark.triangle").foregroundStyle(look.danger).accessibilityHidden(true)
            Text(text).font(.footnote)
            Spacer(minLength: 0)
            Button(action: dismiss) { Image(systemName: "xmark").foregroundStyle(look.muted).frame(width: 44, height: 44) }.accessibilityLabel("Dismiss message")
        }.padding(.leading, 14).glass(18, strong: true)
    }
}

struct PageTitle: View {
    let text: String
    var body: some View { Text(text).font(.title2.weight(.semibold)).padding(.vertical, 12).accessibilityAddTraits(.isHeader) }
}

struct Stat: View {
    @Environment(\.look) private var look
    let label: String
    let value: String
    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.caption).foregroundStyle(look.muted)
            Text(value).font(.headline).monospacedDigit()
        }.frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
    }
}
