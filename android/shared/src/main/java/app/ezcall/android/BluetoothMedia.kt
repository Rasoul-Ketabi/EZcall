package app.ezcall.android

import android.annotation.SuppressLint
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.SystemClock
import java.io.Closeable
import java.io.DataInputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/** One authenticated audio stream bound to the peer that owns the GATT session. Handler owns the send slot. */
@SuppressLint("MissingPermission")
internal class BluetoothMedia(
    private val handler: Handler,
    private val token: ByteArray,
    private val listener: BluetoothServerSocket? = null,
    private val client: BluetoothSocket? = null,
    private val accept: (BluetoothSocket) -> Boolean = { true },
    private val onState: (BluetoothMedia, Boolean) -> Unit,
    private val onAudio: (ByteArray) -> Unit,
    private val onWritable: () -> Unit
) : Closeable {
    private val socketLock = Any()
    private var socket = client
    @Volatile private var closed = false
    private var authenticated = false
    private var writing = false
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "ezcall-coc-write").apply { isDaemon = true }
    }
    private val receiveSlot = Semaphore(1)
    private val timeout = Runnable { fail() }
    val ready get() = authenticated && !closed

    fun start() {
        handler.postDelayed(timeout, BluetoothMediaWire.OPEN_TIMEOUT_MS)
        thread(name = "ezcall-coc-read", isDaemon = true) {
            try {
                val connected = if (listener == null) checkNotNull(client).also { it.connect() } else {
                    listener.accept().also { accepted ->
                        synchronized(socketLock) {
                            if (!closed) socket = accepted
                            else {
                                accepted.close()
                                return@thread
                            }
                        }
                        listener.close()
                        require(accept(accepted))
                    }
                }
                val input = DataInputStream(connected.inputStream)
                val output = connected.outputStream
                val chunk = connected.maxTransmitPacketSize
                val sender = listener != null
                fun sendProof(fromSender: Boolean) = BluetoothMediaWire.write(output,
                    BluetoothMediaWire.frame(BluetoothMediaWire.proof(token, fromSender)), chunk)
                fun verifyProof(fromSender: Boolean) = require(MessageDigest.isEqual(
                    BluetoothMediaWire.proof(token, fromSender), BluetoothMediaWire.read(input)))
                if (sender) {
                    sendProof(true)
                    verifyProof(false)
                } else {
                    verifyProof(true)
                    sendProof(false)
                }
                handler.post {
                    if (closed) return@post
                    handler.removeCallbacks(timeout)
                    authenticated = true
                    onState(this, true)
                }
                while (!closed) {
                    val packet = BluetoothMediaWire.read(input)
                    if (receiveSlot.tryAcquire()) {
                        handler.post {
                            try { if (ready) onAudio(packet) } finally { receiveSlot.release() }
                        }
                    }
                }
            } catch (_: Exception) {
                handler.post { fail() }
            }
        }
    }

    fun send(packet: ByteArray, expiresAt: Long): Boolean {
        val connection = synchronized(socketLock) { socket } ?: return false
        if (!ready || writing || SystemClock.elapsedRealtime() >= expiresAt) return false
        writing = true
        handler.postDelayed(timeout, BluetoothMediaWire.WRITE_TIMEOUT_MS)
        writer.execute {
            try {
                if (!closed && SystemClock.elapsedRealtime() < expiresAt) BluetoothMediaWire.write(
                    connection.outputStream, BluetoothMediaWire.frame(packet), connection.maxTransmitPacketSize
                )
                handler.post {
                    if (closed) return@post
                    handler.removeCallbacks(timeout)
                    writing = false
                    onWritable()
                }
            } catch (_: Exception) {
                handler.post { fail() }
            }
        }
        return true
    }

    private fun fail() {
        if (closed) return
        close()
        onState(this, false)
    }

    override fun close() {
        handler.removeCallbacks(timeout)
        val old = synchronized(socketLock) {
            closed = true
            socket.also { socket = null }
        }
        writer.shutdownNow()
        runCatching { listener?.close() }
        runCatching { old?.close() }
    }
}
