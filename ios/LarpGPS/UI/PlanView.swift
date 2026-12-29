import SwiftUI

/// The guided flow over the full-screen map: pick A, pick B, look at the route, start.
struct PlanView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Binding var panel: CGFloat

    var body: some View {
        Group {
            if app.planner.step == .preview { RoutePreview(panel: $panel) } else { PointPicker() }
        }
        .id(app.planner.step)
        .transition(look.motion > 0 ? .asymmetric(insertion: .opacity.combined(with: .offset(x: 30)), removal: .opacity) : .identity)
        .animation(look.animation(), value: app.planner.step)
    }
}

private struct PlanBar: View {
    @Environment(\.look) private var look
    let title: String
    var caption: String?
    let closeLabel: String
    let back: () -> Void
    let close: () -> Void
    var body: some View {
        HStack(spacing: 4) {
            Button(action: back) { Image(systemName: "chevron.left").frame(width: 48, height: 48) }.accessibilityLabel("Back")
            VStack(alignment: .leading, spacing: 1) {
                if let caption { Text(caption).font(.caption.weight(.medium)).foregroundStyle(look.accentLight) }
                Text(title).font(.headline)
            }.frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            Button(action: close) { Image(systemName: "xmark").foregroundStyle(look.muted).frame(width: 48, height: 48) }.accessibilityLabel(closeLabel)
        }.buttonStyle(.plain).padding(4).glass(28, strong: true)
    }
}

private struct PointPicker: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var saved = false

    var body: some View {
        let planner = app.planner
        let step = planner.step ?? .start
        VStack(alignment: .leading, spacing: 8) {
            PlanBar(title: step.heading, caption: planner.editing ? nil : step == .start ? "Step 1 of 2" : step == .destination ? "Step 2 of 2" : nil, closeLabel: "Cancel",
                    back: planner.back, close: planner.cancel)
            Button { app.search = .routePoint } label: {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").foregroundStyle(look.accentLight).accessibilityHidden(true)
                    Text("Search for an address or place").foregroundStyle(look.muted)
                    Spacer(minLength: 0)
                }.padding(.horizontal, 16).frame(minHeight: 48).glass(24, strong: true)
            }.buttonStyle(.plain)
            Flow {
                shortcut("location", planner.locating ? "Finding you…" : "My location") { planner.placeAtMyLocation() }
                shortcut("bookmark", "Saved") { saved = true }
                shortcut("number", "Coordinates") { app.search = .routeCoordinates }
            }
            Spacer(minLength: 0)
            if let problem = planner.problem { Notice(text: problem) { planner.problem = nil } }
            VStack(spacing: 12) {
                HStack(spacing: 12) {
                    Badge(label: planner.draftLabel, filled: planner.draft != nil)
                    if let place = planner.draft {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(place.name).font(.headline).lineLimit(2)
                            Text("\(place.point.pretty) · drag the marker to adjust").font(.caption).monospacedDigit().foregroundStyle(look.muted)
                        }
                    } else { Text(step.hint).foregroundStyle(look.muted) }
                    Spacer(minLength: 0)
                }.accessibilityElement(children: .combine)
                // The button appears with something to confirm instead of sitting there disabled.
                if planner.draft != nil {
                    Pill(text: step.confirm, icon: "checkmark", kind: .primary, quiet: true) { Haptic.result(planner.confirm(), look) }
                }
            }.padding(16).glass(28, strong: true)
        }
        .frame(maxWidth: 560).padding(.horizontal, 12).padding(.vertical, 6)
        .animation(look.animation(0.25), value: planner.draft == nil)
        .sheet(isPresented: $saved) { SavedPicker().environment(\.look, look) }
    }

    private func shortcut(_ icon: String, _ text: String, _ action: @escaping () -> Void) -> some View {
        Button { Haptic.tap(look); action() } label: {
            HStack(spacing: 7) { Image(systemName: icon).foregroundStyle(look.accentLight).accessibilityHidden(true); Text(text) }.font(.subheadline.weight(.medium)).padding(.horizontal, 13).frame(minHeight: 46).glass(23, strong: true)
        }.buttonStyle(.plain)
    }
}

private struct SavedPicker: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        SheetFrame(title: "Saved places") {
            ForEach(app.places) { p in
                LinkRow(title: p.name, subtitle: p.point.pretty, icon: p.symbol) { app.planner.place(p.point, name: p.name, fly: true); dismiss() }
            }
            if app.places.isEmpty { EmptyState(icon: "bookmark", title: "Nothing saved yet", message: "Places you save from the map appear here.") }
        }
    }
}

/// The round A, B or number that matches the marker on the map.
struct Badge: View {
    @Environment(\.look) private var look
    let label: String
    var filled = true
    var body: some View {
        ZStack {
            Circle().fill(filled ? look.accent : .clear)
            Circle().strokeBorder(look.accent, lineWidth: 1.5)
            if label.isEmpty { Image(systemName: "mappin").font(.system(size: 14)) } else { Text(label).font(.system(size: 15, weight: .bold)) }
        }.foregroundStyle(filled ? look.onAccent : look.accentLight).frame(width: 32, height: 32)
    }
}

struct RoutePreview: View {
    /// Width of the panel when it stands next to the map.
    static let sideWidth: CGFloat = 380
    @Environment(\.verticalSizeClass) private var height
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Binding var panel: CGFloat
    @State private var content: CGFloat = 300

    var body: some View {
        let planner = app.planner
        let area = planner.mode == .area
        GeometryReader { space in
            let beside = height == .compact
            VStack(spacing: 8) {
                PlanBar(title: area ? "Your area" : planner.name.isEmpty ? PlanStep.preview.heading : planner.name, closeLabel: "Close preview", back: planner.back, close: planner.cancel)
                Spacer(minLength: 0)
                VStack(spacing: 12) {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12) {
                            RoutePoints()
                            if !area, !planner.isTrack, planner.stops.count < 25 {
                                Button { planner.addStop() } label: { Label("Add stop", systemImage: "plus").font(.subheadline.weight(.semibold)).foregroundStyle(look.accentLight).frame(minHeight: 44) }
                            }
                            RouteFacts()
                            if area { RadiusSlider() } else { ModePicker() }
                            SpeedSlider(title: "Speed", speed: planner.speed, unit: app.settings.unit) { planner.setSpeed($0) }
                        }
                        .padding(.horizontal, 16).padding(.top, 14)
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { content = $0 }
                    }
                    .scrollBounceBehavior(.basedOnSize)
                    .frame(height: min(content, beside ? max(space.size.height - 160, 80) : space.size.height * 0.5))
                    Pill(text: area ? "Start moving in this area" : "Start route", icon: "play.fill", kind: .primary) { planner.start() }
                        .disabled(!planner.canStart).padding(.horizontal, 16).padding(.bottom, 14)
                }
                .glass(30, strong: true)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { panel = $0 }
            }.frame(maxWidth: beside ? Self.sideWidth : 560).frame(maxWidth: .infinity, alignment: beside ? .leading : .center)
        }.padding(.horizontal, 12).padding(.vertical, 6)
    }
}

/// Start, stops and destination. A tap on a name changes that point.
struct RoutePoints: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    var reorder = false

    var body: some View {
        let planner = app.planner
        let stops = planner.stops
        let last = stops.count - 1
        if planner.mode == .area, last >= 0 {
            row("", stops[last].name, "Centre of the area", true) { planner.edit(last) }
        } else if planner.isTrack {
            VStack(alignment: .leading) {
                Text(planner.title).font(.headline)
                Text("Recorded track with \(stops.count) points").font(.footnote).foregroundStyle(look.muted)
            }
        } else {
            // Ordering needs the width, so names stay readable; swapping both ends is then under Reverse.
            let ordering = reorder && stops.count > 2
            HStack(spacing: 8) {
                VStack(spacing: 4) {
                    ForEach(Array(stops.enumerated()), id: \.offset) { i, stop in
                        HStack(spacing: 0) {
                            row(i == 0 ? "A" : i == last ? "B" : "\(i)", stop.name, i == 0 ? "Starting location" : i == last ? "Destination" : "Stop \(i)", !ordering) { planner.edit(i) }
                            if ordering, i > 0 { small("chevron.up", "Move \(stop.name) up") { planner.moveStop(i, by: -1) } }
                            if ordering, i < last { small("chevron.down", "Move \(stop.name) down") { planner.moveStop(i, by: 1) } }
                            if i > 0, i < last { small("xmark", "Remove \(stop.name)") { planner.removeStop(i) } }
                        }
                    }
                }
                if !ordering { GlassButton(icon: "arrow.up.arrow.down", label: "Swap start and destination") { planner.reverse() } }
            }
        }
    }

    private func small(_ icon: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: icon).font(.footnote).foregroundStyle(look.muted).frame(width: 40, height: 48).contentShape(Rectangle()) }.buttonStyle(.plain).accessibilityLabel(label)
    }

    private func row(_ label: String, _ name: String, _ role: String, _ pencil: Bool, _ action: @escaping () -> Void) -> some View {
        Button { Haptic.tap(look); action() } label: {
            HStack(spacing: 12) {
                Badge(label: label)
                VStack(alignment: .leading, spacing: 1) {
                    Text(role).font(.caption).foregroundStyle(look.muted)
                    Text(name).lineLimit(1)
                }
                Spacer(minLength: 0)
                if pencil { Image(systemName: "pencil").font(.footnote).foregroundStyle(look.muted) }
            }.frame(minHeight: 50).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityElement(children: .ignore).accessibilityLabel("\(role), \(name)").accessibilityHint("Changes this point").accessibilityAddTraits(.isButton)
    }
}

/// Distance and time once they are real, progress or a way out until then.
struct RouteFacts: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look

    var body: some View {
        let planner = app.planner
        if planner.mode == .area {
            EmptyView()
        } else if let error = planner.error {
            VStack(alignment: .leading, spacing: 8) {
                Text(error).font(.subheadline).foregroundStyle(look.danger)
                Flow {
                    Pill(text: "Try again", wide: false) { planner.requestRoad() }
                    Pill(text: "Use a straight line instead", wide: false) { planner.choose(.straight) }
                }
            }
        } else if planner.routing, !planner.roadReady {
            HStack(spacing: 10) {
                ProgressView()
                Text("Finding the way along real roads…").font(.subheadline).foregroundStyle(look.muted)
            }
        } else if planner.line.count > 1 {
            let length = Geo.length(planner.line)
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Stat(label: "Distance", value: Format.distance(length, app.settings.unit))
                    Stat(label: "Estimated time", value: Format.duration(length / planner.speed))
                }
                Text(planner.roadReady ? "Follows roads and paths" : planner.mode == .flight ? "Curved flight path with climb and descent" : planner.isTrack ? "Plays the track exactly as recorded" : "Straight lines, not roads")
                    .font(.footnote).foregroundStyle(look.muted)
            }
        }
    }
}

struct ModePicker: View {
    @Environment(AppModel.self) private var app
    @State private var all = false
    var body: some View {
        let mode = app.planner.mode
        let common: [TravelMode] = [.drive, .cycle, .walk]
        let shown = all ? TravelMode.allCases.filter { $0 != .area } : common.contains(mode) ? common : common + [mode]
        VStack(alignment: .leading, spacing: 10) {
            Flow {
                ForEach(shown, id: \.self) { m in Chip(text: m.label, selected: m == mode) { app.planner.choose(m) } }
                if !all { Chip(text: "More") { all = true }.accessibilityLabel("More travel modes") }
            }
            if mode == .custom { Toggle("Follow roads", isOn: Binding(get: { app.planner.customRoads }, set: { app.planner.setRoads($0) })) }
        }
    }
}

struct RadiusSlider: View {
    @Environment(AppModel.self) private var app
    var body: some View {
        @Bindable var app = app
        SliderRow(title: "Radius", shown: Format.distance(app.settings.areaRadius, app.settings.unit), range: 50...5000, value: $app.settings.areaRadius)
    }
}
