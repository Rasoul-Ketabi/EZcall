import SwiftUI

struct RelayStatusBadge: View {
    let state: RelayLiveState

    var body: some View {
        HStack(spacing: 8) {
            mark
            Divider().frame(height: 14).accessibilityHidden(true)
            hotspotIcon
            hotspotLabel.accessibilityHidden(true)
            compactBattery
        }
        .font(.caption.weight(.semibold))
        .lineLimit(1)
        .padding(.leading, 8)
        .padding(.trailing, 12)
        .padding(.vertical, 3)
        .background(.regularMaterial, in: Capsule())
        .overlay { Capsule().strokeBorder(Color.primary.opacity(0.12), lineWidth: 1) }
        .accessibilityElement(children: .combine)
    }

    var mark: some View {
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
            .accessibilityLabel(connection)
    }

    var connection: Text {
        state.isConnected ? Text("Connected") : Text("Disconnected")
    }

    var hotspotIcon: some View {
        Image(systemName: hotspotSymbol)
            .font(.caption.weight(.semibold))
            .overlay {
                if #unavailable(iOS 18), state.hotspotEnabled == false {
                    Capsule()
                        .fill(.background)
                        .frame(width: 3, height: 15)
                        .overlay { Capsule().frame(width: 1, height: 15) }
                        .rotationEffect(.degrees(-45))
                }
            }
            .foregroundStyle(state.hotspotEnabled == true ? Color(uiColor: .systemGreen) : Color.secondary)
            .accessibilityLabel(hotspotLabel)
    }

    private var hotspotLabel: Text {
        switch state.hotspotEnabled {
        case true?: Text("Hotspot On")
        case false?: Text("Hotspot Off")
        case nil: Text("Hotspot Unavailable")
        }
    }

    private var hotspotSymbol: String {
        switch state.hotspotEnabled {
        case true?: return "personalhotspot"
        case false?:
            if #available(iOS 18, *) { return "personalhotspot.slash" }
            return "personalhotspot"
        case nil: return "questionmark.circle"
        }
    }

    var compactBattery: some View {
        Group {
            if state.batteryPercent != nil {
                battery
            } else {
                Text(verbatim: "—")
            }
        }
        .font(.caption.weight(.semibold))
        .lineLimit(1)
        .minimumScaleFactor(0.8)
        .accessibilityLabel(Text("Android Battery"))
        .accessibilityValue(battery)
    }

    var battery: Text {
        if let value = state.batteryPercent {
            Text(Double(value) / 100, format: .percent.precision(.fractionLength(0))).monospacedDigit()
        } else {
            Text("Unavailable")
        }
    }
}
