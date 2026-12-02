import Foundation
#if os(iOS)
import WidgetKit
#endif

enum WidgetConnection {
    static let kind = "ezcall.calls"
    static let hotspotControlKind = "ezcall.hotspot"

    static func groupIdentifiers(bundleID: String?, configured: String?) -> [String] {
        // iLoader derives the shared group from the re-signed app ID.
        let appID = bundleID.map { $0.hasSuffix(".widgets") ? String($0.dropLast(".widgets".count)) : $0 }
        let derived = appID.map { "group.\($0)" }
        return [derived, configured == derived ? nil : configured].compactMap { $0 }
    }

#if os(iOS)
    private static let snapshotFile: URL? = {
        let bundle = Bundle.main
        let candidates = groupIdentifiers(bundleID: bundle.bundleIdentifier,
                                          configured: bundle.object(forInfoDictionaryKey: "EzcallWidgetGroup") as? String)
        return candidates.lazy.compactMap { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) }
            .first?.appendingPathComponent("relay-status.json")
    }()

    static var snapshot: RelayLiveState? {
        guard let snapshotFile, let data = try? Data(contentsOf: snapshotFile) else { return nil }
        return try? JSONDecoder().decode(RelayLiveState.self, from: data)
    }

    #if !EZCALL_WIDGET
    @MainActor
    static func publish(_ state: RelayLiveState) {
        guard let snapshotFile else { return }
        let previous = snapshot
        guard previous != state else { return }
        do {
            let data = try JSONEncoder().encode(state)
            try data.write(to: snapshotFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            if previous?.isConnected != state.isConnected ||
                previous?.batteryPercent != state.batteryPercent ||
                previous?.hotspotEnabled != state.hotspotEnabled {
                WidgetCenter.shared.reloadTimelines(ofKind: kind)
            }
            if #available(iOS 18, *), previous?.hotspotEnabled != state.hotspotEnabled {
                ControlCenter.shared.reloadControls(ofKind: hotspotControlKind)
            }
            if #available(iOS 18, *), previous?.batteryPercent != state.batteryPercent {
                ControlCenter.shared.reloadControls(ofKind: PhoneToolDestination.power.kind)
            }
            if #available(iOS 18, *) {
                for tool in PhoneToolDestination.switches where tool.switchValue(in: previous) != tool.switchValue(in: state) {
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
