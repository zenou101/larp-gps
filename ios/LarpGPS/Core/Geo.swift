import Foundation

struct GeoPoint: Codable, Hashable, Sendable {
    var lat: Double
    var lon: Double

    var isValid: Bool { lat.isFinite && lon.isFinite && (-90...90).contains(lat) && (-180...180).contains(lon) }
    var pretty: String { String(format: "%.6f, %.6f", locale: Geo.posix, lat, lon) }
}

/// Spherical-earth maths. Distances are metres, bearings are degrees clockwise from north.
enum Geo {
    static let posix = Locale(identifier: "en_US_POSIX")
    private static let earthRadius = 6_371_008.8

    static func rad(_ degrees: Double) -> Double { degrees * .pi / 180 }
    static func deg(_ radians: Double) -> Double { radians * 180 / .pi }

    static func distance(_ a: GeoPoint, _ b: GeoPoint) -> Double {
        let p1 = rad(a.lat), p2 = rad(b.lat)
        let dp = p2 - p1, dl = rad(b.lon - a.lon)
        let h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * earthRadius * asin(sqrt(min(max(h, 0), 1)))
    }

    static func bearing(_ a: GeoPoint, _ b: GeoPoint) -> Double {
        let p1 = rad(a.lat), p2 = rad(b.lat), dl = rad(b.lon - a.lon)
        let y = sin(dl) * cos(p2)
        let x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return normalizeBearing(deg(atan2(y, x)))
    }

    static func destination(_ from: GeoPoint, bearing: Double, metres: Double) -> GeoPoint {
        let d = metres / earthRadius, t = rad(bearing), p1 = rad(from.lat), l1 = rad(from.lon)
        let sine = sin(p1) * cos(d) + cos(p1) * sin(d) * cos(t)
        let p2 = asin(min(max(sine, -1), 1))
        let l2 = l1 + atan2(sin(t) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return GeoPoint(lat: deg(p2), lon: normalizeLon(deg(l2)))
    }

    /// Intermediate points along the great circle, so long flights follow the earth's curve.
    static func greatCircle(_ points: [GeoPoint], step: Double = 50_000) -> [GeoPoint] {
        guard points.count > 1 else { return points }
        var out = [points[0]]
        for (a, b) in zip(points, points.dropFirst()) {
            let length = distance(a, b), heading = bearing(a, b)
            var d = step
            while d < length { out.append(destination(a, bearing: heading, metres: d)); d += step }
            out.append(b)
        }
        return out
    }

    static func length(_ points: [GeoPoint]) -> Double {
        zip(points, points.dropFirst()).reduce(0) { $0 + distance($1.0, $1.1) }
    }

    static func normalizeBearing(_ d: Double) -> Double { (d.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360) }
    static func normalizeLon(_ lon: Double) -> Double {
        let x = (lon + 540).truncatingRemainder(dividingBy: 360)
        return (x < 0 ? x + 360 : x) - 180
    }
}

/// A polyline that can be sampled by distance travelled.
struct RoutePath: Sendable, Equatable {
    let points: [GeoPoint]
    private let cumulative: [Double]

    /// Nil when there are fewer than two points.
    init?(_ points: [GeoPoint]) {
        guard points.count > 1 else { return nil }
        self.points = points
        var sum = 0.0
        var all = [0.0]
        all.reserveCapacity(points.count)
        for i in 1..<points.count { sum += Geo.distance(points[i - 1], points[i]); all.append(sum) }
        cumulative = all
    }

    var length: Double { cumulative[cumulative.count - 1] }

    /// Position and heading after `metres` along the path, clamped to both ends.
    func sample(_ metres: Double) -> (point: GeoPoint, heading: Double) {
        let d = min(max(metres, 0), length)
        let i = segment(d)
        let a = points[i], b = points[i + 1]
        let initial = Geo.bearing(a, b)
        let point = d >= length ? points[points.count - 1] : Geo.destination(a, bearing: initial, metres: d - cumulative[i])
        // On long great-circle legs the heading changes along the way.
        return (point, Geo.distance(point, b) > 1 ? Geo.bearing(point, b) : initial)
    }

    /// The part of the path before `metres`, used to draw a route growing from its start.
    func upTo(_ metres: Double) -> [GeoPoint] {
        let d = min(max(metres, 0), length)
        return Array(points[0...segment(d)]) + [sample(d).point]
    }

    /// Index of the segment holding distance `d`, skipping zero-length ones.
    private func segment(_ d: Double) -> Int {
        var low = 0, high = points.count - 1
        while low < high {
            let mid = (low + high + 1) / 2
            if cumulative[mid] <= d { low = mid } else { high = mid - 1 }
        }
        return min(low, points.count - 2)
    }
}

enum CoordinateParser {
    private static let pattern = #"^\s*\(?\s*([+-]?\d{1,3}(?:\.\d+)?)\s*°?\s*([NSns])?\s*[,;\s]\s*([+-]?\d{1,3}(?:\.\d+)?)\s*°?\s*([EWew])?\s*\)?\s*$"#

    /// Accepts "lat, lon" in decimal degrees, optionally with N/S and E/W suffixes, or a geo: link.
    static func parse(_ text: String) -> GeoPoint? {
        var cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.lowercased().hasPrefix("geo:") {
            cleaned = String(cleaned.dropFirst(4).prefix { $0 != "?" && $0 != ";" })
        }
        guard let regex = try? NSRegularExpression(pattern: pattern),
              let match = regex.firstMatch(in: cleaned, range: NSRange(cleaned.startIndex..., in: cleaned)) else { return nil }
        func group(_ i: Int) -> String? { Range(match.range(at: i), in: cleaned).map { String(cleaned[$0]) } }
        guard var lat = group(1).flatMap(Double.init), var lon = group(3).flatMap(Double.init) else { return nil }
        if group(2)?.uppercased() == "S" { lat = -abs(lat) }
        if group(4)?.uppercased() == "W" { lon = -abs(lon) }
        let point = GeoPoint(lat: lat, lon: lon)
        return point.isValid ? point : nil
    }
}

enum SpeedUnit: String, Codable, CaseIterable, Sendable {
    case kmh, mph, mps
    var label: String { switch self { case .kmh: "km/h"; case .mph: "mph"; case .mps: "m/s" } }
    private var factor: Double { switch self { case .kmh: 3.6; case .mph: 2.2369362920544; case .mps: 1 } }
    func fromMps(_ v: Double) -> Double { v * factor }
    func toMps(_ v: Double) -> Double { v / factor }
    func format(_ mps: Double) -> String { String(format: "%.1f %@", locale: Geo.posix, fromMps(mps), label) }
}

/// Movement modes. `kmh` is the default speed, `profile` the road network used, if any.
enum TravelMode: String, Codable, CaseIterable, Sendable {
    case drive, cycle, walk, run, highway, straight, flight, custom, area

    var label: String {
        switch self {
        case .drive: "Driving"; case .cycle: "Cycling"; case .walk: "Walking"; case .run: "Running"
        case .highway: "Highway"; case .straight: "Straight line"; case .flight: "Flight"; case .area: "Area"; case .custom: "Custom"
        }
    }
    var kmh: Double? {
        switch self {
        case .drive: 60; case .cycle: 20; case .walk: 5; case .run: 10; case .highway: 100
        case .flight: 800; case .area: 5; case .straight, .custom: nil
        }
    }
    var profile: String? {
        switch self {
        case .drive, .highway: "routed-car"; case .cycle: "routed-bike"; case .walk, .run: "routed-foot"
        case .straight, .flight, .area, .custom: nil
        }
    }
}

enum RouteEnd: String, Codable, CaseIterable, Sendable {
    case stop, loop, pingPong
    var label: String { switch self { case .stop: "Stop at end"; case .loop: "Restart from start"; case .pingPong: "Go back and forth" } }
}

enum Speed {
    static let range = 0.1...340.0
    static func clamp(_ v: Double) -> Double { v.isFinite ? min(max(v, range.lowerBound), range.upperBound) : range.lowerBound }

    /// Logarithmic travel gives walking speeds as much precision as motorway speeds.
    static func toSlider(_ mps: Double) -> Double {
        (log(clamp(mps)) - log(range.lowerBound)) / (log(range.upperBound) - log(range.lowerBound))
    }
    static func fromSlider(_ position: Double) -> Double {
        exp(log(range.lowerBound) + position * (log(range.upperBound) - log(range.lowerBound)))
    }
}

enum Format {
    static func distance(_ metres: Double, _ unit: SpeedUnit) -> String {
        if unit == .mph {
            return metres < 160.9 ? "\(Int(metres * 3.28084)) ft" : String(format: "%.2f mi", locale: Geo.posix, metres / 1609.344)
        }
        return metres < 1000 ? "\(Int(metres)) m" : String(format: "%.2f km", locale: Geo.posix, metres / 1000)
    }

    static func duration(_ seconds: Double) -> String {
        guard seconds.isFinite, seconds < 3.2e9 else { return "–" }
        let total = Int(max(0, seconds)), h = total / 3600, m = total % 3600 / 60, s = total % 60
        return h > 0 ? "\(h)h \(m)m" : m > 0 ? "\(m)m \(s)s" : "\(s)s"
    }
}
