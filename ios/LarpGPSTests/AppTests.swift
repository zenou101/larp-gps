import XCTest
@testable import LarpGPS

@MainActor
final class AppTests: XCTestCase {
    private var folder: URL!
    private let a = GeoPoint(lat: 0, lon: 0), b = GeoPoint(lat: 0, lon: 0.01)

    override func setUp() async throws { folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory) }
    override func tearDown() async throws { try? FileManager.default.removeItem(at: folder) }

    private func make(_ mode: TravelMode = .straight) -> AppModel {
        let app = AppModel(store: Store(folder: folder))
        app.planner.namer = { _ in nil }
        app.planner.router = { points, _ in points }
        app.planner.choose(mode)
        app.tab = .routes
        return app
    }

    private func wait(_ why: String, _ done: () -> Bool) async throws {
        for _ in 0..<100 { if done() { return }; try await Task.sleep(for: .milliseconds(50)) }
        XCTFail("Timed out: \(why)")
    }

    func testGuidedFlowRunsARouteAndTouchesNothingBefore() {
        let app = make(), p = app.planner
        let pin = Place(point: GeoPoint(lat: 9, lon: 9), name: "Pin")
        app.settings.selection = pin
        p.newRoute()
        XCTAssertEqual(p.step, .start); XCTAssertFalse(p.confirm(), "nothing chosen yet")
        p.place(a, name: "Home"); XCTAssertTrue(p.confirm())
        XCTAssertEqual(p.step, .destination); XCTAssertEqual(p.otherMarkers, [Marker(label: "A", point: a)]); XCTAssertEqual(p.draftLabel, "B")
        p.place(b, name: "Work"); XCTAssertTrue(p.confirm())
        XCTAssertEqual(p.step, .preview)
        XCTAssertFalse(app.simulator.running); XCTAssertEqual(app.settings.selection, pin)
        p.start()
        XCTAssertTrue(app.simulator.running); XCTAssertEqual(app.simulator.name, "Home to Work"); XCTAssertNil(p.step); XCTAssertEqual(app.tab, .map)
        app.simulator.stop()
    }

    func testBackKeepsPointsAndCancelRestoresTheOldRoute() {
        let app = make(), p = app.planner
        p.newRoute(); p.place(a, name: "A place"); p.confirm()
        p.place(b, name: "B place"); p.back()
        XCTAssertEqual(p.step, .start); XCTAssertEqual(p.draft?.name, "A place")
        p.confirm(); XCTAssertEqual(p.draft?.name, "B place")
        p.confirm(); p.back(); XCTAssertEqual(p.draft?.name, "B place")
        p.back(); p.back(); XCTAssertNil(p.step); XCTAssertEqual(p.stops.map(\.name), ["A place", "B place"])
        p.newRoute(); p.place(GeoPoint(lat: 5, lon: 5), name: "New"); p.confirm(); p.cancel()
        XCTAssertNil(p.step); XCTAssertEqual(p.stops.map(\.name), ["A place", "B place"])
        p.newArea(); p.cancel(); XCTAssertEqual(p.mode, .straight); XCTAssertTrue(p.canStart)
    }

    func testClearingARouteCanBeUndone() {
        let app = make(), p = app.planner
        p.setStops([Stop(point: a, name: "A"), Stop(point: b, name: "B")]); p.name = "Trip"
        p.remove(); XCTAssertFalse(p.hasRoute); XCTAssertTrue(p.line.isEmpty)
        p.restore?(); XCTAssertEqual(p.stops.map(\.name), ["A", "B"]); XCTAssertEqual(p.name, "Trip"); XCTAssertNil(p.restore)
        p.clear(); XCTAssertNil(p.restore, "wiping data offers no undo")
    }

    func testDuplicatesAreRefusedAndStopsGoInBetween() {
        let p = make().planner
        p.newRoute(); p.place(a, name: "Start"); p.confirm()
        p.place(GeoPoint(lat: 0, lon: 0.00001), name: "Same")
        XCTAssertFalse(p.confirm()); XCTAssertEqual(p.stops.count, 1); XCTAssertTrue(p.problem?.contains("starting location") ?? false)
        p.place(b, name: "End"); XCTAssertTrue(p.confirm())
        for i in 0..<2 {
            p.addStop(); XCTAssertEqual(p.draftLabel, "\(i + 1)")
            p.place(GeoPoint(lat: 0.01, lon: 0.003 * Double(i + 1)), name: "Via \(i)"); XCTAssertTrue(p.confirm())
        }
        XCTAssertEqual(p.stops.map(\.name), ["Start", "Via 0", "Via 1", "End"]); XCTAssertEqual(p.markers.map(\.label), ["A", "1", "2", "B"])
        p.edit(1); XCTAssertEqual(p.otherMarkers.map(\.label), ["A", "2", "B"])
        p.place(GeoPoint(lat: 0.02, lon: 0.003), name: "Moved"); p.confirm(); XCTAssertEqual(p.stops[1].name, "Moved")
        p.edit(0); p.place(GeoPoint(lat: 3, lon: 3), name: "Never"); p.back(); XCTAssertEqual(p.stops[0].name, "Start")
    }

    func testRoadsAreRequiredBeforeADrivingRouteStarts() async throws {
        let app = make(.drive), p = app.planner
        let road = [a, GeoPoint(lat: 0.002, lon: 0.005), b]
        p.router = { _, profile in XCTAssertEqual(profile, "routed-car"); return road }
        p.setStops([Stop(point: a, name: "A"), Stop(point: b, name: "B")])
        XCTAssertTrue(p.line.isEmpty, "no straight line may stand in for a road"); XCTAssertFalse(p.canStart)
        try await wait("road") { p.roadReady }
        XCTAssertEqual(p.line, road); XCTAssertTrue(p.canStart)
        p.router = { _, _ in throw ServiceError("Offline") }
        p.setStops([Stop(point: b, name: "B"), Stop(point: a, name: "A")])
        try await wait("error") { p.error != nil }
        XCTAssertEqual(p.error, "Offline"); XCTAssertFalse(p.canStart); XCTAssertFalse(p.routing)
        p.choose(.straight); XCTAssertNil(p.error); XCTAssertTrue(p.canStart)
    }

    func testStopHereHoldsThePlaceReached() throws {
        let app = make(), sim = app.simulator
        app.planner.setStops([Stop(point: a, name: "A"), Stop(point: GeoPoint(lat: 0, lon: 1), name: "B")])
        app.planner.setSpeed(100); app.planner.start()
        for _ in 0..<20 { sim.tick(1) }
        let here = try XCTUnwrap(sim.fix?.point)
        XCTAssertGreaterThan(here.lon, 0.001)
        app.stop()
        XCTAssertTrue(sim.running); XCTAssertFalse(sim.travelling); XCTAssertEqual(app.settings.selection?.point, here)
        sim.tick(1); XCTAssertEqual(sim.fix?.point, here)
        app.stop(); XCTAssertFalse(sim.running); XCTAssertEqual(app.history.count, 1)
    }

    func testPauseJoystickAndTimer() {
        let app = make(), sim = app.simulator
        sim.start(at: a, name: "x"); sim.move(to: b, name: "y"); sim.pause()
        sim.tick(1); XCTAssertEqual(sim.fix?.point, a)
        sim.resume(); sim.speed = 10; sim.stick = Stick(x: 0, y: 1)
        for _ in 0..<10 { sim.tick(0.5) }
        XCTAssertEqual(sim.mode, .joystick); XCTAssertGreaterThan(sim.fix?.point.lat ?? 0, 0); XCTAssertEqual(sim.motion, .hold)
        sim.stop(); XCTAssertNil(sim.fix)
    }

    func testDataSurvivesARestartAndDamage() throws {
        let app = make()
        app.settings.theme = .emerald; app.settings.selection = Place(point: a, name: "Here"); app.saveNow()
        app.save(SavedPlace(name: "Home", point: a))
        app.planner.setStops([Stop(point: a, name: "A"), Stop(point: b, name: "B")]); app.planner.save()
        let again = AppModel(store: Store(folder: folder))
        XCTAssertEqual(again.settings.theme, .emerald); XCTAssertEqual(again.settings.selection?.name, "Here")
        XCTAssertEqual(again.places.first?.name, "Home"); XCTAssertEqual(again.routes.first?.stops.map(\.name), ["A", "B"])
        // One bad value must not reset the others, and a damaged list is set aside.
        try Data(#"{"theme":"glacier","unit":"parsecs","futureOption":1}"#.utf8).write(to: folder.appending(path: "settings.json"))
        try Data("garbage".utf8).write(to: folder.appending(path: "places.json"))
        let mended = AppModel(store: Store(folder: folder))
        XCTAssertEqual(mended.settings.theme, .glacier); XCTAssertEqual(mended.settings.unit, .kmh); XCTAssertTrue(mended.places.isEmpty)
        XCTAssertTrue(FileManager.default.fileExists(atPath: folder.appending(path: "places-damaged.json").path))
        mended.clearAll(); XCTAssertTrue(mended.routes.isEmpty); XCTAssertNil(mended.settings.selection)
    }
}
