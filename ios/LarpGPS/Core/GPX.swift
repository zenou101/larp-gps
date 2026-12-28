import Foundation

struct GPXTrack: Equatable, Sendable {
    var name: String
    var points: [GeoPoint]
}

enum GPXError: LocalizedError, Equatable {
    case tooLarge, doctype, unreadable, notGPX, badCoordinate, tooManyPoints, empty

    var errorDescription: String? {
        switch self {
        case .tooLarge: "The file is too large."
        case .doctype: "GPX files with a DOCTYPE are not supported."
        case .unreadable: "This is not a readable GPX file."
        case .notGPX: "This is not a GPX file."
        case .badCoordinate: "The GPX file contains an invalid coordinate."
        case .tooManyPoints: "The GPX file has more than \(GPX.maxPoints) points."
        case .empty: "The GPX file contains no points."
        }
    }
}

enum GPX {
    static let maxBytes = 8 * 1024 * 1024
    static let maxPoints = 50_000

    /// Reads track points, else route points, else waypoints.
    static func parse(_ data: Data) throws -> GPXTrack {
        guard data.count <= maxBytes else { throw GPXError.tooLarge }
        // GPX never needs a DTD; refusing one blocks entity-expansion attacks.
        if String(decoding: data, as: UTF8.self).range(of: "<!DOCTYPE", options: .caseInsensitive) != nil { throw GPXError.doctype }
        let reader = Reader()
        let parser = XMLParser(data: data)
        parser.shouldResolveExternalEntities = false
        parser.delegate = reader
        let finished = parser.parse()
        if let error = reader.error { throw error }
        guard finished else { throw GPXError.unreadable }
        guard let points = ["trkpt", "rtept", "wpt"].compactMap({ reader.points[$0] }).first else { throw GPXError.empty }
        let name = reader.name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80)
        return GPXTrack(name: name.isEmpty ? "Imported route" : String(name), points: points)
    }

    static func write(name: String, waypoints: [GeoPoint], path: [GeoPoint]) -> String {
        var out = header(name)
        for p in waypoints { out += "  <wpt lat=\"\(p.lat)\" lon=\"\(p.lon)\"/>\n" }
        out += "  <trk><name>\(escape(name))</name><trkseg>\n"
        for p in path { out += "    <trkpt lat=\"\(p.lat)\" lon=\"\(p.lon)\"/>\n" }
        return out + "  </trkseg></trk>\n</gpx>\n"
    }

    /// Xcode plays only `wpt` entries and takes the speed from their times, so the journey is written as timed waypoints.
    static func writeForXcode(name: String, path: RoutePath, speed: Double, start: Date = Date(timeIntervalSince1970: 0)) -> String {
        let speed = Speed.clamp(speed)
        // One point a second, or fewer on long routes to keep the file small.
        let seconds = path.length / speed
        let count = min(max(Int((seconds - 1e-6).rounded(.up)), 1), 5000)
        let format = ISO8601DateFormatter()
        var out = header(name)
        for i in 0...count {
            let k = Double(i) / Double(count)
            let p = path.sample(path.length * k).point
            out += "  <wpt lat=\"\(p.lat)\" lon=\"\(p.lon)\"><time>\(format.string(from: start.addingTimeInterval(seconds * k + 0.001)))</time></wpt>\n"
        }
        return out + "</gpx>\n"
    }

    private static func header(_ name: String) -> String {
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Larp GPS\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n  <metadata><name>\(escape(name))</name></metadata>\n"
    }

    private static func escape(_ s: String) -> String {
        s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;").replacingOccurrences(of: "\"", with: "&quot;")
    }

    private final class Reader: NSObject, XMLParserDelegate {
        var points: [String: [GeoPoint]] = [:]
        var name = ""
        var error: GPXError?
        private var sawRoot = false
        private var readingName = false
        private var nameDone = false

        func parser(_ parser: XMLParser, didStartElement element: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String]) {
            let tag = element.split(separator: ":").last.map(String.init) ?? element
            if !sawRoot {
                sawRoot = true
                if tag != "gpx" { return fail(.notGPX, parser) }
            }
            if tag == "name", !nameDone { readingName = true }
            guard ["trkpt", "rtept", "wpt"].contains(tag) else { return }
            guard let lat = attributes["lat"].flatMap(Double.init), let lon = attributes["lon"].flatMap(Double.init),
                  case let point = GeoPoint(lat: lat, lon: lon), point.isValid else { return fail(.badCoordinate, parser) }
            points[tag, default: []].append(point)
            if points[tag, default: []].count > GPX.maxPoints { fail(.tooManyPoints, parser) }
        }

        func parser(_ parser: XMLParser, foundCharacters string: String) { if readingName, name.count < 200 { name += string } }

        func parser(_ parser: XMLParser, didEndElement element: String, namespaceURI: String?, qualifiedName: String?) {
            if readingName { readingName = false; nameDone = true }
        }

        private func fail(_ e: GPXError, _ parser: XMLParser) { if error == nil { error = e }; parser.abortParsing() }
    }
}
