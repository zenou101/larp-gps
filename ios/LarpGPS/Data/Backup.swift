import Foundation

struct BackupError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

/// Export and import of saved places, in the same file format as the Android app.
enum Backup {
    private struct File: Codable { var app: String; var version: Int; var favorites: [Item] }
    private struct Item: Codable {
        var name: String?
        var lat: Double?
        var lon: Double?
        var folder: String?
        var icon: String?
        var notes: String?
        /// Milliseconds since 1970.
        var createdAt: Double?
    }

    static func write(_ places: [SavedPlace]) -> String {
        let items = places.map { Item(name: $0.name, lat: $0.point.lat, lon: $0.point.lon, folder: $0.folder, icon: $0.icon, notes: $0.note, createdAt: ($0.createdAt.timeIntervalSince1970 * 1000).rounded()) }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return (try? encoder.encode(File(app: "LarpGPS", version: 1, favorites: items))).map { String(decoding: $0, as: UTF8.self) } ?? ""
    }

    static func read(_ data: Data) throws -> [SavedPlace] {
        guard data.count <= 4 * 1024 * 1024 else { throw BackupError("The file is too large.") }
        guard let file = try? JSONDecoder().decode(File.self, from: data), file.app == "LarpGPS" else { throw BackupError("This is not a Larp GPS backup file.") }
        guard file.favorites.count <= 10_000 else { throw BackupError("The backup has too many entries.") }
        return try file.favorites.map { i in
            let point = GeoPoint(lat: i.lat ?? .nan, lon: i.lon ?? .nan)
            guard point.isValid else { throw BackupError("The backup contains an invalid coordinate.") }
            let name = (i.name ?? "").trimmingCharacters(in: .whitespaces)
            let icon = i.icon ?? "pin"
            return SavedPlace(name: name.isEmpty ? "Saved location" : String(name.prefix(120)), point: point, note: String((i.notes ?? "").prefix(2000)),
                              folder: String((i.folder ?? "").prefix(60)), icon: SavedPlace.icons.contains { $0.key == icon } ? icon : "pin",
                              createdAt: i.createdAt.map { Date(timeIntervalSince1970: $0 / 1000) } ?? Date())
        }
    }
}

/// Text for the recent-errors list: nothing that could reveal where the user was.
enum ErrorText {
    static func redact(_ text: String) -> String {
        text.replacingOccurrences(of: #"https?://\S+"#, with: "[address]", options: .regularExpression)
            .replacingOccurrences(of: #"[-+]?\d{1,3}\.\d{3,}"#, with: "[number]", options: .regularExpression)
    }
}
