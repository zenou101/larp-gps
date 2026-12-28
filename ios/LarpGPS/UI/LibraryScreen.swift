import SwiftUI

struct LibraryScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var query = ""
    @State private var editing: SavedPlace?
    @State private var clearing = false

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
        .confirmationDialog("Clear all history?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Clear history", role: .destructive) { app.clearHistory() }
        } message: { Text("This cannot be undone.") }
    }

    @ViewBuilder
    private var places: some View {
        let shown = app.places.filter { query.isEmpty || $0.name.localizedCaseInsensitiveContains(query) || $0.note.localizedCaseInsensitiveContains(query) }
        if app.places.count > 5 { Entry(text: $query, prompt: "Search saved places") }
        ForEach(shown) { p in
            Card {
                Text(p.name).font(.headline)
                Text(p.point.pretty).font(.footnote).monospacedDigit().foregroundStyle(look.muted)
                if !p.note.isEmpty { Text(p.note).font(.footnote) }
                HStack(spacing: 0) {
                    text("View on map") { app.show(p.point, name: p.name) }
                    text("Simulate") { app.show(p.point, name: p.name); app.simulator.running ? app.goToPin(moving: false) : app.startAtPin() }
                    Spacer()
                    icon("pencil", "Edit \(p.name)") { editing = p }
                    icon("trash", "Delete \(p.name)") { app.delete(p) }
                }
            }
        }
        if shown.isEmpty {
            EmptyState(icon: "bookmark", title: app.places.isEmpty ? "Nothing saved yet" : "No matches", message: app.places.isEmpty ? "Pick a place on the map and tap Save in its details." : "Change the search.",
                       action: app.places.isEmpty ? "Go to the map" : nil) { app.tab = .map }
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
                    text("Save") { app.save(SavedPlace(name: e.name, point: e.point)); app.toast = "Saved to Library" }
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

private struct PlaceEditor: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State var place: SavedPlace
    var body: some View {
        SheetFrame(title: "Edit location") {
            Entry(text: $place.name, prompt: "Name")
            Entry(text: $place.note, prompt: "Note")
            Pill(text: "Save", icon: "checkmark", kind: .primary) { app.save(place); dismiss() }.disabled(place.name.trimmingCharacters(in: .whitespaces).isEmpty)
        }
    }
}
