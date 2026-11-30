import AppIntents
import Contacts
import Foundation
import Intents

enum SiriDestination: Equatable {
    case call, message
}

struct EzcallSiriShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: CallThroughAndroidIntent(),
            phrases: ["Android call in \(.applicationName)"],
            shortTitle: "Call Through Android",
            systemImageName: "phone.fill"
        )
        AppShortcut(
            intent: SendAndroidSMSIntent(),
            phrases: ["Android SMS in \(.applicationName)", "Send a text with \(.applicationName)", "Send an SMS with \(.applicationName)"],
            shortTitle: "Send Android SMS",
            systemImageName: "message.fill"
        )
        AppShortcut(
            intent: ChooseCallRecipientIntent(),
            phrases: ["Make a call with \(.applicationName)"],
            shortTitle: "Choose Who to Call",
            systemImageName: "person.crop.circle"
        )
        AppShortcut(
            intent: ComposeAndroidSMSIntent(),
            phrases: ["Send a message with \(.applicationName)"],
            shortTitle: "New Message",
            systemImageName: "square.and.pencil"
        )
    }
}

struct ChooseCallRecipientIntent: AppIntent {
    static let title: LocalizedStringResource = "Choose Who to Call"
    static let openAppWhenRun = true
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { .foreground }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        RelayController.shared.siriDestination = .call
        return .result(dialog: "Choose a contact to call in EasyCall.")
    }
}

struct ComposeAndroidSMSIntent: AppIntent {
    static let title: LocalizedStringResource = "New Message"
    static let openAppWhenRun = true
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { .foreground }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        RelayController.shared.siriDestination = .message
        return .result(dialog: "Choose a recipient and write your message in EasyCall.")
    }
}

struct CallThroughAndroidIntent: AppIntent {
    static let title: LocalizedStringResource = "Call Through Android"
    static let openAppWhenRun = true
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { .foreground }

    @Parameter(title: "Recipient", mode: .phone, requestValueDialog: "Who would you like to call?")
    var recipient: IntentPerson

    static var parameterSummary: some ParameterSummary {
        Summary("Call \(\.$recipient) through Android")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let number = siriPhoneNumber(recipient, minimumDigits: 1) else {
            return .result(dialog: "Choose a phone number to call.")
        }
        let relay = try await connectedSiriRelay()
        guard relay.canDial else {
            return .result(dialog: "Allow call control in ezcall on Android.")
        }
        guard relay.activeCall == nil, relay.phoneCall == nil else {
            return .result(dialog: "Finish your current call first.")
        }
        try Task.checkCancellation()
        relay.dial(number)
        return .result(dialog: "Call requested through Android.")
    }
}

struct SendAndroidSMSIntent: AppIntent {
    static let title: LocalizedStringResource = "Send Android SMS"
    static let openAppWhenRun = true
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { .foreground }

    @Parameter(title: "Recipient", mode: .phone, requestValueDialog: "Who would you like to text?")
    var recipient: IntentPerson

    @Parameter(title: "Message", requestValueDialog: "What should the message say?")
    var message: String

    static var parameterSummary: some ParameterSummary {
        Summary("Send \(\.$message) to \(\.$recipient) through Android")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let number = siriPhoneNumber(recipient, minimumDigits: 7) else {
            return .result(dialog: "Choose a valid phone number for the SMS.")
        }
        guard !message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, message.utf8.count <= 1_024 else {
            return .result(dialog: "Enter a message of up to 1,024 bytes.")
        }
        guard try await $message.requestConfirmation(for: message, dialog: "Send this SMS to \(number) from Android? \(message)") else {
            return .result(dialog: "SMS canceled.")
        }
        let relay = try await connectedSiriRelay()
        guard relay.canSendSMS else {
            return .result(dialog: "Turn on Send SMS in ezcall on the sending phone.")
        }
        try Task.checkCancellation()
        let result = await withCheckedContinuation { (continuation: CheckedContinuation<(Bool, String)?, Never>) in
            let request = relay.sendSMS(to: number, body: message) { sent, detail in
                continuation.resume(returning: (sent, detail))
            }
            if request == nil { continuation.resume(returning: nil) }
        }
        guard let (sent, detail) = result else {
            return .result(dialog: "EasyCall is already sending an SMS. Try again when it finishes.")
        }
        return sent
            ? .result(dialog: "SMS sent from Android.")
            : .result(dialog: IntentDialog(LocalizedStringResource(String.LocalizationValue(detail))))
    }
}

private func siriPhoneNumber(_ person: IntentPerson, minimumDigits: Int) -> String? {
    guard let handle = person.handle, case let .phoneNumber(raw) = handle.value else { return nil }
    return siriPhoneNumber(raw, minimumDigits: minimumDigits)
}

private func siriPhoneNumber(_ raw: String, minimumDigits: Int = 1) -> String? {
    let formatting = CharacterSet(charactersIn: "-().").union(.whitespaces)
    let number = raw.components(separatedBy: formatting).joined()
    let digits = number.hasPrefix("+") ? number.dropFirst() : number[...]
    guard (minimumDigits...15).contains(digits.count),
          digits.unicodeScalars.allSatisfy(CharacterSet.decimalDigits.contains) else { return nil }
    return number
}

final class SiriCallHandler: NSObject, INStartCallIntentHandling {
    func resolveContacts(for intent: INStartCallIntent,
                         with completion: @escaping @Sendable ([INStartCallContactResolutionResult]) -> Void) {
        let contacts = intent.contacts ?? []
        guard !contacts.isEmpty else {
            completion([intent.callRecordToCallBack == nil ? .needsValue() : .notRequired()])
            return
        }
        guard contacts.count == 1, let person = contacts.first else {
            completion(contacts.map { _ in .unsupported() })
            return
        }

        let siriMatches = person.siriMatches ?? []
        let people = siriMatches.isEmpty ? [person] : siriMatches
        var seen = Set<String>()
        let matches = people.flatMap(callablePeople).filter {
            guard let number = phoneNumber($0) else { return false }
            return seen.insert(number).inserted
        }
        switch matches.count {
        case 0: completion([.unsupported()])
        case 1: completion([.success(with: matches[0])])
        default: completion([.disambiguation(with: matches)])
        }
    }

    func resolveCallCapability(for intent: INStartCallIntent,
                               with completion: @escaping @Sendable (INStartCallCallCapabilityResolutionResult) -> Void) {
        completion(intent.callCapability == .videoCall ? .unsupported() : .success(with: .audioCall))
    }

    func handle(intent: INStartCallIntent, completion: @escaping @Sendable (INStartCallIntentResponse) -> Void) {
        guard intent.callCapability != .videoCall, intent.destinationType != .voicemail,
              intent.destinationType != .emergency else {
            completion(.init(code: .failure, userActivity: nil))
            return
        }
        let contacts = intent.contacts?.isEmpty == false ? intent.contacts : intent.callRecordToCallBack?.participants
        guard let contacts, contacts.count == 1, let person = contacts.first, phoneNumber(person) != nil else {
            completion(.init(code: .failureContactNotSupportedByApp, userActivity: nil))
            return
        }
        // Siri supplies the intent in the user activity handled by EzcallApp.
        completion(.init(code: .continueInApp, userActivity: nil))
    }

    private func phoneNumber(_ person: INPerson) -> String? {
        guard let handle = person.personHandle, handle.type == .phoneNumber, let value = handle.value else { return nil }
        return siriPhoneNumber(value)
    }

    private func callablePeople(_ person: INPerson) -> [INPerson] {
        if phoneNumber(person) != nil { return [person] }
        let status = CNContactStore.authorizationStatus(for: .contacts)
        if status != .authorized {
            guard #available(iOS 18, *), status == .limited else { return [] }
        }
        guard let identifier = person.contactIdentifier,
              let contact = try? CNContactStore().unifiedContact(
                  withIdentifier: identifier, keysToFetch: [CNContactPhoneNumbersKey as NSString]
              ) else { return [] }
        return contact.phoneNumbers.compactMap { entry in
            guard let number = siriPhoneNumber(entry.value.stringValue) else { return nil }
            let label = entry.label.map { CNLabeledValue<CNPhoneNumber>.localizedString(forLabel: $0) }
            let displayName = label.map { "\(person.displayName) · \($0)" } ?? "\(person.displayName) · \(number)"
            return INPerson(personHandle: INPersonHandle(value: number, type: .phoneNumber),
                            nameComponents: person.nameComponents, displayName: displayName, image: nil,
                            contactIdentifier: identifier, customIdentifier: nil)
        }
    }
}

private struct SiriRelayError: Error, CustomLocalizedStringResourceConvertible {
    let localizedStringResource: LocalizedStringResource
}

@MainActor
private func connectedSiriRelay() async throws -> RelayController {
    let relay = RelayController.shared
    relay.start()
    guard relay.isPaired else {
        throw SiriRelayError(localizedStringResource: "Link your Android to EasyCall first.")
    }
    let deadline = ContinuousClock.now + .seconds(12)
    while relay.status != .connected || !relay.receivedCapabilities {
        switch relay.status {
        case .bluetoothOff, .denied, .unsupported, .unavailable:
            throw SiriRelayError(localizedStringResource: "Check Bluetooth in EasyCall and try again.")
        default:
            guard ContinuousClock.now < deadline else {
                throw SiriRelayError(localizedStringResource: "EasyCall couldn’t connect to your Android.")
            }
            try await Task.sleep(for: .milliseconds(200))
        }
    }
    return relay
}
