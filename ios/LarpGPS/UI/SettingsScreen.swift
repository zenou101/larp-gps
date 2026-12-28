import SwiftUI

private enum SettingsPage: String, Hashable { case appearance = "Appearance", map = "Map", simulation = "Simulation", joystick = "Joystick", privacy = "Privacy and data", bridge = "Whole iPhone", limits = "What iPhone allows", help = "Help", diagnostics = "Diagnostics", updates = "Updates", about = "About", licences = "Software licences", credits = "Third-party acknowledgements" }

struct SettingsScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var path: [SettingsPage] = []

    var body: some View {
        NavigationStack(path: $path) {
            Page(title: "Settings") {
                Card {
                    link(.appearance, app.settings.theme.label, "paintpalette")
                    link(.map, app.settings.mapLook.label, "square.3.layers.3d")
                    link(.simulation, "Speed, timer and confirmation", "play")
                    link(.joystick, app.settings.joystick ? "On the map" : "Off", "dpad")
                }
                if app.simulator.running {
                    Card { LinkRow(title: "End the simulation", subtitle: "Stops everything at once", icon: "stop") { app.simulator.stop() } }
                }
                Card { link(.bridge, app.bridge.summary, "laptopcomputer.and.iphone") }
                Card {
                    link(.limits, "In-app simulation and the whole phone", "iphone")
                    link(.privacy, nil, "lock.shield")
                    link(.help, "Tour, Siri and troubleshooting", "questionmark.circle")
                    link(.diagnostics, nil, "waveform.path.ecg")
                    link(.updates, app.settings.updates.available(Bundle.main.version) ? "Version \(app.settings.updates.version) is available" : nil, "arrow.down.circle")
                    link(.about, "Version \(Bundle.main.version)", "info.circle")
                }
            }
            .background(Ambient())
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: SettingsPage.self) { page in
                SettingsDetail(page: page).background(Ambient()).navigationTitle(page.rawValue).navigationBarTitleDisplayMode(.inline)
            }
        }
        .onChange(of: app.reselected) { path = [] }
    }

    private func link(_ page: SettingsPage, _ subtitle: String?, _ icon: String) -> some View {
        NavigationLink(value: page) { RowLabel(title: page.rawValue, subtitle: subtitle, icon: icon) }.buttonStyle(.plain)
    }
}

extension Bundle { var version: String { infoDictionary?["CFBundleShortVersionString"] as? String ?? "" } }

private struct SettingsDetail: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.openURL) private var openURL
    let page: SettingsPage
    @State private var clearing = false
    @State private var importing = false
    @State private var exporting = false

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
                        SliderRow(title: "Animation intensity", shown: percent(app.settings.motion), value: $app.settings.motion)
                        toggle("Reduced motion", "Also follows the iPhone setting", $app.settings.reducedMotion)
                        toggle("Haptic feedback", nil, $app.settings.haptics)
                        toggle("AMOLED black", "Pure black behind menus on dark themes", $app.settings.amoled)
                        toggle("Compact mode", "Smaller navigation and controls", $app.settings.compact)
                        toggle("Extra navigation spacing", "Lifts the controls further above the bottom edge", $app.settings.extraSpacing)
                    }
                }
            case .map:
                Card {
                    Chips(options: MapLook.allCases, selected: app.settings.mapLook, label: \.label) { app.settings.mapLook = $0 }
                    toggle("Zoom buttons on map", "Pinch to zoom always works", $app.settings.showZoom).padding(.top, 14)
                }
                Card {
                    Text("Your own satellite source").font(.headline)
                    Text("Satellite photos come from Apple. A provider of your own can replace them (optional).").font(.footnote).foregroundStyle(look.muted).padding(.vertical, 6)
                    Entry(text: $app.settings.satelliteUrl, prompt: "https://…/{z}/{x}/{y}.jpg").keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    if !app.settings.satelliteUrl.isEmpty {
                        if app.settings.tiles.isEmpty { Text("Needs https and {z}, {x}, {y}.").font(.footnote).foregroundStyle(look.danger).padding(.top, 6) }
                        Entry(text: $app.settings.satelliteCredit, prompt: "Attribution required by that provider").padding(.top, 8)
                    }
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
                        SliderRow(title: "Update interval", shown: "\(Int(app.settings.updateMs)) ms", range: 100...2000,
                                  value: Binding(get: { app.settings.updateMs }, set: { app.settings.updateMs = ($0 / 100).rounded() * 100 }))
                    }
                }
            case .joystick:
                Card {
                    VStack(alignment: .leading, spacing: 14) {
                        toggle("Joystick on the map", "Shown only while a simulation runs", $app.settings.joystick)
                        Text("Position")
                        Chips(options: [false, true], selected: app.settings.joystickOnRight, label: { $0 ? "Right" : "Left" }) {
                            app.settings.joystickOnRight = $0
                            app.settings.joystickX = 0; app.settings.joystickY = 0
                        }
                        Text("Drag the handle above the joystick to move it.").font(.footnote).foregroundStyle(look.muted)
                        SliderRow(title: "Size", shown: "\(Int(app.settings.joystickSize)) pt", range: 110...220, value: $app.settings.joystickSize)
                        SliderRow(title: "Opacity", shown: percent(app.settings.joystickOpacity), range: 0.3...1, value: $app.settings.joystickOpacity)
                        SliderRow(title: "Sensitivity", shown: percent(app.settings.sensitivity), range: 0.5...2, value: $app.settings.sensitivity)
                        SliderRow(title: "Dead zone", shown: percent(app.settings.deadZone), range: 0...0.4, value: $app.settings.deadZone)
                    }
                }
                Text("iOS does not let apps draw a joystick over other apps.").font(.footnote).foregroundStyle(look.muted)
            case .bridge: BridgePage()
            case .limits:
                para("Inside Larp GPS", "The simulated position, routes, joystick and playback work fully on the map in this app. They pause when you leave the app or lock the iPhone, and carry on from the same spot.")
                para("Other apps", "On its own, Larp GPS cannot change what they see, because Apple provides no way for an app to do that. Larp GPS Bridge on a Windows PC can, using Apple's developer services on an iPhone in Developer Mode. See Whole iPhone.")
                para("With a Mac", "Xcode on a Mac can simulate a location on a connected iPhone in Developer Mode, or in Simulator. Use Export for Xcode in a route's options to get a file it can play. This needs the computer; the app cannot start it.")
            case .privacy:
                Card {
                    toggle("Keep history", "Simulated locations only", $app.settings.historyEnabled)
                    LinkRow(title: "Export saved places", subtitle: "The Android app can open the same file") { if app.places.isEmpty { app.toast = "Nothing saved yet" } else { exporting = true } }
                    LinkRow(title: "Import saved places") { importing = true }
                }
                para("Stored on this iPhone", "Saved places, folders, routes, schedules, simulated history, recent searches and settings. They are left out of backups. Your real location is never recorded as history. If you use My location in a route you save, that point is saved with it.")
                para("Apple Maps", "Apple receives the map areas you view, your searches, and the coordinates of points you tap, to name them.")
                para("Road routes", "routing.openstreetmap.de receives your route points, including your real position if you choose My location as one. Straight line, flight and area modes send nothing.")
                para("Larp GPS Bridge", "Only if you pair a PC: it receives the places and routes you simulate, directly over your own network and encrypted. The pairing key stays in this iPhone's Keychain.")
                para("Update check", "api.github.com is asked for the newest Larp GPS release, at most once a day unless you press Check. No device details or location are included. You can turn it off under Updates.")
                para("Your own satellite source", "If you set one, that provider receives the map areas you view in Satellite.")
                para("Nothing else", "No accounts, analytics, advertising, tracking or server of our own.")
                Pill(text: "Clear local data", icon: "trash", kind: .danger) { clearing = true }
            case .help:
                Card {
                    LinkRow(title: "Show the tutorial", subtitle: "Choose, start, stop, routes", icon: "hand.tap") { app.startTour() }
                    LinkRow(title: "Show the welcome pages again", icon: "arrow.counterclockwise") { app.settings.onboarded = false }
                }
                para("Start without opening the app first", "Larp GPS adds Start simulation and Stop simulation to the Shortcuts app and Siri. Put them on your Home Screen or on the Action button. They open Larp GPS and use your last chosen place.")
                para("The marker stops moving", "iOS pauses the app when you leave it or lock the iPhone. Open Larp GPS again and it carries on from the same spot. With Bridge connected, the PC keeps the journey going.")
                para("Another app shows your real location", "By itself the simulation works inside Larp GPS only. Pair Larp GPS Bridge under Whole iPhone to include other apps.")
                para("A schedule did not start", "Schedules arrive as notifications, and the route starts when you tap one. Allow notifications for Larp GPS in iPhone Settings.")
                para("Roads or search do not load", "Both need the internet. Coordinates, straight lines and saved routes work offline.")
            case .diagnostics: DiagnosticsPage()
            case .updates: UpdatesPage()
            case .about:
                para("Larp GPS \(Bundle.main.version)", "Free. No ads, accounts, purchases or tracking.")
                Card {
                    Text("Open source").font(.headline).padding(.bottom, 4)
                    web("View source code", "On GitHub", Project.source)
                    inside("Software licences", .licences)
                    inside("Third-party acknowledgements", .credits)
                    web("Report an issue", "On GitHub, needs an account there", Project.bug)
                    web("Suggest a feature", "On GitHub, needs an account there", Project.idea)
                    web("Contribute on GitHub", nil, Project.contribute)
                    inside("Privacy policy", .privacy)
                }
            case .licences:
                para("Larp GPS for iPhone", Project.licence)
                para("Libraries", "This app contains no third-party code. Larp GPS Bridge, the separate Windows program, is under the GNU GPL, version 3 or later.")
            case .credits:
                para("Maps and search", "Apple Maps (MapKit).")
                para("Road routes", "OSRM on FOSSGIS servers. Road data © OpenStreetMap contributors (ODbL), openstreetmap.org/copyright.")
                para("Icons and typeface", "SF Symbols and San Francisco, supplied by iOS.")
            }
        }
        .placeFiles(importing: $importing, exporting: $exporting)
        .confirmationDialog("Clear local data?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Clear everything", role: .destructive) { app.clearAll() }
        } message: { Text("This stops any simulation. Saved places, folders, routes, schedules, history and searches will be removed. This cannot be undone.") }
    }

    private func web(_ title: String, _ subtitle: String?, _ address: String) -> some View {
        LinkRow(title: title, subtitle: subtitle) { if let url = URL(string: address) { openURL(url) } }
    }

    private func inside(_ title: String, _ target: SettingsPage) -> some View {
        NavigationLink(value: target) { RowLabel(title: title) }.buttonStyle(.plain)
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
