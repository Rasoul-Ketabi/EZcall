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
                        Text("EasyCall").font(.headline)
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
                Text("EasyCall").font(.subheadline.weight(.semibold))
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
                metric("Internet", value: switchLabel(state.internetEnabled))
                metric("Mobile data", value: switchLabel(state.phoneControls?.mobileData))
                metric("Wi-Fi", value: switchLabel(state.wifiEnabled))
                metric("Hotspot", value: switchLabel(state.hotspotEnabled))
                metric("iPhone Bluetooth", value: switchLabel(bluetoothPower(state.bluetooth)))
            }
            if extended, let controls = state.phoneControls {
                HStack(alignment: .top, spacing: 8) {
                    if let enabled = controls.bluetoothTethering { metric("Bluetooth tethering", value: switchLabel(enabled)) }
                    if let enabled = controls.airplane { metric("Airplane mode", value: switchLabel(enabled)) }
                    if let enabled = controls.finding { metric("Find phone", value: switchLabel(enabled)) }
                    if let enabled = controls.ringer { metric("Ringer", value: switchLabel(enabled)) }
                }
            }
        }
    }

    private func metric(_ title: LocalizedStringKey, value: Text) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.caption).foregroundStyle(.secondary)
            value.font(.subheadline.weight(.semibold))
        }
        .lineLimit(1)
        .minimumScaleFactor(0.75)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    private func bluetoothPower(_ bluetooth: RelayLiveState.Bluetooth) -> Bool? {
        switch bluetooth {
        case .on: true
        case .off: false
        case .unknown: nil
        }
    }

    private func switchLabel(_ enabled: Bool?) -> Text {
        switch enabled {
        case true?: Text("On")
        case false?: Text("Off")
        case nil: Text("Unavailable")
        }
    }
}
