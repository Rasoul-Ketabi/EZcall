import ActivityKit
import SwiftUI
import WidgetKit

@available(iOS 16.2, *)
struct RelayStatusWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RelayActivityAttributes.self) { context in
            lockScreenCard(context.state)
                .activityBackgroundTint(Color(uiColor: .systemBackground).opacity(0.30))
                .activitySystemActionForegroundColor(.primary)
                .widgetURL(WidgetDestination.status.url)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 8) {
                        RelaySignalIndicator(state: context.state, limit: 8)
                        if let transport = context.state.callTransport {
                            CallTransportIcon(transport: transport)
                                .font(.caption.weight(.semibold))
                        }
                    }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    RelayStatusBadge(state: context.state).compactBattery
                }
                DynamicIslandExpandedRegion(.bottom) {
                    details(context.state)
                        .padding(.top, 6)
                }
            } compactLeading: {
                if let transport = context.state.callTransport {
                    CallTransportIcon(transport: transport)
                } else {
                    RelaySignalIndicator(state: context.state)
                }
            } compactTrailing: {
                accessory(context.state)
            } minimal: {
                if let transport = context.state.callTransport {
                    CallTransportIcon(transport: transport)
                } else if context.state.batteryPercent != nil || context.state.showsHotspot {
                    accessory(context.state)
                } else {
                    RelaySignalIndicator(state: context.state)
                }
            }
            .widgetURL(WidgetDestination.status.url)
        }
    }

    private func accessory(_ state: RelayLiveState) -> some View {
        let badge = RelayStatusBadge(state: state)
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 4) {
                badge.hotspotIcon
                badge.compactBattery
            }
            .fixedSize()
            badge.compactBattery
        }
    }

    private func lockScreenCard(_ state: RelayLiveState) -> some View {
        let badge = RelayStatusBadge(state: state)
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                if let transport = state.callTransport {
                    CallTransportIcon(transport: transport)
                        .font(.caption.weight(.semibold))
                }
                Spacer(minLength: 8)
                badge.hotspotIcon.accessibilityHidden(true)
                badge.compactBattery
            }
            details(state, extended: true)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private func details(_ state: RelayLiveState, extended: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 8) {
                metric("Internet", value: state.internetEnabled)
                metric("Wi-Fi", value: state.wifiEnabled)
                metric("Hotspot", value: state.hotspotEnabled)
                metric("iPhone Bluetooth", value: bluetoothPower(state.bluetooth))
            }
            if extended, let controls = state.phoneControls {
                HStack(alignment: .top, spacing: 8) {
                    if let enabled = controls.bluetoothTethering { metric("Bluetooth tethering", value: enabled) }
                    if let enabled = controls.airplane { metric("Airplane mode", value: enabled) }
                    if let enabled = controls.finding { metric("Find phone", value: enabled) }
                    if let enabled = controls.ringer { metric("Ringer", value: enabled) }
                }
            }
        }
    }

    private func metric(_ title: LocalizedStringKey, value: Bool?) -> some View {
        HStack(spacing: 4) {
            WidgetStatusDot(value: value)
            Text(title).font(.caption).foregroundStyle(.secondary)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.75)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(title))
        .accessibilityValue(WidgetStatusDot.label(value))
    }

    private func bluetoothPower(_ bluetooth: RelayLiveState.Bluetooth) -> Bool? {
        switch bluetooth {
        case .on: true
        case .off: false
        case .unknown: nil
        }
    }

}

struct WidgetStatusDot: View {
    let value: Bool?

    var body: some View {
        Circle()
            .fill(value == true ? Color.green : Color.clear)
            .overlay {
                Circle().strokeBorder(value == true ? Color.clear : Color.primary.opacity(value == nil ? 0.22 : 0.56), lineWidth: 1)
            }
            .frame(width: 6, height: 6)
            .accessibilityHidden(true)
    }

    static func label(_ value: Bool?) -> Text {
        switch value {
        case true?: Text("On")
        case false?: Text("Off")
        case nil: Text("Unavailable")
        }
    }
}
