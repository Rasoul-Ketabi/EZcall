import Foundation

@main
enum LiveStatusCheck {
    static func main() throws {
        let connected = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83,
                                       internetEnabled: false, hotspotEnabled: true,
                                       cellularSignals: [4, 0, nil, -1, 5])
        precondition(connected.batteryPercent == 83 && connected.internetEnabled == false && connected.hotspotEnabled == true)
        precondition(connected.showsHotspot && connected.signalLevels == [4, 0])

        let disconnected = RelayLiveState(isConnected: false, bluetooth: .off, batteryPercent: 83,
                                          internetEnabled: true, hotspotEnabled: true,
                                          cellularSignals: [4, 2])
        precondition(disconnected.batteryPercent == nil && disconnected.internetEnabled == nil && disconnected.hotspotEnabled == nil)
        precondition(disconnected.bluetooth == .off)
        precondition(!disconnected.showsHotspot && disconnected.signalLevels.isEmpty)

        let unreported = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83,
                                        internetEnabled: nil, hotspotEnabled: nil)
        precondition(unreported.internetEnabled == nil && unreported.hotspotEnabled == nil)
        precondition(!unreported.showsHotspot && unreported.signalLevels.isEmpty)
        let hotspotOff = RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 100,
                                        internetEnabled: true, hotspotEnabled: false, cellularSignals: [2, 1])
        precondition(!hotspotOff.showsHotspot && hotspotOff.signalLevels == [2, 1])
        precondition(hotspotOff.batteryPercent == 100)
        let previousBuild = Data(#"{"isConnected":true,"bluetooth":"on","batteryPercent":83,"internetEnabled":true}"#.utf8)
        let restored = try JSONDecoder().decode(RelayLiveState.self, from: previousBuild)
        precondition(restored.batteryPercent == 83 && restored.hotspotEnabled == nil)
        precondition(!restored.showsHotspot && restored.signalLevels.isEmpty)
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
