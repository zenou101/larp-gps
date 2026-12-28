import SwiftUI

@main
struct LarpGPSApp: App {
    @State private var app: AppModel
    @Environment(\.scenePhase) private var phase

    init() {
        // UI tests start clean, in their own folder, and never touch real data.
        if ProcessInfo.processInfo.arguments.contains("-uiTesting") {
            let store = Store(folder: URL.temporaryDirectory.appending(path: "LarpGPS-UITests", directoryHint: .isDirectory))
            store.clear()
            _app = State(initialValue: AppModel(store: store))
        } else {
            _app = State(initialValue: AppModel())
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView().environment(app)
        }
        .onChange(of: phase) { _, now in if now != .active { app.saveNow() } }
    }
}
