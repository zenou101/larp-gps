import SwiftUI
import UserNotifications

@main
struct LarpGPSApp: App {
    @State private var app: AppModel
    @Environment(\.scenePhase) private var phase

    init() {
        let model: AppModel
        // UI tests start clean, in their own folder, and never touch real data.
        if ProcessInfo.processInfo.arguments.contains("-uiTesting") {
            let store = Store(folder: URL.temporaryDirectory.appending(path: "LarpGPS-UITests", directoryHint: .isDirectory))
            store.clear()
            model = AppModel(store: store, vault: PairingVault(account: "ui-tests"))
            model.settings.updates.auto = false
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-uiSample") { model.fillWithSamples() }
            #endif
        } else {
            model = AppModel()
        }
        _app = State(initialValue: model)
        AppModel.current = model
        Alerts.shared.app = model
        UNUserNotificationCenter.current().delegate = Alerts.shared
    }

    var body: some Scene {
        WindowGroup {
            RootView().environment(app)
                .onOpenURL { url in
                    if let code = PairingCode(url.absoluteString) { app.bridge.offer = code } else { app.toast = "This link is not a Bridge pairing code." }
                }
        }
        .onChange(of: phase, initial: true) { _, now in
            if now == .active { app.bridge.appear() } else if now == .background { app.bridge.leave() }
            if now != .active { return app.saveNow() }
            app.reviewSchedules()
            Task {
                // Let the app finish opening first.
                try? await Task.sleep(for: .seconds(3))
                await app.checkUpdates(manual: false)
            }
        }
    }
}
