import Foundation
import Network
import NetworkExtension
import Security

final class PacketTunnelProvider: NEPacketTunnelProvider {
    private let queue = DispatchQueue(label: "app.ezcall.tunnel")
    private var connection: NWConnection?
    private var completion: ((Error?) -> Void)?
    private var heartbeat: DispatchSourceTimer?
    private var lastReceived = DispatchTime.now()
    private var online = false

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        queue.async {
            guard let host = options?["host"] as? String, let ip = IPv4Address(host),
                  let port = options?["port"] as? NSNumber, let endpoint = NWEndpoint.Port(rawValue: port.uint16Value),
                  let cert = options?["cert"] as? Data, let token = options?["token"] as? Data, token.count == 32
            else { completionHandler(URLError(.badURL)); return }
            self.completion = completionHandler
            let tls = NWProtocolTLS.Options()
            sec_protocol_options_set_min_tls_protocol_version(tls.securityProtocolOptions, .TLSv13)
            // Authenticate this session's exact leaf from the paired control link.
            sec_protocol_options_set_verify_block(tls.securityProtocolOptions, { _, trust, verify in
                let value = sec_trust_copy_ref(trust).takeRetainedValue()
                let chain = SecTrustCopyCertificateChain(value) as? [SecCertificate]
                verify(chain?.first.map { SecCertificateCopyData($0) as Data } == cert)
            }, self.queue)
            let tcp = NWProtocolTCP.Options()
            tcp.noDelay = true
            let parameters = NWParameters(tls: tls, tcp: tcp)
            parameters.requiredInterfaceType = .wifi
            let link = NWConnection(host: .ipv4(ip), port: endpoint, using: parameters)
            self.connection = link
            link.stateUpdateHandler = { [weak self] state in
                guard let self, self.connection != nil else { return }
                switch state {
                case .ready:
                    self.send(token)
                    self.receive(1) { ack in
                        guard ack.first == 1 else { self.lost(); return }
                        self.configure(host: host, ipv6: (options?["ipv6"] as? NSNumber)?.boolValue == true)
                    }
                case .failed, .cancelled: self.lost()
                default: break
                }
            }
            link.start(queue: self.queue)
            self.queue.asyncAfter(deadline: .now() + 20) { [weak self] in
                if self?.completion != nil { self?.lost() }
            }
        }
    }

    private func configure(host: String, ipv6: Bool) {
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: host)
        settings.mtu = 1280
        let v4 = NEIPv4Settings(addresses: ["10.82.0.2"], subnetMasks: ["255.255.255.255"])
        v4.includedRoutes = [.default()]
        settings.ipv4Settings = v4
        // Capture both families, even if the sender can only forward IPv4.
        let v6 = NEIPv6Settings(addresses: ["fd42:455a::2"], networkPrefixLengths: [128])
        v6.includedRoutes = [.default()]
        settings.ipv6Settings = v6
        let dns = NEDNSSettings(servers: ["10.82.0.1"])
        dns.matchDomains = [""]
        settings.dnsSettings = dns
        setTunnelNetworkSettings(settings) { error in
            self.queue.async {
                guard self.connection != nil else { return }
                guard error == nil else { self.lost(); return }
                self.online = true
                self.lastReceived = .now()
                self.completion?(nil)
                self.completion = nil
                self.readFrames()
                self.upload(ipv6: ipv6)
                let timer = DispatchSource.makeTimerSource(queue: self.queue)
                self.heartbeat = timer
                timer.schedule(deadline: .now() + 12, repeating: 12)
                timer.setEventHandler { [weak self] in
                    guard let self else { return }
                    if .now() > self.lastReceived + 36 { self.lost() }
                    else { self.send(Data([0, 0])) }
                }
                timer.resume()
            }
        }
    }

    private func send(_ data: Data, next: (() -> Void)? = nil) {
        connection?.send(content: data, completion: .contentProcessed { [weak self] error in
            if error != nil { self?.lost() } else { next?() }
        })
    }

    private func upload(ipv6: Bool) {
        guard connection != nil else { return }
        packetFlow.readPackets { [weak self] packets, _ in
            guard let self else { return }
            self.queue.async {
                guard self.connection != nil else { return }
                var buffer = Data()
                for packet in packets where (20...1280).contains(packet.count) {
                    if !ipv6 && packet.first.map({ $0 >> 4 }) == 6 { continue }
                    buffer.append(UInt8(packet.count >> 8))
                    buffer.append(UInt8(packet.count & 255))
                    buffer.append(packet)
                }
                if buffer.isEmpty { self.upload(ipv6: ipv6) }
                else { self.send(buffer) { self.upload(ipv6: ipv6) } }
            }
        }
    }

    private func receive(_ count: Int, then: @escaping (Data) -> Void) {
        connection?.receive(minimumIncompleteLength: count, maximumLength: count) { [weak self] data, _, _, error in
            guard let self, self.connection != nil else { return }
            guard error == nil, let data, data.count == count else { self.lost(); return }
            self.lastReceived = .now()
            then(data)
        }
    }

    private func readFrames() {
        receive(2) { bytes in
            let size = bytes.reduce(0) { ($0 << 8) | Int($1) }
            if size == 0 { self.readFrames(); return }
            guard (20...1280).contains(size) else { self.lost(); return }
            self.receive(size) { packet in
                let family = packet.first.map { $0 >> 4 } == 6 ? AF_INET6 : AF_INET
                self.packetFlow.writePackets([packet], withProtocols: [NSNumber(value: family)])
                self.readFrames()
            }
        }
    }

    private func lost() {
        connection?.cancel()
        connection = nil
        heartbeat?.cancel()
        heartbeat = nil
        completion?(URLError(.networkConnectionLost))
        completion = nil
        // Keep the installed routes until an explicit disconnect, preventing
        // a silent change to ordinary internet when the sender disappears.
        if online { reasserting = true }
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        queue.async {
            self.online = false
            self.lost()
            completionHandler()
        }
    }
}
