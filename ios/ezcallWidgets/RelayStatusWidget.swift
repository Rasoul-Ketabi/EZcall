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
                        signal(context.state)
                        Text("EasyCall").font(.headline)
                    }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    if context.state.showsHotspot { batteryMetric(context.state) }
                }
                DynamicIslandExpandedRegion(.bottom) {
                    details(context.state, inIsland: true)
                        .padding(.top, 6)
                }
            } compactLeading: {
                signal(context.state, limit: 2)
            } compactTrailing: {
                if context.state.showsHotspot {
                    let badge = RelayStatusBadge(state: context.state)
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 4) {
                            badge.hotspotIcon
                            badge.compactBattery
                        }
                        .fixedSize()
                        badge.hotspotIcon
                    }
                }
            } minimal: {
                if context.state.showsHotspot {
                    let hotspot = RelayStatusBadge(state: context.state).hotspotIcon
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 3) {
                            if !context.state.signalLevels.isEmpty { signal(context.state, limit: 2) }
                            hotspot
                        }
                        .fixedSize()
                        hotspot
                    }
                } else {
                    signal(context.state, limit: 2)
                }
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

    @ViewBuilder
    private func signal(_ state: RelayLiveState, limit: Int = 8) -> some View {
        let levels = Array(state.signalLevels.prefix(limit))
        if levels.isEmpty {
            Image(systemName: "waveform")
                .font(.footnote.weight(.semibold))
                .accessibilityLabel(RelayStatusBadge(state: state).connection)
        } else {
            VStack(alignment: .leading, spacing: 2) {
                ForEach(levels.indices, id: \.self) { index in
                    HStack(alignment: .bottom, spacing: 1.5) {
                        ForEach(0..<4) { bar in
                            Capsule()
                                .fill(Color.primary.opacity(bar < levels[index] ? 1 : 0.28))
                                .frame(width: 2.5, height: CGFloat(4 + 2 * bar))
                        }
                    }
                }
            }
            .environment(\.layoutDirection, .leftToRight)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("Android Cellular Signal"))
            .accessibilityValue(Text(verbatim: levels.map { "\($0)/4" }.joined(separator: ", ")))
        }
    }

    private func batteryMetric(_ state: RelayLiveState) -> some View {
        metric("Android Battery", value: RelayStatusBadge(state: state).battery, alignment: .trailing)
    }

    private func details(_ state: RelayLiveState, inIsland: Bool = false) -> some View {
        HStack(alignment: .top, spacing: 8) {
            if !inIsland || state.showsHotspot {
                metric("Hotspot", value: switchLabel(state.hotspotEnabled))
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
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
