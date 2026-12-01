#if os(iOS)
import ActivityKit

@available(iOS 16.1, *)
struct RelayActivityAttributes: ActivityAttributes {
    typealias ContentState = RelayLiveState
}
#endif

struct RelayLiveState: Codable, Hashable {
    enum Bluetooth: String, Codable {
        case on, off, unknown
    }

    let isConnected: Bool
    let bluetooth: Bluetooth
    let batteryPercent: Int?
    let internetEnabled: Bool?
    let hotspotEnabled: Bool?

    init(isConnected: Bool, bluetooth: Bluetooth, batteryPercent: Int?, internetEnabled: Bool?,
         hotspotEnabled: Bool?) {
        self.isConnected = isConnected
        self.bluetooth = bluetooth
        self.batteryPercent = isConnected ? batteryPercent : nil
        self.internetEnabled = isConnected ? internetEnabled : nil
        self.hotspotEnabled = isConnected ? hotspotEnabled : nil
    }
}
