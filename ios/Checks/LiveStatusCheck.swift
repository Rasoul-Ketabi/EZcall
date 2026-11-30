import Foundation

@main
enum LiveStatusCheck {
    static func main() throws {
        let connected = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83,
                                       internetEnabled: false, hotspotEnabled: true)
        precondition(connected.batteryPercent == 83 && connected.internetEnabled == false && connected.hotspotEnabled == true)

        let disconnected = RelayLiveState(isConnected: false, bluetooth: .off, batteryPercent: 83,
                                          internetEnabled: true, hotspotEnabled: true)
        precondition(disconnected.batteryPercent == nil && disconnected.internetEnabled == nil && disconnected.hotspotEnabled == nil)
        precondition(disconnected.bluetooth == .off)

        let unreported = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83,
                                        internetEnabled: nil, hotspotEnabled: nil)
        precondition(unreported.internetEnabled == nil && unreported.hotspotEnabled == nil)
        let previousBuild = Data(#"{"isConnected":true,"bluetooth":"on","batteryPercent":83,"internetEnabled":true}"#.utf8)
        let restored = try JSONDecoder().decode(RelayLiveState.self, from: previousBuild)
        precondition(restored.batteryPercent == 83 && restored.hotspotEnabled == nil)
        let decoded = try JSONDecoder().decode(RelayLiveState.self, from: JSONEncoder().encode(connected))
        precondition(decoded == connected)

        let normal = "group.app.xcall.relay"
        precondition(WidgetConnection.groupIdentifiers(bundleID: "app.xcall.relay.widgets", configured: normal) == [normal])
        for bundleID in ["app.xcall.relay.TEAM", "app.xcall.relay.TEAM.widgets"] {
            precondition(WidgetConnection.groupIdentifiers(bundleID: bundleID, configured: normal) ==
                         ["group.app.xcall.relay.TEAM", normal])
        }
    }
}
