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

    func testTutorialFollowsWhatTheUserDoes() {
        let app = make()
        app.startTour()
        XCTAssertEqual(app.tab, .map)
        app.followTour()
        XCTAssertEqual(app.tour, 1)
        app.settings.selection = Place(point: a, name: "Here")
        app.followTour()
        XCTAssertEqual(app.tour, 2)
        app.simulator.start(at: a, name: "Here")
        app.followTour()
        XCTAssertEqual(app.tour, 3)
        app.simulator.stop()
        app.followTour()
        XCTAssertEqual(app.tour, 4)
        // Shown again later: the place already chosen does not count as done, but starting right away does.
        app.startTour()
        app.followTour()
        XCTAssertEqual(app.tour, 1)
        app.simulator.start(at: a, name: "Here")
        app.followTour()
        XCTAssertEqual(app.tour, 3)
        app.simulator.stop()
    }

    func testTheLicenceIsPartOfTheApp() {
        XCTAssertTrue(Project.licence.contains("Permission is hereby granted, free of charge"))
        XCTAssertTrue(Project.licence.contains("Copyright (c) 2026"))
        for address in [Project.source, Project.bug, Project.idea, Project.contribute] { XCTAssertEqual(URL(string: address)?.host, "github.com") }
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

    func testVersionsCompareAsNumbers() {
        XCTAssertTrue(Version("1.3.0")! < Version("v1.10.0")!)
        XCTAssertTrue(Version("1.3.0-beta.2")! < Version("1.3.0-beta.10")!); XCTAssertTrue(Version("1.3.0-beta")! < Version("1.3.0")!)
        XCTAssertFalse(Version("1.3")! < Version("1.3.0")!)
        for bad in ["", "latest", "1", "1.2.3.4", "1.x", "v"] { XCTAssertNil(Version(bad), bad) }
    }

    private func reply(_ status: Int, _ body: String, _ headers: [String: String] = [:]) -> (URLRequest) async throws -> (Data, HTTPURLResponse) {
        { request in (Data(body.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: headers)!) }
    }

    func testUpdateCheck() async {
        let updater = Updater()
        var time = Date(timeIntervalSince1970: 1_800_000_000)
        updater.now = { time }
        func release(_ asset: String) -> String { #"{"tag_name":"v9.0.0","html_url":"https://evil.example/x","body":"New","published_at":"2026-12-01T10:00:00Z","assets":[{"name":"\#(asset)"}]}"# }
        updater.fetch = reply(200, release("LarpGPS-v9.0.0.apk"))
        var info = await updater.check(UpdateInfo(), manual: false)
        XCTAssertFalse(info.available("1.3.0"), "an Android-only release is no iPhone update"); XCTAssertNil(info.problem); XCTAssertNotNil(info.published)
        updater.fetch = reply(200, release("LarpGPS.ipa"))
        let early = await updater.check(info, manual: false)
        XCTAssertEqual(early, info, "at most once a day")
        info = await updater.check(info, manual: true)
        XCTAssertTrue(info.available("1.3.0")); XCTAssertFalse(info.available("9.0.0"))
        XCTAssertEqual(Updater.page(info).absoluteString, "https://github.com/zenou101/larp-gps/releases/tag/v9.0.0", "a foreign link is not followed")
        updater.fetch = reply(429, "", ["Retry-After": "600"])
        info = await updater.check(info, manual: true)
        XCTAssertEqual(info.problem, .limited); XCTAssertTrue(info.available("1.3.0"), "the update already found stays")
        updater.fetch = { _ in XCTFail("must wait"); throw URLError(.badURL) }
        info = await updater.check(info, manual: true)
        XCTAssertEqual(info.problem, .limited)
        time.addTimeInterval(700)
        updater.fetch = { _ in throw URLError(.notConnectedToInternet) }
        info = await updater.check(info, manual: true)
        XCTAssertEqual(info.problem, .offline)
        updater.fetch = reply(200, "nonsense")
        info = await updater.check(info, manual: true)
        XCTAssertEqual(info.problem, .failed)
    }

    func testUpdateNoticeShowsOncePerRelease() {
        let app = make()
        app.settings.updates.tag = "v99.0.0"; app.settings.updates.iphone = true
        XCTAssertTrue(app.updateOffered)
        app.simulator.start(at: a, name: "x"); XCTAssertFalse(app.updateOffered); app.simulator.stop()
        app.settings.updates.dismissed = "v99.0.0"; XCTAssertFalse(app.updateOffered)
    }

    func testBackupMatchesAndroidAndRefusesOtherFiles() throws {
        let app = make()
        app.importPlaces(Data(#"{"app":"LarpGPS","version":1,"favorites":[{"name":"Home","lat":1.5,"lon":2.5,"folder":"Trips","icon":"home","notes":"n","createdAt":1700000000000},{"name":" ","lat":3,"lon":4}]}"#.utf8))
        XCTAssertEqual(app.places.map(\.name).sorted(), ["Home", "Saved location"]); XCTAssertEqual(app.folders, ["Trips"])
        let text = Backup.write(app.places)
        app.importPlaces(Data(text.utf8)); XCTAssertEqual(app.places.count, 2, "no duplicates")
        let home = try XCTUnwrap(try Backup.read(Data(text.utf8)).first { $0.name == "Home" })
        XCTAssertEqual(home.icon, "home"); XCTAssertEqual(home.note, "n"); XCTAssertEqual(home.createdAt.timeIntervalSince1970, 1_700_000_000, accuracy: 1)
        for bad in ["x", #"{"app":"Other","version":1,"favorites":[]}"#, #"{"app":"LarpGPS","version":1,"favorites":[{"name":"x","lat":95,"lon":0}]}"#] {
            XCTAssertThrowsError(try Backup.read(Data(bad.utf8)))
        }
        app.deleteFolder("Trips"); XCTAssertEqual(app.places.count, 2); XCTAssertTrue(app.places.allSatisfy { $0.folder.isEmpty })
    }

    func testSchedules() async throws {
        let app = make()
        var armed: [Schedule] = []
        app.armAlert = { s, _ in armed.append(s) }
        app.askAlerts = { true }
        app.planner.setStops([Stop(point: a, name: "A"), Stop(point: b, name: "B")])
        await app.schedule(at: Date().addingTimeInterval(-3600), daily: false); XCTAssertTrue(app.schedules.isEmpty)
        await app.schedule(at: Date().addingTimeInterval(-3600), daily: true)
        await app.schedule(at: Date().addingTimeInterval(3600), daily: false)
        XCTAssertEqual(app.schedules.count, 2); XCTAssertEqual(app.routes.count, 1, "the same route is stored once"); XCTAssertTrue(armed.allSatisfy { $0.at > Date() })
        let once = try XCTUnwrap(app.schedules.first { !$0.daily })
        app.fire(once.id.uuidString)
        XCTAssertTrue(app.simulator.running); XCTAssertEqual(app.schedules.first { $0.id == once.id }?.enabled, false)
        let daily = try XCTUnwrap(app.schedules.first { $0.daily })
        app.fire(daily.id.uuidString)
        XCTAssertTrue(app.schedules.first { $0.daily }?.lastResult.hasPrefix("Skipped") ?? false)
        app.simulator.stop()
        app.reviewSchedules(now: Date().addingTimeInterval(3 * 86_400))
        XCTAssertTrue(app.schedules.first { $0.daily }?.lastResult.hasPrefix("Not started") ?? false)
        app.delete(app.routes[0]); XCTAssertTrue(app.schedules.isEmpty); XCTAssertEqual(armed.last?.enabled, false)
        app.askAlerts = { false }
        await app.schedule(at: Date().addingTimeInterval(3600), daily: false); XCTAssertTrue(app.schedules.isEmpty)
    }

    func testUndoPinCustomRoadsAndErrors() async throws {
        let app = make(), p = app.planner
        app.select(a, name: "First"); app.select(b, name: "Second"); app.undoSelection()
        XCTAssertEqual(app.settings.selection?.name, "First")
        p.setStops([Stop(point: a, name: "A"), Stop(point: b, name: "B")]); p.choose(.custom)
        XCTAssertFalse(p.needsRoads); XCTAssertTrue(p.canStart)
        p.setRoads(true); XCTAssertTrue(p.needsRoads); try await wait("road") { p.roadReady }
        p.save(); p.clear(); p.load(app.routes[0]); XCTAssertTrue(p.customRoads); XCTAssertTrue(p.canStart)
        app.log("Test", "failed at 48.85837 on https://example.com/a")
        XCTAssertTrue(app.errors[0].hasSuffix("Test: failed at [number] on [address]"))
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
