import Foundation
import Observation

enum Tab: Int, CaseIterable {
    case map, routes, library, settings
    var label: String { ["Map", "Routes", "Library", "Settings"][rawValue] }
    var icon: String { ["map", "point.topleft.down.to.point.bottomright.curvepath", "bookmark", "slider.horizontal.3"][rawValue] }
}

enum LibraryTab: String, CaseIterable { case places = "Places", routes = "Routes", history = "History" }

struct CameraRequest: Equatable {
    enum Kind: Equatable { case go(GeoPoint, metres: Double?), fit([GeoPoint]) }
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

    var settings: Settings { didSet { if settings != oldValue { settingsChanged() } } }
    private(set) var places: [SavedPlace]
    private(set) var routes: [SavedRoute]
    private(set) var history: [HistoryEntry]
    private(set) var recent: [Place]

    var tab = Tab.map
    var libraryTab = LibraryTab.places
    var camera: CameraRequest?
    var follow = true
    var search: SearchPurpose?
    var toast: String?
    var heading = 0.0
    /// A start waiting for the user to confirm it.
    var pendingStart: (() -> Void)?

    @ObservationIgnored let device = DeviceLocation()
    @ObservationIgnored private var naming: Task<Void, Never>?
    @ObservationIgnored private var saving: Task<Void, Never>?

    init(store: Store = .standard) {
        self.store = store
        settings = store.loadSettings()
        places = store.load([SavedPlace].self, "places") ?? []
        routes = store.load([SavedRoute].self, "routes") ?? []
        history = store.load([HistoryEntry].self, "history") ?? []
        recent = store.load([Place].self, "recent") ?? []
        planner = Planner()
        planner.app = self
        planner.adopt(settings)
        simulator.onEnd = { [weak self] seconds, byTimer in self?.ended(seconds, byTimer) }
        applyToSimulator()
    }

    // MARK: Settings

    private func applyToSimulator() {
        simulator.deadZone = settings.deadZone
        simulator.sensitivity = settings.sensitivity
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

    private func keep<T: Encodable>(_ value: T, _ name: String) {
        if !store.save(value, name) { toast = "That change could not be saved. Check free storage." }
    }

    // MARK: Pin on the map

    func select(_ point: GeoPoint, name: String? = nil, region: String = "", fly: Bool = false) {
        naming?.cancel()
        settings.selection = Place(point: point, name: name ?? "Dropped pin", region: region)
        if fly { go(point) }
        guard name == nil else { return }
        naming = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled, let found = await Places.name(point), let self, self.settings.selection?.point == point else { return }
            self.settings.selection = found
        }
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
        if let i = places.firstIndex(where: { $0.id == place.id }) { places[i] = place } else { places.insert(place, at: 0) }
        keep(places, "places")
    }
    func delete(_ place: SavedPlace) { places.removeAll { $0.id == place.id }; keep(places, "places") }
    func save(_ route: SavedRoute) { routes.insert(route, at: 0); keep(routes, "routes") }
    func delete(_ route: SavedRoute) { routes.removeAll { $0.id == route.id }; keep(routes, "routes") }
    func delete(_ entry: HistoryEntry) { history.removeAll { $0.id == entry.id }; keep(history, "history") }
    func clearHistory() { history = []; keep(history, "history") }

    func clearAll() {
        simulator.stop()
        saving?.cancel()
        planner.clear()
        places = []; routes = []; history = []; recent = []
        store.clear()
        settings.selection = nil
        saveNow()
        toast = "Local data cleared"
    }
}
