import SwiftUI
import WidgetKit

@main
struct EzcallWidgetBundle: WidgetBundle {
    var body: some Widget {
        EzcallWidgets()
        if #available(iOS 16.2, *) {
            RelayStatusWidget()
        }
        if #available(iOS 18, *) {
            EasyCallHotspotControl()
            AndroidBatteryControl()
            PhoneToolControl<PhoneToolTarget.Overview>()
            PhoneToolSwitch<PhoneToolTarget.Internet>()
            PhoneToolSwitch<PhoneToolTarget.MobileNetwork>()
            PhoneToolSwitch<PhoneToolTarget.BluetoothTethering>()
            PhoneToolSwitch<PhoneToolTarget.Airplane>()
            PhoneToolSwitch<PhoneToolTarget.Find>()
            PhoneToolSwitch<PhoneToolTarget.Ringer>()
            PhoneToolControl<PhoneToolTarget.Carrier>()
        }
    }
}

private protocol PhoneToolControlTarget {
    static var tool: PhoneToolDestination { get }
}

private enum PhoneToolTarget {
    enum Overview: PhoneToolControlTarget { static let tool = PhoneToolDestination.overview }
    enum Internet: PhoneToolControlTarget { static let tool = PhoneToolDestination.internet }
    enum MobileNetwork: PhoneToolControlTarget { static let tool = PhoneToolDestination.mobileNetwork }
    enum BluetoothTethering: PhoneToolControlTarget { static let tool = PhoneToolDestination.bluetoothTethering }
    enum Airplane: PhoneToolControlTarget { static let tool = PhoneToolDestination.airplane }
    enum Find: PhoneToolControlTarget { static let tool = PhoneToolDestination.find }
    enum Ringer: PhoneToolControlTarget { static let tool = PhoneToolDestination.ringer }
    enum Carrier: PhoneToolControlTarget { static let tool = PhoneToolDestination.carrier }
}

@available(iOS 18, *)
private struct PhoneToolControl<Target: PhoneToolControlTarget>: ControlWidget {
    private var tool: PhoneToolDestination { Target.tool }

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: tool.kind) {
            ControlWidgetButton(action: OpenPhoneToolIntent(tool)) {
                Label(String(localized: tool.title), systemImage: tool.symbol)
            }
        }
        .displayName(tool.title)
    }
}

@available(iOS 18, *)
private struct PhoneToolSwitch<Target: PhoneToolControlTarget>: ControlWidget {
    private var tool: PhoneToolDestination { Target.tool }

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: tool.kind, provider: Provider()) { state in
            ControlWidgetToggle(tool.title, isOn: state == true, action: SetPhoneToolIntent(tool)) { isOn in
                if state == nil {
                    Label("Unavailable", systemImage: "questionmark.circle")
                } else if isOn {
                    Label("On", systemImage: tool.symbol)
                } else {
                    Label("Off", systemImage: tool.symbol)
                }
            }
            .tint(.green)
        }
        .displayName(tool.title)
    }

    struct Provider: ControlValueProvider {
        var previewValue: Bool? { false }
        func currentValue() async throws -> Bool? { Target.tool.switchValue(in: WidgetConnection.snapshot) }
    }
}

@available(iOS 18, *)
private struct AndroidBatteryControl: ControlWidget {
    private let tool = PhoneToolDestination.power

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: tool.kind, provider: Provider()) { value in
            ControlWidgetButton(action: OpenPhoneToolIntent(tool)) {
                if let value {
                    Label {
                        Text(Double(value) / 100, format: .percent.precision(.fractionLength(0)))
                    } icon: {
                        Image(systemName: tool.symbol)
                    }
                } else {
                    Label("Unavailable", systemImage: tool.symbol)
                }
            }
        }
        .displayName(tool.title)
    }

    struct Provider: ControlValueProvider {
        var previewValue: Int? { 83 }
        func currentValue() async throws -> Int? { WidgetConnection.snapshot?.batteryPercent }
    }
}

struct EzcallWidgets: Widget {
    var body: some WidgetConfiguration {
        // Keep the Calls kind so widgets placed by earlier versions update in place.
        StaticConfiguration(kind: WidgetConnection.kind, provider: ShortcutProvider()) { entry in
            if #available(iOS 17, *) {
                content(entry)
                    .containerBackground(for: .widget) { Color(uiColor: .systemBackground) }
                    .widgetURL(WidgetDestination.status.url)
            } else {
                content(entry)
                    .padding(12)
                    .background(Color(uiColor: .systemBackground))
                    .widgetURL(WidgetDestination.calls.url)
            }
        }
        .configurationDisplayName("Calls & Messages")
        .description("See Android connection, hotspot and battery status, and open Calls or Messages.")
        .supportedFamilies([.systemSmall])
    }

    private func content(_ entry: ShortcutProvider.Entry) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            if let state = entry.status {
                let badge = RelayStatusBadge(state: state)
                HStack(spacing: 4) {
                    badge.connectionIcon.accessibilityHidden(true)
                    badge.connection
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                    Spacer(minLength: 2)
                    badge.compactBattery
                }
                .font(.caption.weight(.semibold))
                if state.showsHotspot {
                    HStack(spacing: 6) {
                        badge.hotspotIcon.accessibilityHidden(true)
                        Text("Hotspot On")
                            .font(.caption)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .foregroundStyle(.secondary)
                }
            } else {
                Label("Status Unavailable", systemImage: "questionmark.circle")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            if #available(iOS 17, *) {
                HStack(spacing: 8) {
                    shortcut(.calls, title: "Calls", symbol: "phone.fill")
                    shortcut(.messages, title: "Messages", symbol: "message.fill")
                }
            } else {
                Label("Calls", systemImage: "phone.fill")
                    .font(.subheadline.weight(.semibold))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func shortcut(_ destination: WidgetDestination, title: LocalizedStringKey, symbol: String) -> some View {
        Link(destination: destination.url) {
            Image(systemName: symbol)
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(.primary)
                .widgetAccentable()
                .frame(maxWidth: .infinity)
                .frame(height: 44)
                .background(Color(uiColor: .secondarySystemFill), in: RoundedRectangle(cornerRadius: 12))
        }
        .accessibilityLabel(Text(title))
    }
}

private struct ShortcutProvider: TimelineProvider {
    struct Entry: TimelineEntry {
        let date = Date()
        let status: RelayLiveState?
    }

    func placeholder(in context: Context) -> Entry {
        Entry(status: RelayLiveState(isConnected: true, bluetooth: .on, batteryPercent: 83,
                                     internetEnabled: true, hotspotEnabled: true))
    }

    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        completion(context.isPreview ? placeholder(in: context) : Entry(status: WidgetConnection.snapshot))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        completion(Timeline(entries: [Entry(status: WidgetConnection.snapshot)], policy: .never))
    }
}

@available(iOS 18, *)
private struct EasyCallHotspotControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: WidgetConnection.hotspotControlKind, provider: Provider()) { state in
            ControlWidgetToggle("EasyCall Hotspot", isOn: state == .on, action: SetEasyCallHotspotIntent()) { isOn in
                if state == .unknown {
                    Label("Unavailable", systemImage: "questionmark.circle")
                } else if isOn {
                    Label("On", systemImage: "personalhotspot")
                } else {
                    Label("Off", systemImage: "personalhotspot.slash")
                }
            }
            .tint(.green)
        }
        .displayName("EasyCall Hotspot")
        .description("Turn the paired Android hotspot on or off.")
    }

    enum State {
        case on, off, unknown
    }

    struct Provider: ControlValueProvider {
        var previewValue: State { .off }

        func currentValue() async throws -> State {
            switch WidgetConnection.snapshot?.hotspotEnabled {
            case true?: .on
            case false?: .off
            case nil: .unknown
            }
        }
    }
}
