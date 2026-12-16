import CryptoKit
import Darwin
import Foundation

struct ReplayLedger: Codable {
    var nonces: [Data: Int64] = [:]
    var latestWallClock: Int64 = 0
}

struct PairingState: Codable {
    var keyData: Data
    var ledger = ReplayLedger()

    init() {
        keyData = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
    }

    var codec: HandoffCodec {
        HandoffCodec(key: SymmetricKey(data: keyData))
    }
}

final class PairingStore {
    private let directory: URL
    private let lock: Int32
    private var stateURL: URL { directory.appendingPathComponent("pairing.json") }

    init(directory: URL? = nil) throws {
        if let directory {
            self.directory = directory
        } else {
            let support = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                                       appropriateFor: nil, create: true)
            self.directory = support.appendingPathComponent("Search Handoff", isDirectory: true)
        }

        guard mkdir(self.directory.path, 0o700) == 0 || errno == EEXIST else {
            throw CocoaError(.fileWriteNoPermission)
        }
        var info = stat()
        guard lstat(self.directory.path, &info) == 0,
              info.st_uid == geteuid(), info.st_mode & S_IFMT == S_IFDIR,
              info.st_mode & 0o077 == 0 else { throw CocoaError(.fileReadNoPermission) }

        let lockURL = self.directory.appendingPathComponent("pairing.lock")
        let descriptor = open(lockURL.path, O_RDWR | O_CREAT | O_NOFOLLOW | O_CLOEXEC, 0o600)
        guard descriptor >= 0 else { throw CocoaError(.fileWriteNoPermission) }
        guard flock(descriptor, LOCK_EX | LOCK_NB) == 0 else {
            close(descriptor)
            throw CocoaError(.fileLocking)
        }
        lock = descriptor
    }

    deinit {
        close(lock)
    }

    func load() throws -> PairingState {
        var info = stat()
        if lstat(stateURL.path, &info) != 0, errno == ENOENT {
            let state = PairingState()
            try save(state)
            return state
        }

        guard info.st_uid == geteuid(), info.st_mode & S_IFMT == S_IFREG,
              info.st_mode & 0o077 == 0, info.st_size <= 200_000 else { throw CocoaError(.fileReadNoPermission) }
        let decoded = try JSONDecoder().decode(PairingState.self, from: Data(contentsOf: stateURL))
        guard decoded.keyData.count == 32, decoded.ledger.nonces.count <= 2_048,
              decoded.ledger.nonces.keys.allSatisfy({ $0.count == 12 }) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return decoded
    }

    func save(_ state: PairingState) throws {
        let data = try JSONEncoder().encode(state)
        var path = Array(directory.appendingPathComponent(".pairing.XXXXXX").path.utf8CString)
        let descriptor = mkstemp(&path)
        guard descriptor >= 0 else { throw CocoaError(.fileWriteNoPermission) }
        let temp = String(cString: path)
        defer { unlink(temp) }
        let handle = FileHandle(fileDescriptor: descriptor, closeOnDealloc: true)
        try handle.write(contentsOf: data)
        try handle.synchronize()
        try handle.close()
        guard rename(temp, stateURL.path) == 0 else { throw CocoaError(.fileWriteUnknown) }
    }
}
