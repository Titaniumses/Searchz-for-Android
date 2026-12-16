import CryptoKit
import Foundation
import XCTest
@testable import SearchHandoff

final class HandoffTests: XCTestCase {
    private let androidPage = "https://example.org/from-android"
    private let macPage = "https://example.com/from-mac"
    private let timestamp = Int64(Date().timeIntervalSince1970)

    func testEncryptedLoopbackBothWaysAndReplay() async throws {
        let server = try HandoffServer(host: "127.0.0.1", port: 0, loopback: true)
        defer { server.stop() }
        var code = ""
        let ready = expectation(description: "server listening")
        server.didListen = { code = $0; ready.fulfill() }
        server.start()
        await fulfillment(of: [ready], timeout: 5)
        let fields = code.split(separator: ":")
        XCTAssertEqual(fields.count, 4)
        XCTAssertEqual(fields.first, "search-link-v1")
        let port = try XCTUnwrap(UInt16(fields[2]))
        XCTAssertGreaterThan(port, 0)
        let key = try XCTUnwrap(Data(base64URL: Data(fields[3].utf8)))
        XCTAssertEqual(key.count, 32)
        let codec = HandoffCodec(key: SymmetricKey(data: key))
        let page = try XCTUnwrap(HandoffPage(macPage, title: "From Mac"))

        let queued: Bool = await withCheckedContinuation { resolved in
            server.submit(page) { resolved.resume(returning: $0) }
        }
        XCTAssertTrue(queued)

        let receive = HandoffRequest(op: "receive", ts: timestamp)
        let body = try request(receive, path: .receive, codec: codec)
        let response = try await post(body, path: .receive, port: port)
        XCTAssertEqual(response.status, 200)
        XCTAssertEqual(try decode(response.body, for: body, path: .receive, codec: codec),
                       HandoffResponse(status: .page, url: macPage, title: "From Mac"))
        let replay = try await post(body, path: .receive, port: port)
        XCTAssertEqual(try decode(replay.body, for: body, path: .receive, codec: codec),
                       HandoffResponse(status: .invalid))

        let empty = try await exchange(receive, path: .receive, port: port, codec: codec)
        XCTAssertEqual(empty.status, .empty)

        let android = HandoffRequest(op: "send", ts: timestamp, url: androidPage, title: "From Android")
        let accepted = expectation(description: "pending Android page")
        server.didChangeIncoming = { page in
            guard let page else { return }
            XCTAssertEqual(page.url.absoluteString, self.androidPage)
            accepted.fulfill()
        }
        let sent = try await exchange(android, path: .send, port: port, codec: codec)
        XCTAssertEqual(sent.status, .ok)
        await fulfillment(of: [accepted], timeout: 5)
        let duplicate = try await exchange(android, path: .send, port: port, codec: codec)
        XCTAssertEqual(duplicate.status, .busy)
        let incoming: HandoffPage? = await withCheckedContinuation { resolved in
            server.takeIncoming { resolved.resume(returning: $0) }
        }
        XCTAssertEqual(incoming?.title, "From Android")

        let tamperedPath = try await post(body, path: .send, port: port)
        XCTAssertEqual(tamperedPath.status, 401)
        let wrongKey = try request(receive, path: .receive, codec: HandoffCodec())
        let outsider = try await post(wrongKey, path: .receive, port: port)
        XCTAssertEqual(outsider.status, 401)
        XCTAssertThrowsError(try decode(response.body, for: wrongKey, path: .receive, codec: codec))

        let reset: Bool = await withCheckedContinuation { resolved in
            server.didListen = { code = $0 }
            server.resetPairing { resolved.resume(returning: $0) }
        }
        XCTAssertTrue(reset)
        let newKey = try XCTUnwrap(code.split(separator: ":").last.flatMap { Data(base64URL: Data($0.utf8)) })
        XCTAssertNotEqual(newKey, key)
        let previousPeer = try await post(try request(receive, path: .receive, codec: codec), path: .receive, port: port)
        XCTAssertEqual(previousPeer.status, 401)
    }

    func testCurrentPagePairingDeepLinkAndPrivateClearing() throws {
        let codec = HandoffCodec()
        let code = codec.pairingCode(host: "192.168.10.11", port: 47_638)
        XCTAssertTrue(code.hasPrefix("search-link-v1:"))
        let link = try XCTUnwrap(HandoffCodec.pairingLink(from: code))
        let components = try XCTUnwrap(URLComponents(string: link))
        let fields = Dictionary(uniqueKeysWithValues: (components.queryItems ?? []).compactMap { item in
            item.value.map { (item.name, $0) }
        })
        XCTAssertEqual(components.scheme, "searchz-handoff")
        XCTAssertEqual(components.host, "pair")
        XCTAssertEqual(fields["v"], "1")
        XCTAssertEqual(fields["host"], "192.168.10.11")
        XCTAssertEqual(fields["port"], "47638")
        XCTAssertEqual(fields["key"], code.split(separator: ":").last.map(String.init))

        let regular = try XCTUnwrap(ActiveSearchWatcher.parseTab(Data("page\u{1e}\(macPage)\u{1e}Test, title\n".utf8)))
        XCTAssertEqual(regular.title, "Test, title")
        XCTAssertNil(ActiveSearchWatcher.parseTab(Data("empty\n".utf8)))
        XCTAssertNil(ActiveSearchWatcher.parseTab(Data("denied\n".utf8)))
        XCTAssertNil(ActiveSearchWatcher.parseTab(Data("page\u{1e}file:///tmp/test\u{1e}Local file".utf8)))

        let mailbox = HandoffMailbox()
        let req = HandoffRequest(op: "current", ts: timestamp)
        XCTAssertEqual(mailbox.process(req, nonce: Data([1]), path: .current, now: timestamp, uptime: 100).status, .empty)
        mailbox.publish(regular, uptime: 101)
        let page = HandoffResponse(status: .page, url: macPage, title: "Test, title")
        XCTAssertEqual(mailbox.process(req, nonce: Data([2]), path: .current, now: timestamp, uptime: 102), page)
        XCTAssertEqual(mailbox.process(req, nonce: Data([2]), path: .current, now: timestamp, uptime: 103).status, .invalid)
        XCTAssertEqual(mailbox.process(req, nonce: Data([3]), path: .current, now: timestamp, uptime: 104), page)
        let manual = HandoffRequest(op: "receive", ts: timestamp)
        XCTAssertEqual(mailbox.process(manual, nonce: Data([4]), path: .receive, now: timestamp, uptime: 105).status, .empty)
        mailbox.publish(nil, uptime: 106)
        XCTAssertEqual(mailbox.process(req, nonce: Data([5]), path: .current, now: timestamp, uptime: 107).status, .empty)
        mailbox.publish(regular, uptime: 108)
        XCTAssertEqual(mailbox.process(req, nonce: Data([6]), path: .current, now: timestamp, uptime: 409).status, .empty)
    }

    func testKeyReplayLedgerAndPermissionsSurviveRestart() throws {
        let base = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: base) }
        let req = HandoffRequest(op: "send", ts: timestamp, url: androidPage)
        let nonce = Data(repeating: 3, count: 12)
        let firstKey: Data
        do {
            let store = try PairingStore(directory: base)
            XCTAssertThrowsError(try PairingStore(directory: base))
            var state = try store.load()
            firstKey = state.keyData
            let mailbox = HandoffMailbox(ledger: state.ledger)
            mailbox.persist = { ledger in
                state.ledger = ledger
                return (try? store.save(state)) != nil
            }
            XCTAssertEqual(mailbox.process(req, nonce: nonce, path: .send, now: timestamp).status, .ok)
            let attributes = try FileManager.default.attributesOfItem(atPath: base.appendingPathComponent("pairing.json").path)
            XCTAssertEqual(attributes[.posixPermissions] as? NSNumber, NSNumber(value: 0o600))
        }
        let restarted = try PairingStore(directory: base)
        let state = try restarted.load()
        XCTAssertEqual(state.keyData, firstKey)
        let mailbox = HandoffMailbox(ledger: state.ledger)
        XCTAssertNil(mailbox.received)
        XCTAssertEqual(mailbox.process(req, nonce: nonce, path: .send, now: timestamp).status, .invalid)
    }

    func testExpiryClockWindowAndValidation() throws {
        let mailbox = HandoffMailbox()
        let req = HandoffRequest(op: "receive", ts: timestamp)
        let page = try XCTUnwrap(HandoffPage(macPage, title: String(repeating: "abcd", count: 200)))
        XCTAssertEqual(page.title.utf8.count, 512)
        XCTAssertTrue(mailbox.queue(page, uptime: 100))
        XCTAssertFalse(mailbox.queue(page, uptime: 101))
        XCTAssertEqual(mailbox.process(req, nonce: Data([1]), path: .receive, now: timestamp, uptime: 700).status, .empty)
        XCTAssertEqual(mailbox.process(req, nonce: Data([2]), path: .receive, now: timestamp + 121, uptime: 701).status, .invalid)
        XCTAssertNil(HandoffPage("javascript:alert(1)", title: nil))
        XCTAssertNil(HandoffPage("https://example.com@evil.example/path", title: nil))
        XCTAssertNil(HandoffPage("https://example.com/foo bar", title: nil))
        XCTAssertNil(HandoffPage("https://example.com:65536/", title: nil))
        XCTAssertNil(HandoffPage("https://example.com/" + String(repeating: "é", count: 1000), title: nil))
        let bad = HandoffRequest(op: "send", ts: timestamp, url: "file:///tmp/test")
        XCTAssertEqual(mailbox.process(bad, nonce: Data([3]), path: .send, now: timestamp).status, .invalid)
    }

    private func request(_ body: HandoffRequest, path: HandoffPath, codec: HandoffCodec) throws -> Data {
        let box = try AES.GCM.seal(JSONEncoder().encode(body), using: codec.key, authenticating: codec.requestAAD(path))
        return Data(try XCTUnwrap(box.combined).base64URL.utf8)
    }

    private func decode(_ body: Data, for request: Data, path: HandoffPath, codec: HandoffCodec) throws -> HandoffResponse {
        let nonce = try XCTUnwrap(Data(base64URL: request)).prefix(12)
        let box = try AES.GCM.SealedBox(combined: try XCTUnwrap(Data(base64URL: body)))
        let clear = try AES.GCM.open(box, using: codec.key, authenticating: codec.responseAAD(path, nonce: nonce))
        return try JSONDecoder().decode(HandoffResponse.self, from: clear)
    }

    private func exchange(_ value: HandoffRequest, path: HandoffPath, port: UInt16,
                          codec: HandoffCodec) async throws -> HandoffResponse {
        let body = try request(value, path: path, codec: codec)
        let result = try await post(body, path: path, port: port)
        XCTAssertEqual(result.status, 200)
        return try decode(result.body, for: body, path: path, codec: codec)
    }

    private func post(_ body: Data, path: HandoffPath, port: UInt16) async throws -> (body: Data, status: Int) {
        let url = try XCTUnwrap(URL(string: "http://127.0.0.1:\(port)\(path.rawValue)"))
        var req = URLRequest(url: url, timeoutInterval: 3)
        req.httpMethod = "POST"
        req.setValue("text/plain", forHTTPHeaderField: "Content-Type")
        req.httpBody = body
        let config = URLSessionConfiguration.ephemeral
        config.connectionProxyDictionary = [:]
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }
        let (returnedBody, response) = try await session.data(for: req)
        return (returnedBody, try XCTUnwrap((response as? HTTPURLResponse)?.statusCode))
    }
}
