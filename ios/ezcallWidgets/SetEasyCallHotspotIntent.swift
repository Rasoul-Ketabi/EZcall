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
