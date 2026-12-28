import XCTest
@testable import LarpGPS

@MainActor
final class BridgeTests: XCTestCase {
    private let a = GeoPoint(lat: 0, lon: 0), b = GeoPoint(lat: 0, lon: 0.01)
    private let print43 = String(repeating: "A", count: 43)

    private func code(_ host: String = "192.168.1.20", v: String = "1", f: String? = nil) -> PairingCode? {
        PairingCode("larpgps://bridge?v=\(v)&h=\(host)&p=50000&f=\(f ?? print43)&s=0123456789abcdef0123")
    }

    func testPairingCodesAreCheckedAndStayLocal() {
        XCTAssertEqual(code("192.168.1.20,10.0.0.4,MY-PC.local")?.hosts, ["192.168.1.20", "10.0.0.4", "MY-PC.local"])
        XCTAssertEqual(code("192.168.1.20,8.8.8.8,example.com")?.hosts, ["192.168.1.20"])
        for bad in ["8.8.8.8", "example.com", "1.2.3", "192.168.1.300", "evil.com/.local", ""] { XCTAssertNil(code(bad), bad) }
        XCTAssertNil(code(v: "2"))
        XCTAssertNil(code(f: "short"))
        XCTAssertNil(PairingCode("https://bridge?v=1&h=10.0.0.1&p=1&f=\(print43)&s=0123456789abcdef"))
    }

    func testEveryActionBecomesAnOrder() throws {
        let sim = Simulator()
        var orders: [Simulator.Order] = []
        sim.onOrder = { orders.append($0) }
        sim.start(at: a, name: "A", timerMinutes: 0)
        XCTAssertEqual(orders, [.place(a, "A"), .timer(nil)]); orders = []
        sim.startRoute(try XCTUnwrap(RoutePath([a, b])), end: .loop, name: "R", speed: 10)
        XCTAssertFalse(orders.contains(.stop), "the real location must not flash up in between")
        XCTAssertTrue(orders.contains(.route([a, b], .loop, "R", speed: 10, travelled: 0, reversed: false))); orders = []
        sim.speed = 20; sim.pause(); sim.resume(); sim.tick(1)
        XCTAssertEqual(orders, [.speed(20), .pause, .resume]); orders = []
        XCTAssertTrue(sim.hold())
        XCTAssertEqual(orders, [.place(try XCTUnwrap(sim.fix).point, "Stopped place")]); orders = []
        sim.stick = Stick(x: 1, y: 0); sim.tick(0.1); sim.stick = Stick(); sim.tick(0.1)
        XCTAssertEqual(orders.count, 2)
        guard case let .stick(bearing, throttle) = orders[0] else { return XCTFail() }
        XCTAssertEqual(bearing, 90, accuracy: 0.01); XCTAssertEqual(throttle, 1, accuracy: 0.01)
        guard case .stick(_, 0) = orders[1] else { return XCTFail() }
        orders = []; sim.stop()
        XCTAssertEqual(orders, [.stop]); orders = []
        sim.start(at: a, name: "A"); orders = []; sim.stop(quietly: true)
        XCTAssertEqual(orders, [])
    }

    func testTheMarkerFollowsThePC() throws {
        let sim = Simulator()
        sim.startRoute(try XCTUnwrap(RoutePath([a, b])), end: .stop, name: "R", speed: 10)
        // A small difference is delay, a large one means that this app was asleep.
        sim.follow(Geo.destination(a, bearing: 90, metres: 8), bearing: 90, moving: 10, paused: false, mode: "route", travelled: 8, reversed: false)
        XCTAssertEqual(sim.travelled, 0)
        sim.follow(Geo.destination(a, bearing: 90, metres: 500), bearing: 90, moving: 10, paused: false, mode: "route", travelled: 500, reversed: false)
        XCTAssertEqual(sim.travelled, 500)
        sim.tick(1)
        XCTAssertEqual(sim.travelled, 510, accuracy: 0.1)
        sim.follow(b, bearing: 90, moving: 0, paused: false, mode: "place", travelled: nil, reversed: false)
        XCTAssertEqual(sim.fix?.point, b); XCTAssertFalse(sim.travelling); XCTAssertTrue(sim.running)
        sim.stop()
    }

    func testLongRoutesAreThinnedButKeepTheirEnds() throws {
        let line = (0...45_000).map { GeoPoint(lat: 0, lon: Double($0) / 1000) }
        let (_, values) = BridgeLink.message(.route(line, .stop, "R", speed: 1, travelled: 0, reversed: false))
        let sent = try XCTUnwrap(values["line"] as? [[Double]])
        XCTAssertLessThanOrEqual(sent.count, BridgeLink.most + 1)
        XCTAssertEqual(sent.first, [0, 0]); XCTAssertEqual(sent.last, [0, 45])
    }

    /// The real Swift code against the real Windows companion code, with a pretend iPhone behind it.
    /// The build machine starts it and passes the pairing link; elsewhere this test is skipped.
    func testControlsARealBridge() async throws {
        guard let text = ProcessInfo.processInfo.environment["BRIDGE_LINK"], !text.isEmpty else { throw XCTSkip("No Bridge was started for this test") }
        let real = try XCTUnwrap(PairingCode(text))
        let sim = Simulator(), link = BridgeLink(simulator: sim, vault: PairingVault(account: "unit-tests"))
        defer { link.leave(); sim.stop() }
        link.appear()

        let wrong = try XCTUnwrap(PairingCode(text.replacingOccurrences(of: real.fingerprint, with: print43)))
        await link.pair(wrong)
        XCTAssertNil(link.pc); XCTAssertEqual(link.problem, BridgeError.stranger.errorDescription)

        await link.pair(real)
        XCTAssertNotNil(link.pc, link.problem ?? "")
        try await until("online") { link.state == .online && link.status != nil }
        sim.start(at: a, name: "Too early")
        XCTAssertFalse(link.driving)
        link.connectPhone()
        // What was started before is sent as soon as the iPhone is connected.
        try await until("taken over") { link.driving && link.status?.name == "Too early" }

        sim.startRoute(try XCTUnwrap(RoutePath([a, b])), end: .pingPong, name: "Route", speed: 50)
        try await until("moving") { link.status?.mode == "route" && (link.status?.progress?.done ?? 0) > 60 }
        sim.pause(); try await until("paused") { link.status?.sim == "paused" }
        sim.resume(); try await until("resumed") { link.status?.sim == "active" }

        // Leaving the app does not stop the journey, and coming back picks it up.
        let before = try XCTUnwrap(link.status?.progress?.done)
        link.leave(); XCTAssertFalse(link.driving)
        try await Task.sleep(for: .seconds(3))
        link.appear()
        try await until("back") { link.driving && (link.status?.progress?.done ?? 0) > before + 100 }
        XCTAssertTrue(sim.running)

        XCTAssertTrue(sim.hold()); try await until("held") { link.status?.mode == "place" }
        sim.stick = Stick(x: 0, y: 1); try await until("joystick") { link.status?.mode == "joystick" && (link.status?.lat ?? 0) > 0.00001 }
        sim.stick = Stick()
        sim.stop(); try await until("stopped") { link.status?.sim == "idle" }
        link.forget()
        XCTAssertNil(link.pc)
    }

    private func until(_ what: String, seconds: Double = 15, _ check: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !check() {
            if Date() > end { XCTFail("never happened: \(what)"); throw CancellationError() }
            try await Task.sleep(for: .milliseconds(50))
        }
    }
}
