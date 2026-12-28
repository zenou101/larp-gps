import Foundation
import Security

/// What the QR code in Larp GPS Bridge contains: where the PC is, how to recognise it, and a secret that works once.
struct PairingCode: Equatable, Sendable {
    let hosts: [String]
    let port: UInt16
    let fingerprint: String
    let secret: String

    init?(_ text: String) {
        guard let url = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme?.lowercased() == "larpgps", url.host == "bridge" else { return nil }
        func value(_ name: String) -> String { url.queryItems?.first { $0.name == name }?.value ?? "" }
        let hosts = value("h").split(separator: ",").map(String.init).filter(Self.isLocal)
        guard value("v") == "1", !hosts.isEmpty, hosts.count <= 8, let port = UInt16(value("p")), port > 0,
              value("f").count == 43, (16...200).contains(value("s").count) else { return nil }
        self.hosts = hosts; self.port = port; fingerprint = value("f"); secret = value("s")
    }

    /// Only private IPv4 addresses and .local names, so a code can never send the app to the internet.
    static func isLocal(_ host: String) -> Bool {
        if host.lowercased().hasSuffix(".local") { return host.count > 6 && host.allSatisfy { $0.isLetter || $0.isNumber || "-_.".contains($0) } }
        let parts = host.split(separator: ".", omittingEmptySubsequences: false).compactMap { UInt8($0) }
        guard parts.count == 4, host.split(separator: ".", omittingEmptySubsequences: false).count == 4 else { return false }
        return parts[0] == 10 || parts[0] == 127 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && (16...31).contains(parts[1])) || (parts[0] == 169 && parts[1] == 254)
    }
}

/// A PC this iPhone is paired with. The token is kept in the Keychain, on this device only, and never logged.
struct PairedPC: Codable, Equatable, Sendable {
    var name: String
    var hosts: [String]
    var port: UInt16
    var fingerprint: String
    var token: String
    /// Whether simulations are sent to the PC.
    var on = true
}

struct PairingVault: Sendable {
    var account = "bridge"

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.larpgps.app.bridge", kSecAttrAccount as String: account]
    }

    func load() -> PairedPC? {
        var result: CFTypeRef?
        let search = query.merging([kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]) { $1 }
        guard SecItemCopyMatching(search as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return try? JSONDecoder().decode(PairedPC.self, from: data)
    }

    /// Saves, or removes with nil. Returns false if the Keychain refused.
    @discardableResult
    func save(_ pc: PairedPC?) -> Bool {
        SecItemDelete(query as CFDictionary)
        guard let pc, let data = try? JSONEncoder().encode(pc) else { return pc == nil }
        let item = query.merging([kSecValueData as String: data, kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]) { $1 }
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }
}
