package app.ezcall.android

import java.io.DataInputStream
import java.io.OutputStream

internal object BluetoothMediaWire {
    const val CAPABILITY = "ble_coc_audio_v1"
    const val OFFER = "ble_coc_offer"
    const val PROOF_BYTES = 32
    const val MAX_PACKET = 512
    const val OPEN_TIMEOUT_MS = 4_000L
    const val WRITE_TIMEOUT_MS = 400L

    fun gattPayload(mtu: Int) = (mtu - 3).coerceIn(20, MAX_PACKET)

    fun proof(token: ByteArray, sender: Boolean): ByteArray {
        val role = if (sender) "sender" else "receiver"
        return Wire.hmac(token, "ezcall/ble-coc/1/$role".toByteArray())
    }

    fun frame(packet: ByteArray): ByteArray {
        require(packet.size in 1..MAX_PACKET)
        return byteArrayOf((packet.size ushr 8).toByte(), packet.size.toByte()) + packet
    }

    fun read(input: DataInputStream): ByteArray {
        val size = input.readUnsignedShort()
        require(size in 1..MAX_PACKET)
        return ByteArray(size).also(input::readFully)
    }

    fun write(output: OutputStream, frame: ByteArray, maxChunk: Int) {
        require(maxChunk > 0)
        for (offset in frame.indices step maxChunk) {
            output.write(frame, offset, minOf(maxChunk, frame.size - offset))
        }
    }
}
