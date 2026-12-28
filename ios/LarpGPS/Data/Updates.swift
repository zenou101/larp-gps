import Foundation
import Observation

/// A semantic version. Numbers compare as numbers, and 1.2.0-beta sorts before 1.2.0.
struct Version: Comparable {
    let numbers: [Int]
    let pre: [String]

    /// Nil for anything that is not a version, so a strange tag can never look like an update.
    init?(_ tag: String) {
        var text = Substring(tag.trimmingCharacters(in: .whitespaces))
        if text.first == "v" || text.first == "V" { text = text.dropFirst() }
        if let plus = text.firstIndex(of: "+") { text = text[..<plus] }
        let halves = text.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
        let parts = halves[0].split(separator: ".", omittingEmptySubsequences: false)
        guard (2...3).contains(parts.count), parts.allSatisfy({ (1...6).contains($0.count) && $0.allSatisfy { ("0"..."9").contains($0) } }) else { return nil }
        numbers = parts.compactMap { Int($0) } + (parts.count == 2 ? [0] : [])
        pre = halves.count > 1 ? halves[1].split(separator: ".", omittingEmptySubsequences: false).map(String.init) : []
        guard pre.allSatisfy({ (1...20).contains($0.count) && $0.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") } }) else { return nil }
    }

    static func < (a: Version, b: Version) -> Bool {
        if a.numbers != b.numbers { return a.numbers.lexicographicallyPrecedes(b.numbers) }
        if a.pre.isEmpty || b.pre.isEmpty { return !a.pre.isEmpty && b.pre.isEmpty }
        for (x, y) in zip(a.pre, b.pre) where x != y {
            switch (Int(x), Int(y)) {
            case let (m?, n?): return m < n
            case (_?, nil): return true
            case (nil, _?): return false
            default: return x < y
            }
        }
        return a.pre.count < b.pre.count
    }
}

enum UpdateProblem: String, Codable {
    case offline, noRelease, limited, failed
    var text: String {
        switch self {
        case .offline: "No internet connection."
        case .noRelease: "No published release found."
        case .limited: "Unable to check for updates. GitHub asked us to wait a while."
        case .failed: "Unable to check for updates."
        }
    }
}

/// What is remembered between checks. A failed check keeps the last good answer but always shows its problem.
struct UpdateInfo: Codable, Equatable {
    var auto = true
    var tag = ""
    var url = ""
    var notes = ""
    var published: Date?
    /// Whether the release holds an iPhone file. A release for Android only is not an update here.
    var iphone = false
    var checkedAt: Date?
    var attemptAt: Date?
    var retryAt: Date?
    var dismissed = ""
    var problem: UpdateProblem?

    var version: String { tag.hasPrefix("v") || tag.hasPrefix("V") ? String(tag.dropFirst()) : tag }

    func newer(than installed: String) -> Bool {
        guard let latest = Version(tag), let current = Version(installed) else { return false }
        return latest > current
    }
    func available(_ installed: String) -> Bool { iphone && newer(than: installed) }

    func status(_ installed: String) -> String {
        if let problem { return problem.text }
        if checkedAt == nil { return "Not checked yet." }
        if available(installed) { return "Update available." }
        return newer(than: installed) ? "The newest release has no iPhone version yet." : "You're up to date."
    }
}

/// Asks GitHub which release is the latest. Sends no token, device details or location, and
/// never downloads or installs anything: the user is only ever shown the release page.
@MainActor
@Observable
final class Updater {
    static let repo = "zenou101/larp-gps"
    static let releases = "https://github.com/\(repo)/releases"
    private(set) var checking = false

    @ObservationIgnored var now: () -> Date = { Date() }
    /// Replaced in tests, which must not use the network.
    @ObservationIgnored var fetch: (URLRequest) async throws -> (Data, HTTPURLResponse) = { request in
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        let (data, response) = try await URLSession(configuration: config).data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        return (data, http)
    }

    private struct Release: Decodable {
        struct Asset: Decodable { let name: String }
        let tag_name: String
        let html_url: String?
        let body: String?
        let draft: Bool?
        let prerelease: Bool?
        let published_at: String?
        let assets: [Asset]?
    }

    /// GitHub's own link when it points at our repository, else one built from the tag.
    static func page(_ info: UpdateInfo) -> URL {
        if trusted(info.url), let url = URL(string: info.url) { return url }
        let built = Version(info.tag) != nil ? "\(releases)/tag/\(info.tag)" : releases
        return URL(string: built) ?? URL(string: releases)!
    }

    static func trusted(_ link: String) -> Bool {
        guard let u = URLComponents(string: link) else { return false }
        return u.scheme == "https" && u.host == "github.com" && u.port == nil && u.user == nil && !u.path.contains("..")
            && u.path.lowercased().hasPrefix("/\(repo)/releases/tag/")
    }

    private func due(_ info: UpdateInfo) -> Bool {
        guard let last = info.attemptAt else { return true }
        let since = now().timeIntervalSince(last)
        // A negative gap means the clock was changed; check again rather than waiting for it to catch up.
        return since < 0 || since >= (info.problem == nil ? 86_400 : 3600)
    }

    /// Manual checks skip the daily interval but still respect GitHub's limits.
    func check(_ old: UpdateInfo, manual: Bool) async -> UpdateInfo {
        guard !checking, manual || (old.auto && due(old)) else { return old }
        var info = old
        let time = now()
        if let retry = info.retryAt, retry > time, retry.timeIntervalSince(time) <= 86_400 { info.problem = .limited; return info }
        checking = true
        defer { checking = false }
        info.attemptAt = time
        info.retryAt = nil
        var request = URLRequest(url: URL(string: "https://api.github.com/repos/\(Self.repo)/releases/latest")!)
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")
        request.setValue("LarpGPS", forHTTPHeaderField: "User-Agent")
        do {
            let (data, reply) = try await fetch(request)
            switch reply.statusCode {
            case 200: read(data, into: &info, time)
            case 404: info.tag = ""; info.url = ""; info.notes = ""; info.published = nil; info.iphone = false; info.problem = .noRelease
            case 403, 429:
                let wait = reply.value(forHTTPHeaderField: "Retry-After").flatMap(Double.init)
                    ?? reply.value(forHTTPHeaderField: "X-RateLimit-Reset").flatMap(Double.init).map { $0 - time.timeIntervalSince1970 } ?? 3600
                info.retryAt = time.addingTimeInterval(min(max(wait, 60), 86_400))
                info.problem = .limited
            default: info.problem = .failed
            }
        } catch let error as URLError where [.notConnectedToInternet, .networkConnectionLost, .dataNotAllowed].contains(error.code) {
            info.problem = .offline
        } catch { info.problem = .failed }
        return info
    }

    private func read(_ data: Data, into info: inout UpdateInfo, _ time: Date) {
        guard let r = try? JSONDecoder().decode(Release.self, from: data) else { info.problem = .failed; return }
        if r.draft == true || r.prerelease == true { info.problem = .noRelease; return }
        guard let version = Version(r.tag_name), version.pre.isEmpty else { info.problem = .failed; return }
        info.tag = r.tag_name.trimmingCharacters(in: .whitespaces)
        info.url = r.html_url ?? ""
        info.notes = String((r.body ?? "").prefix(4000))
        info.published = r.published_at.flatMap { ISO8601DateFormatter().date(from: $0) }
        info.iphone = r.assets?.contains { $0.name.lowercased().hasSuffix(".ipa") } ?? false
        info.checkedAt = time
        info.problem = nil
    }
}
