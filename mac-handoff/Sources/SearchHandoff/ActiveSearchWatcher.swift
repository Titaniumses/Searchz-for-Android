import AppKit
import Darwin
import Foundation

let searchIdentifier = "com.officecommun.search"
let defaultPort: UInt16 = 47_638
let automaticPreference = "ShareActiveSearchTab"

final class ActiveSearchWatcher {
    private let workspace = NSWorkspace.shared
    private var focusObservation: NSKeyValueObservation?
    private var notifications: [NSObjectProtocol] = []
    private var timer: Timer?
    private var child: Process?
    private var timeout: DispatchWorkItem?
    private var searchPID: pid_t?
    private var sessionAvailable = true
    private var needsPermission = false
    private var enabled = false
    private var generation = 0
    private var optInGeneration = 0

    var publish: ((HandoffPage?) -> Void)?
    var permissionDenied: (() -> Void)?

    func setEnabled(_ enabled: Bool) {
        guard self.enabled != enabled else { return }
        self.enabled = enabled
        optInGeneration &+= 1
        if enabled {
            needsPermission = false
            focusObservation = workspace.observe(\.frontmostApplication, options: [.new]) { [weak self] _, _ in
                DispatchQueue.main.async { self?.checkFocus() }
            }
            observeSession()
            checkFocus()
        } else {
            focusObservation = nil
            let center = workspace.notificationCenter
            notifications.forEach { center.removeObserver($0) }
            notifications.removeAll()
            setPID(nil, clear: true)
        }
    }

    private func observeSession() {
        let center = workspace.notificationCenter
        for name in [NSWorkspace.sessionDidResignActiveNotification, NSWorkspace.willSleepNotification] {
            notifications.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                self?.sessionAvailable = false
                self?.setPID(nil, clear: true)
            })
        }
        for name in [NSWorkspace.sessionDidBecomeActiveNotification, NSWorkspace.didWakeNotification] {
            notifications.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                self?.sessionAvailable = true
                self?.checkFocus()
            })
        }
    }

    private func checkFocus() {
        if enabled, sessionAvailable, !needsPermission, let app = workspace.frontmostApplication,
           app.bundleIdentifier == searchIdentifier {
            setPID(app.processIdentifier, clear: app.processIdentifier != searchPID)
        } else {
            setPID(nil, clear: false)
        }
    }

    private func setPID(_ pid: pid_t?, clear: Bool) {
        guard searchPID != pid || clear else { return }
        generation &+= 1
        searchPID = pid
        timer?.invalidate()
        timer = nil
        if clear { publish?(nil) }
        guard pid != nil else { return }

        readTab()
        let timer = Timer(timeInterval: 3, repeats: true) { [weak self] _ in self?.readTab() }
        timer.tolerance = 0.3
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    private func readTab() {
        guard child == nil, enabled, !needsPermission, sessionAvailable,
              let pid = searchPID, workspace.frontmostApplication?.processIdentifier == pid else { return }
        let output = Pipe()
        let task = Process()
        task.executableURL = URL(fileURLWithPath: "/usr/bin/osascript")
        task.arguments = ["-e", Self.readActiveTab]
        task.standardOutput = output
        task.standardError = FileHandle.nullDevice
        let tick = generation
        let optIn = optInGeneration
        task.terminationHandler = { [weak self] task in
            let data = output.fileHandleForReading.readDataToEndOfFile()
            DispatchQueue.main.async { self?.finished(task, data: data, generation: tick, optIn: optIn) }
        }
        do {
            try task.run()
            child = task
            let timeout = DispatchWorkItem { [weak task] in
                if task?.isRunning == true { task?.terminate() }
            }
            self.timeout = timeout
            DispatchQueue.main.asyncAfter(deadline: .now() + 8, execute: timeout)
        } catch {
            publish?(nil)
        }
    }

    private func finished(_ task: Process, data: Data, generation: Int, optIn: Int) {
        timeout?.cancel()
        timeout = nil
        child = nil
        guard enabled, optIn == optInGeneration else { return }
        if data == Data("denied\n".utf8) {
            needsPermission = true
            setPID(nil, clear: true)
            permissionDenied?()
            return
        }
        guard self.generation == generation, let pid = searchPID,
              workspace.frontmostApplication?.processIdentifier == pid else { return }
        publish?(task.terminationStatus == 0 ? Self.parseTab(data) : nil)
    }

    static func parseTab(_ data: Data) -> HandoffPage? {
        guard let value = String(data: data, encoding: .utf8), value.hasPrefix("page\u{1e}") else { return nil }
        let fields = value.dropFirst("page\u{1e}".count).split(separator: "\u{1e}", maxSplits: 1,
                                                               omittingEmptySubsequences: false)
        guard fields.count == 2 else { return nil }
        return HandoffPage(String(fields[0]), title: String(fields[1]))
    }

    // Search's scripting dictionary returns missing value if its current tab is private.
    static let readActiveTab = """
    try
        with timeout of 3 seconds
            tell application id "\(searchIdentifier)"
                if (count of windows) is 0 then return "empty"
                set activePage to current tab of front window
                if activePage is missing value then return "empty"
                set address to URL of activePage
                if address is missing value then return "empty"
                if (count characters of address) > 4096 then return "empty"
                set pageTitle to name of activePage
            end tell
        end timeout
        if pageTitle is missing value then set pageTitle to ""
        if (count characters of pageTitle) > 512 then set pageTitle to characters 1 thru 512 of pageTitle as text
        set delimiter to character id 30
        return "page" & delimiter & address & delimiter & pageTitle
    on error number errorNumber
        if errorNumber is -1743 then return "denied"
        return "empty"
    end try
    """
}
