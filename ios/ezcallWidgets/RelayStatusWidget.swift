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
                    header(context.state)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    batteryMetric(context.state)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    details(context.state)
                        .padding(.top, 6)
                }
            } compactLeading: {
                RelayStatusBadge(state: context.state).connectionIcon
            } compactTrailing: {
                let badge = RelayStatusBadge(state: context.state)
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 4) {
                        badge.hotspotIcon
                        badge.compactBattery
                    }
                    .fixedSize()
                    badge.hotspotIcon
                }
            } minimal: {
                RelayStatusBadge(state: context.state).connectionIcon
            }
            .widgetURL(WidgetDestination.status.url)
        }
    }

    private func lockScreenCard(_ state: RelayLiveState) -> some View {
        let badge = RelayStatusBadge(state: state)
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                badge.connectionIcon.accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("EasyCall")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                    badge.connection.font(.subheadline.weight(.semibold))
                }
                .accessibilityElement(children: .combine)
                Spacer(minLength: 8)
                badge.hotspotIcon.accessibilityHidden(true)
                badge.compactBattery
            }
            details(state)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private func header(_ state: RelayLiveState) -> some View {
        let badge = RelayStatusBadge(state: state)
        return HStack(spacing: 6) {
            badge.connectionIcon.accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text("EasyCall").font(.headline)
                badge.connection.font(.caption).foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func batteryMetric(_ state: RelayLiveState) -> some View {
        metric("Android Battery", value: RelayStatusBadge(state: state).battery, alignment: .trailing)
    }

    private func details(_ state: RelayLiveState) -> some View {
        HStack(alignment: .top, spacing: 8) {
            metric("Hotspot", value: switchLabel(state.hotspotEnabled))
                .frame(maxWidth: .infinity, alignment: .leading)
            metric("Internet", value: switchLabel(state.internetEnabled))
                .frame(maxWidth: .infinity, alignment: .leading)
            metric("iPhone Bluetooth", value: switchLabel(bluetoothPower(state.bluetooth)))
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func metric(_ title: LocalizedStringKey, value: Text, alignment: HorizontalAlignment = .leading) -> some View {
        VStack(alignment: alignment, spacing: 4) {
            Text(title).font(.caption).foregroundStyle(.secondary)
            value.font(.subheadline.weight(.semibold))
        }
        .lineLimit(1)
        .minimumScaleFactor(0.75)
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
