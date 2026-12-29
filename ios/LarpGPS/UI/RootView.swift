import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var look: Look {
        let s = app.settings
        return Look(palette: s.palette, glow: s.glow, glass: s.glass, motion: s.reducedMotion || reduceMotion ? 0 : s.motion, haptics: s.haptics, compact: s.compact)
    }

    var body: some View {
        Group {
            if app.settings.onboarded { MainView() } else { Onboarding() }
        }
        .alert("Pair with this PC?", isPresented: Binding(get: { app.bridge.offer != nil }, set: { if !$0 { app.bridge.offer = nil } })) {
            Button("Pair") { if let code = app.bridge.offer { Task { await app.bridge.pair(code) } } }
            Button("Cancel", role: .cancel) { app.bridge.offer = nil }
        } message: { Text("Only continue if you made this code yourself in Larp GPS Bridge. The PC will receive the places and routes you simulate.") }
        .environment(\.look, look)
        .foregroundStyle(look.ink)
        .tint(look.accentLight)
        .preferredColorScheme(look.palette.light ? .light : .dark)
    }
}

private struct MainView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var panel: CGFloat = 0
    @Environment(\.verticalSizeClass) private var height

    private var planner: Planner { app.planner }
    private var planning: Bool { planner.step != nil }

    var body: some View {
        @Bindable var app = app
        GeometryReader { space in
            ZStack(alignment: .bottom) {
                map(space.safeAreaInsets).ignoresSafeArea().accessibilityHidden(!planning && app.tab != .map)
                if planning {
                    PlanView(panel: $panel).transition(.opacity)
                } else {
                    ZStack(alignment: .bottom) {
                        switch app.tab {
                        case .map: MapScreen()
                        case .routes: page { RoutesScreen() }
                        case .library: page { LibraryScreen() }
                        case .settings: page { SettingsScreen() }
                        }
                        NavBar(tab: $app.tab)
                    }.transition(.opacity)
                }
                if let toast = app.toast { Toast(text: toast).padding(.bottom, planning ? panel + 16 : app.tab == .map ? 210 : 90).allowsHitTesting(false) }
            }
            .animation(look.animation(), value: planning)
            .animation(look.animation(0.25), value: app.tab)
            .animation(look.animation(0.25), value: app.toast)
        }
        .sheet(item: $app.search) { purpose in SearchView(purpose: purpose).environment(\.look, look) }
        .alert("Start simulation?", isPresented: Binding(get: { app.pendingStart != nil }, set: { if !$0 { app.pendingStart = nil } })) {
            Button("Start") { let action = app.pendingStart; app.pendingStart = nil; action?() }
            Button("Cancel", role: .cancel) { app.pendingStart = nil }
        } message: { Text(app.bridge.state == .online && app.bridge.status?.ready == true ? "Bridge moves the location of the whole iPhone." : "The simulated position moves inside Larp GPS only.") }
        .onChange(of: planner.line) { fit() }
        .onChange(of: planner.stops) { fit() }
        .onChange(of: planner.step) { _, step in
            if step == .preview { fit() } else { panel = 0 }
        }
        .onChange(of: panel) { old, new in if old == 0, new > 0 { fit() } }
        .onChange(of: height) { fit() }
    }

    private func page<Content: View>(@ViewBuilder _ content: () -> Content) -> some View { ZStack { Ambient(); content() } }

    /// Frames the whole journey above the preview panel.
    private func fit() {
        guard planner.step == .preview, panel > 0 else { return }
        if planner.mode == .area, let center = planner.stops.last?.point {
            app.camera = CameraRequest(kind: .fit([0, 90, 180, 270].map { Geo.destination(center, bearing: $0, metres: app.settings.areaRadius) }))
        } else {
            let points = planner.line.isEmpty ? planner.stops.map(\.point) : planner.line
            if !points.isEmpty { app.camera = CameraRequest(kind: .fit(points)) }
        }
    }

    private func map(_ safe: EdgeInsets) -> some View {
        let sim = app.simulator
        // On its side the phone shows the route panel next to the map instead of below it.
        let preview = planner.step == .preview, low = height == .compact, beside = preview && low
        var top = safe.top, bottom = safe.bottom
        if preview {
            if !beside { top += 60; bottom += panel > 0 ? panel : 150 }
        } else {
            top += low ? 20 : 110
            bottom += low ? 90 : 150
        }
        var line = planner.line, markers = planner.markers, road = planner.roadReady
        var area = planner.mode == .area ? planner.stops.last.map { MapCanvas.Area(center: $0.point, radius: app.settings.areaRadius) } : nil
        if let step = planner.step, step != .preview {
            markers = planner.otherMarkers
            if step == .center { area = planner.draft.map { MapCanvas.Area(center: $0.point, radius: app.settings.areaRadius) } }
        } else if planner.step == nil {
            switch sim.motion {
            case let .route(route) where route.path.points != line:
                line = route.path.points; road = true
                markers = [Marker(label: "A", point: line[0]), Marker(label: "B", point: line[line.count - 1])]
            case let .wander(center, radius, _): area = MapCanvas.Area(center: center, radius: radius)
            default: break
            }
        }
        return MapCanvas(
            look: look, mapLook: app.settings.mapLook, pin: planning ? nil : app.settings.selection?.point, active: sim.fix?.point,
            markers: markers, draft: planner.draft.map { Marker(label: planner.draftLabel, point: $0.point) }, line: line, road: road, area: area,
            follow: app.follow && !planning && app.tab == .map,
            top: top, bottom: bottom,
            leading: beside ? safe.leading + RoutePreview.sideWidth : 0,
            camera: app.camera, tiles: app.settings.tiles,
            onTap: { point in
                // While planning, taps place the route marker and never move the pin.
                if planning { planner.place(point) } else { app.follow = false; app.select(point) }
            },
            onDrag: { planner.place($0) },
            onPan: { app.follow = false },
            onHeading: { if abs($0 - app.heading) > 0.5 { app.heading = $0 } },
            onRest: { point, distance in
                // Not while the map follows a journey, which would write to storage all the time.
                if planning || (app.follow && sim.running) { return }
                let place = String(format: "%.5f,%.5f,%.0f", locale: Locale(identifier: "en_US_POSIX"), point.lat, point.lon, distance)
                if app.settings.camera != place { app.settings.camera = place }
            }
        )
    }
}

private struct Toast: View {
    @Environment(AppModel.self) private var app
    let text: String
    var body: some View {
        Text(text).font(.subheadline).multilineTextAlignment(.center).padding(.horizontal, 18).padding(.vertical, 12).glass(22, strong: true).padding(.horizontal, 24)
            .transition(.opacity)
            .task(id: text) {
                UIAccessibility.post(notification: .announcement, argument: text)
                try? await Task.sleep(for: .seconds(3))
                if !Task.isCancelled { app.toast = nil }
            }
    }
}

struct NavBar: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Binding var tab: Tab
    @Namespace private var space
    var body: some View {
        HStack(spacing: 0) {
            ForEach(Tab.allCases, id: \.self) { t in
                Button { if t != tab { Haptic.tap(look) } else { app.reselected += 1 }; tab = t } label: {
                    VStack(spacing: 3) {
                        Image(systemName: t.icon).symbolVariant(t == tab && t != .routes && t != .settings ? .fill : .none).font(.system(size: 19, weight: .medium)).frame(height: 24)
                        if !look.compact { Text(t.label).font(.caption2.weight(.medium)).lineLimit(1).minimumScaleFactor(0.7) }
                    }
                    .foregroundStyle(t == tab ? look.accentLight : look.muted)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background { if t == tab { Capsule().fill(look.accent.opacity(look.palette.light ? 0.12 : 0.2)).matchedGeometryEffect(id: "nav", in: space) } }
                    .contentShape(Capsule())
                }.buttonStyle(.plain).accessibilityLabel(t.label).accessibilityIdentifier("tab-\(t.label)").accessibilityAddTraits(t == tab ? .isSelected : [])
            }
        }
        .padding(6).glass(34, strong: true).frame(maxWidth: 560).padding(.horizontal, 12).padding(.bottom, app.settings.extraSpacing ? 22 : 4)
        // The bar keeps its size; its labels may shrink but never push the map away.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }
}

/// Shared page frame: scrolls, keeps clear of the navigation bar, and stays readable on wide screens.
struct Page<Content: View>: View {
    var title: String?
    @ViewBuilder let content: Content
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if let title { PageTitle(text: title) }
                content
            }.padding(.horizontal, 16).padding(.bottom, 120).frame(maxWidth: 620).frame(maxWidth: .infinity)
        }.scrollDismissesKeyboard(.interactively)
    }
}
