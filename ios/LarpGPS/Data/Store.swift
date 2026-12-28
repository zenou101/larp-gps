import Foundation

enum MapLook: String, Codable, CaseIterable, Sendable {
    case themed, standard, satellite
    var label: String { rawValue.capitalized }
}

struct Place: Codable, Equatable, Sendable {
    var point: GeoPoint
    var name: String
    var region = ""
}

struct Settings: Codable, Equatable {
    var theme = ThemeId.amethyst
    var customAccent: UInt32 = 0xF59E0B
    var amoled = true
    var glow = 1.0
    var glass = 0.8
    var motion = 1.0
    var reducedMotion = false
    var haptics = true
    var compact = false
    var mapLook = MapLook.themed
    var unit = SpeedUnit.kmh
    var speed = 5 / 3.6
    var travelMode = TravelMode.drive
    var routeEnd = RouteEnd.stop
    var areaRadius = 500.0
    var joystick = false
    var joystickSize = 150.0
    var joystickOpacity = 0.9
    var joystickOnRight = false
    /// How far the joystick was dragged from its corner.
    var joystickX = 0.0
    var joystickY = 0.0
    var updateMs = 100.0
    var showZoom = false
    var extraSpacing = false
    /// Last map view as "lat,lon,metres".
    var camera = ""
    /// The user's own satellite tiles; empty for Apple's.
    var satelliteUrl = ""
    var satelliteCredit = ""
    var updates = UpdateInfo()
    var sensitivity = 1.0
    var deadZone = 0.12
    var confirmStart = false
    var moveByDefault = false
    var timerMinutes = 0
    var historyEnabled = true
    var onboarded = false
    var selection: Place?

    /// The custom tiles, once they are usable.
    var tiles: String { Self.validTiles(satelliteUrl) ? satelliteUrl : "" }
    static func validTiles(_ url: String) -> Bool { url.hasPrefix("https://") && ["{z}", "{x}", "{y}"].allSatisfy(url.contains) }

    var palette: Palette { .make(theme, custom: customAccent, amoled: amoled) }
}

struct SavedPlace: Codable, Identifiable, Equatable {
    var id = UUID()
    var name: String
    var point: GeoPoint
    var note = ""
    var folder = ""
    /// A key of `icons`, shared with the Android backup format.
    var icon = "pin"
    var createdAt = Date()

    static let icons: KeyValuePairs = ["pin": "mappin", "home": "house", "work": "briefcase", "star": "star", "heart": "heart", "flag": "flag"]
    var symbol: String { Self.icons.first { $0.key == icon }?.value ?? "mappin" }
}

struct SavedRoute: Codable, Identifiable, Equatable {
    var id = UUID()
    var name: String
    var stops: [Stop]
    /// Road geometry, empty for straight lines. Kept so the route also plays offline.
    var road: [GeoPoint] = []
    var speed: Double
    var mode: TravelMode
    var radius = 0.0
    var createdAt = Date()
}

struct HistoryEntry: Codable, Identifiable, Equatable {
    var id = UUID()
    var name: String
    var point: GeoPoint
    var kind: String
    var startedAt = Date()
    var seconds = 0.0
}

struct Stop: Codable, Equatable, Hashable, Sendable {
    var point: GeoPoint
    var name: String
}

/// Plain JSON files in the app's private folder. Nothing leaves the phone.
struct Store {
    let folder: URL

    static let standard = Store(folder: URL.applicationSupportDirectory.appending(path: "LarpGPS", directoryHint: .isDirectory))

    private func file(_ name: String) -> URL { folder.appending(path: name + ".json") }

    func load<T: Decodable>(_ type: T.Type, _ name: String) -> T? {
        let url = file(name)
        guard let data = try? Data(contentsOf: url) else { return nil }
        if let value = try? JSONDecoder().decode(T.self, from: data) { return value }
        // A damaged file is set aside instead of being overwritten by the next save.
        let kept = file(name + "-damaged")
        try? FileManager.default.removeItem(at: kept)
        try? FileManager.default.moveItem(at: url, to: kept)
        return nil
    }

    /// Saved settings laid over the defaults, so options added in later versions get their default value.
    func loadSettings() -> Settings {
        guard let data = try? Data(contentsOf: file("settings")),
              let saved = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let defaults = try? JSONEncoder().encode(Settings()),
              var merged = (try? JSONSerialization.jsonObject(with: defaults)) as? [String: Any] else { return Settings() }
        // Each value is tried on its own: one bad entry must not reset everything else.
        for (key, value) in saved {
            var attempt = merged
            attempt[key] = value
            if Self.decode(attempt) != nil { merged = attempt }
        }
        return Self.decode(merged) ?? Settings()
    }

    private static func decode(_ json: [String: Any]) -> Settings? {
        guard let data = try? JSONSerialization.data(withJSONObject: json) else { return nil }
        return try? JSONDecoder().decode(Settings.self, from: data)
    }

    /// Returns false if the phone refused the write, for example because storage is full.
    @discardableResult
    func save<T: Encodable>(_ value: T, _ name: String) -> Bool {
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            var folder = folder
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? folder.setResourceValues(values)
            try JSONEncoder().encode(value).write(to: file(name), options: [.atomic, .completeFileProtection])
            return true
        } catch { return false }
    }

    func clear() { try? FileManager.default.removeItem(at: folder) }
}
