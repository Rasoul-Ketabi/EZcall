import Combine
import Foundation
import NetworkExtension

@MainActor
final class SenderTunnel: ObservableObject {
    static let shared = SenderTunnel()
    private var providerID: String { (Bundle.main.bundleIdentifier ?? "app.xcall.relay") + ".tunnel" }
    private var manager: NETunnelProviderManager?
    private var observer: AnyCancellable?
    private var pending: String?
    @Published private(set) var busy = false
    @Published private(set) var status: NEVPNStatus = .disconnected
    @Published private(set) var failed = false

    struct Offer: Decodable {
        let id: String
        let host: String
        let port: Int
        let cert: Data
        let token: Data
        let ipv6: Bool
    }

    var active: Bool { status != .disconnected && status != .invalid }

    private func load() async throws {
        let profiles = try await NETunnelProviderManager.loadAllFromPreferences()
        manager = profiles.first { ($0.protocolConfiguration as? NETunnelProviderProtocol)?.providerBundleIdentifier == providerID }
        observe()
    }

    func refresh() async {
        if !busy { try? await load() }
    }

    private func observe() {
        status = manager?.connection.status ?? .disconnected
        observer = NotificationCenter.default.publisher(for: .NEVPNStatusDidChange, object: manager?.connection)
            .receive(on: RunLoop.main).sink { [weak self] _ in
                guard let self else { return }
                let previous = self.status
                self.status = self.manager?.connection.status ?? .disconnected
                if previous == .connecting && self.status == .disconnected { self.failed = true }
            }
    }

    func connect(relay: RelayController) async {
        guard !busy && !active else { return }
        busy = true
        failed = false
        do {
            try await load()
            if active { busy = false; return }
            if manager?.isEnabled != true {
                let profile = manager ?? NETunnelProviderManager()
                let config = NETunnelProviderProtocol()
                config.providerBundleIdentifier = providerID
                config.serverAddress = "EasyCall"
                config.disconnectOnSleep = false
                profile.protocolConfiguration = config
                profile.localizedDescription = "EasyCall"
                profile.isEnabled = true
                try await profile.saveToPreferences()
                try await profile.loadFromPreferences()
                manager = profile
                observe()
            }
            guard busy, relay.senderStatus?.vpn_tunnel == true, relay.senderStatus?.vpn_allowed == true else {
                fail()
                return
            }
            let id = UUID().uuidString
            pending = id
            relay.requestVPNShare(tunnelID: id)
            Task {
                try? await Task.sleep(for: .seconds(25))
                if pending == id { fail() }
            }
        } catch { fail() }
    }

    func accept(_ offer: Offer) {
        guard offer.id == pending else { return }
        guard LanAudio.isLocalAddress(offer.host), (1...65535).contains(offer.port),
              offer.token.count == 32, !offer.cert.isEmpty, offer.cert.count < 4096,
              let session = manager?.connection as? NETunnelProviderSession else { fail(); return }
        do {
            // Pass one-use credentials in memory, never in the saved profile.
            try session.startTunnel(options: ["host": offer.host as NSString, "port": NSNumber(value: offer.port),
                "cert": offer.cert as NSData, "token": offer.token as NSData, "ipv6": NSNumber(value: offer.ipv6)])
            pending = nil
            busy = false
            status = session.status
        } catch { fail() }
    }

    func fail() {
        pending = nil
        failed = true
        busy = false
    }

    func linkLost() {
        if pending != nil { fail() }
    }

    func unavailable(_ id: String?) -> Bool {
        guard let id, pending == id else { return false }
        fail()
        return true
    }

    func stop() {
        pending = nil
        busy = false
        failed = false
        manager?.connection.stopVPNTunnel()
    }
}
