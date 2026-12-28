import CryptoKit
import Foundation
import Network

enum BridgeError: LocalizedError, Equatable {
    case unreachable, stranger, closed, refused(code: String, message: String)
    var errorDescription: String? {
        switch self {
        case .unreachable: "The PC did not answer. Check that Bridge is open with phone control on, that both are on the same Wi-Fi, and that Larp GPS may use the local network in iPhone Settings."
        case .stranger: "This is not the PC you paired with, or something on the network is reading along. Nothing was sent. Pair again."
        case .closed: "The connection to the PC ended."
        case let .refused(_, message): message
        }
    }
}

/// One encrypted connection to Bridge: JSON messages, one per line. Only the certificate from the pairing code is accepted.
final class BridgeSocket: @unchecked Sendable {
    private let connection: NWConnection
    private let queue = DispatchQueue(label: "larpgps.bridge")
    private let judge: Judge
    private var buffer = Data()
    private static let limit = 8 * 1024 * 1024

    /// Remembers whether the certificate was the reason for a failure.
    private final class Judge: @unchecked Sendable {
        private let lock = NSLock()
        private var bad = false
        var rejected: Bool { lock.withLock { bad } }
        func set(_ value: Bool) { lock.withLock { bad = value } }
    }

    /// Finishes a wait exactly once, whichever answer comes first.
    private final class Once: @unchecked Sendable {
        private let lock = NSLock()
        private var waiting: CheckedContinuation<Void, Error>?
        init(_ continuation: CheckedContinuation<Void, Error>) { waiting = continuation }
        func finish(_ result: Result<Void, Error>) {
            lock.lock()
            let first = waiting
            waiting = nil
            lock.unlock()
            first?.resume(with: result)
        }
    }

    private init(host: String, port: UInt16, fingerprint: String) {
        let judge = Judge()
        self.judge = judge
        let tls = NWProtocolTLS.Options()
        sec_protocol_options_set_min_tls_protocol_version(tls.securityProtocolOptions, .TLSv13)
        sec_protocol_options_set_verify_block(tls.securityProtocolOptions, { _, trust, done in
            let chain = SecTrustCopyCertificateChain(sec_trust_copy_ref(trust).takeRetainedValue()) as? [SecCertificate]
            let seen = chain?.first.map { Self.fingerprint(SecCertificateCopyData($0) as Data) }
            judge.set(seen != fingerprint)
            done(seen == fingerprint)
        }, queue)
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        tcp.connectionTimeout = 5
        let parameters = NWParameters(tls: tls, tcp: tcp)
        // Never over mobile data: the PC is on the local network or not reachable at all.
        parameters.prohibitedInterfaceTypes = [.cellular]
        connection = NWConnection(host: NWEndpoint.Host(host), port: NWEndpoint.Port(rawValue: port) ?? 1, using: parameters)
    }

    static func fingerprint(_ certificate: Data) -> String {
        Data(SHA256.hash(data: certificate)).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    /// Tries the addresses one after the other.
    static func open(_ hosts: [String], port: UInt16, fingerprint: String) async throws -> (socket: BridgeSocket, host: String) {
        var failure = BridgeError.unreachable
        for host in hosts {
            try Task.checkCancellation()
            let socket = BridgeSocket(host: host, port: port, fingerprint: fingerprint)
            do {
                try await socket.start()
                return (socket, host)
            } catch {
                if socket.judge.rejected { failure = .stranger }
                socket.close()
            }
        }
        throw failure
    }

    private func start() async throws {
        let deadline = Task { [connection] in
            try await Task.sleep(for: .seconds(6))
            connection.cancel()
        }
        defer { deadline.cancel() }
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                let once = Once(continuation)
                connection.stateUpdateHandler = { [weak connection] state in
                    switch state {
                    case .ready: once.finish(.success(()))
                    case .failed, .cancelled: once.finish(.failure(BridgeError.unreachable))
                    case .waiting: connection?.cancel()
                    default: break
                    }
                }
                connection.start(queue: queue)
            }
        } onCancel: { connection.cancel() }
    }

    func close() { connection.cancel() }

    func send(_ message: [String: Any]) async throws {
        let data = try JSONSerialization.data(withJSONObject: message) + Data([10])
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            connection.send(content: data, completion: .contentProcessed { error in
                if error == nil { continuation.resume() } else { continuation.resume(throwing: BridgeError.closed) }
            })
        }
    }

    /// The next message. Only one caller may wait at a time.
    func receive() async throws -> Data {
        while true {
            if let end = buffer.firstIndex(of: 10) {
                let line = Data(buffer[buffer.startIndex..<end])
                buffer = Data(buffer[buffer.index(after: end)...])
                return line
            }
            guard buffer.count < Self.limit else { throw BridgeError.closed }
            let more: Data = try await withCheckedThrowingContinuation { continuation in
                connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { data, _, _, _ in
                    if let data, !data.isEmpty { continuation.resume(returning: data) } else { continuation.resume(throwing: BridgeError.closed) }
                }
            }
            buffer.append(more)
        }
    }
}
