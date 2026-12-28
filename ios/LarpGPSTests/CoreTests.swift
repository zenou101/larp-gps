import XCTest
@testable import LarpGPS

final class CoreTests: XCTestCase {
    private let a = GeoPoint(lat: 0, lon: 0), b = GeoPoint(lat: 0, lon: 1)

    func testDistanceBearingAndDestinationAgree() {
        XCTAssertEqual(Geo.distance(a, b), 111_195, accuracy: 5)
        XCTAssertEqual(Geo.bearing(a, b), 90, accuracy: 1e-9)
        let paris = GeoPoint(lat: 48.8584, lon: 2.2945)
        let there = Geo.destination(paris, bearing: 37, metres: 5000)
        XCTAssertEqual(Geo.distance(paris, there), 5000, accuracy: 0.01)
        XCTAssertEqual(Geo.bearing(paris, there), 37, accuracy: 0.001)
        XCTAssertEqual(Geo.destination(GeoPoint(lat: 0, lon: 179.9), bearing: 90, metres: 50_000).lon, -179.65, accuracy: 0.01)
        for lon in [-190.0, -180, 0, 179, 190, 540] { XCTAssertTrue((-180...180).contains(Geo.normalizeLon(lon))) }
    }

    func testCoordinatesAreParsed() {
        XCTAssertEqual(CoordinateParser.parse("35.6762, 139.6503"), GeoPoint(lat: 35.6762, lon: 139.6503))
        XCTAssertEqual(CoordinateParser.parse("33.85 S, 151.21 E"), GeoPoint(lat: -33.85, lon: 151.21))
        XCTAssertEqual(CoordinateParser.parse("geo:1.5,2.5?z=3"), GeoPoint(lat: 1.5, lon: 2.5))
        for bad in ["", "91, 0", "0, 181", "Paris", "1"] { XCTAssertNil(CoordinateParser.parse(bad), bad) }
    }

    func testPathSamplesAndGrows() throws {
        XCTAssertNil(RoutePath([a]))
        let path = try XCTUnwrap(RoutePath([a, a, b, GeoPoint(lat: 1, lon: 1)]))
        XCTAssertEqual(path.sample(path.length / 4).point.lon, 0.5, accuracy: 0.01)
        XCTAssertEqual(path.sample(-5).point, a)
        XCTAssertEqual(path.sample(.greatestFiniteMagnitude).point, GeoPoint(lat: 1, lon: 1))
        XCTAssertEqual(path.upTo(path.length).last, path.points.last)
        XCTAssertEqual(path.upTo(path.length * 0.75).last?.lat ?? 0, 0.5, accuracy: 0.01)
    }

    func testRouteEndings() throws {
        let path = try XCTUnwrap(RoutePath([a, b]))
        func run(_ end: RouteEnd) -> MotionStep {
            MotionEngine.advance(Fix(point: a), .route(RouteMotion(path: path, end: end, travelled: path.length - 10)), speed: 30, dt: 1)
        }
        let stop = run(.stop)
        XCTAssertTrue(stop.arrived); XCTAssertEqual(stop.fix.point, b); XCTAssertEqual(stop.motion, .hold)
        XCTAssertEqual(Geo.distance(a, run(.loop).fix.point), 20, accuracy: 0.1)
        let back = run(.pingPong)
        XCTAssertEqual(Geo.distance(b, back.fix.point), 20, accuracy: 0.1)
        XCTAssertEqual(back.fix.bearing, 270, accuracy: 0.01)
    }

    func testAStallCannotCauseAJump() {
        let step = MotionEngine.advance(Fix(point: a), .toward(b), speed: 10, dt: 3600)
        XCTAssertEqual(Geo.distance(a, step.fix.point), 50, accuracy: 0.01)
    }

    func testAreaStaysInside() {
        var fix = Fix(point: a), motion = Motion.area(center: a, radius: 200)
        for _ in 0..<2000 {
            let step = MotionEngine.advance(fix, motion, speed: 20, dt: 1)
            fix = step.fix; motion = step.motion
            XCTAssertLessThanOrEqual(Geo.distance(a, fix.point), 200.5)
        }
    }

    func testStickDeadZone() {
        XCTAssertNil(Stick(x: 0.05, y: 0.05).resolve(deadZone: 0.12, sensitivity: 1))
        let east = Stick(x: 1, y: 0).resolve(deadZone: 0.12, sensitivity: 1)
        XCTAssertEqual(east?.bearing ?? 0, 90, accuracy: 1e-9)
        XCTAssertEqual(east?.throttle ?? 0, 1, accuracy: 1e-9)
    }

    func testGPXRoundTripAndRejection() throws {
        let points = [a, b, GeoPoint(lat: -33.5, lon: 151.25)]
        let track = try GPX.parse(Data(GPX.write(name: "A & <B>", waypoints: [a], path: points).utf8))
        XCTAssertEqual(track, GPXTrack(name: "A & <B>", points: points))
        for bad in ["nope", "<kml/>", "<gpx/>", "<gpx><trkpt lat=\"999\" lon=\"0\"/></gpx>", "<!DOCTYPE gpx [<!ENTITY a \"b\">]><gpx/>"] {
            XCTAssertThrowsError(try GPX.parse(Data(bad.utf8)), bad)
        }
    }

    func testXcodeExportHasTimedWaypoints() throws {
        let path = try XCTUnwrap(RoutePath([a, GeoPoint(lat: 0, lon: 0.001)]))
        let text = GPX.writeForXcode(name: "x", path: path, speed: path.length / 10)
        XCTAssertEqual(text.components(separatedBy: "<wpt ").count - 1, 11)
        XCTAssertTrue(text.contains("<time>1970-01-01T00:00:10Z</time>"))
        XCTAssertFalse(text.contains("<trk>"))
        XCTAssertEqual(try GPX.parse(Data(text.utf8)).points.count, 11)
    }

    func testRoutingReply() throws {
        let good = Data(#"{"code":"Ok","routes":[{"geometry":{"coordinates":[[2.29,48.85],[2.3,48.86]]}}]}"#.utf8)
        XCTAssertEqual(try RoadRouter.read(good, status: 200).first, GeoPoint(lat: 48.85, lon: 2.29))
        XCTAssertThrowsError(try RoadRouter.read(Data(#"{"code":"NoRoute"}"#.utf8), status: 400))
        XCTAssertThrowsError(try RoadRouter.read(Data("<html>".utf8), status: 502))
        XCTAssertEqual(RoadRouter.url([a, b], profile: "routed-car")?.absoluteString,
                       "https://routing.openstreetmap.de/routed-car/route/v1/driving/0.000000,0.000000;1.000000,0.000000?overview=full&geometries=geojson")
    }

    func testSpeedSliderAndFormats() {
        for v in [0.1, 1.4, 27.7, 340] { XCTAssertEqual(Speed.fromSlider(Speed.toSlider(v)), v, accuracy: 1e-6) }
        XCTAssertEqual(Format.distance(1112, .kmh), "1.11 km")
        XCTAssertEqual(Format.duration(3725), "1h 2m")
    }

    func testThemesAreReadable() {
        func light(_ c: UInt32) -> Double {
            func part(_ shift: UInt32) -> Double { let v = Double(c >> shift & 255) / 255; return v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
            return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
        }
        func contrast(_ a: UInt32, _ b: UInt32) -> Double { (max(light(a), light(b)) + 0.05) / (min(light(a), light(b)) + 0.05) }
        XCTAssertEqual(ThemeId.allCases.count, 8)
        for theme in ThemeId.allCases {
            let p = Palette.make(theme, custom: 0xF59E0B, amoled: true)
            XCTAssertGreaterThan(contrast(p.ink, p.surface), 7, theme.label)
            XCTAssertGreaterThan(contrast(p.muted, p.surface), 4.5, theme.label)
        }
    }
}
