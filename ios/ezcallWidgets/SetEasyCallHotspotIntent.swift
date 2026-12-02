import AppIntents

struct SenderControlError: Error, CustomLocalizedStringResourceConvertible {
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
        throw SenderControlError(localizedStringResource: "Open EasyCall and try again.")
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
struct SetPhoneToolIntent: SetValueIntent {
    static let title: LocalizedStringResource = "Set Android phone control"
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication
    @available(iOS 26, *) static var supportedModes: IntentModes { [.background, .foreground(.dynamic)] }

    @Parameter(title: "On")
    var value: Bool

    @Parameter(title: "Phone tool")
    var tool: String

    init() {}
    init(_ destination: PhoneToolDestination) {
        tool = destination.rawValue
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        try await updatePhoneTool()
        return .result()
    }

    @MainActor
    private func updatePhoneTool() async throws {
        #if EZCALL_WIDGET
        throw SenderControlError(localizedStringResource: "Open EasyCall and try again.")
        #else
        guard let destination = PhoneToolDestination(rawValue: tool) else {
            throw SenderControlError(localizedStringResource: "This action is unavailable on the sending phone.")
        }
        try await RelayController.shared.setPhoneToolFromControl(destination, enabled: value)
        #endif
    }
}

#if !EZCALL_WIDGET
@available(iOS 18, *)
@available(*, deprecated)
extension SetPhoneToolIntent: ForegroundContinuableIntent {}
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
            RelayController.shared.phoneToolDestination = destination
        }
        #endif
        return .result()
    }
}
