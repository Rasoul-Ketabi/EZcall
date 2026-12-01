import SwiftUI

struct PhoneToolsStatus: Decodable {
    struct Line: Decodable, Identifiable {
        let id: Int
        let label: String
        let ussd: Bool?
        let menu: Bool?
        let signal: Int?
        let network: Int?
        let maximum: Int?
        let choices: [Int]?
    }

    let phone_allowed: Bool
    let radio_allowed: Bool
    let radio_ready: Bool
    let lines: [Line]?
    let data_sim: Int?
    let can_data_sim: Bool?
    let airplane: Bool?
    let bt_tether: Bool?
    let ringer: String?
    let ringer_modes: [String]?
    let find: Bool?
    let finding: Bool?
    let ussd_permission: Bool?
}

struct PhoneToolsCommand: Encodable {
    let type = "phone_tools_set"
    var id = UUID().uuidString.lowercased()
    let action: String
    var sim: Int? = nil
    var value: Int? = nil
    var enabled: Bool? = nil
    var confirmed: Bool? = nil
    var mode: String? = nil
    var text: String? = nil
    var interactive: Bool? = nil
    var session: String? = nil
}

struct PhoneToolsResult: Decodable {
    let outcome: String
    var text: String? = nil
    var session: String? = nil

    var description: LocalizedStringKey {
        switch outcome {
        case "ok": "Confirmed."
        case "unsupported": "This action is unavailable on the sending phone."
        case "invalid": "Enter a valid carrier code or menu option."
        case "busy": "The sending phone is busy. Try again when it’s idle."
        case "expired", "different_screen": "The carrier menu is no longer available. Check the sending phone before opening another menu."
        case "carrier_failed": "The carrier did not complete the request."
        case "carrier_unavailable": "The network has no service for this code."
        case "menu_setup": "Keep the sending phone unlocked and verify Wireless debugging in ezcall to use carrier menus."
        case "alarm_muted": "Turn up the alarm volume on the sending phone."
        case "alarm_dnd": "Do Not Disturb may silence the sound. Check the sending phone."
        default: "Result unconfirmed. Check the sending phone before retrying."
        }
    }
}

@MainActor
struct PhoneToolsView: View {
    @ObservedObject var relay: RelayController
    var focus: PhoneToolDestination = .overview
    @State private var confirmation: NetworkChange?

    private enum NetworkChange {
        case internet(Bool)
        case tool(PhoneToolsCommand)
    }

    private var busy: Bool { relay.phoneToolPending || relay.networkPending }
    private var status: PhoneToolsStatus? { relay.senderStatus?.phone_tools }

    var body: some View {
        ScrollViewReader { reader in
            Form {
                powerSection
                internetSection
                if relay.phoneToolPending || relay.phoneToolResult != nil {
                    Section {
                        if relay.phoneToolPending {
                            ProgressView("Waiting for the sending phone…")
                        } else if let result = relay.phoneToolResult {
                            Text(result.description)
                                .foregroundStyle(result.outcome == "ok" ? Color.secondary : Color.primary)
                        }
                    }
                }
                if relay.status != .connected {
                    Text("Connect to the sending phone to use these tools.")
                } else if let status {
                    let lines = Array((status.lines ?? []).prefix(8))
                    handsetSection(status)
                    radioSection(status, lines: lines)
                        .id(PhoneToolDestination.mobileNetwork)
                    if status.phone_allowed {
                        CarrierToolSection(relay: relay, lines: lines)
                            .id(PhoneToolDestination.carrier)
                    }
                } else if relay.senderStatus != nil {
                    Text("Update ezcall on the sending phone to use Phone Tools.")
                }
            }
            .task(id: status == nil && focus != .power && focus != .internet ? nil : focus) {
                guard focus != .overview else { return }
                reader.scrollTo(focus, anchor: .top)
            }
        }
        .navigationTitle("Phone Tools")
        .navigationBarTitleDisplayMode(.inline)
        .alert("Change network setting?", isPresented: Binding(
            get: { confirmation != nil },
            set: { if !$0 { confirmation = nil } }
        ), presenting: confirmation) { action in
            Button("Cancel", role: .cancel) {}
            Button("Continue") {
                switch action {
                case .internet(let value): relay.setSenderInternet(value)
                case .tool(let command): relay.usePhoneTool(command)
                }
            }
        } message: { action in
            if case .tool(let command) = action, command.action == "airplane", command.enabled == true {
                Text("This change may interrupt the link. Android will try to turn off airplane mode after 45 seconds if ezcall can’t confirm the link.")
            } else {
                Text("This change may interrupt the link to your sending phone.")
            }
        }
    }

    private var powerSection: some View {
        Section {
            LabeledContent {
                if let battery = relay.senderStatus?.batteryPercent, relay.status == .connected {
                    Text(Double(battery) / 100, format: .percent.precision(.fractionLength(0)))
                        .monospacedDigit()
                } else {
                    Text("Unavailable")
                }
            } label: {
                Label("Battery", systemImage: PhoneToolDestination.power.symbol)
            }
            .id(PhoneToolDestination.power)
        }
    }

    private var internetSection: some View {
        Section {
            Toggle(isOn: Binding(
                get: { relay.senderStatus?.internetEnabled == true },
                set: { confirmation = .internet($0) }
            )) {
                Label("Enable Internet", systemImage: PhoneToolDestination.internet.symbol)
            }
            .disabled(relay.status != .connected || busy || relay.senderStatus?.internetEnabled == nil)
            .id(PhoneToolDestination.internet)
        } footer: {
            if relay.networkPending {
                Text("Changing setting on the sending phone…")
            } else if relay.networkFailed {
                Text("Change unconfirmed. Check the sending phone before retrying.")
            } else if relay.senderStatus?.network_allowed == false {
                Text("Allow remote network control on the sending phone.")
            } else if let status = relay.senderStatus, status.internetEnabled == nil {
                Text("Requires an updated sending app and a running call audio component with network permissions.")
            }
        }
    }

    private func radioSection(_ status: PhoneToolsStatus, lines: [PhoneToolsStatus.Line]) -> some View {
        Section("Mobile network") {
            if !status.radio_allowed {
                Text("Allow remote radio controls in Sharing on the sending phone.")
            } else {
                if lines.isEmpty { Text("No active SIMs are available.") }
                ForEach(lines) { line in lineStatus(line, currentDataSIM: line.id == status.data_sim) }
                let dataLabel = lines.first { $0.id == status.data_sim }?.label
                if status.can_data_sim == true, lines.count > 1 {
                    Menu {
                        ForEach(lines) { line in
                            Button(line.label) {
                                confirm(PhoneToolsCommand(action: "data_sim", sim: line.id))
                            }.disabled(line.id == status.data_sim)
                        }
                    } label: { radioValue("Default data SIM", value: dataLabel) }
                    .disabled(busy)
                } else {
                    radioValue("Default data SIM", value: dataLabel)
                }
                radioSwitch("Bluetooth tethering", enabled: status.bt_tether, action: "bt_tether")
                    .id(PhoneToolDestination.bluetoothTethering)
                radioSwitch("Airplane mode", enabled: status.airplane, action: "airplane")
                    .id(PhoneToolDestination.airplane)
                if !status.radio_ready, !relay.phoneToolPending {
                    Text("Start or restart the call audio component on the sending phone to use network controls.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
        }
    }

    @ViewBuilder private func lineStatus(_ line: PhoneToolsStatus.Line, currentDataSIM: Bool) -> some View {
        let choices = (line.choices ?? []).filter { (2...5).contains($0) }
        VStack(alignment: .leading, spacing: 5) {
            Text(line.label).font(.headline)
            if let signal = line.signal, (0...4).contains(signal) {
                Text(ezText("Signal %lld of 4", Int64(signal))).monospacedDigit()
            } else {
                Text("Signal unknown")
            }
            Text(networkLabel(line.network))
            if currentDataSIM { Text("Default data SIM") }
            if let maximum = line.maximum, (2...5).contains(maximum) {
                if choices.count > 1 {
                    Menu {
                        ForEach(choices, id: \.self) { choice in
                            Button(ezText("%lldG", Int64(choice))) {
                                confirm(PhoneToolsCommand(action: "network_type", sim: line.id, value: choice))
                            }.disabled(choice == maximum)
                        }
                    } label: { Text(ezText("Preferred network up to %lldG", Int64(maximum))) }
                    .disabled(busy)
                } else {
                    Text(ezText("Preferred network up to %lldG", Int64(maximum)))
                }
            }
        }
        .font(.subheadline)
        .padding(.vertical, 4)
    }

    private func handsetSection(_ status: PhoneToolsStatus) -> some View {
        Section("Phone") {
            if !status.phone_allowed {
                Text("Allow Phone Tools in Sharing on the sending phone.")
            } else {
                if status.find == true {
                    let finding = status.finding == true
                    Button {
                        relay.usePhoneTool(PhoneToolsCommand(action: "find", enabled: !finding))
                    } label: {
                        Label(finding ? LocalizedStringKey("Stop sound") : LocalizedStringKey("Find phone"),
                              systemImage: finding ? "speaker.slash" : "speaker.wave.2")
                    }
                    .disabled(busy)
                    .id(PhoneToolDestination.find)
                    .accessibilityHint(Text(finding ? LocalizedStringKey("Playing the alarm sound.") :
                        LocalizedStringKey("Play the alarm sound for up to 20 seconds.")))
                }
                if let modes = status.ringer_modes, !modes.isEmpty {
                    Menu {
                        ForEach(modes, id: \.self) { mode in
                            Button(ringerLabel(mode)) {
                                relay.usePhoneTool(PhoneToolsCommand(action: "ringer", mode: mode))
                            }.disabled(mode == status.ringer)
                        }
                    } label: { LabeledContent("Ringer mode") { Text(ringerLabel(status.ringer)) } }
                    .disabled(busy)
                    .id(PhoneToolDestination.ringer)
                } else {
                    LabeledContent("Ringer mode") { Text(ringerLabel(status.ringer)) }
                        .id(PhoneToolDestination.ringer)
                }
            }
        }
    }

    private func radioValue(_ label: LocalizedStringKey, value: String?) -> some View {
        LabeledContent(label) {
            if let value { Text(value) } else { Text("Unknown") }
        }
    }

    @ViewBuilder private func radioSwitch(_ label: LocalizedStringKey, enabled: Bool?, action: String) -> some View {
        if let enabled {
            Toggle(label, isOn: Binding(get: { enabled }, set: {
                confirm(PhoneToolsCommand(action: action, enabled: $0))
            })).disabled(busy)
        } else {
            radioValue(label, value: nil)
        }
    }

    private func confirm(_ command: PhoneToolsCommand) {
        var proposed = command
        proposed.confirmed = true
        confirmation = .tool(proposed)
    }

    private func ringerLabel(_ mode: String?) -> LocalizedStringKey {
        switch mode {
        case "normal": "Ring"
        case "vibrate": "Vibrate"
        case "silent": "Silent"
        default: "Unknown"
        }
    }

    private func networkLabel(_ type: Int?) -> LocalizedStringKey {
        switch type {
        case 1, 2, 4, 7, 11, 16: "2G"
        case 3, 5, 6, 8, 9, 10, 12, 14, 15, 17: "3G"
        case 13, 19: "4G"
        case 20: "5G"
        case 18: "Wi-Fi calling network"
        default: "Connected network unknown"
        }
    }
}

@MainActor
struct CarrierToolSection: View {
    @ObservedObject var relay: RelayController
    let lines: [PhoneToolsStatus.Line]
    var initialCode = ""
    var preferredSIM: Int?
    @State private var entry: CarrierEntry?
    @State private var started = false

    private var eligible: [PhoneToolsStatus.Line] { lines.filter { $0.ussd == true } }
    private var busy: Bool { relay.phoneToolPending || relay.networkPending }

    var body: some View {
        Section("Carrier code (USSD)") {
            if !relay.carrierPending, let session = relay.carrierSession {
                if let answer = relay.carrierText { response(answer) }
                Button("Reply") { entry = CarrierEntry(session: session) }.disabled(busy)
                Button("Cancel carrier menu", role: .destructive) {
                    relay.usePhoneTool(PhoneToolsCommand(action: "ussd_cancel", session: session))
                }.disabled(busy)
            } else if relay.carrierPending {
                ProgressView("Waiting for the sending phone…")
            } else {
                if let answer = relay.carrierText { response(answer) }
                if eligible.isEmpty {
                    if relay.senderStatus?.phone_tools?.ussd_permission == true {
                        Text("No active SIMs are available.")
                    } else {
                        Text("Allow Phone permissions on the sending phone to send a carrier code.")
                    }
                } else {
                    Menu {
                        ForEach(eligible) { line in
                            if line.menu == true {
                                Menu(line.label) {
                                    Button("Open carrier menu") { compose(on: line, interactive: true) }
                                    Button("Send code") { compose(on: line, interactive: false) }
                                }
                            } else {
                                Button(line.label) { compose(on: line, interactive: false) }
                            }
                        }
                    } label: {
                        Label("Carrier code (USSD)", systemImage: "number")
                    }
                    .disabled(busy)
                }
            }
            if let result = relay.carrierResult, result.outcome != "ok", !relay.carrierPending {
                Text(result.description).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .sheet(item: $entry) { entry in
            CarrierCodeSheet(entry: entry) { text in
                send(entry, text: text)
            }
        }
        .onAppear {
            guard !started, !initialCode.isEmpty, !busy, relay.carrierSession == nil,
                  let line = eligible.first(where: { $0.id == preferredSIM }) ?? (eligible.count == 1 ? eligible.first : nil)
            else { return }
            started = true
            let initial = CarrierEntry(sim: line.id, interactive: line.menu == true, code: initialCode)
            if let code = initial.validated(initialCode) { send(initial, text: code) }
            else { entry = initial }
        }
    }

    private func compose(on line: PhoneToolsStatus.Line, interactive: Bool) {
        entry = CarrierEntry(sim: line.id, interactive: interactive, code: initialCode)
    }

    private func response(_ answer: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Carrier response").font(.headline)
            Text(answer).textSelection(.enabled)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func send(_ entry: CarrierEntry, text: String) {
        relay.usePhoneTool(PhoneToolsCommand(action: entry.session == nil ? "ussd_send" : "ussd_reply",
                                             sim: entry.sim, text: text, interactive: entry.interactive,
                                             session: entry.session))
    }
}

struct CarrierEntry: Identifiable {
    let id = UUID()
    var sim: Int? = nil
    var interactive = false
    var session: String? = nil
    var code = ""

    static func isCode(_ value: String) -> Bool {
        value.hasSuffix("#") && (value.hasPrefix("*") || value.hasPrefix("#"))
    }

    func validated(_ input: String) -> String? {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines).map { character -> String in
            if let scalar = character.unicodeScalars.first, character.unicodeScalars.count == 1,
               CharacterSet.decimalDigits.contains(scalar), let digit = character.wholeNumberValue {
                return String(digit)
            }
            return String(character)
        }.joined()
        let pattern = session == nil ? "^[*#][0-9*#]{1,30}#$" : "^[0-9*#]{1,32}$"
        return text.range(of: pattern, options: .regularExpression) == nil ? nil : text
    }

    var title: LocalizedStringKey {
        if session != nil { "Reply" }
        else if interactive { "Open carrier menu" }
        else { "Send code" }
    }
}

@MainActor
private struct CarrierCodeSheet: View {
    let entry: CarrierEntry
    let send: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var input: String
    @State private var invalid = false

    init(entry: CarrierEntry, send: @escaping (String) -> Void) {
        self.entry = entry
        self.send = send
        _input = State(initialValue: entry.code)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(entry.session == nil ? LocalizedStringKey("Carrier code (USSD)") :
                        LocalizedStringKey("Reply"), text: $input)
                        .keyboardType(.phonePad)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .environment(\.layoutDirection, .leftToRight)
                    if invalid { Text("Enter a valid carrier code or menu option.").foregroundStyle(.red) }
                    submitButton
                } footer: {
                    if entry.session != nil {
                        Text("Enter a menu option using digits, * or #.")
                    } else {
                        Text("Use a code from your carrier, such as *123#. Carrier charges may apply.")
                    }
                }
            }
            .navigationTitle(entry.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
    }

    @ViewBuilder private var submitButton: some View {
        let button = Button("Send", action: submit)
            .frame(minHeight: 44)
        if #available(iOS 26, *) {
            button.buttonStyle(.glassProminent).buttonBorderShape(.capsule)
        } else {
            button.buttonStyle(.borderedProminent)
        }
    }

    private func submit() {
        guard let text = entry.validated(input) else { invalid = true; return }
        send(text)
        dismiss()
    }
}
