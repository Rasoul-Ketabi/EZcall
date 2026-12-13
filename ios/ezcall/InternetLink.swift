import CryptoKit
import Foundation
@preconcurrency import WebRTC

/// Only previously paired devices can authenticate a description or open the wire session.
@MainActor
final class InternetLink: NSObject, @preconcurrency RTCPeerConnectionDelegate, @preconcurrency RTCDataChannelDelegate {
    private static let factory: RTCPeerConnectionFactory = {
        RTCInitializeSSL()
        return RTCPeerConnectionFactory()
    }()
    private var socket: URLSessionWebSocketTask?
    private var session: URLSession?
    private var peer: RTCPeerConnection?
    private var control: RTCDataChannel?
    private var audio: RTCDataChannel?
    private var deadline: Task<Void, Never>?
    private var signal: Task<Void, Never>?
    private var ping: Task<Void, Never>?
    private var loss: Task<Void, Never>?
    private var stopped = false
    private(set) var ready = false
    private(set) var matched = false
    private(set) var answeredEarly = false
    var collectAllCandidates = false
    private var probe: Task<Void, Never>?

    func checkSignaling() {
        guard !stopped, !matched, let socket, socket.state == .running, probe == nil else { return }
        probe = Task { [weak self] in
            do { try await Task.sleep(for: .seconds(8)) } catch { return }
            if self?.matched == false { self?.fail() }
        }
        socket.sendPing { [weak self] error in
            Task { @MainActor in
                guard let self, !self.stopped, !self.matched else { return }
                self.probe?.cancel()
                self.probe = nil
                if error != nil { self.fail() }
            }
        }
    }
    var opened: (() -> Void)?
    var packet: ((Data) -> Void)?
    var media: ((Data) -> Void)?
    var ended: (() -> Void)?

    private func mac(_ key: Data, _ label: String) -> Data {
        Data(HMAC<SHA256>.authenticationCode(for: Data(label.utf8), using: SymmetricKey(data: key)))
    }

    private struct Welcome: Decodable {
        let id: String
        let key: String
        let username: String?
        let credential: String?
    }

    private static let hubs = [
        URL(string: "wss://ezcall-connect.ehsatnb.workers.dev/v1/link")!,
        URL(string: "wss://ezcall-connect-backup.e1gszq85ysqhuo635nweegodhk-wo.workers.dev/v1/link")!
    ]
    private static var pausedUntil = [Date.distantPast, Date.distantPast]
    private var matchLimit: Task<Void, Never>?

    static func available(_ index: Int) -> Bool { pausedUntil[index] <= Date() }

    func start(keys: [Data], hub: Int, quickFallback: Bool) {
        let rooms = keys.map { mac($0, "ezcall/v1/room").map { String(format: "%02x", $0) }.joined() }
        var request = URLRequest(url: Self.hubs[hub])
        request.setValue("EZ r " + rooms.joined(separator: " "), forHTTPHeaderField: "Authorization")
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForResource = 86400
        let session = URLSession(configuration: config)
        self.session = session
        let task = session.webSocketTask(with: request)
        socket = task
        task.resume()
        matchLimit = Task { [weak self] in
            do { try await Task.sleep(for: .seconds(quickFallback ? 5 : 60)) } catch { return }
            if self?.matched == false { self?.fail() }
        }
        ping = Task { [weak self] in
            while !Task.isCancelled {
                do { try await Task.sleep(for: .seconds(45)) } catch { return }
                guard self?.socket != nil else { return }
                self?.checkSignaling()
            }
        }
        signal = Task { [weak self] in
            do {
                guard case .string(let first) = try await task.receive(),
                      first.utf8.count < 4096 else { throw WireError.malformed }
                let hello = try JSONDecoder().decode(Welcome.self, from: Data(first.utf8))
                guard let index = rooms.firstIndex(of: hello.key), UUID(uuidString: hello.id) != nil,
                      let self, !self.stopped else { throw WireError.malformed }
                self.matched = true
                self.matchLimit?.cancel()
                self.probe?.cancel()
                self.deadline = Task { [weak self] in
                    do { try await Task.sleep(for: .seconds(35)) } catch { return }
                    self?.fail()
                }
                guard case .string(let encoded) = try await task.receive(), encoded.utf8.count <= 48000,
                      let sealed = Data(base64Encoded: encoded), !self.stopped else { throw WireError.malformed }
                let label = "ezcall/v1/sdp/" + hello.id + "/"
                let plain = try AES.GCM.open(AES.GCM.SealedBox(combined: sealed),
                    using: SymmetricKey(data: self.mac(keys[index],label + "s")))
                guard let offer = String(data: plain, encoding: .utf8) else { throw WireError.malformed }
                let answer = try await self.answer(offer, hello: hello)
                let box = try AES.GCM.seal(Data(answer.utf8),using: SymmetricKey(data: self.mac(keys[index],label + "r")))
                guard let bytes = box.combined else { throw WireError.malformed }
                try await task.send(.string(bytes.base64EncodedString()))
                self.ping?.cancel()
                self.socket = nil
                self.session?.finishTasksAndInvalidate()
                self.session = nil
            } catch {
                if let response = task.response as? HTTPURLResponse, response.statusCode == 429 {
                    let seconds = Double(response.value(forHTTPHeaderField: "Retry-After") ?? "") ?? 60
                    Self.pausedUntil[hub] = Date().addingTimeInterval(min(86400, max(1, seconds)))
                }
                self?.fail()
            }
        }
    }

    private func answer(_ offer: String, hello: Welcome) async throws -> String {
        let config = RTCConfiguration()
        config.sdpSemantics = .unifiedPlan
        var servers = [RTCIceServer(urlStrings: ["stun:stun.cloudflare.com:3478"])]
        if let username = hello.username, let password = hello.credential {
            servers.append(RTCIceServer(urlStrings: ["turn:turn.cloudflare.com:3478?transport=udp",
                "turns:turn.cloudflare.com:5349?transport=tcp"], username: username, credential: password))
        }
        config.iceServers = servers
        let constraints = RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)
        guard let pc = Self.factory.peerConnection(with: config, constraints: constraints, delegate: self) else {
            throw WireError.malformed
        }
        peer = pc
        func channel(_ voice: Bool) throws -> RTCDataChannel {
            let options = RTCDataChannelConfiguration()
            options.isNegotiated = true
            options.channelId = voice ? 2 : 0
            if voice { options.isOrdered = false; options.maxRetransmits = 0 }
            guard let c = pc.dataChannel(forLabel: voice ? "voice" : "control", configuration: options) else {
                throw WireError.malformed
            }
            c.delegate = self
            return c
        }
        control = try channel(false)
        audio = try channel(true)
        try await pc.setRemoteDescription(RTCSessionDescription(type: .offer, sdp: offer))
        let answer = try await pc.answer(for: constraints)
        try await pc.setLocalDescription(answer)
        // The Worker forwards just one answer. Keep the full window when a relay
        // is configured, after a failed fast attempt, or without a matching UDP family.
        let fast = !collectAllCandidates && hello.username == nil
        let families = fast ? Self.mappedFamilies(offer) : []
        var usableSince: Int?
        for tick in 0..<170 {
            guard !stopped else { throw WireError.malformed }
            if pc.iceGatheringState == .complete { break }
            if !families.isEmpty, let sdp = pc.localDescription?.sdp,
               !families.isDisjoint(with: Self.mappedFamilies(sdp)) {
                if let first = usableSince, tick - first >= 3 {
                    answeredEarly = true
                    return sdp
                }
                usableSince = usableSince ?? tick
            } else {
                usableSince = nil
            }
            try await Task.sleep(for: .milliseconds(50))
        }
        guard !stopped, let local = pc.localDescription else { throw WireError.malformed }
        return local.sdp
    }

    private static func mappedFamilies(_ sdp: String) -> Set<Int> {
        var result = Set<Int>()
        for line in sdp.split(whereSeparator: { $0.isNewline }) where line.hasPrefix("a=candidate:") {
            let fields = line.split(separator: " ")
            guard fields.count >= 8, fields[1] == "1", fields[2].lowercased() == "udp",
                  fields[6] == "typ", fields[7] == "srflx" else { continue }
            result.insert(fields[4].contains(":") ? 6 : 4)
        }
        return result
    }

    @discardableResult func send(_ bytes: Data, voice: Bool = false) -> Bool {
        guard ready, let c = voice ? audio : control, c.readyState == .open,
              !voice || c.bufferedAmount <= 4096 else { return false }
        return c.sendData(RTCDataBuffer(data: bytes, isBinary: true))
    }

    func close() {
        guard !stopped else { return }
        stopped = true
        ready = false
        deadline?.cancel()
        matchLimit?.cancel()
        loss?.cancel()
        probe?.cancel()
        signal?.cancel()
        ping?.cancel()
        socket?.cancel(with: .normalClosure, reason: nil)
        session?.invalidateAndCancel()
        control?.delegate = nil
        audio?.delegate = nil
        peer?.delegate = nil
        peer?.close()
        peer = nil
        control = nil
        audio = nil
    }

    private func fail() {
        guard !stopped else { return }
        close()
        ended?()
    }

    nonisolated func dataChannelDidChangeState(_ channel: RTCDataChannel) {
        let id = channel.channelId, state = channel.readyState
        Task { @MainActor [weak self] in
            guard let self, !self.stopped else { return }
            if state == .open && id == 0 && !self.ready {
                self.ready = true
                self.deadline?.cancel()
                self.opened?()
            } else if state == .closed || state == .closing { self.fail() }
        }
    }

    nonisolated func dataChannel(_ channel: RTCDataChannel, didReceiveMessageWith buffer: RTCDataBuffer) {
        let id = channel.channelId, data = buffer.data
        guard buffer.isBinary, data.count <= (id == 0 ? 65536 : 1100) else { return }
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.stopped else { return }
            if id == 0 { self.packet?(data) } else { self.media?(data) }
        }
    }
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange state: RTCIceConnectionState) {
        Task { @MainActor [weak self] in
            guard let self, !self.stopped else { return }
            self.loss?.cancel()
            if state == .failed || state == .closed { self.fail() }
            if state == .disconnected {
                self.loss = Task { [weak self] in
                    do { try await Task.sleep(for: .seconds(6)) } catch { return }
                    self?.fail()
                }
            }
        }
    }
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didChange state: RTCSignalingState) {}
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didChange state: RTCIceGatheringState) {}
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didAdd stream: RTCMediaStream) {}
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didRemove stream: RTCMediaStream) {}
    nonisolated func peerConnectionShouldNegotiate(_ pc: RTCPeerConnection) {}
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didGenerate candidate: RTCIceCandidate) {}
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didRemove candidates: [RTCIceCandidate]) {}
    nonisolated func peerConnection(_ pc: RTCPeerConnection, didOpen channel: RTCDataChannel) { channel.close() }
}
