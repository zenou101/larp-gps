import SwiftUI
import UniformTypeIdentifiers

struct GPXFile: FileDocument {
    static let type = UTType(filenameExtension: "gpx") ?? .xml
    static let readableContentTypes = [type]
    var text: String
    init(text: String) { self.text = text }
    init(configuration: ReadConfiguration) throws { text = String(decoding: configuration.file.regularFileContents ?? Data(), as: UTF8.self) }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: Data(text.utf8)) }
}

struct RoutesScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var options = false
    @State private var importing = false
    @State private var export: GPXFile?
    @State private var exportName = "larpgps-route"
    @State private var renaming = false
    @State private var scheduling = false
    @State private var newName = ""

    var body: some View {
        let planner = app.planner
        let sim = app.simulator
        Page(title: "Routes") {
            if sim.running, sim.mode == .route || sim.mode == .area { RunningCard() }
            if planner.hasRoute { route(planner) } else { empty(planner) }
            if !app.schedules.isEmpty { ScheduleList() }
            if planner.hasRoute, planner.needsRoads {
                Text("Road routes: FOSSGIS OSRM · Data © OpenStreetMap contributors").font(.caption).foregroundStyle(look.muted)
            }
        }
        .sheet(isPresented: $scheduling) { ScheduleSheet().environment(\.look, look) }
        .fileImporter(isPresented: $importing, allowedContentTypes: [GPXFile.type, .xml]) { result in
            guard case let .success(url) = result else { return }
            Task { await load(url) }
        }
        .fileExporter(isPresented: Binding(get: { export != nil }, set: { if !$0 { export = nil } }), document: export, contentType: GPXFile.type, defaultFilename: exportName) { result in
            if case .success = result { app.toast = "GPX exported" } else { app.toast = "Export failed. The file could not be written." }
        }
        .alert("Route name", isPresented: $renaming) {
            TextField("Name", text: $newName)
            Button("Save") { planner.name = String(newName.trimmingCharacters(in: .whitespaces).prefix(120)) }
            Button("Cancel", role: .cancel) {}
        }
    }

    @ViewBuilder
    private func empty(_ planner: Planner) -> some View {
        if let undo = planner.restore { Pill(text: "Undo clear route", icon: "arrow.uturn.backward", action: undo) }
        Card {
            Image(systemName: Tab.routes.icon).font(.title).foregroundStyle(look.accentLight).accessibilityHidden(true)
            Text("Plan a route").font(.title3.weight(.semibold)).padding(.top, 10)
            Text("Pick where it begins, then where it ends. The road between them is worked out for you.").foregroundStyle(look.muted).padding(.top, 4).padding(.bottom, 16)
            Pill(text: "Choose starting location", icon: "mappin", kind: .primary) { planner.newRoute() }
        }
        Text("Other ways to begin").font(.footnote.weight(.medium)).foregroundStyle(look.muted).padding(.top, 8)
        Card {
            if !app.routes.isEmpty { LinkRow(title: "Saved routes", subtitle: "\(app.routes.count) in your Library", icon: "bookmark") { app.libraryTab = .routes; app.tab = .library } }
            LinkRow(title: "Wander inside an area", subtitle: "Moves at random around a point you choose", icon: "scope") { planner.newArea() }
            LinkRow(title: "Import a GPX file", subtitle: "Plays a recorded track", icon: "square.and.arrow.down") { importing = true }
        }
    }

    @ViewBuilder
    private func route(_ planner: Planner) -> some View {
        let area = planner.mode == .area
        Card {
            if !planner.isTrack, !planner.name.isEmpty { Text(planner.name).font(.headline).padding(.bottom, 6) }
            RoutePoints(reorder: true)
            RouteFacts().padding(.top, 10)
            Pill(text: area ? "Start moving in this area" : "Start route", icon: "play.fill", kind: .primary) { planner.start() }.disabled(!planner.canStart).padding(.top, 14)
            HStack(spacing: 8) {
                Pill(text: "View on map", icon: "map") { planner.view() }
                Pill(text: "New route", icon: "plus") { planner.newRoute() }
            }.padding(.top, 8)
            Pill(text: "Clear route", icon: "trash", kind: .danger) { planner.remove() }.padding(.top, 8)
        }
        Card {
            Button { Haptic.tap(look); withAnimation(look.animation()) { options.toggle() } } label: {
                HStack(spacing: 14) {
                    Image(systemName: "slider.horizontal.3").foregroundStyle(look.accentLight).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Route options")
                        Text("\(planner.mode.label) · \(app.settings.unit.format(planner.speed))").font(.footnote).foregroundStyle(look.muted)
                    }
                    Spacer()
                    Image(systemName: "chevron.down").rotationEffect(.degrees(options ? 180 : 0)).foregroundStyle(look.muted).accessibilityHidden(true)
                }.contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityValue(options ? "Open" : "Closed")
            if options { optionRows(planner, area).padding(.top, 14).transition(.opacity) }
        }
    }

    private func optionRows(_ planner: Planner, _ area: Bool) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            if area { RadiusSlider() } else { ModePicker() }
            SpeedSlider(title: "Speed", speed: planner.speed, unit: app.settings.unit) { planner.setSpeed($0) }
            if !area {
                Text("At the destination")
                Chips(options: RouteEnd.allCases, selected: app.settings.routeEnd, label: \.label) { app.settings.routeEnd = $0 }
            }
            VStack(spacing: 0) {
                if !area { LinkRow(title: "Reverse", subtitle: "Travel from the destination back to the start", icon: "arrow.up.arrow.down") { planner.reverse() } }
                if planner.canStart { LinkRow(title: "Save to Library", subtitle: "Keeps the route for later, also offline", icon: "bookmark") { planner.save() }
                    LinkRow(title: "Schedule", subtitle: "Run it at a set time, once or daily", icon: "calendar") { scheduling = true }
                }
                LinkRow(title: "Rename", subtitle: planner.title, icon: "pencil") { newName = planner.title; renaming = true }
                if !area, planner.line.count > 1 {
                    LinkRow(title: "Export as GPX", subtitle: "Saves a file other apps can open", icon: "square.and.arrow.up") {
                        exportName = "larpgps-route"
                        export = GPXFile(text: GPX.write(name: planner.title, waypoints: planner.stops.map(\.point), path: planner.line))
                    }
                    LinkRow(title: "Export for Xcode", subtitle: "Timed GPX for Apple's own location simulation", icon: "hammer") {
                        guard let path = RoutePath(planner.line) else { return }
                        exportName = "larpgps-xcode"
                        export = GPXFile(text: GPX.writeForXcode(name: planner.title, path: path, speed: planner.speed))
                    }
                }
                LinkRow(title: "Import a GPX file", subtitle: "Replaces this route", icon: "square.and.arrow.down") { importing = true }
            }
        }
    }

    private func load(_ url: URL) async {
        let result = await Task.detached { () -> Result<GPXTrack, Error> in
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            return Result {
                let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
                guard size <= GPX.maxBytes else { throw GPXError.tooLarge }
                return try GPX.parse(Data(contentsOf: url))
            }
        }.value
        switch result {
        case let .success(track): app.planner.adopt(track)
        case let .failure(error): app.toast = "Import failed. " + ((error as? GPXError)?.errorDescription ?? "The file could not be read.")
        }
    }
}

private struct RunningCard: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    var body: some View {
        let sim = app.simulator
        let unit = app.settings.unit
        Card {
            Text(sim.status == .paused ? "Paused · \(sim.name)" : sim.name).font(.headline)
            if sim.mode == .route {
                let left = max(sim.routeLength - sim.travelled, 0)
                ProgressView(value: min(sim.travelled, sim.routeLength), total: max(sim.routeLength, 1)).tint(look.accent).padding(.vertical, 10)
                HStack { Stat(label: "Travelled", value: Format.distance(sim.travelled, unit)); Stat(label: "Remaining", value: Format.distance(left, unit)) }
                HStack { Stat(label: "Speed", value: unit.format(sim.fix?.speed ?? 0)); Stat(label: "Time left", value: Format.duration(left / sim.speed)) }.padding(.top, 8)
            } else {
                Text("Moving inside the area · \(unit.format(sim.fix?.speed ?? 0))").foregroundStyle(look.muted)
            }
            HStack(spacing: 8) {
                Pill(text: sim.status == .paused ? "Resume" : "Pause") { if sim.status == .paused { sim.resume() } else { sim.pause() } }
                Pill(text: sim.travelling ? "Stop here" : "Stop", icon: "stop.fill", kind: .danger) { app.stop() }
            }.padding(.top, 10)
        }
    }
}
