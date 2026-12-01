import AppIntents

struct HotspotControlError: Error, CustomLocalizedStringResourceConvertible {
    let localizedStringResource: LocalizedStringResource
}

@available(iOS 18, *)
struct SetEasyCallHotspotIntent: SetValueIntent {
    static let title: LocalizedStringResource = "EasyCall Hotspot"
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { [.background, .foreground(.dynamic)] }

    @Parameter(title: "On")
    var value: Bool

    @MainActor
    func perform() async throws -> some IntentResult {
        try await updateHotspot()
        return .result()
    }

    @MainActor
    private func updateHotspot() async throws {
        #if EZCALL_WIDGET
        throw HotspotControlError(localizedStringResource: "Open EasyCall and try again.")
        #else
        try await RelayController.shared.setSenderInternetFromControl(value)
        #endif
    }
}

#if !EZCALL_WIDGET
@available(iOS 18, *)
@available(*, deprecated)
extension SetEasyCallHotspotIntent: ForegroundContinuableIntent {}
#endif

@available(iOS 18, *)
struct OpenPhoneToolIntent: AppIntent {
    static let title: LocalizedStringResource = "Open Phone Tools"
    static let openAppWhenRun = true
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { .foreground(.immediate) }

    @Parameter(title: "Phone tool")
    var tool: String

    init() {}
    init(_ destination: PhoneToolDestination) {
        tool = destination.rawValue
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        #if !EZCALL_WIDGET
        if let destination = PhoneToolDestination(rawValue: tool) {
            let relay = RelayController.shared
            relay.phoneToolDestination = destination
            if destination == .find { await relay.findPhoneFromControl() }
        }
        #endif
        return .result()
    }
}
