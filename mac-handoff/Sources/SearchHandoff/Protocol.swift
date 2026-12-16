import CryptoKit
import Foundation

struct HandoffPage: Equatable {
    let url: URL
    let title: String

    init?(_ address: String, title: String?) {
        guard address.utf8.count <= 4_096,
              !address.unicodeScalars.contains(where: {
                  CharacterSet.whitespacesAndNewlines.contains($0)
                      || CharacterSet.controlCharacters.contains($0)
                      || $0 == "\\"
              }),
              let components = URLComponents(string: address),
              ["http", "https"].contains(components.scheme?.lowercased() ?? ""),
              components.host?.isEmpty == false,
              components.user == nil, components.password == nil,
              components.port.map({ (0...65_535).contains($0) }) != false,
              let url = components.url, url.absoluteString.utf8.count <= 4_096 else { return nil }

        self.url = url
        var bytesRemaining = 512
        var cleanTitle = ""
        for character in title ?? "" {
            let size = String(character).utf8.count
            if size > bytesRemaining { break }
            if character.unicodeScalars.contains(where: CharacterSet.controlCharacters.contains) { continue }
            cleanTitle.append(character)
            bytesRemaining -= size
        }
        self.title = cleanTitle
    }
}

enum HandoffPath: String {
    case send = "/v1/send"
    case receive = "/v1/receive"
    case current = "/v1/current"
}

struct HandoffRequest: Codable {
    let op: String
    let ts: Int64
    var url: String?
    var title: String?
}

struct HandoffResponse: Codable, Equatable {
    enum Status: String, Codable {
        case ok, empty, page, invalid, busy
    }

    let status: Status
    var url: String?
    var title: String?
}

struct HandoffCodec {
    static let version = "search-link-v1"
    static let maxBodySize = 16_000
    let key: SymmetricKey

    init(key: SymmetricKey = SymmetricKey(size: .bits256)) {
        self.key = key
    }

    func pairingCode(host: String, port: UInt16) -> String {
        "\(Self.version):\(host):\(port):\(key.withUnsafeBytes { Data($0).base64URL })"
    }

    static func pairingLink(from code: String) -> String? {
        let fields = code.split(separator: ":")
        guard fields.count == 4, fields[0] == version else { return nil }
        var link = URLComponents()
        link.scheme = "searchz-handoff"
        link.host = "pair"
        link.queryItems = [
            URLQueryItem(name: "v", value: "1"),
            URLQueryItem(name: "host", value: String(fields[1])),
            URLQueryItem(name: "port", value: String(fields[2])),
            URLQueryItem(name: "key", value: String(fields[3]))
        ]
        return link.string
    }

    func openRequest(_ body: Data, path: HandoffPath) -> (request: HandoffRequest, nonce: Data)? {
        guard let combined = Data(base64URL: body), combined.count > 28,
              let box = try? AES.GCM.SealedBox(combined: combined),
              let clear = try? AES.GCM.open(box, using: key, authenticating: requestAAD(path)),
              let request = try? JSONDecoder().decode(HandoffRequest.self, from: clear) else { return nil }
        return (request, Data(combined.prefix(12)))
    }

    func sealResponse(_ response: HandoffResponse, path: HandoffPath, nonce: Data) -> Data? {
        guard let clear = try? JSONEncoder().encode(response),
              let box = try? AES.GCM.seal(clear, using: key, authenticating: responseAAD(path, nonce: nonce)),
              let combined = box.combined else { return nil }
        return Data(combined.base64URL.utf8)
    }

    func requestAAD(_ path: HandoffPath) -> Data {
        Data("\(Self.version)\nrequest\nPOST\n\(path.rawValue)".utf8)
    }

    func responseAAD(_ path: HandoffPath, nonce: Data) -> Data {
        Data("\(Self.version)\nresponse\nPOST\n\(path.rawValue)\n\(nonce.base64URL)".utf8)
    }
}

extension Data {
    var base64URL: String {
        base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    init?(base64URL encoded: Data) {
        guard !encoded.isEmpty,
              encoded.allSatisfy({
                  (65...90).contains($0) || (97...122).contains($0) || (48...57).contains($0) || $0 == 45 || $0 == 95
              }),
              let string = String(data: encoded, encoding: .ascii) else { return nil }
        let padding = String(repeating: "=", count: (4 - encoded.count % 4) % 4)
        let base64 = string.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        guard let data = Data(base64Encoded: base64 + padding), data.base64URL == string else { return nil }
        self = data
    }
}

final class HandoffMailbox {
    private struct Entry {
        let page: HandoffPage
        let expires: TimeInterval
    }

    private var outgoing: Entry?
    private var incoming: Entry?
    private var activePage: Entry?
    private var ledger: ReplayLedger
    private var lastPrune: Int64 = 0
    var persist: ((ReplayLedger) -> Bool)?
    private let window: Int64 = 120
    private let nonceLimit = 2_048
    private let lifetime: TimeInterval = 10 * 60
    private let activeLifetime: TimeInterval = 5 * 60

    init(ledger: ReplayLedger = ReplayLedger()) {
        self.ledger = ledger
    }

    var received: HandoffPage? {
        guard let incoming, incoming.expires > ProcessInfo.processInfo.systemUptime else { return nil }
        return incoming.page
    }

    var nextExpiry: TimeInterval? {
        [incoming?.expires, outgoing?.expires, activePage?.expires].compactMap { $0 }.min()
    }

    func removeExpired(uptime: TimeInterval = ProcessInfo.processInfo.systemUptime) {
        if let incoming, incoming.expires <= uptime { self.incoming = nil }
        if let outgoing, outgoing.expires <= uptime { self.outgoing = nil }
        if let activePage, activePage.expires <= uptime { self.activePage = nil }
    }

    func publish(_ page: HandoffPage?, uptime: TimeInterval = ProcessInfo.processInfo.systemUptime) {
        activePage = page.map { Entry(page: $0, expires: uptime + activeLifetime) }
    }

    func queue(_ page: HandoffPage, uptime: TimeInterval = ProcessInfo.processInfo.systemUptime) -> Bool {
        if let outgoing, outgoing.expires > uptime { return false }
        outgoing = Entry(page: page, expires: uptime + lifetime)
        return true
    }

    func takeIncoming() -> HandoffPage? {
        defer { incoming = nil }
        return received
    }

    func process(_ request: HandoffRequest, nonce: Data, path: HandoffPath,
                 now: Int64 = Int64(Date().timeIntervalSince1970),
                 uptime: TimeInterval = ProcessInfo.processInfo.systemUptime) -> HandoffResponse {
        let referenceTime = max(ledger.latestWallClock, now)
        guard request.ts >= referenceTime - window, request.ts <= referenceTime + window else {
            return HandoffResponse(status: .invalid)
        }
        var updated = ledger
        let shouldPrune = referenceTime >= lastPrune + 5
        if shouldPrune {
            updated.nonces = updated.nonces.filter { $0.value >= referenceTime }
        }
        guard updated.nonces[nonce] == nil else { return HandoffResponse(status: .invalid) }
        guard updated.nonces.count < nonceLimit else { return HandoffResponse(status: .busy) }
        updated.latestWallClock = referenceTime
        updated.nonces[nonce] = request.ts + window
        guard persist?(updated) != false else { return HandoffResponse(status: .busy) }
        ledger = updated
        if shouldPrune { lastPrune = referenceTime }

        switch (path, request.op) {
        case (.send, "send"):
            guard let url = request.url, let page = HandoffPage(url, title: request.title) else {
                return HandoffResponse(status: .invalid)
            }
            if let incoming, incoming.expires > uptime { return HandoffResponse(status: .busy) }
            incoming = Entry(page: page, expires: uptime + lifetime)
            return HandoffResponse(status: .ok)
        case (.receive, "receive"):
            defer { outgoing = nil }
            guard let outgoing, outgoing.expires > uptime else { return HandoffResponse(status: .empty) }
            return HandoffResponse(status: .page, url: outgoing.page.url.absoluteString, title: outgoing.page.title)
        case (.current, "current"):
            guard let activePage, activePage.expires > uptime else { return HandoffResponse(status: .empty) }
            return HandoffResponse(status: .page, url: activePage.page.url.absoluteString, title: activePage.page.title)
        default:
            return HandoffResponse(status: .invalid)
        }
    }
}
