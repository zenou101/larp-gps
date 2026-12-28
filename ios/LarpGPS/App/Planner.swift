import Foundation
import Observation

/// Pages of the guided route flow.
enum PlanStep: Int {
    case start, destination, stop, center, preview

    var heading: String {
        switch self {
        case .start: "Choose your starting location"
        case .destination: "Where do you want to go?"
        case .stop: "Add a stop on the way"
        case .center: "Choose the centre of the area"
        case .preview: "Your route"
        }
    }
    var confirm: String {
        switch self {
        case .start: "Confirm starting location"
        case .destination: "Confirm destination"
        case .stop: "Confirm stop"
        case .center: "Confirm centre"
        case .preview: "Start route"
        }
    }
    var hint: String {
        switch self {
        case .start: "Tap the map where the route should begin."
        case .destination: "Tap the map where the route should end."
        case .stop: "Tap the map where the route should pass."
        case .center: "Tap the map to set the middle of the area."
        case .preview: ""
        }
    }
}

struct Marker: Equatable {
    let label: String
    let point: GeoPoint
}

/// The route being planned. Planning never starts a simulation and never moves the map pin.
@MainActor
@Observable
final class Planner {
    @ObservationIgnored weak var app: AppModel?
    /// Replaced in tests, which must not use the network.
    @ObservationIgnored var router: ([GeoPoint], String) async throws -> [GeoPoint] = { try await RoadRouter.shared.route($0, profile: $1) }
    @ObservationIgnored var namer: (GeoPoint) async -> Place? = { await Places.name($0) }

    private(set) var stops: [Stop] = []
    private(set) var road: [GeoPoint] = []
    private(set) var mode = TravelMode.drive
    private(set) var speed = 60 / 3.6
    /// Whether Custom mode follows roads.
    private(set) var customRoads = false
    private(set) var routing = false
    var error: String?
    /// A name the user gave; otherwise `title` describes the route.
    var name = ""

    private(set) var step: PlanStep?
    /// The place under the movable marker, not yet confirmed.
    private(set) var draft: Stop?
    var problem: String?
    private(set) var locating = false
    /// Changing one point of a finished route, so confirming returns to the preview.
    private(set) var editing = false

    /// Puts back a route just removed, while that is on offer.
    private(set) var restore: (() -> Void)?
    @ObservationIgnored private var restoreTask: Task<Void, Never>?

    private var editIndex: Int?
    @ObservationIgnored private var laterEnd: Stop?
    @ObservationIgnored private var viewing = false
    @ObservationIgnored private var origin = Tab.routes
    @ObservationIgnored private var undo: (() -> Void)?
    @ObservationIgnored private var routeTask: Task<Void, Never>?
    @ObservationIgnored private var draftTask: Task<Void, Never>?

    // MARK: Facts about the route

    /// Imported tracks are played as they are, not edited point by point.
    var isTrack: Bool { stops.count > 30 }
    var hasRoute: Bool { mode == .area ? !stops.isEmpty : stops.count > 1 }
    private var network: String? { mode == .custom && customRoads ? TravelMode.drive.profile : mode.profile }
    var needsRoads: Bool { network != nil }
    var roadReady: Bool { needsRoads && road.count > 1 }
    /// Empty until a road route is known: a straight line would be misleading.
    var line: [GeoPoint] { Self.line(mode, stops, road, roads: needsRoads) }
    static func line(_ mode: TravelMode, _ stops: [Stop], _ road: [GeoPoint], roads: Bool) -> [GeoPoint] {
        if mode == .area { return [] }
        if roads { return road }
        let points = stops.map(\.point)
        return mode == .flight ? Geo.greatCircle(points) : points
    }
    var canStart: Bool {
        if mode == .area { return !stops.isEmpty }
        return !routing && line.count > 1 && Set(line).count > 1
    }
    var title: String {
        if !name.isEmpty { return name }
        guard let first = stops.first, let last = stops.last else { return "My route" }
        return mode == .area ? "Around \(last.name)" : "\(first.name.prefix(40)) to \(last.name.prefix(40))"
    }

    /// Lettered points for the map: A, 1, 2, ..., B.
    var markers: [Marker] {
        guard let first = stops.first, let last = stops.last else { return [] }
        if mode == .area { return [Marker(label: "", point: last.point)] }
        if isTrack { return [Marker(label: "A", point: first.point), Marker(label: "B", point: last.point)] }
        return stops.enumerated().map { i, s in Marker(label: i == 0 ? "A" : i == stops.count - 1 ? "B" : "\(i)", point: s.point) }
    }

    var draftLabel: String {
        switch step {
        case .start: "A"
        case .destination: "B"
        case .stop: "\(editIndex ?? max(stops.count - 1, 1))"
        default: ""
        }
    }

    /// Confirmed points to keep in sight while another one is chosen.
    var otherMarkers: [Marker] {
        let all = markers
        switch step {
        case .start: return stops.count > 1 ? Array(all.dropFirst()) : []
        case .destination: return stops.count > 1 ? Array(all.dropLast()) : all
        case .stop:
            if let editIndex { return all.enumerated().filter { $0.offset != editIndex }.map(\.element) }
            return [all.first, all.last].compactMap { $0 }
        default: return []
        }
    }

    // MARK: Guided flow

    func adopt(_ settings: Settings) {
        mode = settings.travelMode
        speed = defaultSpeed(mode)
    }

    /// Opens the flow for a new route, optionally with the destination already known.
    func newRoute(to end: Stop? = nil) { begin(.start, mode == .area ? .drive : mode, end) }
    func newArea() { begin(.center, .area, nil) }

    private func begin(_ step: PlanStep, _ mode: TravelMode, _ end: Stop?) {
        let old = (stops: stops, road: road, mode: self.mode, speed: speed, name: name, roads: customRoads)
        undo = { [weak self] in
            guard let self else { return }
            self.stops = old.stops
            self.road = old.road
            self.mode = old.mode
            self.speed = old.speed
            self.name = old.name
            self.customRoads = old.roads
            self.app?.settings.travelMode = old.mode
        }
        origin = app?.tab ?? .routes
        viewing = false; editing = false; laterEnd = end
        stops = []; road = []; name = ""
        choose(mode)
        cancelRouting()
        show(step, nil)
    }

    private func show(_ step: PlanStep, _ place: Stop?) {
        draftTask?.cancel(); locating = false
        self.step = step; draft = place; problem = nil
        app?.follow = false
        if let place { app?.go(place.point) }
    }

    /// Shows the finished route on the map with its controls.
    func view() { viewing = true; origin = .routes; showPreview() }

    private func showPreview() {
        draftTask?.cancel(); locating = false
        editing = false; editIndex = nil; draft = nil; problem = nil
        app?.follow = false
        step = .preview
    }

    /// Changes one point from the preview.
    func edit(_ index: Int) {
        guard !isTrack, stops.indices.contains(index) else { return }
        editing = true; editIndex = index
        show(mode == .area ? .center : index == 0 ? .start : index == stops.count - 1 ? .destination : .stop, stops[index])
    }

    func addStop() { editing = true; editIndex = nil; show(.stop, nil) }

    /// Puts the movable marker at `point`. Nothing is decided until it is confirmed.
    func place(_ point: GeoPoint, name: String? = nil, fly: Bool = false) {
        guard let step, step != .preview, point.isValid else { return }
        draftTask?.cancel(); locating = false; problem = nil
        draft = Stop(point: point, name: name ?? "Pinned place")
        if fly { app?.go(point, metres: 3000) }
        guard name == nil else { return }
        draftTask = Task { [weak self, namer = self.namer] in
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled, let found = await namer(point), let self, self.draft?.point == point else { return }
            self.draft = Stop(point: point, name: found.name)
        }
    }

    func placeAtMyLocation() {
        guard let app else { return }
        if let point = app.simulator.fix?.point { return place(point, name: "Current simulated place", fly: true) }
        draftTask?.cancel(); problem = nil; locating = true
        draftTask = Task { [weak self] in
            let outcome = await app.device.current()
            guard !Task.isCancelled, let self else { return }
            self.locating = false
            switch outcome {
            case let .found(point, _): self.place(point, name: "My location", fly: true)
            case .denied: self.problem = "Location access is off. Tap the map or search instead, or allow it in iPhone Settings."
            case .unavailable: self.problem = "Your location could not be found. Tap the map or search instead."
            }
        }
    }

    /// Accepts the marker and moves on. Returns false, with a reason in `problem`, if it cannot be used.
    @discardableResult
    func confirm() -> Bool {
        guard let place = draft, let step, step != .preview else { return false }
        var list = stops
        let index: Int
        switch step {
        case .start:
            if list.isEmpty { list.append(place) } else { list[0] = place }
            index = 0
        case .destination:
            if list.count < 2 { list.append(place) } else { list[list.count - 1] = place }
            index = list.count - 1
        case .stop:
            if let editIndex { list[editIndex] = place; index = editIndex } else { index = list.count - 1; list.insert(place, at: index) }
        default:
            list = [place]; index = 0
        }
        if step != .center, let same = [index - 1, index + 1].first(where: { list.indices.contains($0) && Self.samePlace(list[$0].point, place.point) }) {
            let other = same == 0 ? "starting location" : same == list.count - 1 ? "destination" : "stop \(same)"
            problem = "This is the same place as your \(other). Choose somewhere else."
            return false
        }
        if list != stops { setStops(list) }
        if step == .start, !editing { show(.destination, laterEnd ?? stops.dropFirst().last) } else { showPreview() }
        return true
    }

    private static func samePlace(_ a: GeoPoint, _ b: GeoPoint) -> Bool { Geo.distance(a, b) < 10 }

    /// One page back. Points chosen so far are kept.
    func back() {
        if editing { return showPreview() }
        switch step {
        case .preview:
            if viewing || isTrack { close() } else if mode == .area { show(.center, stops.last) } else { laterEnd = nil; show(.destination, stops.last) }
        case .destination:
            laterEnd = draft
            show(.start, stops.first)
        default: cancel()
        }
    }

    /// Leaves the flow. An unfinished route is dropped and the previous one comes back.
    func cancel() {
        if editing { return showPreview() }
        if hasRoute { return close() }
        cancelRouting()
        undo?()
        let returnTo = origin
        close()
        app?.tab = returnTo
        if needsRoads, !roadReady { requestRoad() }
    }

    private func close() {
        draftTask?.cancel(); locating = false
        step = nil; draft = nil; problem = nil; editing = false; editIndex = nil; laterEnd = nil; undo = nil
        app?.tab = .routes
    }

    // MARK: Editing

    private func defaultSpeed(_ mode: TravelMode) -> Double { mode.kmh.map { $0 / 3.6 } ?? app?.settings.speed ?? 5 / 3.6 }

    func choose(_ mode: TravelMode) {
        guard mode != self.mode else { return }
        let before = network
        self.mode = mode
        speed = defaultSpeed(mode)
        app?.settings.travelMode = mode
        if network != before { road = []; requestRoad() }
    }

    func setRoads(_ on: Bool) { customRoads = on; road = []; requestRoad() }

    func setSpeed(_ mps: Double) {
        speed = Speed.clamp(mps)
        if let sim = app?.simulator, sim.running, sim.mode == .route || sim.mode == .area { sim.speed = speed }
    }

    /// Adds a point at the end, unless it repeats the last one.
    func append(_ stop: Stop) {
        if let last = stops.last, Self.samePlace(last.point, stop.point) { return }
        setStops(stops + [stop])
    }

    func removeStop(_ index: Int) {
        guard stops.indices.contains(index) else { return }
        var list = stops
        list.remove(at: index)
        setStops(list)
    }

    func moveStop(_ index: Int, by offset: Int) {
        guard stops.indices.contains(index), stops.indices.contains(index + offset) else { return }
        var list = stops
        list.swapAt(index, index + offset)
        setStops(list)
    }

    func setStops(_ list: [Stop]) { stops = list; road = []; requestRoad() }

    func reverse() {
        stops.reverse()
        // The reversed shape works offline; a fresh route replaces it when online (one-way streets).
        road.reverse()
        requestRoad()
    }

    /// Clears the route at the user's request and offers to take that back for a few seconds.
    func remove() {
        let old = (stops: stops, road: road, mode: mode, speed: speed, name: name, roads: customRoads)
        clear()
        restore = { [weak self] in
            guard let self else { return }
            self.cancelRouting()
            self.restoreTask?.cancel(); self.restore = nil
            self.stops = old.stops; self.road = old.road; self.mode = old.mode; self.speed = old.speed; self.name = old.name; self.customRoads = old.roads
            self.app?.settings.travelMode = old.mode
            if self.needsRoads, !self.roadReady { self.requestRoad() }
        }
        restoreTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(6))
            if !Task.isCancelled { self?.restore = nil }
        }
    }

    func clear() {
        cancelRouting()
        restoreTask?.cancel(); restore = nil
        stops = []; road = []; name = ""; step = nil; draft = nil; editing = false; editIndex = nil; undo = nil
    }

    private func cancelRouting() { routeTask?.cancel(); routeTask = nil; routing = false; error = nil }

    /// Fetches road geometry. A path already held is kept if the request fails.
    func requestRoad() {
        cancelRouting()
        guard let profile = network, stops.count > 1 else { return }
        guard stops.count <= 25 else { error = "Road routing supports up to 25 points."; return }
        routing = true
        let points = stops.map(\.point)
        routeTask = Task { [weak self, router = self.router] in
            do {
                try await Task.sleep(for: .milliseconds(300))
                let found = try await router(points, profile)
                try Task.checkCancellation()
                self?.road = found
            } catch {
                // A newer request has taken over; it owns the state now.
                if Task.isCancelled || error is CancellationError { return }
                guard let self else { return }
                if self.road.isEmpty { self.error = error.localizedDescription }
                self.app?.log("Routes", error.localizedDescription)
            }
            self?.routing = false
        }
    }

    // MARK: Using the route

    func start() {
        guard canStart, let app else { return }
        app.confirmed { [self] in
            let settings = app.settings
            if mode == .area, let center = stops.last {
                app.simulator.startArea(center: center.point, radius: settings.areaRadius, name: title, speed: speed, timerMinutes: settings.timerMinutes)
                app.record(title, center.point, "Area")
            } else if let path = RoutePath(line) {
                app.simulator.startRoute(path, end: settings.routeEnd, name: title, speed: speed,
                                         cruise: mode == .flight ? MotionEngine.cruiseAltitude : 0, timerMinutes: settings.timerMinutes)
                app.record(title, path.points[0], "Route")
            } else { return }
            close()
            app.tab = .map
            app.follow = true
            if let point = app.simulator.fix?.point { app.camera = CameraRequest(kind: .go(point, metres: 1500)) }
        }
    }

    func saved() -> SavedRoute? {
        guard canStart, let app else { return nil }
        return SavedRoute(name: title, stops: stops, road: road, speed: speed, mode: mode, radius: mode == .area ? app.settings.areaRadius : 0)
    }

    func save() {
        guard let app, let route = saved() else { return }
        app.save(route)
        app.toast = "Route saved to Library"
    }

    func load(_ route: SavedRoute) {
        cancelRouting()
        stops = route.stops; road = route.road; mode = route.mode; speed = Speed.clamp(route.speed); name = route.name
        customRoads = route.mode == .custom && route.road.count > 1
        app?.settings.travelMode = route.mode
        if route.radius > 0 { app?.settings.areaRadius = route.radius }
        if needsRoads, !roadReady { requestRoad() }
        view()
    }

    /// A recorded track already has its own shape, so it is played as drawn.
    func adopt(_ track: GPXTrack) {
        cancelRouting()
        mode = .straight; speed = app?.settings.speed ?? 5 / 3.6; road = []; name = track.name
        app?.settings.travelMode = .straight
        let last = track.points.count - 1
        stops = track.points.enumerated().map { i, p in Stop(point: p, name: i == 0 ? "Start" : i == last ? "Destination" : "Stop \(i)") }
        view()
        app?.toast = "Imported \(track.points.count) points"
    }
}
