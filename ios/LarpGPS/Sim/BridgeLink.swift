import Foundation
import Observation

/// What Bridge on the PC reports about the whole iPhone.
struct BridgeStatus: Decodable, Equatable, Sendable {
    struct Progress: Decodable, Equatable, Sendable { var done: Double?; var total: Double?; var reversed: Bool? }
    struct Problem: Decodable, Equatable, Sendable { var code: String; var message: String }
    var conn = "none"
    var ios: String?
    var sim = "idle"
    var mode = "place"
    var name = ""
    var source = "pc"
    var lat: Double?
    var lon: Double?
    var bearing = 0.0
    var moving = 0.0
    var speed = 1.4
    var progress: Progress?
    var needsReset = false
    var error: Problem?

    var point: GeoPoint? { lat.flatMap { lat in lon.map { GeoPoint(lat: lat, lon: $0) } } }
    var ready: Bool { conn == "connected" }
}

/// Sends what the simulator does to Larp GPS Bridge, which moves the location of the whole iPhone from the PC.
/// Without Bridge everything keeps working inside this app only.
@MainActor
@Observable
final class BridgeLink {
    enum State: Equatable { case off, connecting, online, waiting }

    private(set) var state = State.off
    private(set) var pc: PairedPC?
    private(set) var status: BridgeStatus?
    private(set) var problem: String?
    /// A scanned code that waits for the user to agree.
    var offer: PairingCode?

    @ObservationIgnored let simulator: Simulator
    @ObservationIgnored let vault: PairingVault
    @ObservationIgnored var log: (String) -> Void = { _ in }
    @ObservationIgnored var tell: (String) -> Void = { _ in }
    @ObservationIgnored private var outbox: Outbox?
    /// Goes up whenever the current connection is given up, so that its leftovers change nothing any more.
    @ObservationIgnored private var era = 0
    @ObservationIgnored private var worker: Task<Void, Never>?
    @ObservationIgnored private var number = 0
    /// Replies still to come. Reports sent before them describe the past.
    @ObservationIgnored private var expected: Set<Int> = []
    /// Something changed here that the PC has not heard about.
    @ObservationIgnored private var unsent = false
    @ObservationIgnored private var active = false
    @ObservationIgnored private var stickSentAt = ContinuousClock.now - .seconds(9)

    /// Sends one message after the other, so that orders arrive in the order they were given.
    @MainActor
    private final class Outbox {
        let socket: BridgeSocket
        private var queue: [[String: Any]] = []
        private var busy = false
        init(_ socket: BridgeSocket) { self.socket = socket }

        func add(_ message: [String: Any]) {
            queue.append(message)
            guard !busy else { return }
            busy = true
            Task {
                while !queue.isEmpty {
                    do { try await socket.send(queue.removeFirst()) } catch { queue = []; socket.close() }
                }
                busy = false
            }
        }
    }

    init(simulator: Simulator, vault: PairingVault = PairingVault()) {
        self.simulator = simulator
        self.vault = vault
        pc = vault.load()
        simulator.onOrder = { [weak self] in self?.pass($0) }
    }

    /// The whole iPhone follows the simulation right now, as far as the PC knows.
    var driving: Bool { state == .online && status?.ready == true && status?.sim != "idle" && simulator.running }
    /// Bridge simulates although nothing runs in this app, for example after the app was closed.
    var runsAlone: Bool { state == .online && status?.sim != nil && status?.sim != "idle" && !simulator.running }

    // MARK: Turning on and off

    func appear() { active = true; if pc?.on == true { begin() } }

    /// iOS freezes the app in the background. The PC carries on by itself; the link returns with the app.
    func leave() { active = false; halt(pc?.on == true ? .waiting : .off) }

    func turn(_ on: Bool) {
        guard pc != nil else { return }
        if !on, driving { send("stop") }
        pc?.on = on
        keep()
        if on { unsent = simulator.running; begin(); return }
        // The last messages get a moment to leave before the connection closes.
        let old = worker, last = outbox
        era += 1; worker = nil; outbox = nil
        state = .off; status = nil; problem = nil
        Task { try? await Task.sleep(for: .milliseconds(600)); old?.cancel(); last?.socket.close() }
    }

    func forget() {
        if driving { send("stop") }
        send("unpair")
        turn(false)
        pc = nil
        vault.save(nil)
    }

    private func keep() { if !vault.save(pc) { log("The pairing could not be kept in the Keychain") } }

    private func halt(_ next: State) {
        era += 1
        worker?.cancel(); worker = nil
        outbox?.socket.close(); outbox = nil
        expected = []
        state = next
        if next != .online { status = nil }
    }

    private func begin() {
        guard active, worker == nil else { return }
        state = .connecting
        let mine = era
        worker = Task { [weak self] in
            var pause = 1.0
            while !Task.isCancelled {
                let worked = await self?.session(mine) ?? false
                guard !Task.isCancelled, self?.era == mine else { return }
                pause = worked ? 1 : min(pause * 2, 15)
                try? await Task.sleep(for: .seconds(pause))
            }
        }
    }

    // MARK: Pairing

    func pair(_ code: PairingCode, as name: String = "iPhone") async {
        offer = nil
        if pc != nil { halt(.off) }
        state = .connecting; problem = nil
        do {
            let (socket, host) = try await BridgeSocket.open(code.hosts, port: code.port, fingerprint: code.fingerprint)
            defer { socket.close() }
            let answer = try await greet(socket, ["v": 1, "op": "pair", "secret": code.secret, "name": name])
            guard let token = answer["token"] as? String else { throw BridgeError.closed }
            let hosts = [host] + code.hosts.filter { $0 != host }
            pc = PairedPC(name: String((answer["pc"] as? String ?? "PC").prefix(40)), hosts: hosts, port: code.port, fingerprint: code.fingerprint, token: token)
            keep()
            unsent = simulator.running
            state = .off
            tell("Paired with \(pc?.name ?? "your PC")")
            begin()
        } catch {
            state = .off
            problem = error.localizedDescription
            log("Pairing failed")
        }
    }

    private func greet(_ socket: BridgeSocket, _ hello: [String: Any]) async throws -> [String: Any] {
        try await socket.send(hello)
        let deadline = Task { try await Task.sleep(for: .seconds(8)); socket.close() }
        defer { deadline.cancel() }
        guard let answer = try JSONSerialization.jsonObject(with: await socket.receive()) as? [String: Any] else { throw BridgeError.closed }
        guard answer["ok"] as? Bool == true else {
            throw BridgeError.refused(code: answer["code"] as? String ?? "", message: answer["message"] as? String ?? "Bridge refused the connection.")
        }
        return answer
    }

    // MARK: One connection

    /// Runs until the connection ends. Returns whether it ever worked.
    private func session(_ mine: Int) async -> Bool {
        guard let pc else { return false }
        if state != .waiting { state = .connecting }
        var worked = false
        do {
            let (link, host) = try await BridgeSocket.open(pc.hosts, port: pc.port, fingerprint: pc.fingerprint)
            defer { link.close() }
            _ = try await greet(link, ["v": 1, "op": "hello", "token": pc.token])
            guard mine == era else { return false }
            if host != pc.hosts.first { self.pc?.hosts = [host] + pc.hosts.filter { $0 != host }; keep() }
            outbox = Outbox(link); expected = []
            state = .online; problem = nil; worked = true
            let pulse = Task { [weak self] in
                while !Task.isCancelled { try await Task.sleep(for: .seconds(5)); self?.send("ping") }
            }
            defer { pulse.cancel() }
            while true {
                let line = try await link.receive()
                guard mine == era else { return worked }
                try hear(line)
            }
        } catch {
            guard mine == era else { return worked }
            problem = worked ? nil : error.localizedDescription
            if case BridgeError.refused(let code, _) = error, code == "denied" { self.pc?.on = false; keep(); halt(.off); return worked }
        }
        outbox = nil; status = nil; state = .waiting
        return worked
    }

    private struct Message: Decodable { var id: Int?; var ok: Bool?; var code: String?; var message: String?; var status: BridgeStatus? }

    private func hear(_ data: Data) throws {
        let message = try JSONDecoder().decode(Message.self, from: data)
        if let id = message.id {
            expected.remove(id)
            if message.ok == false, let text = message.message { problem = text }
        }
        if let report = message.status {
            status = report
            if expected.isEmpty, report.ready { follow(report) }
        }
    }

    /// The PC is right about where the iPhone is: it kept going while this app slept.
    private func follow(_ report: BridgeStatus) {
        if unsent { return resend() }
        guard simulator.running else { return }
        if report.sim == "idle" { simulator.stop(quietly: true); return tell("Bridge ended the simulation.") }
        guard let point = report.point else { return }
        simulator.follow(point, bearing: report.bearing, moving: report.moving, paused: report.sim == "paused", mode: report.mode,
                         travelled: report.progress?.done, reversed: report.progress?.reversed ?? false)
    }

    private func send(_ op: String, _ values: [String: Any] = [:]) {
        guard state == .online else { return }
        number += 1
        if op != "ping", op != "stick" { expected.insert(number) }
        outbox?.add(values.merging(["op": op, "id": number]) { $1 })
    }

    func connectPhone() { problem = nil; send("connect") }
    func stopAlone() { send("stop") }

    // MARK: Orders from the simulator

    private func pass(_ order: Simulator.Order) {
        guard pc?.on == true else { return }
        guard state == .online, status?.ready == true else { unsent = true; return }
        if case .stick = order {
            let now = ContinuousClock.now
            if case let .stick(_, throttle) = order, throttle > 0, now - stickSentAt < .milliseconds(300) { return }
            stickSentAt = now
        } else { problem = nil }
        let (op, plain) = Self.message(order)
        var values = plain
        if op == "stick" { values["speed"] = simulator.speed }
        send(op, values)
    }

    private func resend() {
        guard state == .online, status?.ready == true else { return }
        unsent = false
        guard let order = simulator.snapshot else {
            // Stopped here while the PC was out of reach. What was started on the PC itself is left alone.
            if status?.source == "iphone", status?.sim != "idle" { send("stop") }
            return
        }
        let (op, values) = Self.message(order)
        send(op, values)
        send("timer", ["seconds": Self.seconds(simulator.endsAt)])
        if simulator.status == .paused { send("pause") }
    }

    /// Bridge takes this many points; longer lines lose the ones in between.
    static let most = 20_000

    private static func seconds(_ end: Date?) -> Any {
        if let end { return max(0, end.timeIntervalSinceNow) }
        return NSNull()
    }

    static func message(_ order: Simulator.Order) -> (String, [String: Any]) {
        func short(_ v: Double) -> Double { (v * 1e6).rounded() / 1e6 }
        switch order {
        case let .place(point, name): return ("place", ["lat": point.lat, "lon": point.lon, "name": name])
        case let .route(line, end, name, speed, travelled, reversed):
            let step = line.count / most + 1
            var kept = step == 1 ? line : stride(from: 0, to: line.count, by: step).map { line[$0] }
            if step > 1, let last = line.last, kept.last != last { kept.append(last) }
            return ("route", ["line": kept.map { [short($0.lat), short($0.lon)] }, "end": end.rawValue, "name": name, "speed": speed, "travelled": travelled, "reversed": reversed])
        case let .area(center, radius, name, speed): return ("area", ["lat": center.lat, "lon": center.lon, "radius": radius, "name": name, "speed": speed])
        case let .speed(speed): return ("speed", ["speed": speed])
        case let .stick(bearing, throttle): return ("stick", ["heading": bearing, "throttle": throttle])
        case let .timer(end): return ("timer", ["seconds": seconds(end)])
        case .pause: return ("pause", [:])
        case .resume: return ("resume", [:])
        case .stop: return ("stop", [:])
        }
    }
}
