import AppKit
import Darwin
import Foundation
import SwiftUI

@main
enum SearchHandoffMain {
    static func main() {
        let arguments = Array(CommandLine.arguments.dropFirst())
        if arguments.contains("--native-host") {
            NativeHandoffHost().run()
        } else if arguments.contains("--headless") {
            runHeadless(arguments)
        } else {
            SearchHandoffApp.main()
        }
    }

    private static func runHeadless(_ arguments: [String]) {
        func value(after option: String) -> String? {
            guard let index = arguments.firstIndex(of: option), index + 1 < arguments.count else { return nil }
            return arguments[index + 1]
        }
        let host = value(after: "--host") ?? LocalIPv4.availableAddresses().first
        let port = UInt16(value(after: "--port") ?? String(defaultPort))
        let send = value(after: "--send")
        let page = send.flatMap { HandoffPage($0, title: value(after: "--title")) }
        let current = value(after: "--current").flatMap { HandoffPage($0, title: value(after: "--title")) }
        let expected = value(after: "--expect-url")
        guard let host, let port, send == nil || page != nil,
              let server = try? HandoffServer(host: host, port: port, loopback: true) else {
            fputs("Unable to start Search Handoff with these options.\n", stderr)
            exit(1)
        }
        server.didListen = { code in
            if let current { server.publish(current) }
            if let page {
                server.submit(page) { accepted in
                    guard accepted else { exit(1) }
                    puts(code)
                    fflush(stdout)
                }
            } else {
                puts(code)
                fflush(stdout)
            }
        }
        server.didFail = {
            fputs("Search Handoff could not listen on that address.\n", stderr)
            exit(1)
        }
        if let expected {
            server.didChangeIncoming = { page in
                guard let page, page.url.absoluteString == expected else { return }
                server.takeIncoming { received in
                    guard received != nil else { return }
                    puts("received expected URL")
                    fflush(stdout)
                }
            }
        }
        server.start()
        RunLoop.main.run()
    }
}

private struct SearchHandoffApp: App {
    @StateObject private var model = HandoffModel()

    var body: some Scene {
        WindowGroup("Search Handoff") {
            HandoffView(model: model)
                .frame(minWidth: 430, idealWidth: 495)
        }
        .commands {
            CommandGroup(replacing: .newItem) {}
        }
    }
}

private final class HandoffModel: ObservableObject {
    @Published var link = ""
    @Published var pairingCode = ""
    @Published var incoming: HandoffPage?
    @Published private(set) var codeImage: NSImage?
    @Published var note = "Starting local connection…"
    @Published var sending = false
    @Published private(set) var automatic = UserDefaults.standard.bool(forKey: automaticPreference)
    @Published private(set) var automaticNote = ""
    @Published private(set) var switchingAddress = false
    @Published var revealCode = false
    @Published var confirmDisconnect = false
    @Published private(set) var disconnecting = false
    @Published var addresses: [String] = []
    @Published private(set) var listeningAddress: String?
    private var server: HandoffServer?
    private var store: PairingStore?
    private let watcher = ActiveSearchWatcher()

    init() {
        do {
            store = try PairingStore()
        } catch {
            note = "Couldn’t open the local pairing store. Close any other copy of Search Handoff and try again."
            return
        }
        watcher.publish = { [weak self] page in self?.server?.publish(page) }
        watcher.permissionDenied = { [weak self] in
            self?.setAutomatic(false)
            self?.automaticNote = "Allow Search Handoff to control Search in Privacy & Security → Automation, then enable automatic sharing again."
        }
        refreshAddresses()
        start(at: addresses.first)
    }

    func refreshAddresses() {
        addresses = LocalIPv4.availableAddresses()
    }

    func start(at address: String?) {
        guard let store else { return }
        guard let address else {
            note = "Connect the Mac and Android phone to the same Wi‑Fi network, then choose a local address."
            return
        }
        guard address != listeningAddress, !switchingAddress else { return }
        if let server {
            switchingAddress = true
            self.server = nil
            pairingCode = ""
            listeningAddress = nil
            incoming = nil
            server.stop { [weak self] in
                self?.switchingAddress = false
                self?.start(at: address)
            }
            return
        }
        guard let listener = try? HandoffServer(host: address, port: defaultPort, store: store) else {
            note = "Couldn’t start Handoff at this address."
            return
        }
        server = listener
        pairingCode = ""
        listeningAddress = address
        note = "Starting local connection…"
        incoming = nil
        listener.didListen = { [weak self, weak listener] code in
            guard let self, self.server === listener else { return }
            self.pairingCode = code
            self.codeImage = HandoffQR.image(for: code).map {
                NSImage(cgImage: $0, size: NSSize(width: $0.width, height: $0.height))
            }
            self.watcher.setEnabled(self.automatic)
            self.note = "Pair your Android phone with the code below."
        }
        listener.didFail = { [weak self, weak listener] in
            guard let self, self.server === listener else { return }
            self.listeningAddress = nil
            self.note = "Couldn’t listen at this address. Check the network and choose an address again."
            self.server = nil
        }
        listener.didChangeIncoming = { [weak self, weak listener] page in
            guard let self, self.server === listener, self.incoming != page else { return }
            self.incoming = page
            if page != nil {
                NSApp.requestUserAttention(.informationalRequest)
            }
        }
        listener.didDeliverOutgoing = { [weak self, weak listener] in
            guard let self, self.server === listener else { return }
            self.note = "Page delivered to Search for Android."
        }
        listener.start()
    }

    func setAutomatic(_ enabled: Bool) {
        automatic = enabled
        UserDefaults.standard.set(enabled, forKey: automaticPreference)
        automaticNote = ""
        watcher.setEnabled(enabled && server != nil)
    }

    func copyPairing() {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(pairingCode, forType: .string)
        note = "Pairing code copied. Paste it into Handoff in Search for Android."
    }

    func disconnectPhones() {
        guard let server, !disconnecting else { return }
        disconnecting = true
        server.resetPairing { [weak self] success in
            guard let self else { return }
            self.disconnecting = false
            self.note = success
                ? "All Android phones disconnected. Use the new code to pair again."
                : "Couldn’t disconnect Android phones."
        }
    }

    func sendLink() {
        send(link.trimmingCharacters(in: .whitespacesAndNewlines), title: nil, clearLink: true)
    }

    func sendCurrentTab() {
        guard NSWorkspace.shared.runningApplications.contains(where: { $0.bundleIdentifier == searchIdentifier }) else {
            note = "Open a page in Search first."
            return
        }
        let source = """
        with timeout of 5 seconds
            tell application id "\(searchIdentifier)"
                if (count of windows) is 0 then return missing value
                set activePage to current tab of front window
                if activePage is missing value then return missing value
                return {URL of activePage, name of activePage}
            end tell
        end timeout
        """
        var details: NSDictionary?
        let tab = NSAppleScript(source: source)?.executeAndReturnError(&details)
        guard let address = tab?.atIndex(1)?.stringValue else {
            if details?[NSAppleScript.errorNumber] as? Int == -1743 {
                note = "Allow Search Handoff to control Search in Privacy & Security → Automation."
            } else {
                note = "Open an ordinary web page in the front Search window to send it."
            }
            return
        }
        send(address, title: tab?.atIndex(2)?.stringValue, clearLink: false)
    }

    private func send(_ address: String, title: String?, clearLink: Bool) {
        guard let page = HandoffPage(address, title: title) else {
            note = "Enter an HTTP or HTTPS web address."
            return
        }
        guard let server else { return }
        sending = true
        server.submit(page) { [weak self] accepted in
            guard let self else { return }
            self.sending = false
            if accepted && clearLink { self.link = "" }
            self.note = accepted
                ? "Page ready. Check for a tab from Mac in Search for Android."
                : "A page is already waiting. Receive it on Android first."
        }
    }

    func takeIncoming(open: Bool) {
        server?.takeIncoming { [weak self] page in
            guard open, let page else { return }
            openHandoffPage(page) { self?.note = "The Mac couldn’t open the page." }
        }
    }
}

private struct HandoffView: View {
    @ObservedObject var model: HandoffModel

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            GroupBox("Pair with Android") {
                VStack(alignment: .leading, spacing: 9) {
                    HStack {
                        Button("Copy pairing code", action: model.copyPairing)
                            .disabled(model.pairingCode.isEmpty || model.disconnecting)
                        Button(model.revealCode ? "Hide code" : "Show code") {
                            model.revealCode.toggle()
                        }
                        .disabled(model.pairingCode.isEmpty || model.disconnecting)
                        Spacer()
                        Button {
                            model.confirmDisconnect = true
                        } label: {
                            Label("Disconnect Android phones…", systemImage: "xmark")
                                .labelStyle(.iconOnly)
                        }
                        .help("Disconnect Android phones")
                        .disabled(model.pairingCode.isEmpty || model.disconnecting)
                    }
                    if model.revealCode && !model.pairingCode.isEmpty {
                        HStack(alignment: .top, spacing: 15) {
                            if let codeImage = model.codeImage {
                                Image(nsImage: codeImage)
                                    .interpolation(.none)
                                    .padding(16)
                                    .background(Color.white)
                                    .cornerRadius(8)
                                    .accessibilityLabel("Pairing QR code")
                            }
                            VStack(alignment: .leading, spacing: 7) {
                                Text("Scan the QR code with your phone to open Search. You can also enter the code manually.")
                                    .foregroundStyle(.secondary)
                                Text(model.pairingCode).font(.system(.caption, design: .monospaced))
                                    .textSelection(.enabled)
                            }
                        }
                    }
                    HStack {
                        Text(model.listeningAddress ?? "No local connection")
                            .foregroundStyle(.secondary)
                        Spacer()
                        Menu("Network address") {
                            ForEach(model.addresses, id: \.self) { address in
                                Button(address) { model.start(at: address) }
                            }
                            Button("Refresh addresses", action: model.refreshAddresses)
                        }
                        .disabled(model.switchingAddress || model.disconnecting)
                    }
                }
                .padding(6)
            }

            GroupBox("Send to Android") {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        TextField("Paste a web address", text: $model.link)
                            .onSubmit(model.sendLink)
                            .accessibilityLabel("Web address")
                        Button("Send", action: model.sendLink).disabled(model.link.isEmpty)
                    }
                    Button("Send active Search tab", action: model.sendCurrentTab)
                    Toggle("Share active Search tab automatically",
                           isOn: Binding(get: { model.automatic }, set: model.setAutomatic))
                    Text("When enabled, share the address and title of the active regular tab from any Search profile while Search is in front.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                    if !model.automaticNote.isEmpty {
                        Text(model.automaticNote).font(.caption).foregroundStyle(.secondary)
                    }
                }
                .padding(6)
                .disabled(model.pairingCode.isEmpty || model.sending || model.disconnecting)
            }

            GroupBox("From Android") {
                HStack {
                    if let page = model.incoming {
                        VStack(alignment: .leading, spacing: 3) {
                            if !page.title.isEmpty {
                                Text(page.title).lineLimit(1)
                            }
                            Text(page.url.absoluteString)
                                .lineLimit(1)
                                .truncationMode(.tail)
                                .foregroundStyle(.secondary)
                                .help(page.url.absoluteString)
                        }
                        Spacer()
                        Button("Discard") { model.takeIncoming(open: false) }
                        Button("Open in Search") { model.takeIncoming(open: true) }
                    } else {
                        Text("No page received").foregroundStyle(.secondary)
                        Spacer()
                    }
                }
                .padding(6)
            }

            Text(model.note)
                .font(.callout)
                .foregroundStyle(.secondary)
                .frame(minHeight: 34, alignment: .topLeading)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(20)
        .alert("Disconnect all Android phones?", isPresented: $model.confirmDisconnect) {
            Button("Cancel", role: .cancel) {}
            Button("Disconnect", role: .destructive, action: model.disconnectPhones)
        } message: {
            Text("Pending pages will be cleared. Each phone will need the new pairing code to connect again.")
        }
    }
}
