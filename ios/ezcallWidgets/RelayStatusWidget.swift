import ActivityKit
import SwiftUI
import WidgetKit

struct RelayStatusWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RelayActivityAttributes.self) { context in
            VStack(alignment: .leading, spacing: 12) {
                header(context.state)
                details(context.state)
            }
            .padding(16)
            .widgetURL(WidgetDestination.status.url)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    header(context.state)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    details(context.state)
                        .padding(.top, 6)
                }
            } compactLeading: {
                mark(context.state)
                    .accessibilityLabel(connectionLabel(context.state))
            } compactTrailing: {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 4) {
                        Image(systemName: internetSymbol(context.state.internetEnabled))
                            .font(.caption2.weight(.semibold))
                            .accessibilityLabel(Text("Internet"))
                            .accessibilityValue(switchLabel(context.state.internetEnabled))
                        compactBattery(context.state)
                    }
                    .fixedSize()
                    compactBattery(context.state)
                }
            } minimal: {
                mark(context.state)
                    .accessibilityLabel(connectionLabel(context.state))
            }
            .widgetURL(WidgetDestination.status.url)
        }
    }

    private func header(_ state: RelayLiveState) -> some View {
        HStack(spacing: 6) {
            mark(state).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text("EasyCall").font(.headline)
                connectionLabel(state).font(.caption).foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func mark(_ state: RelayLiveState) -> some View {
        Image("CallProviderIcon")
            .renderingMode(.template)
            .resizable()
            .scaledToFit()
            .frame(width: 26, height: 26)
            .foregroundStyle(state.isConnected ? Color.blue : Color.gray)
            .overlay {
                if !state.isConnected {
                    Capsule()
                        .frame(width: 2, height: 23)
                        .rotationEffect(.degrees(-45))
                        .blendMode(.destinationOut)
                }
            }
            .compositingGroup()
    }

    private func connectionLabel(_ state: RelayLiveState) -> Text {
        state.isConnected ? Text("Connected") : Text("Disconnected")
    }

    private func compactBattery(_ state: RelayLiveState) -> some View {
        battery(state)
            .font(.caption.weight(.semibold))
            .lineLimit(1)
            .minimumScaleFactor(0.8)
            .accessibilityLabel(Text("Android Battery"))
            .accessibilityValue(state.batteryPercent == nil ? Text("Unavailable") : battery(state))
    }

    private func battery(_ state: RelayLiveState) -> Text {
        if let value = state.batteryPercent {
            Text(Double(value) / 100, format: .percent.precision(.fractionLength(0))).monospacedDigit()
        } else {
            Text(verbatim: "—")
        }
    }

    private func details(_ state: RelayLiveState) -> some View {
        HStack(alignment: .top, spacing: 8) {
            metric("Android Battery", value: state.batteryPercent == nil ? Text("Unavailable") : battery(state))
            metric("Internet", value: switchLabel(state.internetEnabled))
            metric("iPhone Bluetooth", value: switchLabel(bluetoothPower(state.bluetooth)))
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

    private func internetSymbol(_ enabled: Bool?) -> String {
        switch enabled {
        case true?: "network"
        case false?: "network.slash"
        case nil: "questionmark.circle"
        }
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
