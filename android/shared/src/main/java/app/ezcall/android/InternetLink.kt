package app.ezcall.android

import android.content.Context
import android.os.Handler
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.webrtc.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object InternetSignal {
    fun room(secret: ByteArray) = Wire.hmac(secret, "ezcall/v1/room".toByteArray()).toHexString()

    fun encrypt(secret: ByteArray, id: String, role: String, data: ByteArray): ByteArray {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        return iv + cipher(Cipher.ENCRYPT_MODE, secret, id, role, iv).doFinal(data)
    }

    fun decrypt(secret: ByteArray, id: String, role: String, data: ByteArray): ByteArray {
        require(data.size in 29..36000)
        return cipher(Cipher.DECRYPT_MODE, secret, id, role, data.copyOf(12)).doFinal(data, 12, data.size-12)
    }

    private fun cipher(mode: Int, secret: ByteArray, id: String, role: String, iv: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            val key = Wire.hmac(secret, "ezcall/v1/sdp/$id/$role".toByteArray())
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        }
}

// One negotiation per instance. The relay never sees the SDP, control frames or audio.
internal class InternetLink(
    context: Context, private val handler: Handler, keys: List<ByteArray>, private val sender: Boolean,
    private val opened: () -> Unit, private val packet: (ByteArray) -> Unit,
    private val media: (ByteArray) -> Unit, private val ended: () -> Unit
) : PeerConnection.Observer {
    private val app = context.applicationContext
    private val secrets = keys.associate { InternetSignal.room(it) to it.copyOf() }
    private var socket: WebSocket? = null
    private var peer: PeerConnection? = null
    private var control: DataChannel? = null
    private var audio: DataChannel? = null
    private lateinit var key: ByteArray
    private lateinit var id: String
    private var sent = false
    private var received = false
    private var stopped = false
    private var connected = false
    private val timeout = Runnable {
        android.util.Log.i("EzcallInternet", "Negotiation timed out sent=$sent received=$received")
        fail()
    }
    private val publish = Runnable { runChecked { publishDescription() } }
    private val disconnect = Runnable { fail() }

    // Senders wait on both independent hubs. The receiver visits one at a time
    // so only one matching hub can start a negotiation.
    private val waiting = mutableMapOf<Int, WebSocket>()
    private val retry = Array(ENDPOINTS.size) { index -> Runnable { runChecked { listen(index) } } }
    private val delays = LongArray(ENDPOINTS.size) { 3000L }
    private var receiverIndex = 0
    private var firstVisit = true
    private val switchHub = Runnable {
        runChecked {
            if (socket == null) {
                waiting.remove(receiverIndex)?.cancel()
                receiverIndex = 1 - receiverIndex
                listen(receiverIndex)
            }
        }
    }

    fun start() {
        if (sender) ENDPOINTS.indices.forEach(::listen) else listen(0)
    }

    private fun listen(index: Int) {
        if (stopped || socket != null || index in waiting) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (blockedUntil[index] > now) {
            if (sender) handler.postDelayed(retry[index], blockedUntil[index] - now)
            else if (blockedUntil[1-index] <= now) listen(1-index)
            else handler.postDelayed(retry[index], blockedUntil.min() - now)
            return
        }
        val role = if (sender) "s" else "r"
        val request = Request.Builder().url(ENDPOINTS[index])
            .header("Authorization", "EZ $role " + secrets.keys.joinToString(" ")).build()
        if (!sender) {
            receiverIndex = index
            handler.removeCallbacks(switchHub)
            handler.postDelayed(switchHub, if (firstVisit) 5000 else 60000)
            firstVisit = false
        }
        waiting[index] = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = post {
                if (waiting[index] === webSocket) {
                    delays[index] = 3000L
                    android.util.Log.i("EzcallInternet", "Signaling ready hub=$index")
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) = post {
                if (socket == null && waiting[index] === webSocket) {
                    socket = webSocket
                    waiting.remove(index)
                    cancelWaiting()
                    android.util.Log.i("EzcallInternet", "Selected hub=$index")
                    create(JSONObject(text))
                } else if (socket === webSocket) {
                    require(!received && text.length <= 48000)
                    received = true
                    val bytes = InternetSignal.decrypt(key, id, if (sender) "r" else "s", Base64.decode(text, Base64.NO_WRAP))
                    val type = if (sender) SessionDescription.Type.ANSWER else SessionDescription.Type.OFFER
                    val description = Wire.decode(bytes)
                    logCandidates("remote", description)
                    peer!!.setRemoteDescription(observer { if (!sender) createDescription() },
                        SessionDescription(type, description))
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                post { unavailable(index, webSocket, null) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = post {
                unavailable(index, webSocket, response)
            }
        })
    }

    private fun unavailable(index: Int, webSocket: WebSocket, response: Response?) {
        if (socket === webSocket) {
            if (!received || !sent) fail()
            return
        }
        if (waiting[index] !== webSocket) return
        waiting.remove(index)
        if (response?.code == 429) {
            val seconds = response.header("Retry-After")?.toLongOrNull()?.coerceIn(1,86400) ?: 60L
            blockedUntil[index] = android.os.SystemClock.elapsedRealtime() + seconds * 1000
        }
        android.util.Log.i("EzcallInternet","Signaling unavailable hub=$index http=${response?.code}")
        if (sender) {
            handler.postDelayed(retry[index], delays[index] + kotlin.random.Random.nextLong(800))
            delays[index] = (2 * delays[index]).coerceAtMost(120000)
        } else {
            handler.removeCallbacks(switchHub)
            if (index == 0) listen(1) else fail()
        }
    }

    private fun cancelWaiting() {
        handler.removeCallbacks(switchHub)
        retry.forEach { handler.removeCallbacks(it) }
        waiting.values.forEach { it.cancel() }
        waiting.clear()
    }

    fun networkRestored() {
        if (stopped || connected || peer != null) return
        cancelWaiting()
        delays.fill(3000L)
        firstVisit = true
        start()
    }

    private fun create(config: JSONObject) {
        android.util.Log.i("EzcallInternet", "Signaling matched, relay offered=" + config.has("username"))
        id = config.getString("id")
        require(id.matches(Regex("[a-f0-9-]{36}")))
        key = requireNotNull(secrets[config.getString("key")])
        val servers = mutableListOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())
        if (config.has("username")) {
            servers += PeerConnection.IceServer.builder(listOf("turn:turn.cloudflare.com:3478?transport=udp",
                "turns:turn.cloudflare.com:5349?transport=tcp"))
                .setUsername(config.getString("username")).setPassword(config.getString("credential")).createIceServer()
        }
        val rtc = PeerConnection.RTCConfiguration(servers)
        peer = checkNotNull(factory(app).createPeerConnection(rtc, this))
        control = channel(false)
        audio = channel(true)
        handler.postDelayed(timeout, 35000)
        if (sender) createDescription()
    }

    private fun channel(voice: Boolean): DataChannel {
        val options = DataChannel.Init().apply {
            negotiated = true
            id = if (voice) 2 else 0
            if (voice) { ordered = false; maxRetransmits = 0 }
        }
        val channel = peer!!.createDataChannel(if (voice) "voice" else "control", options)
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() = post {
                when (channel.state()) {
                    DataChannel.State.OPEN -> if (!voice && !connected) {
                        connected = true
                        handler.removeCallbacks(timeout)
                        opened()
                    }
                    DataChannel.State.CLOSING, DataChannel.State.CLOSED -> fail()
                    else -> Unit
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (!buffer.binary || buffer.data.remaining() !in 1..(if (voice) 1100 else Wire.MAX_FRAME)) {
                    post { fail() }
                    return
                }
                val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                post { if (voice) media(bytes) else packet(bytes) }
            }
        })
        return channel
    }

    private fun observer(done: () -> Unit): SdpObserver = object : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = post {
            peer!!.setLocalDescription(observer { handler.postDelayed(publish, 8500) }, sdp)
        }
        override fun onSetSuccess() = post(done)
        override fun onCreateFailure(reason: String) = post { fail() }
        override fun onSetFailure(reason: String) = post { fail() }
    }

    private fun createDescription() {
        if (sender) peer!!.createOffer(observer {}, MediaConstraints())
        else peer!!.createAnswer(observer {}, MediaConstraints())
    }

    private fun logCandidates(side: String, description: String) {
        // Only aggregate counts. Never log the SDP, credentials, addresses or ports.
        val rows = description.lineSequence().filter { it.startsWith("a=candidate:") }.toList()
        val udp = rows.filter { it.contains(" udp ", ignoreCase = true) }
        val host = udp.count { it.contains(" typ host") }
        val mapped = udp.count { it.contains(" typ srflx") }
        val relay = udp.count { it.contains(" typ relay") }
        android.util.Log.i("EzcallInternet", "$side candidates total=${rows.size} udpHost=$host mapped=$mapped relay=$relay")
    }

    private fun publishDescription() {
        if (sent) return
        val description = peer!!.localDescription.description
        logCandidates("local", description)
        val sdp = description.toByteArray()
        val sealed = InternetSignal.encrypt(key,id,if (sender) "s" else "r",sdp)
        check(socket!!.send(Base64.encodeToString(sealed, Base64.NO_WRAP)))
        sent = true
    }

    fun queued() = control?.bufferedAmount() ?: Long.MAX_VALUE
    fun send(bytes: ByteArray, voice: Boolean = false): Boolean {
        val channel = (if (voice) audio else control) ?: return false
        if (!connected || channel.state() != DataChannel.State.OPEN) return false
        if (voice && channel.bufferedAmount() > 4096) return false
        val accepted = channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes),true))
        if (!accepted && !voice) post { fail() }
        return accepted
    }

    private fun post(action: () -> Unit) { handler.post { runChecked(action) } }
    private fun runChecked(action: () -> Unit) {
        if (!stopped) try { action() } catch (_: Exception) { fail() } catch (_: LinkageError) { fail() }
    }
    private fun fail() { if (!stopped) { close(); ended() } }
    fun close() {
        if (stopped) return
        stopped = true
        connected = false
        listOf(timeout,publish,disconnect).forEach { handler.removeCallbacks(it) }
        cancelWaiting()
        socket?.cancel()
        for (c in listOfNotNull(control,audio)) { c.unregisterObserver(); c.dispose() }
        control = null
        audio = null
        peer?.dispose()
        peer = null
        secrets.values.forEach { it.fill(0) }
    }
    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = post {
        if (state == PeerConnection.IceGatheringState.COMPLETE) publishDescription()
    }
    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = post {
        android.util.Log.i("EzcallInternet", "ICE state=$state")
        handler.removeCallbacks(disconnect)
        when (state) {
            PeerConnection.IceConnectionState.FAILED, PeerConnection.IceConnectionState.CLOSED -> fail()
            PeerConnection.IceConnectionState.DISCONNECTED -> handler.postDelayed(disconnect, 6000)
            else -> Unit
        }
    }
    override fun onIceCandidate(candidate: IceCandidate) = Unit
    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
    override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
    override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
    override fun onRenegotiationNeeded() = Unit
    override fun onAddStream(stream: MediaStream) = Unit
    override fun onRemoveStream(stream: MediaStream) = Unit
    override fun onDataChannel(channel: DataChannel) = post { channel.dispose(); fail() }

    companion object {
        private val ENDPOINTS = listOf(
            "wss://ezcall-connect.ehsatnb.workers.dev/v1/link",
            "wss://ezcall-connect-backup.e1gszq85ysqhuo635nweegodhk-wo.workers.dev/v1/link"
        )
        private val blockedUntil = LongArray(ENDPOINTS.size)
        private val client by lazy { OkHttpClient.Builder().followRedirects(false)
            .pingInterval(45, TimeUnit.SECONDS).build() }
        private var shared: PeerConnectionFactory? = null
        @Synchronized private fun factory(app: Context): PeerConnectionFactory {
            shared?.let { return it }
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app)
                .setEnableInternalTracer(false).createInitializationOptions())
            return PeerConnectionFactory.builder().createPeerConnectionFactory().also { shared = it }
        }
    }
}


// The first validated network is startup, not a reconnect. Ignore capability
// churn on the same network and stale onLost callbacks after a handoff.
internal class NetworkRecovery(context: Context, private val handler: Handler, restored: () -> Unit) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private var running = false
    private var seen = false
    private var current: Network? = null
    private var validated = false
    private val resume = Runnable { if (running && validated) restored() }
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (current != network) {
                current = network
                validated = false
                handler.removeCallbacks(resume)
            }
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!running || current != network) return
            val usable = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (usable && !validated && seen) {
                handler.removeCallbacks(resume)
                handler.postDelayed(resume, 400)
            }
            if (!usable) handler.removeCallbacks(resume)
            validated = usable
            seen = true
        }
        override fun onLost(network: Network) {
            if (network != current) return
            current = null
            validated = false
            seen = true
            handler.removeCallbacks(resume)
        }
    }

    fun start() {
        if (running) return
        val cm = manager ?: return
        seen = runCatching { cm.activeNetwork == null }.getOrDefault(false)
        running = runCatching { cm.registerDefaultNetworkCallback(callback, handler) }.isSuccess
    }
    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(resume)
        runCatching { manager?.unregisterNetworkCallback(callback) }
    }
}
