import Foundation

// Check call-routing source on hosts without CallKit.
func read(_ file: String) throws -> String {
    try String(contentsOfFile: "ios/ezcall/\(file).swift", encoding: .utf8)
        .replacingOccurrences(of: "\r\n", with: "\n")
}

func method(_ source: String, _ signature: String, at indentation: String = "    ") -> String {
    guard let start = source.range(of: signature),
          let end = source.range(of: "\n\(indentation)}", range: start.upperBound..<source.endIndex) else {
        fatalError("Missing method body for \(signature)")
    }
    return String(source[start.upperBound..<end.lowerBound])
}

func expect(_ source: String, _ text: String, line: UInt = #line) {
    precondition(source.contains(text), "Missing \(text)", line: line)
}

func expectOrder(_ source: String, _ first: String, _ second: String, line: UInt = #line) {
    guard let firstRange = source.range(of: first), let secondRange = source.range(of: second) else {
        fatalError("Missing \(first) or \(second)", line: line)
    }
    precondition(firstRange.lowerBound < secondRange.lowerBound, "\(first) must precede \(second)", line: line)
}

let bridge = try read("CallBridge")
let relay = try read("RelayController")
let app = try read("EzcallApp")
let phoneTools = try read("PhoneToolsView")
let view = try read("InCallView")
let siri = try read("SiriShortcuts")

let end = method(bridge, "perform action: CXEndCallAction)")
precondition(bridge.components(separatedBy: ".callHangUp(").count == 2)
let answerExpiry = end.components(separatedBy: "if answerExpired && !fromApp {")
precondition(answerExpiry.count == 2)
let paths = answerExpiry[1].components(separatedBy: "} else {")
precondition(paths.count >= 2)
expect(paths[0], "relay?.callPresentationEnded(id)")
expect(paths[1], "relay?.callHangUp(id)")

let observer = method(bridge, "func callObserver(")
expect(observer, "guard entries[call.uuid] != nil else { return }")
expect(end, "let id = action.callUUID")
expect(end, "if let entry = entries.removeValue(forKey: id)")

let start = method(bridge, "perform action: CXStartCallAction)")
expect(start, "\n        provider.reportCall(with: id, updated: update(")
expect(method(bridge, "func update("), "update.supportsHolding = hold")
let hold = method(bridge, "perform action: CXSetHeldCallAction)")
expectOrder(hold, "relay?.managedHoldState(id)", "relay?.setManagedHold(id")
expect(hold, "action.fail()")

for signature in ["func callObserver(", "timedOutPerforming action: CXAction)"] {
    expect(method(bridge, signature), "relay?.callPresentationEnded(")
}
let hangup = method(relay, "func callHangUp(")
let queueAssignment = "pendingHangUp = (id, recoveryDeadline)"
expect(hangup, queueAssignment)
let assignmentPattern = try NSRegularExpression(pattern: #"pendingHangUp = (?!nil\b)[^\r\n]*"#)
let assignments = assignmentPattern.matches(in: relay, range: NSRange(relay.startIndex..., in: relay))
    .map { (relay as NSString).substring(with: $0.range) }
precondition(assignments == [queueAssignment])
expect(hangup, "sendHangUp(id)")
let sendHangUp = method(relay, "func sendHangUp(")
expectOrder(sendHangUp, #"send(type: "call_end", id: id.uuidString.lowercased())"#, "closeOutgoingDial(id)")
expect(sendHangUp, "if handshake == .authenticated, sentOutgoingCall?.id == id,")
expect(sendHangUp, "activeCall.flatMap({ UUID(uuidString: $0.id) }) != id")
precondition(relay.components(separatedBy: #""call_end""#).count == 2)
expect(relay, "if ContinuousClock.now < pendingHangUp.deadline {")
expect(method(relay, "func completeHandshake("), "sendHangUp(pendingHangUp.id)")

let dial = method(relay, "func dial(_ number: String,")
let prepare = method(relay, "func prepareOutgoingDial(")
let request = method(relay, "func requestOutgoingCall(")
let callDial = method(relay, "func callDial(")
expect(dial, "phoneCall == nil")
expectOrder(dial, "prepareOutgoingDial(id", "requestOutgoingCall(id")
expect(prepare, "phoneCall = PhoneCall(id: id")
expect(request, "CXStartCallAction(call: id,")
expect(callDial, "outgoingDial?.id == id")
expect(callDial, "outgoingDial?.sent == false")
expect(callDial, #"OutgoingRequest(type: "call_dial", id: id.uuidString.lowercased()"#)
expect(callDial, "sim: outgoingDial?.sim")

expect(dial, "outgoingCallIDs.insert(id)")
expect(callDial, "outgoingDial == nil, phoneCall == nil")
expectOrder(callDial, "outgoingCallIDs.insert(id).inserted", "prepareOutgoingDial(id")

expect(method(relay, "func phoneCallEnded("), "outgoingDial?.id != id")
let endPhoneCall = method(relay, "func endPhoneCall(")
expect(endPhoneCall, "call.id == id")
expect(endPhoneCall, "callHangUp(id)")
let route = method(relay, "func route(").components(separatedBy: "case .active:")
precondition(route.count == 2)
let callStates = route[1].components(separatedBy: "case .ended:")
precondition(callStates.count == 2)
expect(callStates[0], "phoneCallConnected(id")
expect(callStates[1], "closeOutgoingDial(id)")
expect(method(relay, "func closeOutgoingDial("), "outgoingDial?.id == id")

expect(method(relay, "func beginCallRecovery("), "if let outgoing = sentOutgoingCall")
let events = method(relay, "func handle(_ header:")
expect(events, "if matchesOutgoing, callReconnecting, call.state == .active")
expect(events, "!outgoingCallIDs.contains(id) || sentOutgoingCall?.id == id")
expect(events, "sentOutgoingCall?.id == id || queuedAnswer == id || calls.has(id) else { return }")
expect(events, #"if !receivedCapabilities, capabilities.audio_retry == true"#)
expect(events, #"send(type: "audio_retry_support", id:"#)
let audioOffer = method(relay, "private func startAudio(_ start:")
expectOrder(audioOffer, "acceptsCallAudio(id)", "stopAudio()")
expectOrder(audioOffer, "session <= latestAudioSession", "stopAudio()")
let audioEligibility = method(relay, "private func acceptsCallAudio(")
expect(audioEligibility, "pendingHangUp?.id != id")
expect(audioEligibility, "call.owned && (call.state == .active || call.state == .dialing)")

precondition(app.components(separatedBy: "presentVisibleCall()").count >= 4)
expect(method(app, "func updateCallWindow()"), "relay.phoneCall?.id == id")
expect(app, "call.id == minimizedCall")
expect(view, "call.id == callID")
expect(view, "relay.endPhoneCall(call.id)")

let siriHandler = method(app, "handlerFor intent: INIntent")
expect(siriHandler, "guard intent is INStartCallIntent")
expect(siriHandler, "return SiriCallHandler()")
expect(app, #".onContinueUserActivity("INStartCallIntent", perform: redial)"#)
let siriCall = method(siri, "func handle(intent: INStartCallIntent")
expect(siriCall, "contacts.count == 1")
expect(siriCall, "phoneNumber(person) != nil")
expectOrder(siriCall, ".failureContactNotSupportedByApp", ".continueInApp")
expect(siri, ".disambiguation(with: matches)")

let chooseRecipient = method(siri, "struct ChooseCallRecipientIntent: AppIntent")
expect(chooseRecipient, "RelayController.shared.siriDestination = .call")
precondition(!chooseRecipient.contains("relay.dial"))
let composeMessage = method(siri, "struct ComposeAndroidSMSIntent: AppIntent")
expect(composeMessage, "RelayController.shared.siriDestination = .message")
precondition(!composeMessage.contains("relay.sendSMS"))
let openSiri = method(app, "func openSiriDestinationIfReady()")
expectOrder(openSiri, "UIApplication.shared.isProtectedDataAvailable", "relay.siriDestination = nil")
expectOrder(openSiri, "case .call:", "choosingCallRecipient = true")
expectOrder(openSiri, "case .message:", "composingMessage = true")
expect(app, "if let number { relay.dial(number) }")

let callback = method(siri, "struct CallBackMissedCallIntent: AppIntent")
expectOrder(callback, "relay.data.missedCalls.first", "try await requestConfirmation")
expectOrder(callback, "try await requestConfirmation", "dialThroughSiri(relay, number: number)")
let siriDial = method(siri, "func dialThroughSiri(", at: "")
expectOrder(siriDial, "relay.needsHandsetAudioWarning", "relay.dial(number)")
expectOrder(siriDial, "relay.dial(number)", "if needsWarning")
expectOrder(method(relay, "func dial(_ number:"), "if needsHandsetAudioWarning", "prepareOutgoingDial")
expectOrder(callDial, "if needsHandsetAudioWarning && (appIsActive || canNotify)", "prepareOutgoingDial")
expect(callback, "relay.siriDestination = .confirmCallback(number)")
expectOrder(openSiri, "case .confirmCallback(let number):", "pendingCallback = Callback(number: number, missed: true)")
let widgetAction = method(app, "func openWidgetActionIfReady()")
expectOrder(widgetAction, "UIApplication.shared.isProtectedDataAvailable", "relay.widgetHistoryAddress(for: action)")
expect(widgetAction, "openURL(action.fallbackURL)")
expectOrder(widgetAction, "if intent != nil", "pendingRedial = PendingRedial(number: address")
expectOrder(widgetAction, "dialRecentIfReady()", "pendingCallback = Callback(number: address)")
expectOrder(widgetAction, "tab = .messages", "messagePath = [MessageDestination(address: address)]")
precondition(!widgetAction.contains("relay.dial("))
let widgetURL = method(app, "func openURL(")
expectOrder(widgetURL, "WidgetConnection.HistoryAction(url: url)", "pendingWidgetAction = action")
precondition(!widgetURL.contains("relay.widgetHistoryIntent ="))
expectOrder(widgetURL, "case .messages:", "tab = .messages")
expect(method(app, "private var phoneTabs:"), "set: { if tab != .messages { tab = $0 } }")
let connectionTest = method(siri, "struct CheckAndroidConnectionIntent: AppIntent")
expectOrder(connectionTest, "relay.testConnection()", "relay.testResult")
expectOrder(openSiri, "case .missedCalls:", "showsMissedCalls = true")
expectOrder(openSiri, "case .search(let name):", "contactQuery = name")

let networkControl = method(relay, "func setSenderNetworkFromControl(")
expectOrder(networkControl, "let target = enabled ?? !current", "requestSenderNetwork(setting, enabled: target)")
expectOrder(networkControl, "requestSenderNetwork(setting, enabled: target)",
            "waitForSenderControl(target) { setting.value(in: senderStatus) }")
let phoneControl = method(relay, "func setPhoneToolFromControl(")
expectOrder(phoneControl, "if tool == .hotspot", "setSenderNetworkFromControl(.hotspot, enabled: requestedValue)")
expectOrder(phoneControl, "try await prepareSenderControl", "let enabled = requestedValue ?? !current")
expectOrder(phoneControl, "let enabled = requestedValue ?? !current", "usePhoneTool(command)")
expectOrder(phoneControl, "usePhoneTool(command)", "waitForSenderControl(enabled) { tool.switchValue(in: liveStatusState) }")
expectOrder(method(relay, "func waitForSenderControl("), "while status == .connected, value() != enabled",
            "guard value() == enabled")
let phoneIntents = try String(contentsOfFile: "ios/ezcallWidgets/SetEasyCallHotspotIntent.swift", encoding: .utf8)
    .replacingOccurrences(of: "\r\n", with: "\n")
let homePhoneControl = method(phoneIntents, "struct SetWidgetPhoneToolIntent: LiveActivityIntent", at: "")
let hotspotControl = method(phoneIntents, "struct SetEasyCallHotspotIntent: SetValueIntent, LiveActivityIntent", at: "")
let controlCenterSwitch = method(phoneIntents, "struct SetPhoneToolIntent: SetValueIntent, LiveActivityIntent", at: "")
for control in [homePhoneControl, hotspotControl, controlCenterSwitch] {
    expect(control, "static let openAppWhenRun = false")
    expect(control, "supportedModes: IntentModes { .background }")
    expect(control, "IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication")
}
expect(hotspotControl, "RelayController.shared.setPhoneToolFromControl(.hotspot, enabled: value)")
expectOrder(homePhoneControl, "PhoneToolDestination.homeWidgetSwitches.contains(destination)",
            "WidgetConnection.updatePhoneRequests(for: activePairing)")
expectOrder(homePhoneControl, "$0.enqueue(destination.rawValue, enabled: enabled)",
            "RelayController.shared.processWidgetPhoneRequests(connectIfNeeded: true)")
let widgetQueue = method(relay, "func processWidgetPhoneRequests(")
expectOrder(widgetQueue, "handshake == .authenticated", "setPhoneToolFromControl(tool, enabled: request.enabled)")
expectOrder(widgetQueue, "tool.switchValue(in: liveStatusState) == request.enabled",
            "$0.finish(tool.rawValue, request: request, failed: !confirmed)")
let widgets = try String(contentsOfFile: "ios/ezcallWidgets/EzcallWidgets.swift", encoding: .utf8)
    .replacingOccurrences(of: "\r\n", with: "\n")
let widgetSwitch = method(widgets, "private func phoneTool(")
expectOrder(widgetSwitch, "if #available(iOS 17, *) {", "Button(intent: SetWidgetPhoneToolIntent(tool, enabled: target, pairingID: pairingID))")
expect(method(widgets, "private var widgetTapURL:"), "if #available(iOS 17, *) { return singleShortcut.map(destination)?.url }")
expect(method(widgets, "private func statusLink("), "Link(destination: WidgetDestination.status.url)")
let historyIntent = method(phoneIntents, "struct OpenWidgetHistoryIntent: AppIntent", at: "")
expect(historyIntent, "static let isDiscoverable = false")
expect(historyIntent, "IntentAuthenticationPolicy = .requiresLocalDeviceAuthentication")
expectOrder(historyIntent, "WidgetConnection.HistoryAction(kind: kind, section: section, token: token)",
            "RelayController.shared.widgetHistoryIntent = action")
let historyButton = method(widgets, "private func historyButton<Label: View>")
expectOrder(historyButton, "let action, action.kind == .call", "Button(intent: OpenWidgetHistoryIntent(action)")
expect(historyButton, "Link(destination: action?.url ?? fallback.url, label: label)")
expect(method(widgets, "private var historyCards:"), "Link(destination: WidgetConnection.HistoryAction(kind: .message, section: .messages, token: message.token).url)")
let sessionReset = method(relay, "private func clearSession(")
expect(sessionReset, "phoneToolCommand?.action == \"airplane\" && phoneToolCommand?.enabled == true")
expect(sessionReset, "phoneToolPending && !keepAirplaneRequest")
expect(method(relay, "private func finishPhoneTool("), #"send(PhoneToolsCommand(id: command.id, action: "airplane_ack"))"#)

expectOrder(method(app, "private func call()"), "sendCarrierEntry()", "relay.dial(number,")
expectOrder(method(app, "private func sendCarrierEntry()"), "entry.command(for: number)", "relay.usePhoneTool(command)")
let carrierCommand = method(phoneTools, "func command(for input:")
expectOrder(carrierCommand, "guard text.range(of: pattern", #""ussd_send" : "ussd_reply""#)

print("Call routing checks passed.")
