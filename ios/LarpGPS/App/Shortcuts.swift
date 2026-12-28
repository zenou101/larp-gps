import AppIntents

/// The iPhone counterpart of Android's Quick Settings tile: Siri, the Shortcuts app, the Action button and Home Screen icons.
struct StartSimulation: AppIntent {
    static let title: LocalizedStringResource = "Start simulation"
    static let description = IntentDescription("Opens Larp GPS and starts at your last chosen place. Other apps follow only while Larp GPS Bridge is connected.")
    static let openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        if let app = AppModel.current, !app.simulator.running {
            app.tab = .map
            if app.settings.selection == nil { app.toast = "Choose a place first" } else { app.startAtPin() }
        }
        return .result()
    }
}

struct StopSimulation: AppIntent {
    static let title: LocalizedStringResource = "Stop simulation"
    static let description = IntentDescription("Ends the simulation in Larp GPS.")
    static let openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        AppModel.current?.simulator.stop()
        return .result()
    }
}

struct LarpShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StartSimulation(), phrases: ["Start \(.applicationName)"], shortTitle: "Start simulation", systemImageName: "play.fill")
        AppShortcut(intent: StopSimulation(), phrases: ["Stop \(.applicationName)"], shortTitle: "Stop simulation", systemImageName: "stop.fill")
    }
}
