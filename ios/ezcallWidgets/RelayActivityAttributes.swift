#if os(iOS)
import ActivityKit

@available(iOS 16.1, *)
struct RelayActivityAttributes: ActivityAttributes {
    typealias ContentState = RelayLiveState
}
#endif

struct RelayLiveState: Codable, Hashable, Sendable {
    enum Bluetooth: String, Codable, Sendable {
        case on, off, unknown
    }

    enum CallTransport: String, Codable, Hashable, Sendable {
        case wifi, bluetooth

        func canReplaceWiFi(after elapsed: Duration?) -> Bool {
            self == .wifi || elapsed.map { $0 >= .milliseconds(350) } != false
        }
    }

    struct PhoneControls: Codable, Hashable, Sendable {
        let internet: Bool?
        let mobileData: Bool?
        let bluetoothTethering: Bool?
        let airplane: Bool?
        let finding: Bool?
        let ringer: Bool?
    }

    let isConnected: Bool
    let bluetooth: Bluetooth
    let batteryPercent: Int?
    let internetEnabled: Bool?
    let hotspotEnabled: Bool?
    let wifiEnabled: Bool?
    let phoneControls: PhoneControls?
    let callTransport: CallTransport?
    private let cellularSignals: [Int?]?

    var showsHotspot: Bool { isConnected && hotspotEnabled == true }

    var signalLevels: [Int?] {
        guard isConnected else { return [] }
        return (cellularSignals ?? []).prefix(8).map { level in
            level.flatMap { (0...4).contains($0) ? $0 : nil }
        }
    }

    init(isConnected: Bool, bluetooth: Bluetooth, batteryPercent: Int?, internetEnabled: Bool?,
         hotspotEnabled: Bool?, wifiEnabled: Bool? = nil, cellularSignals: [Int?]? = nil, phoneControls: PhoneControls? = nil,
         callTransport: CallTransport? = nil) {
        self.isConnected = isConnected
        self.bluetooth = bluetooth
        self.batteryPercent = isConnected ? batteryPercent : nil
        self.internetEnabled = isConnected ? internetEnabled : nil
        self.hotspotEnabled = isConnected ? hotspotEnabled : nil
        self.wifiEnabled = isConnected ? wifiEnabled : nil
        self.cellularSignals = isConnected ? cellularSignals : nil
        self.phoneControls = isConnected ? phoneControls : nil
        self.callTransport = isConnected ? callTransport : nil
    }
}
