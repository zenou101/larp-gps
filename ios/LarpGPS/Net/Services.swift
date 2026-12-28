import CoreLocation
import Foundation
import MapKit

struct ServiceError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

/// Road geometry from the free FOSSGIS OSRM service, the same one the Android app uses.
actor RoadRouter {
    static let shared = RoadRouter()
    private var last = Date.distantPast
    private let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.httpAdditionalHeaders = ["User-Agent": "LarpGPS/1.3.0 (iOS)"]
        return URLSession(configuration: config)
    }()

    private struct Reply: Decodable {
        struct Route: Decodable { let geometry: Geometry }
        struct Geometry: Decodable { let coordinates: [[Double]] }
        let code: String
        let routes: [Route]?
    }

    func route(_ points: [GeoPoint], profile: String) async throws -> [GeoPoint] {
        // The service asks for at most one request a second.
        let wait = 1 - Date().timeIntervalSince(last)
        if wait > 0 { try await Task.sleep(for: .seconds(wait)) }
        last = Date()
        guard let url = Self.url(points, profile: profile) else { throw ServiceError("This route could not be requested.") }
        let data: Data, response: URLResponse
        do { (data, response) = try await session.data(from: url) }
        catch let error as URLError where error.code == .cancelled { throw CancellationError() }
        catch { throw ServiceError("No connection to the routing service. Check your internet and try again.") }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if status == 429 { throw ServiceError("The routing service is busy. Try again in a minute.") }
        return try Self.read(data, status: status)
    }

    static func url(_ points: [GeoPoint], profile: String) -> URL? {
        let list = points.map { String(format: "%.6f,%.6f", locale: Geo.posix, $0.lon, $0.lat) }.joined(separator: ";")
        return URL(string: "https://routing.openstreetmap.de/\(profile)/route/v1/driving/\(list)?overview=full&geometries=geojson")
    }

    static func read(_ data: Data, status: Int) throws -> [GeoPoint] {
        guard let reply = try? JSONDecoder().decode(Reply.self, from: data) else {
            throw ServiceError("The routing service is not available right now.")
        }
        let points = reply.routes?.first?.geometry.coordinates.compactMap { pair -> GeoPoint? in
            guard pair.count >= 2 else { return nil }
            let p = GeoPoint(lat: pair[1], lon: pair[0])
            return p.isValid ? p : nil
        } ?? []
        guard status == 200, reply.code == "Ok", points.count > 1 else { throw ServiceError("No road route was found between these points.") }
        return points
    }
}

/// Place search and naming through Apple Maps.
enum Places {
    static func search(_ text: String, near: GeoPoint?) async throws -> [Place] {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = text
        if let near { request.region = MKCoordinateRegion(center: near.coordinate, latitudinalMeters: 50_000, longitudinalMeters: 50_000) }
        do {
            return try await MKLocalSearch(request: request).start().mapItems.prefix(20).map { item in
                Place(point: GeoPoint(item.placemark.coordinate), name: item.name ?? item.placemark.name ?? "Place", region: region(item.placemark))
            }
        } catch let error as MKError where error.code == .placemarkNotFound {
            return []
        } catch {
            if Task.isCancelled { throw CancellationError() }
            throw ServiceError("Search is not available. Check your connection. Coordinates work offline.")
        }
    }

    /// A readable name for a tapped point, or nil when offline or unknown.
    static func name(_ point: GeoPoint) async -> Place? {
        let found = try? await CLGeocoder().reverseGeocodeLocation(CLLocation(latitude: point.lat, longitude: point.lon)).first
        guard let found, let name = found.name else { return nil }
        return Place(point: point, name: name, region: region(found))
    }

    private static func region(_ mark: CLPlacemark) -> String {
        var seen = Set<String>()
        return [mark.locality, mark.administrativeArea, mark.country].compactMap { $0 }.filter { seen.insert($0).inserted }.joined(separator: ", ")
    }
}

extension GeoPoint {
    init(_ c: CLLocationCoordinate2D) { self.init(lat: c.latitude, lon: Geo.normalizeLon(c.longitude)) }
    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
}

/// Asks for the phone's position once, only when the user wants it. Nothing is stored.
@MainActor
final class DeviceLocation: NSObject, CLLocationManagerDelegate {
    enum Outcome: Equatable { case found(GeoPoint, simulated: Bool), denied, unavailable }

    private let manager = CLLocationManager()
    private var waiting: CheckedContinuation<Outcome, Never>?

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
    }

    func current() async -> Outcome {
        guard waiting == nil else { return .unavailable }
        return await withCheckedContinuation { continuation in
            waiting = continuation
            switch manager.authorizationStatus {
            case .notDetermined: manager.requestWhenInUseAuthorization()
            case .authorizedAlways, .authorizedWhenInUse: manager.requestLocation()
            default: finish(.denied)
            }
        }
    }

    private func finish(_ outcome: Outcome) {
        waiting?.resume(returning: outcome)
        waiting = nil
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        Task { @MainActor in
            guard waiting != nil else { return }
            switch self.manager.authorizationStatus {
            case .notDetermined: break
            case .authorizedAlways, .authorizedWhenInUse: self.manager.requestLocation()
            default: finish(.denied)
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last else { return }
        let point = GeoPoint(last.coordinate)
        // iOS itself says whether Xcode or another developer tool is supplying the position.
        let simulated = last.sourceInformation?.isSimulatedBySoftware ?? false
        Task { @MainActor in finish(.found(point, simulated: simulated)) }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in finish(.unavailable) }
    }
}
