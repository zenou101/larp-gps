import SwiftUI

private enum SettingsPage: String, Hashable { case appearance = "Appearance", map = "Map", simulation = "Simulation", joystick = "Joystick", privacy = "Privacy and data", limits = "What iPhone allows", about = "About" }

struct SettingsScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look

    var body: some View {
        NavigationStack {
            Page(title: "Settings") {
                Card {
                    link(.appearance, app.settings.theme.label, "paintpalette")
                    link(.map, app.settings.mapLook.label, "square.3.layers.3d")
                    link(.simulation, "Speed, timer and confirmation", "play")
                    link(.joystick, app.settings.joystick ? "On the map" : "Off", "dpad")
                }
                Card {
                    link(.limits, "In-app simulation and the whole phone", "iphone")
                    link(.privacy, nil, "lock.shield")
                    link(.about, "Version \(Bundle.main.version)", "info.circle")
                }
            }
            .background(Ambient())
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: SettingsPage.self) { page in
                SettingsDetail(page: page).background(Ambient()).navigationTitle(page.rawValue).navigationBarTitleDisplayMode(.inline)
            }
        }
    }

    private func link(_ page: SettingsPage, _ subtitle: String?, _ icon: String) -> some View {
        NavigationLink(value: page) { RowLabel(title: page.rawValue, subtitle: subtitle, icon: icon) }.buttonStyle(.plain)
    }
}

extension Bundle { var version: String { infoDictionary?["CFBundleShortVersionString"] as? String ?? "" } }

private struct SettingsDetail: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    let page: SettingsPage
    @State private var clearing = false

    private func percent(_ v: Double) -> String { "\(Int((v * 100).rounded()))%" }

    var body: some View {
        @Bindable var app = app
        Page {
            switch page {
            case .appearance:
                Card { ThemePicker() }
                Card {
                    VStack(spacing: 14) {
                        SliderRow(title: "Glow intensity", shown: percent(app.settings.glow), range: 0...2, value: $app.settings.glow)
                        SliderRow(title: "Glass transparency", shown: percent(app.settings.glass), value: $app.settings.glass)
                        SliderRow(title: "Animation intensity", shown: percent(app.settings.animation), value: $app.settings.animation)
                        toggle("Reduced motion", "Also follows the iPhone setting", $app.settings.reducedMotion)
                        toggle("Haptic feedback", nil, $app.settings.haptics)
                        toggle("AMOLED black", "Pure black behind menus on dark themes", $app.settings.amoled)
                        toggle("Compact mode", "Smaller navigation and controls", $app.settings.compact)
                    }
                }
            case .map:
                Card {
                    Chips(options: MapLook.allCases, selected: app.settings.mapLook, label: \.label) { app.settings.mapLook = $0 }
                    Text("Maps by Apple.").font(.footnote).foregroundStyle(look.muted).padding(.top, 10)
                }
            case .simulation:
                Card {
                    VStack(alignment: .leading, spacing: 14) {
                        toggle("Confirm before starting", nil, $app.settings.confirmStart)
                        Text("Session timer")
                        TimerChips()
                        Text("New destination while running")
                        Chips(options: [false, true], selected: app.settings.moveByDefault, label: { $0 ? "Move there" : "Jump there" }) { app.settings.moveByDefault = $0 }
                        Text("Default speed and units")
                        SpeedChoices()
                    }
                }
            case .joystick:
                Card {
                    VStack(alignment: .leading, spacing: 14) {
                        toggle("Joystick on the map", "Shown only while a simulation runs", $app.settings.joystick)
                        Text("Position")
                        Chips(options: [false, true], selected: app.settings.joystickOnRight, label: { $0 ? "Right" : "Left" }) { app.settings.joystickOnRight = $0 }
                        SliderRow(title: "Size", shown: "\(Int(app.settings.joystickSize)) pt", range: 110...220, value: $app.settings.joystickSize)
                        SliderRow(title: "Opacity", shown: percent(app.settings.joystickOpacity), range: 0.3...1, value: $app.settings.joystickOpacity)
                        SliderRow(title: "Sensitivity", shown: percent(app.settings.sensitivity), range: 0.5...2, value: $app.settings.sensitivity)
                        SliderRow(title: "Dead zone", shown: percent(app.settings.deadZone), range: 0...0.4, value: $app.settings.deadZone)
                    }
                }
                Text("iOS does not let apps draw a joystick over other apps.").font(.footnote).foregroundStyle(look.muted)
            case .limits:
                para("Inside Larp GPS", "The simulated position, routes, joystick and playback work fully on the map in this app. They pause when you leave the app or lock the iPhone, and carry on from the same spot.")
                para("Other apps", "They keep seeing your real location. Apple provides no public way for an app to change it, and Larp GPS does not pretend to.")
                para("The whole phone, for developers", "Xcode on a Mac can simulate a location on a connected iPhone in Developer Mode, or in Simulator. Use Export for Xcode in a route's options to get a file it can play. This needs the computer; the app cannot start it.")
            case .privacy:
                Card { toggle("Keep history", "Simulated locations only", $app.settings.historyEnabled) }
                para("Stored on this iPhone", "Saved places, routes, simulated history, recent searches and settings. They are left out of backups. Your real location is never recorded as history. If you use My location in a route you save, that point is saved with it.")
                para("Apple Maps", "Apple receives the map areas you view, your searches, and the coordinates of points you tap, to name them.")
                para("Road routes", "routing.openstreetmap.de receives your route points, including your real position if you choose My location as one. Straight line, flight and area modes send nothing.")
                para("Nothing else", "No accounts, analytics, advertising, tracking or server of our own.")
                Pill(text: "Clear local data", icon: "trash", kind: .danger) { clearing = true }
            case .about:
                para("Larp GPS \(Bundle.main.version)", "Free. No ads, accounts, purchases or tracking.")
                para("Credits", "Maps and search: Apple. Road routing: FOSSGIS OSRM. Road data © OpenStreetMap contributors (ODbL), openstreetmap.org/copyright.")
            }
        }
        .confirmationDialog("Clear local data?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Clear everything", role: .destructive) { app.clearAll() }
        } message: { Text("Saved places, routes, history and searches will be removed. This cannot be undone.") }
    }

    private func toggle(_ title: String, _ subtitle: String?, _ value: Binding<Bool>) -> some View {
        Toggle(isOn: value) { Text(title); if let subtitle { Text(subtitle) } }.tint(look.accent)
    }

    private func para(_ title: String, _ text: String) -> some View {
        Card {
            Text(title).font(.headline)
            Text(text).font(.subheadline).foregroundStyle(look.muted).padding(.top, 4)
        }
    }
}

private struct ThemePicker: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look

    var body: some View {
        let custom = Binding(get: { Color(rgb: app.settings.customAccent) }, set: { app.settings.customAccent = $0.rgb; app.settings.theme = .custom })
        VStack(alignment: .leading, spacing: 14) {
            Text("Theme").font(.headline)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 78), spacing: 10)], spacing: 14) {
                ForEach(ThemeId.allCases, id: \.self) { theme in
                    let p = Palette.make(theme, custom: app.settings.customAccent, amoled: app.settings.amoled)
                    let chosen = theme == app.settings.theme
                    Button { Haptic.tap(look); withAnimation(look.animation()) { app.settings.theme = theme } } label: {
                        VStack(spacing: 6) {
                            RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color(rgb: p.bg)).frame(height: 60)
                                .overlay { Circle().fill(LinearGradient(colors: [Color(rgb: p.accentLight), Color(rgb: p.accentDeep)], startPoint: .top, endPoint: .bottom)).frame(width: 26, height: 26) }
                                .overlay { RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(chosen ? look.accent : look.line, lineWidth: chosen ? 2 : 1) }
                            Text(theme.label).font(.caption.weight(.medium)).foregroundStyle(chosen ? look.ink : look.muted).lineLimit(1).minimumScaleFactor(0.7)
                        }
                    }.buttonStyle(.plain).accessibilityLabel(theme.label).accessibilityAddTraits(chosen ? .isSelected : [])
                }
            }
            ColorPicker("Custom accent colour", selection: custom, supportsOpacity: false)
        }
    }
}

extension Color {
    /// 0xRRGGBB, clamped to sRGB.
    var rgb: UInt32 {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        func byte(_ v: CGFloat) -> UInt32 { UInt32((min(max(v, 0), 1) * 255).rounded()) }
        return byte(r) << 16 | byte(g) << 8 | byte(b)
    }
}
