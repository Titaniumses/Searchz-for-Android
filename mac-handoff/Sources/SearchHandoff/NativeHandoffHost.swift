import AppKit
import CoreImage
import CoreImage.CIFilterBuiltins
import Darwin
import Foundation

enum HandoffQR {
    static func image(for code: String) -> CGImage? {
        guard let link = HandoffCodec.pairingLink(from: code) else { return nil }
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(link.utf8)
        guard let result = filter.outputImage,
              let modules = CIContext().createCGImage(result, from: result.extent) else { return nil }
        let scale = 4
        let border = 4 * scale
        let width = modules.width * scale
        let height = modules.height * scale
        let size = CGRect(x: 0, y: 0, width: width + 2 * border, height: height + 2 * border)
        guard let bitmap = CGContext(data: nil, width: Int(size.width), height: Int(size.height),
                                     bitsPerComponent: 8, bytesPerRow: 0,
                                     space: CGColorSpaceCreateDeviceRGB(),
                                     bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
        bitmap.setFillColor(NSColor.white.cgColor)
        bitmap.fill(size)
        bitmap.interpolationQuality = .none
        bitmap.draw(modules, in: CGRect(x: border, y: border, width: width, height: height))
        return bitmap.makeImage()
    }

    static func pngBase64(for code: String) -> String? {
        guard let image = image(for: code) else { return nil }
        return NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:])?.base64EncodedString()
    }
}

func openHandoffPage(_ page: HandoffPage, onFailure: @escaping () -> Void) {
    if let search = NSWorkspace.shared.urlForApplication(withBundleIdentifier: searchIdentifier) {
        NSWorkspace.shared.open([page.url], withApplicationAt: search, configuration: .init()) { _, error in
            if error != nil { DispatchQueue.main.async(execute: onFailure) }
        }
    } else if !NSWorkspace.shared.open(page.url) {
        onFailure()
    }
}

final class NativeHandoffHost {
    private let watcher = ActiveSearchWatcher()
    private var server: HandoffServer?
    private var code: String?
    private var qrPng: String?
    private var incoming: HandoffPage?
    private var automatic = UserDefaults.standard.bool(forKey: automaticPreference)
    private var note = "Starting local connection…"
    private var reason: String? = "starting"
    private var lastStart: TimeInterval = -10

    func run() {
        watcher.publish = { [weak self] page in self?.server?.publish(page) }
        watcher.permissionDenied = { [weak self] in
            self?.setAutomatic(false)
            self?.note = "Allow Search Handoff automation in Privacy & Security → Automation."
            self?.reason = "automation"
        }
        startListener()
        DispatchQueue.global(qos: .utility).async { self.readMessages() }
        let keepAlive = Port()
        RunLoop.main.add(keepAlive, forMode: .default)
        RunLoop.main.run()
    }

    private func startListener() {
        let now = ProcessInfo.processInfo.systemUptime
        guard server == nil, now - lastStart >= 2 else { return }
        lastStart = now
        guard let host = LocalIPv4.availableAddresses().first else {
            note = "Connect this Mac to the same local network as your phone."
            reason = "network"
            return
        }
        guard let store = try? PairingStore(),
              let server = try? HandoffServer(host: host, port: defaultPort, store: store) else {
            note = "Couldn’t open the local pairing store. Restart Search and reopen the extension."
            reason = "pairStore"
            return
        }
        self.server = server
        reason = "starting"
        server.didListen = { [weak self] code in
            guard let self else { return }
            self.code = code
            self.qrPng = HandoffQR.pngBase64(for: code)
            self.note = "Pair your Android phone with the code below."
            self.reason = nil
            self.watcher.setEnabled(self.automatic)
        }
        server.didChangeIncoming = { [weak self] page in self?.incoming = page }
        server.didFail = { [weak self] in
            self?.code = nil
            self?.qrPng = nil
            self?.watcher.setEnabled(false)
            self?.server = nil
            self?.note = "Couldn’t listen on the local network."
            self?.reason = "listener"
        }
        server.start()
    }

    private func setAutomatic(_ enabled: Bool) {
        automatic = enabled
        UserDefaults.standard.set(enabled, forKey: automaticPreference)
        watcher.setEnabled(enabled && code != nil)
    }

    private func handle(_ data: Data) {
        guard let message = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let id = message["id"], (id is String || id is NSNumber),
              let operation = message["op"] as? String else {
            write(["ok": false, "note": "Invalid extension message."])
            return
        }

        switch operation {
        case "status":
            if server == nil { startListener() }
            respond(id, ok: code != nil)
        case "setAutomatic":
            guard code != nil, let enabled = message["enabled"] as? Bool else {
                respond(id, ok: false)
                return
            }
            setAutomatic(enabled)
            reason = nil
            note = enabled
                ? "While Search is in front, the active regular tab from any Search profile can be shared with your paired Android device."
                : "Automatic sharing is off."
            respond(id, ok: true)
        case "reset":
            guard let server else { respond(id, ok: false); return }
            server.resetPairing { [weak self] ok in
                self?.note = ok ? "Pairing reset. Use the new code on your Android phone." : "Couldn’t reset pairing."
                self?.respond(id, ok: ok)
            }
        case "openIncoming", "dismissIncoming":
            guard let server else { respond(id, ok: false); return }
            server.takeIncoming { [weak self] page in
                guard let self else { return }
                if operation == "openIncoming", let page {
                    openHandoffPage(page) { [weak self] in self?.note = "Search couldn’t open the page." }
                }
                self.respond(id, ok: page != nil)
            }
        default:
            respond(id, ok: false)
        }
    }

    private func respond(_ id: Any, ok: Bool) {
        var state: [String: Any] = ["id": id, "ok": ok, "automatic": automatic, "note": note]
        state["code"] = code
        state["qrLink"] = code.flatMap(HandoffCodec.pairingLink(from:))
        state["qrPng"] = qrPng
        state["address"] = server?.host
        state["reason"] = reason
        if let incoming {
            state["incoming"] = ["url": incoming.url.absoluteString, "title": incoming.title]
        }
        write(state)
    }

    private func readMessages() {
        while let length = readExactly(4) {
            let count = length.enumerated().reduce(0) { $0 | (Int($1.element) << ($1.offset * 8)) }
            guard (1...8_192).contains(count), let data = readExactly(count) else { break }
            DispatchQueue.main.sync { handle(data) }
        }
        exit(0)
    }

    private func readExactly(_ count: Int) -> Data? {
        let handle = FileHandle.standardInput
        var data = Data()
        while data.count < count {
            guard let next = try? handle.read(upToCount: count - data.count), !next.isEmpty else { return nil }
            data.append(next)
        }
        return data
    }

    private func write(_ message: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: message), data.count <= 32_768 else { return }
        var count = UInt32(data.count).littleEndian
        var frame = Data(bytes: &count, count: 4)
        frame.append(data)
        try? FileHandle.standardOutput.write(contentsOf: frame)
    }
}
