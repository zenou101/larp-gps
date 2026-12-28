import SwiftUI
import UIKit

struct SearchView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.dismiss) private var dismiss
    let purpose: SearchPurpose
    @State private var query = ""
    @State private var results: [Place] = []
    @State private var searching = false
    @State private var searched = false
    @State private var error: String?
    @State private var attempt = 0
    @FocusState private var focused: Bool

    private var title: String {
        switch purpose {
        case .pin: return "Search"
        case .routeCoordinates: return "Enter coordinates"
        case .routePoint:
            switch app.planner.step { case .start: return "Find a start"; case .stop: return "Find a stop"; case .center: return "Find a centre"; default: return "Find a destination" }
        }
    }

    var body: some View {
        let coordinates = CoordinateParser.parse(query)
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    Entry(text: $query, prompt: purpose == .routeCoordinates ? "Latitude, longitude" : "City, address, landmark or lat, lon")
                        .focused($focused).autocorrectionDisabled().submitLabel(.search).accessibilityIdentifier("search-field")
                    // The system button reads the clipboard only when pressed, without a permission question.
                    PasteButton(payloadType: String.self) { items in
                        let text = String((items.first ?? "").prefix(200)).trimmingCharacters(in: .whitespacesAndNewlines)
                        Task { @MainActor in query = text }
                    }.labelStyle(.titleAndIcon).buttonBorderShape(.capsule).tint(look.accentDeep)
                    if searching { ProgressView().frame(maxWidth: .infinity) }
                    if let coordinates {
                        row(Place(point: coordinates, name: "Use these coordinates", region: coordinates.pretty), "number") { app.choose(Place(point: coordinates, name: "Custom coordinates"), remember: false) }
                    }
                    if let error {
                        Text(error).foregroundStyle(look.danger)
                        Pill(text: "Try again", wide: false) { attempt += 1 }
                    }
                    ForEach(Array(results.enumerated()), id: \.offset) { _, place in row(place, "mappin") { app.choose(place, remember: true) } }
                    if searched, results.isEmpty { EmptyState(icon: "magnifyingglass", title: "No matches", message: "Try a different spelling, add a city or country, or enter coordinates.") }
                    if query.isEmpty { suggestions }
                    else if coordinates == nil, purpose == .routeCoordinates { Text("Example: 48.8584, 2.2945").foregroundStyle(look.muted) }
                    Text("Search by Apple Maps").font(.caption).foregroundStyle(look.muted)
                }.padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(look.bg).foregroundStyle(look.ink)
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .tint(look.accentLight).preferredColorScheme(look.palette.light ? .light : .dark)
        .onAppear { focused = true }
        .task(id: "\(attempt) \(query)") { await search() }
    }

    @ViewBuilder
    private var suggestions: some View {
        if !app.recent.isEmpty {
            HStack {
                Text("Recent").font(.footnote).foregroundStyle(look.muted)
                Spacer()
                Button("Clear") { app.clearRecent() }.font(.footnote).frame(minHeight: 44)
            }
            ForEach(Array(app.recent.enumerated()), id: \.offset) { _, place in row(place, "clock") { app.choose(place, remember: true) } }
        }
        if !app.places.isEmpty {
            Text("Saved").font(.footnote).foregroundStyle(look.muted).padding(.top, 6)
            ForEach(app.places) { p in row(Place(point: p.point, name: p.name, region: p.point.pretty), "bookmark") { app.choose(Place(point: p.point, name: p.name), remember: false) } }
        }
    }

    private func row(_ place: Place, _ icon: String, _ action: @escaping () -> Void) -> some View {
        LinkRow(title: place.name, subtitle: place.region.isEmpty ? nil : place.region, icon: icon, action: action)
    }

    private func search() async {
        results = []; error = nil; searched = false; searching = false
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.count > 2, purpose != .routeCoordinates, CoordinateParser.parse(text) == nil else { return }
        try? await Task.sleep(for: .milliseconds(500))
        guard !Task.isCancelled else { return }
        searching = true
        do {
            let found = try await Places.search(text, near: app.settings.selection?.point)
            guard !Task.isCancelled else { return }
            results = found; searched = true
        } catch {
            guard !Task.isCancelled, !(error is CancellationError) else { return }
            self.error = error.localizedDescription
        }
        searching = false
    }
}
