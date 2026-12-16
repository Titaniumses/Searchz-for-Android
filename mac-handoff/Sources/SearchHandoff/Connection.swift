import Darwin
import Foundation
import Network

enum LocalIPv4 {
    static func allowed(_ address: String, loopback: Bool = false) -> Bool {
        guard let ip = IPv4Address(address), ip.debugDescription == address else { return false }
        let bytes = Array(ip.rawValue)
        return bytes[0] == 10
            || (bytes[0] == 172 && (16...31).contains(bytes[1]))
            || (bytes[0] == 192 && bytes[1] == 168)
            || (bytes[0] == 169 && bytes[1] == 254 && (1...254).contains(bytes[2]))
            || (loopback && address == "127.0.0.1")
    }

    static func availableAddresses() -> [String] {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0, let list else { return [] }
        defer { freeifaddrs(list) }

        return sequence(first: list, next: { $0.pointee.ifa_next }).compactMap { item -> (String, String)? in
            let interface = item.pointee
            guard let address = interface.ifa_addr, address.pointee.sa_family == UInt8(AF_INET),
                  interface.ifa_flags & UInt32(IFF_UP | IFF_RUNNING) == UInt32(IFF_UP | IFF_RUNNING) else { return nil }
            let name = String(cString: interface.ifa_name)
            guard !name.hasPrefix("utun"), !name.hasPrefix("awdl"), !name.hasPrefix("llw") else { return nil }
            var buffer = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(address, socklen_t(address.pointee.sa_len), &buffer, socklen_t(buffer.count),
                              nil, 0, NI_NUMERICHOST) == 0 else { return nil }
            let ip = String(cString: buffer)
            return allowed(ip) ? (name, ip) : nil
        }.sorted { first, second in
            let firstPriority = priority(interface: first.0, address: first.1)
            let secondPriority = priority(interface: second.0, address: second.1)
            if firstPriority != secondPriority { return firstPriority < secondPriority }
            return first.0 < second.0
        }.map { $0.1 }
    }

    private static func priority(interface: String, address: String) -> Int {
        let linkLocal = address.hasPrefix("169.254.")
        if interface == "en0" && !linkLocal { return 0 }
        if interface.hasPrefix("en") && !linkLocal { return 1 }
        return linkLocal ? 3 : 2
    }
}

final class HandoffServer {
    let host: String
    private let queue = DispatchQueue(label: "Search Handoff")
    private let listener: NWListener
    private let store: PairingStore?
    private var pairing: PairingState
    private var codec: HandoffCodec
    private var mailbox: HandoffMailbox
    private var connections: [UUID: HTTPConnection] = [:]
    private var expiryTimer: DispatchSourceTimer?

    var didListen: ((String) -> Void)?
    var didFail: (() -> Void)?
    var didChangeIncoming: ((HandoffPage?) -> Void)?
    var didDeliverOutgoing: (() -> Void)?

    init(host: String, port: UInt16, loopback: Bool = false, store: PairingStore? = nil) throws {
        guard LocalIPv4.allowed(host, loopback: loopback), let ip = IPv4Address(host),
              let nwPort = NWEndpoint.Port(rawValue: port) else {
            throw POSIXError(.EINVAL)
        }
        self.host = host
        self.store = store
        pairing = try store?.load() ?? PairingState()
        codec = pairing.codec
        mailbox = HandoffMailbox(ledger: pairing.ledger)
        let parameters = NWParameters.tcp
        parameters.acceptLocalOnly = true
        parameters.requiredLocalEndpoint = .hostPort(host: .ipv4(ip), port: nwPort)
        self.listener = try NWListener(using: parameters)
        configureLedger()
    }

    private func configureLedger() {
        guard let store else { return }
        mailbox.persist = { [weak self] ledger in
            guard let self else { return false }
            var updated = self.pairing
            updated.ledger = ledger
            do {
                try store.save(updated)
                self.pairing = updated
                return true
            } catch {
                return false
            }
        }
    }

    func resetPairing(completion: @escaping (Bool) -> Void) {
        queue.async {
            guard let port = self.listener.port?.rawValue else {
                DispatchQueue.main.async { completion(false) }
                return
            }
            do {
                let fresh = PairingState()
                try self.store?.save(fresh)
                self.pairing = fresh
                self.codec = fresh.codec
                self.mailbox = HandoffMailbox()
                self.configureLedger()
                self.scheduleExpiry()
                let code = self.codec.pairingCode(host: self.host, port: port)
                DispatchQueue.main.async {
                    self.didListen?(code)
                    self.didChangeIncoming?(nil)
                    completion(true)
                }
            } catch {
                DispatchQueue.main.async { completion(false) }
            }
        }
    }

    func start() {
        listener.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                guard let port = self.listener.port?.rawValue else { return }
                let code = self.codec.pairingCode(host: self.host, port: port)
                DispatchQueue.main.async { self.didListen?(code) }
            case .failed:
                DispatchQueue.main.async { self.didFail?() }
            default:
                break
            }
        }
        listener.newConnectionHandler = { [weak self] connection in
            guard let self else { connection.cancel(); return }
            self.accept(connection)
        }
        listener.start(queue: queue)
    }

    func stop(completion: (() -> Void)? = nil) {
        queue.async {
            self.listener.cancel()
            self.expiryTimer?.cancel()
            self.expiryTimer = nil
            let openConnections = Array(self.connections.values)
            openConnections.forEach { $0.close() }
            if let completion { DispatchQueue.main.async(execute: completion) }
        }
    }

    func submit(_ page: HandoffPage, completion: @escaping (Bool) -> Void) {
        queue.async {
            let accepted = self.mailbox.queue(page)
            if accepted { self.scheduleExpiry() }
            DispatchQueue.main.async { completion(accepted) }
        }
    }

    func publish(_ page: HandoffPage?) {
        queue.async {
            self.mailbox.publish(page)
            self.scheduleExpiry()
        }
    }

    func takeIncoming(completion: @escaping (HandoffPage?) -> Void) {
        queue.async {
            let page = self.mailbox.takeIncoming()
            self.scheduleExpiry()
            DispatchQueue.main.async {
                self.didChangeIncoming?(nil)
                completion(page)
            }
        }
    }

    private func accept(_ connection: NWConnection) {
        guard connections.count < 32,
              case let .hostPort(host, _) = connection.endpoint,
              case let .ipv4(ip) = host,
              LocalIPv4.allowed(ip.debugDescription, loopback: self.host == "127.0.0.1") else {
            connection.cancel()
            return
        }

        let id = UUID()
        let http = HTTPConnection(connection, queue: queue) { [weak self] in
            self?.connections.removeValue(forKey: id)
        } onRequest: { [weak self] path, body in
            guard let self, let opened = self.codec.openRequest(body, path: path) else { return (401, Data()) }
            let response = self.mailbox.process(opened.request, nonce: opened.nonce, path: path)
            guard let encoded = self.codec.sealResponse(response, path: path, nonce: opened.nonce) else {
                return (500, Data())
            }
            if response.status == .ok || (path == .receive && response.status == .page) {
                self.scheduleExpiry()
            }
            if response.status == .ok {
                self.notifyIncoming()
            } else if path == .receive, response.status == .page {
                DispatchQueue.main.async { self.didDeliverOutgoing?() }
            }
            return (200, encoded)
        }
        connections[id] = http
        http.start()
    }

    private func notifyIncoming() {
        let page = mailbox.received
        DispatchQueue.main.async {
            self.didChangeIncoming?(page)
        }
    }

    private func scheduleExpiry() {
        expiryTimer?.cancel()
        expiryTimer = nil
        guard let deadline = mailbox.nextExpiry else { return }
        let delay = max(0, deadline - ProcessInfo.processInfo.systemUptime)
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + delay)
        timer.setEventHandler { [weak self] in
            guard let self else { return }
            self.mailbox.removeExpired()
            self.notifyIncoming()
            self.scheduleExpiry()
        }
        expiryTimer = timer
        timer.resume()
    }
}

private final class HTTPConnection {
    private static let delimiter = Data([13, 10, 13, 10])
    private static let maxHeaderSize = 8_192
    private let connection: NWConnection
    private let queue: DispatchQueue
    private let onClose: () -> Void
    private let onRequest: (HandoffPath, Data) -> (Int, Data)
    private var deadline: DispatchSourceTimer?
    private var buffer = Data()
    private var headers: (path: HandoffPath, start: Int, length: Int)?
    private var closed = false

    init(_ connection: NWConnection, queue: DispatchQueue, onClose: @escaping () -> Void,
         onRequest: @escaping (HandoffPath, Data) -> (Int, Data)) {
        self.connection = connection
        self.queue = queue
        self.onClose = onClose
        self.onRequest = onRequest
    }

    func start() {
        let deadline = DispatchSource.makeTimerSource(queue: queue)
        deadline.schedule(deadline: .now() + 5)
        deadline.setEventHandler { [weak self] in self?.close() }
        self.deadline = deadline
        deadline.resume()

        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready: self?.read()
            case .failed, .cancelled: self?.close()
            default: break
            }
        }
        connection.start(queue: queue)
    }

    func close() {
        guard !closed else { return }
        closed = true
        connection.stateUpdateHandler = nil
        connection.cancel()
        deadline?.cancel()
        deadline = nil
        onClose()
    }

    private func read() {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 4_096) { [weak self] data, _, complete, error in
            guard let self, !self.closed else { return }
            guard error == nil else { self.close(); return }
            if let data { self.buffer.append(data) }
            self.consume(complete: complete)
        }
    }

    private func consume(complete: Bool) {
        if headers == nil {
            if let location = buffer.range(of: Self.delimiter), location.lowerBound <= Self.maxHeaderSize {
                guard let parsed = parseHeader(buffer.prefix(location.lowerBound)) else {
                    reply(status: 400)
                    return
                }
                headers = (parsed.path, location.upperBound, parsed.length)
            } else if buffer.count >= Self.maxHeaderSize + Self.delimiter.count {
                reply(status: 413)
                return
            }
        }

        if let headers, buffer.count >= headers.start + headers.length {
            guard buffer.count == headers.start + headers.length else {
                reply(status: 400)
                return
            }
            let (status, body) = onRequest(headers.path, buffer.suffix(from: headers.start))
            reply(status: status, body: body)
        } else if complete {
            reply(status: 400)
        } else {
            read()
        }
    }

    private func parseHeader(_ data: Data) -> (path: HandoffPath, length: Int)? {
        guard let text = String(data: data, encoding: .ascii) else { return nil }
        let lines = text.components(separatedBy: "\r\n")
        guard let first = lines.first else { return nil }
        let words = first.split(separator: " ", omittingEmptySubsequences: false)
        guard words.count == 3, words[0] == "POST", words[2] == "HTTP/1.1",
              let path = HandoffPath(rawValue: String(words[1])) else { return nil }
        var length: Int?
        for line in lines.dropFirst() {
            let pieces = line.split(separator: ":", maxSplits: 1, omittingEmptySubsequences: false)
            guard pieces.count == 2, !pieces[0].isEmpty,
                  pieces[0].utf8.allSatisfy({
                      (65...90).contains($0) || (97...122).contains($0) || (48...57).contains($0) || $0 == 45
                  }) else { return nil }
            switch pieces[0].lowercased() {
            case "content-length":
                let value = pieces[1].trimmingCharacters(in: .whitespaces)
                guard length == nil, !value.isEmpty, value.utf8.allSatisfy({ (48...57).contains($0) }),
                      let count = Int(value), (1...HandoffCodec.maxBodySize).contains(count) else { return nil }
                length = count
            case "transfer-encoding":
                return nil
            default:
                break
            }
        }
        guard let length else { return nil }
        return (path, length)
    }

    private func reply(status: Int, body: Data = Data()) {
        let phrase: String
        switch status {
        case 200: phrase = "OK"
        case 401: phrase = "Unauthorized"
        case 413: phrase = "Payload Too Large"
        case 500: phrase = "Internal Server Error"
        default: phrase = "Bad Request"
        }
        var response = Data(("HTTP/1.1 \(status) \(phrase)\r\n"
            + "Connection: close\r\nCache-Control: no-store\r\nContent-Type: text/plain\r\n"
            + "Content-Length: \(body.count)\r\n\r\n").utf8)
        response.append(body)
        connection.send(content: response, contentContext: .finalMessage, isComplete: true,
                        completion: .contentProcessed { [weak self] _ in self?.close() })
    }
}
