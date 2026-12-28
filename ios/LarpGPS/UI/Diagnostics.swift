import CoreLocation
import Network
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import UserNotifications

struct DiagnosticCheck: Identifiable {
    enum Level: String { case pass = "OK", warn = "Attention", info = "Info" }
    var id: String { title }
    let title: String
    let detail: String
    let level: Level
    /// The answer can be changed in the iPhone's Settings app.
    var fixable = false
}

struct DiagnosticsPage: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.openURL) private var openURL
    @State private var checks: [DiagnosticCheck] = []
    @State private var exporting = false

    private var facts: [(String, String)] {
        [("Larp GPS", "\(Bundle.main.version) (\(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"))"),
         ("Device", UIDevice.current.model), ("iOS", UIDevice.current.systemVersion)]
    }

    var body: some View {
        Pill(text: "Check again", icon: "waveform.path.ecg", kind: .primary) { Task { await check() } }
        Card {
            ForEach(checks) { c in
                HStack(spacing: 14) {
                    Image(systemName: c.level == .pass ? "checkmark.circle" : c.level == .warn ? "exclamationmark.triangle" : "info.circle")
                        .foregroundStyle(c.level == .pass ? look.success : c.level == .warn ? look.warning : look.muted).frame(width: 24).accessibilityLabel(c.level.rawValue)
                    VStack(alignment: .leading, spacing: 2) { Text(c.title); Text(c.detail).font(.footnote).foregroundStyle(look.muted) }
                    Spacer(minLength: 0)
                    if c.fixable, let url = URL(string: UIApplication.openSettingsURLString) {
                        Button("Fix") { openURL(url) }.foregroundStyle(look.accentLight).frame(minWidth: 44, minHeight: 44).accessibilityLabel("Fix \(c.title)")
                    }
                }.padding(.vertical, 7)
            }
        }
        Card { ForEach(facts, id: \.0) { Fact(label: $0.0, value: $0.1) } }
        Card {
            Text("Recent errors").font(.headline).padding(.bottom, 6)
            if app.errors.isEmpty { Text("None").foregroundStyle(look.muted) }
            ForEach(Array(app.errors.prefix(8).enumerated()), id: \.offset) { Text($0.element).font(.footnote).foregroundStyle(look.muted).padding(.vertical, 3) }
            if !app.errors.isEmpty { LinkRow(title: "Clear errors", role: .destructive) { app.clearErrors() } }
        }
        Pill(text: "Save report to a file", icon: "square.and.arrow.down") { exporting = true }
            .fileExporter(isPresented: $exporting, document: exporting ? PlainFile(text: report) : nil, contentType: .plainText, defaultFilename: "larpgps-report") { result in
                if case .failure = result { app.toast = "Export failed. The file could not be written." } else { app.toast = "Report saved" }
            }
        Text("The report leaves out coordinates, place names and history. It is not sent anywhere.").font(.footnote).foregroundStyle(look.muted)
            .task { while !Task.isCancelled { await check(); try? await Task.sleep(for: .seconds(3)) } }
    }

    private func check() async {
        let sim = app.simulator
        let access = CLLocationManager().authorizationStatus
        let alerts = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        var online = false
        for await path in NWPathMonitor() { online = path.status == .satisfied; break }
        let stored = app.store.save(["ok"], "check")
        checks = [
            DiagnosticCheck(title: "Storage", detail: stored ? "Your data can be saved" : "The iPhone refused to save. Check free storage", level: stored ? .pass : .warn),
            DiagnosticCheck(title: "Internet", detail: online ? "Connected" : "Offline. Coordinates and saved routes still work", level: online ? .pass : .warn),
            DiagnosticCheck(title: "Real location", detail: access == .authorizedWhenInUse || access == .authorizedAlways ? "Allowed, used only when you ask for it" : access == .notDetermined ? "Asked for when you first use My location" : "Off, so My location does not work",
                            level: access == .denied || access == .restricted ? .warn : .pass, fixable: access == .denied),
            DiagnosticCheck(title: "Notifications", detail: alerts == .authorized || alerts == .provisional ? "Allowed, for scheduled routes" : alerts == .notDetermined ? "Asked for with your first schedule" : "Off, so scheduled routes cannot alert you",
                            level: alerts == .denied ? .warn : .pass, fixable: alerts == .denied),
            DiagnosticCheck(title: "Simulation", detail: sim.running ? "\(sim.mode.rawValue), \(sim.status == .paused ? "paused" : "running"), every \(Int(app.settings.updateMs)) ms" : "Not running", level: .info),
            DiagnosticCheck(title: "Whole-phone location", detail: app.bridge.summary, level: app.bridge.state == .waiting ? .warn : .info),
        ]
    }

    private var report: String {
        var lines = ["Larp GPS diagnostic report"]
        for fact in facts { lines.append("\(fact.0): \(fact.1)") }
        lines.append("")
        for check in checks { lines.append("[\(check.level.rawValue)] \(check.title): \(check.detail)") }
        lines += ["", "Recent errors:"]
        lines += app.errors.isEmpty ? ["None"] : app.errors
        return lines.joined(separator: "\n")
    }
}
