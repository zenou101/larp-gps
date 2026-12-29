import Foundation
import Observation

enum Tab: Int, CaseIterable {
    case map, routes, library, settings
    var label: String { ["Map", "Routes", "Library", "Settings"][rawValue] }
    var icon: String { ["map", "point.topleft.down.to.point.bottomright.curvepath", "bookmark", "slider.horizontal.3"][rawValue] }
}

enum LibraryTab: String, CaseIterable { case places = "Places", routes = "Routes", history = "History" }

struct CameraRequest: Equatable {
    enum Kind: Equatable { case go(GeoPoint, metres: Double?), fit([GeoPoint]), zoom(Double), north, restore(GeoPoint, distance: Double) }
    let id = UUID()
    let kind: Kind
}

/// What the search screen is choosing a place for.
enum SearchPurpose: Identifiable { case pin, routePoint, routeCoordinates; var id: Self { self } }

/// Everything the screens share: settings, saved data, the simulator and the route planner.
@MainActor
@Observable
final class AppModel {
    let store: Store
    let simulator = Simulator()
    let planner: Planner
    let bridge: BridgeLink
    let updater = Updater()
    /// The model behind the running app, for shortcuts and notifications.
    static weak var current: AppModel?

    var settings: Settings { didSet { if settings != oldValue { settingsChanged() } } }
    private(set) var places: [SavedPlace]
    private(set) var routes: [SavedRoute]
    private(set) var history: [HistoryEntry]
    private(set) var recent: [Place]
    private(set) var folders: [String]
    private(set) var errors: [String]
    var schedules: [Schedule]

    var tab = Tab.map
    /// Grows when the open tab is tapped again, which leads back to the start of its pages.
    var reselected = 0
    var libraryTab = LibraryTab.places
    var camera: CameraRequest?
    var follow = true
    var search: SearchPurpose?
    var toast: String?
    var heading = 0.0
    /// Step of the hands-on tutorial on the map; 0 when it is not running.
    var tour = 0
    private var tourPin: GeoPoint?

    func startTour() {
        tourPin = settings.selection?.point
        tour = simulator.running ? 3 : 1
        tab = .map
    }

    /// Moves the tutorial on once the user has really done what the step asks for.
    func followTour() {
        switch tour {
        case 1 where simulator.running, 2 where simulator.running: tour = 3
        case 1 where settings.selection != nil && settings.selection?.point != tourPin: tour = 2
        case 3 where !simulator.running: tour = 4
        default: break
        }
    }
    /// Set after a tap on the map, so an accidental one can be taken back.
    var undoOffered = false
    private var previous: [Place?] = []
    /// A start waiting for the user to confirm it.
    var pendingStart: (() -> Void)?

    @ObservationIgnored let device = DeviceLocation()
    /// Replaced in tests, which must not ask for permission.
    @ObservationIgnored var askAlerts: () async -> Bool = { await Alerts.allowed() }
    @ObservationIgnored var armAlert: (Schedule, String) -> Void = { Alerts.arm($0, $1) }
    @ObservationIgnored private var naming: Task<Void, Never>?
    @ObservationIgnored private var saving: Task<Void, Never>?

    init(store: Store = .standard, vault: PairingVault = PairingVault()) {
        self.store = store
        bridge = BridgeLink(simulator: simulator, vault: vault)
        settings = store.loadSettings()
        places = store.load([SavedPlace].self, "places") ?? []
        routes = store.load([SavedRoute].self, "routes") ?? []
        history = store.load([HistoryEntry].self, "history") ?? []
        recent = store.load([Place].self, "recent") ?? []
        folders = store.load([String].self, "folders") ?? []
        errors = store.load([String].self, "errors") ?? []
        schedules = store.load([Schedule].self, "schedules") ?? []
        planner = Planner()
        planner.app = self
        planner.adopt(settings)
        simulator.onEnd = { [weak self] seconds, byTimer in self?.ended(seconds, byTimer) }
        bridge.log = { [weak self] in self?.log("Bridge", $0) }
        bridge.tell = { [weak self] in self?.toast = $0 }
        applyToSimulator()
        // Open where the map was left.
        let last = settings.camera.split(separator: ",").compactMap { Double($0) }
        if last.count == 3, last[2] > 0, GeoPoint(lat: last[0], lon: last[1]).isValid { camera = CameraRequest(kind: .restore(GeoPoint(lat: last[0], lon: last[1]), distance: last[2])) }
    }

    // MARK: Settings

    private func applyToSimulator() {
        simulator.deadZone = settings.deadZone
        simulator.sensitivity = settings.sensitivity
        simulator.interval = min(max(settings.updateMs, 100), 2000) / 1000
        if !simulator.running { simulator.speed = settings.speed }
    }

    private func settingsChanged() {
        applyToSimulator()
        // Sliders change many times a second; one write shortly after the last change is enough.
        saving?.cancel()
        saving = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(400))
            if !Task.isCancelled { self?.saveNow() }
        }
    }

    func saveNow() { store.save(settings, "settings") }

    func keep<T: Encodable>(_ value: T, _ name: String) {
        if !store.save(value, name) { toast = "That change could not be saved. Check free storage."; log("Storage", "\(name) could not be written") }
    }

    /// Adds to the short, local list on the diagnostics page. Never uploaded.
    func log(_ source: String, _ message: String) {
        let text = "\(source): \(ErrorText.redact(message).prefix(300))"
        // A failure that repeats should not push everything else out.
        if errors.first?.hasSuffix(text) == true { return }
        errors = Array(([Date().formatted(.iso8601.year().month().day().time(includingFractionalSeconds: false)) + "  " + text] + errors).prefix(40))
        store.save(errors, "errors")
    }
    func clearErrors() { errors = []; store.save(errors, "errors") }

    // MARK: Updates

    /// An update worth showing on the map: once per release and never during a simulation.
    var updateOffered: Bool {
        let info = settings.updates
        return info.available(Bundle.main.version) && info.dismissed != info.tag && !simulator.running && tour == 0
    }

    func checkUpdates(manual: Bool) async {
        let result = await updater.check(settings.updates, manual: manual)
        var info = result
        // Choices made while the check was running stay.
        info.auto = settings.updates.auto
        info.dismissed = settings.updates.dismissed
        if info != settings.updates { settings.updates = info }
        if result.problem == .failed { log("Updates", "The check failed") }
    }

    // MARK: Pin on the map

    func select(_ point: GeoPoint, name: String? = nil, region: String = "", fly: Bool = false) {
        naming?.cancel()
        previous = Array((previous + [settings.selection]).suffix(20))
        undoOffered = name == nil
        settings.selection = Place(point: point, name: name ?? "Dropped pin", region: region)
        if fly { go(point) }
        guard name == nil else { return }
        naming = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled, let found = await Places.name(point), let self, self.settings.selection?.point == point else { return }
            self.settings.selection = found
        }
    }

    var canUndo: Bool { !previous.isEmpty }
    func undoSelection() {
        naming?.cancel()
        undoOffered = false
        if let last = previous.popLast() { settings.selection = last }
    }

    func show(_ point: GeoPoint, name: String, region: String = "") {
        select(point, name: name, region: region, fly: true)
        tab = .map
    }

    func go(_ point: GeoPoint, metres: Double? = nil) {
        follow = false
        camera = CameraRequest(kind: .go(point, metres: metres))
    }

    func choose(_ place: Place, remember: Bool) {
        if remember {
            recent.removeAll { $0.point == place.point }
            recent.insert(place, at: 0)
            recent = Array(recent.prefix(12))
            keep(recent, "recent")
        }
        switch search {
        case .routePoint, .routeCoordinates: planner.place(place.point, name: place.name, fly: true)
        default: show(place.point, name: place.name, region: place.region)
        }
        search = nil
    }

    func clearRecent() { recent = []; keep(recent, "recent") }

    // MARK: Simulation

    /// Runs `action`, after a question if the user asked to be asked.
    func confirmed(_ action: @escaping () -> Void) {
        if settings.confirmStart, !simulator.running { pendingStart = action } else { action() }
    }

    func startAtPin() {
        guard let pin = settings.selection else { return }
        confirmed { [self] in
            simulator.speed = settings.speed
            simulator.start(at: pin.point, name: pin.name, timerMinutes: settings.timerMinutes)
            record(pin.name, pin.point, "Fixed place")
            follow = true
            camera = CameraRequest(kind: .go(pin.point, metres: nil))
        }
    }

    func goToPin(moving: Bool) {
        guard let pin = settings.selection else { return }
        if moving { simulator.move(to: pin.point, name: pin.name) } else { simulator.jump(to: pin.point, name: pin.name) }
        follow = true
    }

    /// First stops a journey where it is; a second press ends the simulation.
    func stop() {
        if simulator.hold(), let point = simulator.fix?.point {
            select(point, name: "Stopped place")
            toast = "Stopped here. Stop again to end the simulation."
        } else {
            simulator.stop()
        }
    }

    func setSpeed(_ mps: Double) {
        settings.speed = Speed.clamp(mps)
        simulator.speed = settings.speed
    }

    private func ended(_ seconds: Double, _ byTimer: Bool) {
        if settings.historyEnabled, !history.isEmpty, history[0].seconds == 0 {
            history[0].seconds = seconds
            keep(history, "history")
        }
        simulator.speed = settings.speed
        if byTimer { toast = "The session timer ended the simulation." }
    }

    /// Only simulated places are ever recorded.
    func record(_ name: String, _ point: GeoPoint, _ kind: String) {
        guard settings.historyEnabled else { return }
        history.insert(HistoryEntry(name: name, point: point, kind: kind), at: 0)
        history = Array(history.prefix(200))
        keep(history, "history")
    }

    func recentre() async {
        if let point = simulator.fix?.point { follow = true; camera = CameraRequest(kind: .go(point, metres: nil)); return }
        switch await device.current() {
        case let .found(point, simulated):
            go(point, metres: 2000)
            if simulated { toast = "iOS says this position comes from a developer tool." }
        case .denied:
            if let pin = settings.selection { go(pin.point) } else { toast = "Location access is off. You can turn it on in iPhone Settings." }
        case .unavailable:
            if let pin = settings.selection { go(pin.point) } else { toast = "Your location could not be found." }
        }
    }

    // MARK: Library

    func save(_ place: SavedPlace) {
        addFolder(place.folder)
        if let i = places.firstIndex(where: { $0.id == place.id }) { places[i] = place } else { places.insert(place, at: 0) }
        keep(places, "places")
    }
    func addFolder(_ name: String) {
        let name = String(name.trimmingCharacters(in: .whitespaces).prefix(60))
        guard !name.isEmpty, !folders.contains(name) else { return }
        folders = (folders + [name]).sorted { $0.localizedCaseInsensitiveCompare($1) == .orderedAscending }
        keep(folders, "folders")
    }
    /// Removes the folder and keeps its places.
    func deleteFolder(_ name: String) {
        folders.removeAll { $0 == name }
        for i in places.indices where places[i].folder == name { places[i].folder = "" }
        keep(folders, "folders"); keep(places, "places")
    }
    func importPlaces(_ data: Data) {
        do {
            let known = Set(places.map { [$0.name, $0.point.pretty] })
            let fresh = try Backup.read(data).filter { !known.contains([$0.name, $0.point.pretty]) }
            places = (places + fresh).sorted { $0.createdAt > $1.createdAt }
            keep(places, "places")
            fresh.forEach { addFolder($0.folder) }
            toast = "Imported \(fresh.count) places"
        } catch {
            toast = "Import failed. \(error.localizedDescription)"
            log("Files", "Import failed")
        }
    }
    func delete(_ place: SavedPlace) { places.removeAll { $0.id == place.id }; keep(places, "places") }
    func save(_ route: SavedRoute) { routes.insert(route, at: 0); keep(routes, "routes") }
    func delete(_ route: SavedRoute) { schedules.filter { $0.routeId == route.id }.forEach(delete); routes.removeAll { $0.id == route.id }; keep(routes, "routes") }
    func delete(_ entry: HistoryEntry) { history.removeAll { $0.id == entry.id }; keep(history, "history") }
    func clearHistory() { history = []; keep(history, "history") }

    func clearAll() {
        simulator.stop()
        saving?.cancel()
        planner.clear()
        schedules.forEach(delete)
        previous = []; undoOffered = false
        folders = []; errors = []
        places = []; routes = []; history = []; recent = []
        bridge.forget()
        store.clear()
        settings.selection = nil
        settings.camera = ""
        saveNow()
        toast = "Local data cleared"
    }
}
