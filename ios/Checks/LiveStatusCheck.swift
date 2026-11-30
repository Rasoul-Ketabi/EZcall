import Foundation

@main
enum LiveStatusCheck {
    static func main() throws {
        let connected = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83, internetEnabled: false)
        precondition(connected.batteryPercent == 83 && connected.internetEnabled == false)

        let disconnected = RelayLiveState(isConnected: false, bluetooth: .off, batteryPercent: 83, internetEnabled: true)
        precondition(disconnected.batteryPercent == nil && disconnected.internetEnabled == nil)
        precondition(disconnected.bluetooth == .off)

        let unreported = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83, internetEnabled: nil)
        precondition(unreported.internetEnabled == nil)
        let decoded = try JSONDecoder().decode(RelayLiveState.self, from: JSONEncoder().encode(connected))
        precondition(decoded == connected)
    }
}
