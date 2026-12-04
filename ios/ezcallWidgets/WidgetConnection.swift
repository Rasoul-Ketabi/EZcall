import Foundation
#if os(iOS)
import CoreFoundation
import Darwin
import UserNotifications
import WidgetKit
#endif

enum WidgetConnection {
    static let kind = "ezcall.calls"
    static let hotspotControlKind = "ezcall.hotspot"

    struct ActivityCounts: Codable, Equatable, Sendable {
        var unreadMessages = 0
        var newCalls = 0
    }

    struct Snapshot: Codable, Equatable, Sendable {
        let status: RelayLiveState
        var activity = ActivityCounts()
        var pairingID: String?
        var lastPhoneValues: [String: Bool]?

        static func decode(_ data: Data) throws -> Self {
            let decoder = JSONDecoder()
            if let current = try? decoder.decode(Self.self, from: data) { return current }
            return Self(status: try decoder.decode(RelayLiveState.self, from: data))
        }

        func needsWidgetReload(since previous: Self?) -> Bool {
            previous?.status.isConnected != status.isConnected ||
            previous?.status.batteryPercent != status.batteryPercent ||
            previous?.status.hotspotEnabled != status.hotspotEnabled ||
            previous?.status.internetEnabled != status.internetEnabled ||
            previous?.status.signalLevels != status.signalLevels ||
            previous?.status.phoneControls != status.phoneControls ||
            previous?.activity != activity ||
            previous?.pairingID != pairingID
        }
    }

    struct PhoneRequests: Codable, Equatable, Sendable {
        struct Request: Codable, Equatable, Sendable {
            var id = UUID()
            let enabled: Bool
            var failed = false
        }

        let pairingID: String
        private(set) var requests = [String: Request]()

        mutating func enqueue(_ tool: String, enabled: Bool) {
            guard requests[tool]?.failed != false || requests[tool]?.enabled != enabled else { return }
            requests[tool] = Request(enabled: enabled)
        }

        mutating func finish(_ tool: String, request: Request, failed: Bool) {
            guard requests[tool]?.id == request.id else { return }
            if failed {
                requests[tool]?.failed = true
            } else {
                requests.removeValue(forKey: tool)
            }
        }
    }

    enum HistorySection: String, Sendable {
        case calls, messages
    }

    struct History: Codable, Equatable, Sendable {
        static let limit = 5

        struct Record: Codable, Equatable, Sendable {
            let token: String
            let title: String
            let detail: String
            let date: Date
            let canCall: Bool
            let canMessage: Bool
        }

        let calls: [Record]
        let messages: [Record]

        func record(at position: Int, in section: HistorySection) -> Record? {
            let records = section == .calls ? calls : messages
            return records.indices.contains(position) ? records[position] : nil
        }

        static func allowsPreviews(authorized: Bool, always: Bool) -> Bool {
            authorized && always
        }
    }

    struct HistoryAction: Equatable, Sendable {
        enum Kind: String, Sendable { case call, message }
        private static let scheme = "app.xcall.relay.widget"
        let kind: Kind
        let section: HistorySection
        let token: String

        init(kind: Kind, section: HistorySection, token: String) {
            self.kind = kind
            self.section = section
            self.token = token
        }

        init?(kind: String, section: String, token: String) {
            guard let kind = Kind(rawValue: kind), let section = HistorySection(rawValue: section),
                  section == .calls || kind == .message,
                  token.utf8.count == 44, Data(base64Encoded: token)?.count == 32 else { return nil }
            self.init(kind: kind, section: section, token: token)
        }

        init?(url: URL) {
            guard url.absoluteString.utf8.count <= 256,
                  let parts = URLComponents(url: url, resolvingAgainstBaseURL: false),
                  parts.scheme == Self.scheme, parts.host == "history",
                  parts.user == nil, parts.password == nil, parts.port == nil,
                  parts.path.isEmpty, parts.fragment == nil,
                  let query = parts.queryItems, query.count == 3,
                  query[0].name == "action", let verb = query[0].value,
                  query[1].name == "section", let list = query[1].value,
                  query[2].name == "id", let token = query[2].value else { return nil }
            // An older widget snapshot may still link to Reply until WidgetKit refreshes it.
            self.init(kind: verb == "reply" && list == HistorySection.messages.rawValue ? "message" : verb,
                      section: list, token: token)
        }

        var url: URL {
            var parts = URLComponents()
            parts.scheme = Self.scheme
            parts.host = "history"
            parts.queryItems = [.init(name: "action", value: kind.rawValue),
                                .init(name: "section", value: section.rawValue),
                                .init(name: "id", value: token)]
            return parts.url!
        }

        var fallbackURL: URL {
            URL(string: "\(Self.scheme)://\(kind == .call ? "calls" : "messages")")!
        }
    }

    static func groupIdentifiers(bundleID: String?, configured: String?) -> [String] {
        // iLoader derives the shared group from the re-signed app ID.
        let appID = bundleID.map { $0.hasSuffix(".widgets") ? String($0.dropLast(".widgets".count)) : $0 }
        let derived = appID.map { "group.\($0)" }
        return [derived, configured == derived ? nil : configured].compactMap { $0 }
    }

#if os(iOS)
    private static let container: URL? = {
        let bundle = Bundle.main
        let candidates = groupIdentifiers(bundleID: bundle.bundleIdentifier,
                                          configured: bundle.object(forInfoDictionaryKey: "EzcallWidgetGroup") as? String)
        return candidates.lazy.compactMap { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) }.first
    }()
    private static let snapshotFile = container?.appendingPathComponent("relay-status.json")
    private static let historyFile = container?.appendingPathComponent("widget-history.json")
    private static let phoneRequestsFile = container?.appendingPathComponent("widget-phone-requests.json")
    static let phoneRequestsChanged = CFNotificationName("app.xcall.widget.phoneRequests" as CFString)

    static var snapshot: RelayLiveState? { current?.status }

    static var current: Snapshot? {
        guard let snapshotFile, let data = try? Data(contentsOf: snapshotFile) else { return nil }
        return try? Snapshot.decode(data)
    }

    static var history: History? {
        guard let historyFile, let data = try? Data(contentsOf: historyFile) else { return nil }
        return try? JSONDecoder().decode(History.self, from: data)
    }

    static func phoneRequests(for pairingID: String?) -> PhoneRequests? {
        guard let pairingID, let phoneRequestsFile,
              let data = try? Data(contentsOf: phoneRequestsFile),
              let queue = try? JSONDecoder().decode(PhoneRequests.self, from: data),
              queue.pairingID == pairingID else { return nil }
        return queue
    }

    static func updatePhoneRequests(for pairingID: String, _ update: (inout PhoneRequests) -> Void) throws -> Bool {
        guard let container, let phoneRequestsFile else { throw CocoaError(.fileNoSuchFile) }
        // The app and widget may both write the queue. Lock the separate file across atomic replacements.
        let descriptor = open(container.appendingPathComponent("widget-phone-requests.lock").path, O_CREAT | O_RDWR, 0o600)
        guard descriptor >= 0 else { throw CocoaError(.fileWriteUnknown) }
        defer { close(descriptor) }
        guard flock(descriptor, LOCK_EX) == 0 else { throw CocoaError(.fileWriteUnknown) }
        defer { flock(descriptor, LOCK_UN) }
        guard current?.pairingID == pairingID else { throw CocoaError(.fileWriteNoPermission) }
        let previous = phoneRequests(for: pairingID)
        var queue = previous ?? PhoneRequests(pairingID: pairingID)
        update(&queue)
        guard queue != previous else { return false }
        try JSONEncoder().encode(queue).write(to: phoneRequestsFile,
                                              options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        return true
    }

    static func allowsPreviews(_ settings: UNNotificationSettings) -> Bool {
        History.allowsPreviews(authorized: settings.authorizationStatus == .authorized,
                               always: settings.showPreviewsSetting == .always)
    }

    #if !EZCALL_WIDGET
    @MainActor
    static func reloadHomePhoneTools() {
        WidgetCenter.shared.reloadTimelines(ofKind: kind)
    }

    @MainActor
    static func reloadHomeWidgetAfterUpdate() {
        guard let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String else { return }
        let defaults = UserDefaults.standard
        let key = "ezcall.homeWidgetReloadedBuild"
        guard defaults.string(forKey: key) != build else { return }
        WidgetCenter.shared.reloadTimelines(ofKind: kind)
        defaults.set(build, forKey: key)
    }

    @MainActor
    static func publishHistory(_ newHistory: History?) {
        guard let historyFile else { return }
        do {
            if let newHistory {
                guard history != newHistory else { return }
                try JSONEncoder().encode(newHistory).write(to: historyFile, options: [.atomic, .completeFileProtection])
            } else {
                guard FileManager.default.fileExists(atPath: historyFile.path) else { return }
                try FileManager.default.removeItem(at: historyFile)
            }
            WidgetCenter.shared.reloadTimelines(ofKind: kind)
        } catch {
            NSLog("Could not update the shared widget history")
        }
    }

    @MainActor
    static func publish(_ newSnapshot: Snapshot) {
        guard let snapshotFile else { return }
        let previous = current
        var snapshot = newSnapshot
        if let scope = snapshot.pairingID {
            var values = previous?.pairingID == scope ? previous?.lastPhoneValues ?? [:] : [:]
            for tool in PhoneToolDestination.homeWidgetSwitches {
                if let value = tool.switchValue(in: snapshot.status) { values[tool.rawValue] = value }
            }
            snapshot.lastPhoneValues = values
        }
        guard previous != snapshot else { return }
        do {
            let state = snapshot.status
            let previousStatus = previous?.status
            let data = try JSONEncoder().encode(snapshot)
            try data.write(to: snapshotFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            if snapshot.needsWidgetReload(since: previous) {
                WidgetCenter.shared.reloadTimelines(ofKind: kind)
            }
            if #available(iOS 18, *), previousStatus?.hotspotEnabled != state.hotspotEnabled {
                ControlCenter.shared.reloadControls(ofKind: hotspotControlKind)
            }
            if #available(iOS 18, *), previousStatus?.batteryPercent != state.batteryPercent {
                ControlCenter.shared.reloadControls(ofKind: PhoneToolDestination.power.kind)
            }
            if #available(iOS 18, *) {
                for tool in PhoneToolDestination.switches where tool.switchValue(in: previousStatus) != tool.switchValue(in: state) {
                    ControlCenter.shared.reloadControls(ofKind: tool.kind)
                }
            }
        } catch {
            NSLog("Could not update the shared relay status")
        }
    }
    #endif
#endif
}
