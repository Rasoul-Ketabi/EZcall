import CoreBluetooth
import CryptoKit
import Foundation

@MainActor
final class BluetoothMedia: NSObject, @preconcurrency StreamDelegate {
    static let maxPacket = 512

    private let channel: CBL2CAPChannel
    private let input: InputStream
    private let output: OutputStream
    private let key: SymmetricKey
    private let receiverProof: Data
    private let onState: (BluetoothMedia, Bool) -> Void
    private let onAudio: (Data) -> Void
    private let onWritable: () -> Void
    private var incoming = Data()
    private var outgoing = Data()
    private var offset = 0
    private var verified = false
    private var closed = false
    private var timeout: Task<Void, Never>?
    private(set) var ready = false

    init?(channel: CBL2CAPChannel, token: Data, onState: @escaping (BluetoothMedia, Bool) -> Void,
          onAudio: @escaping (Data) -> Void, onWritable: @escaping () -> Void) {
        guard let input = channel.inputStream, let output = channel.outputStream else { return nil }
        self.channel = channel
        self.input = input
        self.output = output
        let key = SymmetricKey(data: token)
        self.key = key
        receiverProof = Data(HMAC<SHA256>.authenticationCode(for: Data("ezcall/ble-coc/1/receiver".utf8), using: key))
        self.onState = onState
        self.onAudio = onAudio
        self.onWritable = onWritable
        super.init()
    }

    func start() {
        armTimeout(.seconds(4))
        for stream: Stream in [input, output] {
            stream.delegate = self
            stream.schedule(in: .main, forMode: .common)
            stream.open()
        }
    }

    func close() {
        closed = true
        ready = false
        timeout?.cancel()
        for stream: Stream in [input, output] {
            stream.delegate = nil
            stream.remove(from: .main, forMode: .common)
            stream.close()
        }
    }

    func send(_ packet: Data) -> Bool {
        guard ready, outgoing.isEmpty, (1...Self.maxPacket).contains(packet.count) else { return false }
        armTimeout(.milliseconds(400))
        writeFrame(packet)
        return true
    }

    func stream(_ stream: Stream, handle event: Stream.Event) {
        guard !closed else { return }
        switch event {
        case .hasBytesAvailable: read()
        case .hasSpaceAvailable: flush()
        case .errorOccurred, .endEncountered: fail()
        default: break
        }
    }

    private func read() {
        var buffer = [UInt8](repeating: 0, count: Self.maxPacket)
        let count = input.read(&buffer, maxLength: Self.maxPacket)
        guard count > 0 else { fail(); return }
        incoming.append(contentsOf: buffer.prefix(count))
        while incoming.count >= 2 {
            let size = Int(incoming[incoming.startIndex]) * 256 + Int(incoming[incoming.startIndex + 1])
            guard (1...Self.maxPacket).contains(size) else { fail(); return }
            guard incoming.count >= size + 2 else { return }
            let packet = Data(incoming.dropFirst(2).prefix(size))
            incoming.removeFirst(size + 2)
            if !verified {
                guard HMAC<SHA256>.isValidAuthenticationCode(
                    packet, authenticating: Data("ezcall/ble-coc/1/sender".utf8), using: key
                ) else { fail(); return }
                verified = true
                writeFrame(receiverProof)
            } else if ready {
                onAudio(packet)
            } else {
                fail()
                return
            }
        }
    }

    private func writeFrame(_ packet: Data) {
        outgoing = Data([UInt8(packet.count >> 8), UInt8(truncatingIfNeeded: packet.count)]) + packet
        offset = 0
        flush()
    }

    private func flush() {
        while offset < outgoing.count, output.hasSpaceAvailable {
            let count = outgoing.withUnsafeBytes { bytes in
                guard let start = bytes.bindMemory(to: UInt8.self).baseAddress else { return -1 }
                return output.write(start.advanced(by: offset), maxLength: bytes.count - offset)
            }
            if count < 0 { fail(); return }
            if count == 0 { return }
            offset += count
        }
        guard !outgoing.isEmpty, offset == outgoing.count else { return }
        outgoing.removeAll(keepingCapacity: true)
        timeout?.cancel()
        if ready {
            Task { [weak self] in
                guard let self, self.ready else { return }
                self.onWritable()
            }
        } else {
            ready = true
            onState(self, true)
        }
    }

    private func armTimeout(_ duration: Duration) {
        timeout?.cancel()
        timeout = Task { [weak self] in
            do { try await Task.sleep(for: duration) } catch { return }
            self?.fail()
        }
    }

    private func fail() {
        guard !closed else { return }
        close()
        onState(self, false)
    }
}
