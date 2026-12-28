import SwiftUI
import UIKit

struct MapScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var details = false
    @State private var styles = false
    @State private var area = CGSize(width: 360, height: 700)

    var body: some View {
        let sim = app.simulator
        let pin = app.settings.selection
        VStack(spacing: 8) {
            HStack {
                HStack(spacing: 10) {
                    Wordmark()
                    HStack(spacing: 6) {
                        Circle().fill(statusColor).frame(width: 8, height: 8)
                        Text(statusText).font(.caption.weight(.medium)).foregroundStyle(statusColor)
                    }
                }.padding(.horizontal, 12).padding(.vertical, 8).glass(18).accessibilityElement(children: .combine)
                Spacer()
                if let end = sim.endsAt {
                    Text(timerInterval: Date()...max(end, Date()), countsDown: true).font(.caption.weight(.medium)).monospacedDigit().padding(.horizontal, 12).padding(.vertical, 8).glass(18)
                        .accessibilityLabel("Time until the simulation ends")
                }
            }
            Button { app.search = .pin } label: {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").foregroundStyle(look.accentLight).accessibilityHidden(true)
                    Text(pin?.name ?? "Search places or coordinates").foregroundStyle(pin == nil ? look.muted : look.ink).lineLimit(1)
                    Spacer(minLength: 0)
                }.padding(.horizontal, 16).frame(minHeight: 48).glass(24)
            }.buttonStyle(.plain).accessibilityHint("Opens search")
            if app.updateOffered { UpdateCard() }
            HStack {
                Spacer()
                VStack(spacing: 8) {
                    GlassButton(icon: "square.3.layers.3d", label: "Map style") { styles = true }
                    GlassButton(icon: "location", label: "Recentre", tint: sim.running && app.follow ? look.accentLight : nil) { Task { await app.recentre() } }
                    // The compass only appears once the map has been rotated.
                    if abs(app.heading) > 1, abs(app.heading - 360) > 1 {
                        GlassButton(icon: "location.north.line", label: "Reset to north") { app.camera = CameraRequest(kind: .north) }.rotationEffect(.degrees(-app.heading))
                    }
                    if app.settings.showZoom {
                        GlassButton(icon: "plus", label: "Zoom in") { app.camera = CameraRequest(kind: .zoom(0.5)) }
                        GlassButton(icon: "minus", label: "Zoom out") { app.camera = CameraRequest(kind: .zoom(2)) }
                    }
                }
            }
            Spacer(minLength: 0)
            if app.settings.joystick, sim.running {
                HStack {
                    if app.settings.joystickOnRight { Spacer() }
                    MovableJoystick(area: area)
                    if !app.settings.joystickOnRight { Spacer() }
                }
            }
            if sim.running {
                Text(app.bridge.driving ? "The whole iPhone uses this location, through Bridge." : app.bridge.pc?.on == true ? "In this app only. Bridge is not connected to this iPhone." : "In-app simulation. Other apps keep seeing your real location.").font(.caption).foregroundStyle(look.muted).multilineTextAlignment(.center)
                    .padding(.horizontal, 12).padding(.vertical, 6).glass(14, strong: true)
            }
            if app.bridge.runsAlone {
                Pill(text: "Bridge is still simulating. Stop it", icon: "stop.fill", kind: .danger, wide: false) { app.bridge.stopAlone() }
            }
            if app.tour > 0 { Tour() }
            if app.undoOffered, app.canUndo, app.tour == 0 {
                Pill(text: "Undo pin", icon: "arrow.uturn.backward", wide: false) { app.undoSelection() }
                    .task(id: pin?.point) {
                        try? await Task.sleep(for: .seconds(6))
                        if !Task.isCancelled { app.undoOffered = false }
                    }
            }
            // Once the journey has ended, its route can be removed right here.
            if app.planner.hasRoute, !sim.travelling {
                Pill(text: "Clear route", icon: "trash", kind: .danger, wide: false) { app.planner.remove() }
            } else if !app.planner.hasRoute, let undo = app.planner.restore {
                Pill(text: "Undo clear route", icon: "arrow.uturn.backward", wide: false, action: undo)
            }
            if app.settings.mapLook == .satellite, !app.settings.tiles.isEmpty, !app.settings.satelliteCredit.isEmpty {
                Text(app.settings.satelliteCredit).font(.caption2).foregroundStyle(look.muted).padding(.horizontal, 8).padding(.vertical, 3).glass(8, strong: true)
            }
            HStack(spacing: 8) {
                GlassButton(icon: "chevron.up", label: "Location details") { details = true }
                controls(sim, pin)
            }
        }
        .frame(maxWidth: 560).padding(.horizontal, 14).padding(.top, 6).padding(.bottom, (look.compact ? 76 : 88) + (app.settings.extraSpacing ? 18 : 0))
        .onGeometryChange(for: CGSize.self) { $0.size } action: { area = $0 }
        .sheet(isPresented: $details) { DetailsSheet().environment(\.look, look) }
        .sheet(isPresented: $styles) { StyleSheet().environment(\.look, look) }
    }

    @ViewBuilder
    private func controls(_ sim: Simulator, _ pin: Place?) -> some View {
        let stop = sim.travelling ? "Stop here" : "Stop simulation"
        if !sim.running {
            if pin == nil { Pill(text: "Choose a location", icon: "magnifyingglass", kind: .primary) { app.search = .pin } }
            else { Pill(text: "Start simulation", icon: "play.fill", kind: .primary) { app.startAtPin() } }
        } else if let pin, sim.mode != .route, sim.mode != .area, let at = sim.fix?.point, sim.motion == .hold, Geo.distance(pin.point, at) > 5, sim.mode != .joystick {
            Pill(text: app.settings.moveByDefault ? "Move here" : "Jump here", icon: "mappin", kind: .primary) { app.goToPin(moving: app.settings.moveByDefault) }
            Pill(text: "Stop", icon: "stop.fill", kind: .danger, wide: false) { app.stop() }
        } else {
            Pill(text: stop, icon: "stop.fill", kind: .danger) { app.stop() }
            GlassButton(icon: sim.status == .paused ? "play.fill" : "pause.fill", label: sim.status == .paused ? "Resume" : "Pause") {
                if sim.status == .paused { sim.resume() } else { sim.pause() }
            }
        }
    }

    private var statusText: String { switch app.simulator.status { case .idle: "Inactive"; case .active: app.bridge.driving ? "Active on iPhone" : "Active in app"; case .paused: "Paused" } }
    private var statusColor: Color { switch app.simulator.status { case .idle: look.muted; case .active: look.success; case .paused: look.warning } }
}

struct Wordmark: View {
    @Environment(\.look) private var look
    var font = Font.subheadline
    var body: some View { (Text("larp") + Text("GPS").bold().foregroundColor(look.accentLight)).font(font).accessibilityLabel("Larp GPS") }
}

struct SheetFrame<Content: View>: View {
    @Environment(\.look) private var look
    let title: String
    @ViewBuilder let content: Content
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(title).font(.title3.weight(.semibold)).accessibilityAddTraits(.isHeader)
                content
            }.padding(20).padding(.top, 8).frame(maxWidth: .infinity, alignment: .leading)
        }.scrollDismissesKeyboard(.interactively)
        .foregroundStyle(look.ink).tint(look.accentLight)
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible).presentationCornerRadius(30).presentationBackground(look.surface)
        .preferredColorScheme(look.palette.light ? .light : .dark)
    }
}

private struct DetailsSheet: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.dismiss) private var dismiss
    @State private var saving: SavedPlace?

    var body: some View {
        @Bindable var app = app
        let sim = app.simulator
        SheetFrame(title: app.settings.selection?.name ?? "No location chosen") {
            if let pin = app.settings.selection {
                VStack(alignment: .leading, spacing: 2) {
                    if !pin.region.isEmpty { Text(pin.region).font(.footnote).foregroundStyle(look.muted) }
                    Text(pin.point.pretty).monospacedDigit().foregroundStyle(look.accentLight).textSelection(.enabled)
                }
                Flow {
                    Pill(text: "Copy", icon: "doc.on.doc", wide: false) { UIPasteboard.general.string = pin.point.pretty; app.toast = "Coordinates copied"; dismiss() }
                    ShareLink(item: "\(pin.name)\n\(pin.point.pretty)") { Label("Share", systemImage: "square.and.arrow.up") }.buttonStyle(PillStyle(wide: false))
                    Pill(text: "Save", icon: "bookmark", wide: false) { saving = SavedPlace(name: pin.name, point: pin.point) }
                    let extend = app.planner.hasRoute && !app.planner.isTrack && app.planner.mode != .area
                    Pill(text: extend ? "Extend route to here" : "Route to here", icon: Tab.routes.icon, wide: false) {
                        dismiss()
                        let stop = Stop(point: pin.point, name: pin.name)
                        if extend { app.planner.append(stop); app.planner.view() } else { app.planner.newRoute(to: stop) }
                    }
                }
            } else { Text("Tap the map or search.").foregroundStyle(look.muted) }

            if sim.running {
                Text("\(sim.mode.rawValue) · \(sim.name)").font(.headline)
                Text("Speed \(app.settings.unit.format(sim.fix?.speed ?? 0))" + ((sim.fix?.altitude ?? 0) > 1 ? " · altitude \(Int(sim.fix?.altitude ?? 0)) m" : "")).font(.footnote).monospacedDigit().foregroundStyle(look.muted)
                if app.settings.selection != nil {
                    HStack {
                        Pill(text: "Jump here", icon: "mappin") { app.goToPin(moving: false); dismiss() }
                        Pill(text: "Move here", icon: "arrow.right") { app.goToPin(moving: true); dismiss() }
                    }
                }
            }
            Toggle(isOn: $app.settings.joystick) { Text("Joystick"); Text("Shown while a simulation runs") }.tint(look.accent)
            Text("Session timer").font(.headline)
            TimerChips()
            Text("Movement speed").font(.headline)
            SpeedChoices()
        }
        .sheet(item: $saving, onDismiss: { dismiss() }) { PlaceEditor(place: $0, isNew: true).environment(\.look, look) }
    }
}

struct TimerChips: View {
    @Environment(AppModel.self) private var app
    var body: some View {
        Chips(options: [0, 5, 15, 30, 60, 120], selected: app.settings.timerMinutes, label: { $0 == 0 ? "Off" : $0 < 60 ? "\($0) min" : "\($0 / 60) h" }) { m in
            app.settings.timerMinutes = m
            app.simulator.setTimer(m)
        }
    }
}

struct SpeedChoices: View {
    @Environment(AppModel.self) private var app
    @State private var typed = ""
    private let presets: [(String, Double)] = [("Walk", 5), ("Run", 10), ("Cycle", 20), ("Drive", 60), ("Highway", 100)]
    var body: some View {
        @Bindable var app = app
        let unit = app.settings.unit
        Flow {
            ForEach(presets, id: \.0) { name, kmh in
                Chip(text: "\(name) \(Int(unit.fromMps(kmh / 3.6).rounded()))", selected: abs(app.settings.speed - kmh / 3.6) < 0.01) { app.setSpeed(kmh / 3.6) }
            }
        }
        SpeedSlider(title: "Speed", speed: app.settings.speed, unit: unit) { app.setSpeed($0) }
        Entry(text: $typed, prompt: "Custom speed in \(unit.label)").keyboardType(.decimalPad)
            .onChange(of: typed) { _, text in
                if let value = Double(text.replacingOccurrences(of: ",", with: ".")), value > 0, value.isFinite { app.setSpeed(unit.toMps(value)) }
            }
        Chips(options: SpeedUnit.allCases, selected: unit, label: \.label) { app.settings.unit = $0 }
    }
}

private struct StyleSheet: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        SheetFrame(title: "Map style") {
            ForEach(MapLook.allCases, id: \.self) { style in
                Button { Haptic.tap(look); app.settings.mapLook = style; dismiss() } label: {
                    HStack {
                        Text(style.label)
                        Spacer()
                        if style == app.settings.mapLook { Image(systemName: "checkmark").foregroundStyle(look.accentLight) }
                    }.frame(minHeight: 50).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityAddTraits(style == app.settings.mapLook ? .isSelected : [])
            }
            Text("Maps by Apple. The themed map is dark or light to match your theme; Apple does not allow its colours to be changed further.").font(.footnote).foregroundStyle(look.muted)
        }
    }
}

/// The joystick with a handle to put it anywhere in the lower half of the map, and a button to hide it.
private struct MovableJoystick: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    let area: CGSize
    @State private var from: CGPoint?

    var body: some View {
        let s = app.settings
        let room = max(area.width - s.joystickSize - 28, 0)
        let across: ClosedRange<Double> = s.joystickOnRight ? -room...0 : 0...room
        let up: ClosedRange<Double> = -max(area.height * 0.4, 1)...0
        VStack(spacing: 6) {
            HStack(spacing: 0) {
                Image(systemName: "line.3.horizontal").foregroundStyle(look.muted).frame(width: 50, height: 40).contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 1, coordinateSpace: .global).onChanged { g in
                        let start = from ?? CGPoint(x: s.joystickX, y: s.joystickY)
                        from = start
                        app.settings.joystickX = min(max(start.x + g.translation.width, across.lowerBound), across.upperBound)
                        app.settings.joystickY = min(max(start.y + g.translation.height, up.lowerBound), up.upperBound)
                    }.onEnded { _ in from = nil })
                    .accessibilityLabel("Drag to move the joystick")
                Button { app.settings.joystick = false } label: { Image(systemName: "xmark").foregroundStyle(look.muted).frame(width: 46, height: 40).contentShape(Rectangle()) }.buttonStyle(.plain).accessibilityLabel("Hide joystick")
            }.glass(20)
            JoystickView()
        }
        .offset(x: min(max(s.joystickX, across.lowerBound), across.upperBound), y: min(max(s.joystickY, up.lowerBound), up.upperBound))
    }
}

/// Three short hints: choose, start, stop.
private struct Tour: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    private let steps = [("Choose a place", "Tap the map or search. Zoom in to be exact."), ("Start", "Press Start simulation. The bright dot is the simulated position."), ("Stop", "Press Stop to end it. On a route, the first press stops you right where you are.")]
    var body: some View {
        let step = steps[min(app.tour, steps.count) - 1]
        VStack(alignment: .leading, spacing: 6) {
            Text("\(app.tour) of \(steps.count)").font(.caption.weight(.medium)).foregroundStyle(look.accentLight)
            Text(step.0).font(.headline)
            Text(step.1).font(.subheadline).foregroundStyle(look.muted)
            HStack(spacing: 8) {
                Pill(text: "Skip") { app.tour = 0 }
                Pill(text: app.tour < steps.count ? "Next" : "Done", kind: .primary) { app.tour = app.tour < steps.count ? app.tour + 1 : 0 }
            }.padding(.top, 6)
        }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass(24, strong: true)
    }
}

/// Moves the simulated position in any direction. Pushing further moves faster.
struct JoystickView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var knob = CGSize.zero

    var body: some View {
        let size = CGFloat(app.settings.joystickSize)
        let reach = size * 0.32
        ZStack {
            Circle().fill(.clear).glass(size / 2)
            Circle().strokeBorder(look.accent.opacity(0.5), lineWidth: 1.5)
            Circle().fill(LinearGradient(colors: [look.accentLight, look.accentDeep], startPoint: .top, endPoint: .bottom)).frame(width: size * 0.36, height: size * 0.36)
                .shadow(color: look.accent.opacity(0.5), radius: 10).offset(knob)
        }
        .frame(width: size, height: size).opacity(app.settings.joystickOpacity).contentShape(Circle())
        .gesture(DragGesture(minimumDistance: 0).onChanged { g in
            if knob == .zero { Haptic.tap(look) }
            var x = g.location.x - size / 2, y = g.location.y - size / 2
            let far = hypot(x, y)
            if far > reach { x *= reach / far; y *= reach / far }
            knob = CGSize(width: x, height: y)
            // "Up" on the screen follows the map's rotation, so convert to true east and north.
            let b = Geo.rad(app.heading), right = Double(x / reach), up = Double(-y / reach)
            app.simulator.stick = Stick(x: right * cos(b) + up * sin(b), y: -right * sin(b) + up * cos(b))
        }.onEnded { _ in
            app.simulator.stick = Stick()
            withAnimation(look.animation(0.3)) { knob = .zero }
        })
        .accessibilityElement().accessibilityLabel("Joystick")
        .accessibilityAction(named: "Hide joystick") { app.settings.joystick = false }
        .onDisappear { app.simulator.stick = Stick() }
    }
}
