import SwiftUI

struct LibraryScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var query = ""
    @State private var editing: SavedPlace?
    @State private var clearing = false
    @State private var adding: SavedPlace?
    @State private var deleting: SavedPlace?
    @State private var folder: String?
    @State private var byName = false
    @State private var naming = false
    @State private var newFolder = ""
    @State private var removingFolder = false
    @State private var importing = false
    @State private var exporting = false

    var body: some View {
        Page(title: "Library") {
            Chips(options: LibraryTab.allCases, selected: app.libraryTab, label: \.rawValue) { app.libraryTab = $0 }
            switch app.libraryTab {
            case .places: places
            case .routes: routes
            case .history: history
            }
        }
        .sheet(item: $editing) { PlaceEditor(place: $0).environment(\.look, look) }
        .background { Color.clear.sheet(item: $adding) { PlaceEditor(place: $0, isNew: true).environment(\.look, look) } }
        .placeFiles(importing: $importing, exporting: $exporting)
        .alert("New folder", isPresented: $naming) {
            TextField("Folder name", text: $newFolder)
            Button("Add") { app.addFolder(newFolder) }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Delete location?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), presenting: deleting) { p in
            Button("Delete", role: .destructive) { app.delete(p) }
        } message: { Text("“\($0.name)” will be removed. This cannot be undone.") }
        .alert("Delete folder?", isPresented: $removingFolder, presenting: folder) { name in
            Button("Delete", role: .destructive) { app.deleteFolder(name); folder = nil }
        } message: { Text("“\($0)” will be removed. Its locations are kept.") }
        .confirmationDialog("Clear all history?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Clear history", role: .destructive) { app.clearHistory() }
        } message: { Text("This cannot be undone.") }
    }

    @ViewBuilder
    private var places: some View {
        let found = app.places.filter { p in
            (folder == nil || p.folder == folder) && (query.isEmpty || [p.name, p.note, p.folder].contains { $0.localizedCaseInsensitiveContains(query) })
        }
        let shown = byName ? found.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending } : found.sorted { $0.createdAt > $1.createdAt }
        Entry(text: $query, prompt: "Search saved places")
        Flow {
            Chip(text: "All", selected: folder == nil) { folder = nil }
            ForEach(app.folders, id: \.self) { f in Chip(text: f, selected: folder == f) { folder = f } }
            Chip(text: "+ Folder") { newFolder = ""; naming = true }.accessibilityLabel("New folder")
        }
        if app.places.count > 1 || folder != nil {
            HStack {
                text(byName ? "Sorted by name" : "Newest first") { byName.toggle() }
                Spacer()
                if folder != nil { Button("Delete folder") { removingFolder = true }.font(.subheadline).foregroundStyle(look.danger).frame(minHeight: 44) }
            }
        }
        ForEach(shown) { p in
            Card {
                Label { Text(p.name) } icon: { Image(systemName: p.symbol).foregroundStyle(look.accentLight) }.font(.headline)
                Text(p.point.pretty + (p.folder.isEmpty ? "" : " · \(p.folder)")).font(.footnote).monospacedDigit().foregroundStyle(look.muted)
                if !p.note.isEmpty { Text(p.note).font(.footnote) }
                HStack(spacing: 0) {
                    text("View on map") { app.show(p.point, name: p.name) }
                    text("Simulate") { app.show(p.point, name: p.name); app.simulator.running ? app.goToPin(moving: false) : app.startAtPin() }
                    Spacer()
                    icon("pencil", "Edit \(p.name)") { editing = p }
                    icon("trash", "Delete \(p.name)") { deleting = p }
                }
            }
        }
        if shown.isEmpty {
            EmptyState(icon: "bookmark", title: app.places.isEmpty ? "Nothing saved yet" : "No matches", message: app.places.isEmpty ? "Pick a place on the map and tap Save in its details." : "Change the search or folder.",
                       action: app.places.isEmpty ? "Go to the map" : nil) { app.tab = .map }
        }
        HStack(spacing: 8) {
            Pill(text: "Export", icon: "square.and.arrow.up") { exporting = true }.disabled(app.places.isEmpty)
            Pill(text: "Import", icon: "square.and.arrow.down") { importing = true }
        }
    }

    @ViewBuilder
    private var routes: some View {
        ForEach(app.routes) { r in
            Card {
                Text(r.name).font(.headline)
                Text(r.mode.label + (r.road.isEmpty ? "" : " · plays offline along roads")).font(.footnote).foregroundStyle(look.muted)
                HStack(spacing: 0) {
                    text("Open") { app.planner.load(r) }
                    Spacer()
                    icon("trash", "Delete \(r.name)") { app.delete(r) }
                }
            }
        }
        if app.routes.isEmpty { EmptyState(icon: Tab.routes.icon, title: "No saved routes", message: "Plan a route, then save it from its options.", action: "Plan a route") { app.planner.newRoute() } }
    }

    @ViewBuilder
    private var history: some View {
        @Bindable var app = app
        Card { Toggle(isOn: $app.settings.historyEnabled) { Text("Keep history"); Text("Simulated locations only, stored on this iPhone") }.tint(look.accent) }
        ForEach(app.history) { e in
            Card {
                Text(e.name).font(.headline).lineLimit(2)
                Text("\(e.point.pretty) · \(e.kind)").font(.footnote).monospacedDigit().foregroundStyle(look.muted)
                Text(e.startedAt.formatted(date: .abbreviated, time: .shortened) + (e.seconds > 0 ? " · " + Format.duration(e.seconds) : "")).font(.footnote).foregroundStyle(look.muted)
                HStack(spacing: 0) {
                    text("View on map") { app.show(e.point, name: e.name) }
                    text("Save") { adding = SavedPlace(name: e.name, point: e.point) }
                    Spacer()
                    icon("trash", "Delete \(e.name) from history") { app.delete(e) }
                }
            }
        }
        if app.history.isEmpty { EmptyState(icon: "clock", title: "No history", message: app.settings.historyEnabled ? "Your simulated locations will appear here." : "History is turned off.") }
        else { Pill(text: "Clear all history", kind: .danger) { clearing = true } }
    }

    private func text(_ title: String, _ action: @escaping () -> Void) -> some View {
        Button { Haptic.tap(look); action() } label: { Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(look.accentLight).padding(.trailing, 18).frame(minHeight: 44) }.buttonStyle(.plain)
    }
    private func icon(_ name: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button { Haptic.tap(look); action() } label: { Image(systemName: name).foregroundStyle(look.muted).frame(width: 44, height: 44) }.buttonStyle(.plain).accessibilityLabel(label)
    }
}

struct Entry: View {
    @Environment(\.look) private var look
    @Binding var text: String
    let prompt: String
    var body: some View {
        TextField(prompt, text: $text, prompt: Text(prompt).foregroundStyle(look.muted)).padding(.horizontal, 14).frame(minHeight: 48)
            .background(look.ink.opacity(0.06), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(look.line) }
    }
}

struct PlaceEditor: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.dismiss) private var dismiss
    @State var place: SavedPlace
    var isNew = false
    var body: some View {
        SheetFrame(title: isNew ? "Save location" : "Edit location") {
            Entry(text: $place.name, prompt: "Name")
            Flow {
                ForEach(SavedPlace.icons, id: \.key) { key, symbol in
                    Button { place.icon = key } label: {
                        Image(systemName: symbol).font(.title3).foregroundStyle(place.icon == key ? look.accentLight : look.muted).frame(width: 46, height: 46)
                            .background(place.icon == key ? look.accent.opacity(0.22) : .clear, in: Circle())
                    }.buttonStyle(.plain).accessibilityLabel("Icon \(key)").accessibilityAddTraits(place.icon == key ? .isSelected : [])
                }
            }
            Entry(text: $place.folder, prompt: "Folder (optional)")
            if !app.folders.isEmpty { Chips(options: app.folders, selected: place.folder, label: { $0 }) { place.folder = place.folder == $0 ? "" : $0 } }
            Entry(text: $place.note, prompt: "Notes")
            Pill(text: "Save", icon: "checkmark", kind: .primary) {
                place.name = String(place.name.trimmingCharacters(in: .whitespaces).prefix(120))
                place.folder = String(place.folder.trimmingCharacters(in: .whitespaces).prefix(60))
                place.note = String(place.note.prefix(2000))
                app.save(place)
                if isNew { app.toast = "Location saved" }
                dismiss()
            }.disabled(place.name.trimmingCharacters(in: .whitespaces).isEmpty)
        }
    }
}
