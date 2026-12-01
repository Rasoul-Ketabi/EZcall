import Foundation

enum WidgetDestination: String {
    case calls = "app.xcall.relay.widget://calls"
    case messages = "app.xcall.relay.widget://messages"
    case status = "app.xcall.relay.widget://status"

    var url: URL { URL(string: rawValue)! }
}

enum PhoneToolDestination: String, Identifiable {
    case overview, power, internet, mobileNetwork, bluetoothTethering, airplane, find, ringer, carrier

    var id: String { rawValue }
    var kind: String { "ezcall.phone-tools.\(rawValue)" }

    var title: LocalizedStringResource {
        switch self {
        case .overview: "Phone Tools"
        case .power: "Android Battery"
        case .internet: "Enable Internet"
        case .mobileNetwork: "Mobile network"
        case .bluetoothTethering: "Bluetooth tethering"
        case .airplane: "Airplane mode"
        case .find: "Find phone"
        case .ringer: "Ringer mode"
        case .carrier: "Carrier code (USSD)"
        }
    }

    var symbol: String {
        switch self {
        case .overview: "iphone"
        case .power: "battery.75percent"
        case .internet: "personalhotspot"
        case .mobileNetwork: "antenna.radiowaves.left.and.right"
        case .bluetoothTethering: "point.3.connected.trianglepath.dotted"
        case .airplane: "airplane"
        case .find: "speaker.wave.2"
        case .ringer: "bell"
        case .carrier: "number"
        }
    }
}
