import SwiftUI

private extension UpdateInfo {
    var released: String { published.map { " · " + $0.formatted(date: .abbreviated, time: .omitted) } ?? "" }
}

private struct Notes: View {
    @Environment(\.look) private var look
    let info: UpdateInfo
    @State private var open = false

    /// Markdown is shown as plain text, without its heading and emphasis marks.
    private var plain: String {
        info.notes.split(separator: "\n", omittingEmptySubsequences: false).map { line in
            String(line.drop { $0 == "#" || $0 == " " }).replacingOccurrences(of: "**", with: "").replacingOccurrences(of: "`", with: "")
        }.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        if !plain.isEmpty {
            Button(open ? "Hide changes" : "What's new") { open.toggle() }.font(.subheadline.weight(.semibold)).foregroundStyle(look.accentLight).frame(minHeight: 44)
            if open { ScrollView { Text(plain).font(.footnote).foregroundStyle(look.muted).frame(maxWidth: .infinity, alignment: .leading) }.frame(maxHeight: 200) }
        }
    }
}

/// Shown on the map once per release, never while a simulation runs.
struct UpdateCard: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.openURL) private var openURL

    var body: some View {
        let info = app.settings.updates
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 12) {
                Image(systemName: "arrow.down.circle").font(.title3).foregroundStyle(look.accentLight).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Update available").font(.headline)
                    Text("\(Bundle.main.version) → \(info.version)\(info.released)").font(.footnote).foregroundStyle(look.muted)
                }
            }.accessibilityElement(children: .combine)
            Notes(info: info)
            HStack(spacing: 8) {
                Pill(text: "Later") { app.settings.updates.dismissed = info.tag }
                Pill(text: "View update", kind: .primary) { openURL(Updater.page(info)); app.settings.updates.dismissed = info.tag }
            }.padding(.top, 4)
        }.padding(16).frame(maxWidth: .infinity, alignment: .leading).glass(22, strong: true)
    }
}

struct UpdatesPage: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.openURL) private var openURL

    var body: some View {
        @Bindable var app = app
        let info = app.settings.updates
        let installed = Bundle.main.version
        let newer = info.available(installed)
        Card {
            Text(app.updater.checking ? "Checking…" : info.status(installed)).font(.headline).padding(.bottom, 8)
            // A failed check says nothing about being current, but an update already found stays on offer.
            if info.problem != nil, newer { Text("Version \(info.version) was found earlier.").font(.footnote).foregroundStyle(look.muted) }
            Fact(label: "Installed", value: installed)
            Fact(label: "Latest", value: info.tag.isEmpty ? "Unknown" : info.version + info.released)
            Fact(label: "Last successful check", value: info.checkedAt?.formatted(date: .abbreviated, time: .shortened) ?? "Never")
            if newer { Notes(info: info) }
        }
        if newer { Pill(text: "View update", icon: "arrow.down.circle", kind: .primary) { openURL(Updater.page(info)) } }
        Pill(text: "Check for updates", kind: newer ? .secondary : .primary) { Task { await app.checkUpdates(manual: true) } }.disabled(app.updater.checking)
        Card {
            Toggle(isOn: $app.settings.updates.auto) { Text("Check automatically"); Text("At most once a day, when you open the app") }.tint(look.accent)
            LinkRow(title: "All releases on GitHub") { if let url = URL(string: Updater.releases) { openURL(url) } }
        }
        Text("Larp GPS only opens the release page. It never downloads or installs anything by itself.").font(.footnote).foregroundStyle(look.muted)
    }
}

struct Fact: View {
    @Environment(\.look) private var look
    let label: String
    let value: String
    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(label).foregroundStyle(look.muted)
            Spacer()
            Text(value).monospacedDigit().multilineTextAlignment(.trailing)
        }.padding(.vertical, 5).accessibilityElement(children: .combine)
    }
}
