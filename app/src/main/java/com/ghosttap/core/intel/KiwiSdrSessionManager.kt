package com.ghosttap.core.intel

import android.content.Context
import android.media.AudioAttributes
import com.ghosttap.core.connection.ConnectionEngine
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.InetAddress
import java.net.Inet4Address
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class KiwiSdrSessionStatus(
    val state: String = "DISCONNECTED",
    val receiverId: String? = null,
    val receiverName: String? = null,
    val endpoint: String? = null,
    val frequencyKhz: Double? = null,
    val frequencyLowKhz: Double? = null,
    val frequencyHighKhz: Double? = null,
    val mode: String? = null,
    val smeterDbm: Double? = null,
    val framesReceived: Long = 0L,
    val audioBytesReceived: Long = 0L,
    val error: String? = null
)

/** Live public KiwiSDR client; remote audio is not phone-local RF evidence. */
object KiwiSdrSessionManager {
    private const val AUDIO_RATE = 44_100
    private const val CONNECT_TIMEOUT_MS = 15_000L
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private val audioExecutor = Executors.newSingleThreadExecutor()
    private val mutableStatus = MutableStateFlow(KiwiSdrSessionStatus())
    val status: StateFlow<KiwiSdrSessionStatus> = mutableStatus.asStateFlow()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var keepAliveJob: Job? = null
    @Volatile private var pendingConnection: CompletableDeferred<Boolean>? = null
    @Volatile private var activeConnectionEngine: ConnectionEngine? = null
    @Volatile private var activeConnectionId: String? = null

    suspend fun connect(context: Context, receiver: KiwiSdrReceiver, frequencyKhz: Double, mode: String): Boolean =
        connectMutex.withLock {
            closeCurrent()
            require(receiver.available) { "The selected KiwiSDR was listed as full at the last directory refresh." }
            require(frequencyKhz in receiver.frequencyLowKhz..receiver.frequencyHighKhz) {
                "Frequency is outside the selected receiver's advertised range."
            }
            KiwiSdrProtocol.tuneCommand(frequencyKhz, mode)
            val endpointHost = URI(receiver.endpoint).host?.takeIf { it.isNotBlank() } ?: receiver.host
            val validatedAddresses = withContext(Dispatchers.IO) { resolvePublicHost(endpointHost) }
            val url = KiwiSdrProtocol.websocketUrl(receiver, System.currentTimeMillis().toString())
            val engine = ConnectionEngine.shared(context.applicationContext)
            val sessionId = "remote-kiwisdr:" + receiver.id
            engine.begin(sessionId, "REMOTE_KIWISDR_WEBSOCKET", "Opening public KiwiSDR receiver " + receiver.name)
            activeConnectionEngine = engine
            activeConnectionId = sessionId
            val deferred = CompletableDeferred<Boolean>()
            pendingConnection = deferred
            mutableStatus.value = KiwiSdrSessionStatus(
                state = "CONNECTING", receiverId = receiver.id, receiverName = receiver.name,
                endpoint = url, frequencyKhz = frequencyKhz,
                frequencyLowKhz = receiver.frequencyLowKhz, frequencyHighKhz = receiver.frequencyHighKhz,
                mode = mode.lowercase()
            )
            val request = Request.Builder().url(url).header("User-Agent", "GhostTap-Android/1.0 KiwiSDR client").build()
            val pinnedDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (!hostname.equals(endpointHost, ignoreCase = true)) {
                        throw UnknownHostException("Unexpected KiwiSDR host lookup.")
                    }
                    return validatedAddresses
                }
            }
            val pinnedDnsClient = client.newBuilder().dns(pinnedDns).build()
            socket = pinnedDnsClient.newWebSocket(request, listener(frequencyKhz, mode, deferred, engine, sessionId))
            val connected = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { deferred.await() } ?: false
            if (!connected) {
                socket?.cancel()
                socket = null
                pendingConnection = null
                releaseAudio()
                endConnection(engine, sessionId, "KiwiSDR connection timed out before the session became live.")
                mutableStatus.update { it.copy(state = "ERROR", error = it.error ?: "KiwiSDR connection timed out.") }
            }
            connected
        }

    fun tune(frequencyKhz: Double, mode: String): Boolean {
        val current = mutableStatus.value
        if (current.state != "CONNECTED") return false
        if (frequencyKhz !in (current.frequencyLowKhz ?: return false)..(current.frequencyHighKhz ?: return false)) return false
        val ws = socket ?: return false
        val command = runCatching { KiwiSdrProtocol.tuneCommand(frequencyKhz, mode) }.getOrNull() ?: return false
        val sent = ws.send(command)
        if (sent) {
            activeConnectionId?.let { id -> activeConnectionEngine?.outbound(id) }
            mutableStatus.update { it.copy(frequencyKhz = frequencyKhz, mode = mode.lowercase(), error = null) }
        }
        return sent
    }

    suspend fun disconnect() = connectMutex.withLock {
        closeCurrent()
        mutableStatus.value = KiwiSdrSessionStatus()
    }

    private fun listener(
        frequencyKhz: Double,
        mode: String,
        deferred: CompletableDeferred<Boolean>,
        engine: ConnectionEngine,
        sessionId: String
    ) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (socket !== webSocket) { webSocket.close(1000, "Superseded session"); return }
            scope.launch {
                try {
                    if (socket !== webSocket) { webSocket.close(1000, "Superseded session"); return@launch }
                    val commands = KiwiSdrProtocol.initialCommands(frequencyKhz, mode)
                    if (!webSocket.send(commands.first())) throw IllegalStateException("KiwiSDR rejected the authentication handshake.")
                    delay(200)
                    if (socket !== webSocket) { webSocket.close(1000, "Superseded session"); return@launch }
                    commands.subList(1, commands.lastIndex).forEach { command ->
                        if (!webSocket.send(command)) throw IllegalStateException("KiwiSDR command send failed.")
                    }
                    val track = createAudioTrack()
                    audioTrack = track
                    track.play()
                    if (!webSocket.send(commands.last())) throw IllegalStateException("KiwiSDR audio stream request failed.")
                    engine.attachHandle(sessionId, webSocket)
                    engine.setCapabilities(sessionId, setOf("remote.audio.receive", "remote.receiver.tune", "session.disconnect"))
                    engine.connected(sessionId, "Public KiwiSDR WebSocket handshake and audio stream request completed.")
                    mutableStatus.update { it.copy(state = "CONNECTED", error = null) }
                    deferred.complete(true)
                    if (pendingConnection === deferred) pendingConnection = null
                    startKeepAlive(webSocket, engine, sessionId)
                } catch (error: Throwable) {
                    endConnection(engine, sessionId, "KiwiSDR initialization failed: " + (error.message ?: "unknown error"))
                    mutableStatus.update { it.copy(state = "ERROR", error = error.message ?: "KiwiSDR initialization failed.") }
                    deferred.complete(false)
                    webSocket.close(1011, "Audio initialization failed")
                    releaseAudio()
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (socket !== webSocket || bytes.size > 64 * 1024) return
            val frame = KiwiSdrProtocol.parseSndFrame(bytes.toByteArray()) ?: return
            engine.inbound(sessionId)
            val pcm = frame.pcm
            val track = audioTrack
            if (track != null && pcm.isNotEmpty()) {
                audioExecutor.execute {
                    runCatching { track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING) }
                        .onFailure { error ->
                            mutableStatus.update { it.copy(error = "KiwiSDR audio playback error: " + (error.message ?: "unknown")) }
                        }
                }
            }
            mutableStatus.update {
                it.copy(
                    smeterDbm = frame.smeterDbm,
                    framesReceived = it.framesReceived + 1,
                    audioBytesReceived = it.audioBytesReceived + pcm.size
                )
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (socket !== webSocket) return
            val lower = text.lowercase()
            if (lower.contains("too many users") || lower.contains("server full") || lower.contains("badp")) {
                engine.healthCheck(sessionId, false, "Remote KiwiSDR rejected the session: " + text.take(180))
                mutableStatus.update { it.copy(state = "ERROR", error = text.take(240)) }
                deferred.complete(false)
                webSocket.close(1013, "Receiver unavailable")
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            if (socket !== webSocket) return
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (socket !== webSocket) return
            socket = null
            releaseAudio()
            keepAliveJob?.cancel()
            endConnection(engine, sessionId, reason.ifBlank { "Remote KiwiSDR closed the WebSocket session." })
            mutableStatus.update { it.copy(state = "DISCONNECTED", error = reason.takeIf { it.isNotBlank() }) }
            deferred.complete(false)
            if (pendingConnection === deferred) pendingConnection = null
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (socket !== webSocket) return
            socket = null
            releaseAudio()
            keepAliveJob?.cancel()
            endConnection(engine, sessionId, "KiwiSDR WebSocket failed: " + (t.message ?: "unknown error"))
            mutableStatus.update { it.copy(state = "ERROR", error = t.message ?: "KiwiSDR WebSocket failed.") }
            deferred.complete(false)
            if (pendingConnection === deferred) pendingConnection = null
        }
    }

    private fun startKeepAlive(webSocket: WebSocket, engine: ConnectionEngine, sessionId: String) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (true) {
                delay(5_000)
                if (!webSocket.send("SET keepalive")) {
                    engine.healthCheck(sessionId, false, "Remote KiwiSDR keepalive send failed.")
                    mutableStatus.update { it.copy(state = "ERROR", error = "KiwiSDR keepalive send failed.") }
                    break
                }
                engine.outbound(sessionId)
            }
        }
    }

    private fun createAudioTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(
            AUDIO_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        require(minimum > 0) { "Android could not initialize 44.1 kHz PCM audio output." }
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(AUDIO_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(maxOf(minimum * 2, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun closeCurrent() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        activeConnectionId?.let { id ->
            activeConnectionEngine?.let { engine ->
                endConnection(engine, id, "Remote KiwiSDR session closed by Ghost Tap.")
            }
        }
        socket?.close(1000, "Ghost Tap disconnect")
        socket = null
        releaseAudio()
        pendingConnection?.complete(false)
        pendingConnection = null
    }

    private fun endConnection(engine: ConnectionEngine, sessionId: String, detail: String) {
        engine.disconnected(sessionId, detail)
        if (activeConnectionId == sessionId) {
            activeConnectionEngine = null
            activeConnectionId = null
        }
    }

    private fun releaseAudio() {
        val track = audioTrack
        audioTrack = null
        if (track != null) {
            audioExecutor.execute {
                runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    private fun resolvePublicHost(host: String): List<InetAddress> {
        require(host.isNotBlank() && !host.equals("localhost", true)) { "KiwiSDR host is invalid." }
        val addresses = InetAddress.getAllByName(host).toList()
        require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
            "KiwiSDR directory entry resolved to a private, local or reserved network address."
        }
        return addresses
    }

    private fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val bytes = address.address.map { it.toInt() and 0xff }
        if (address is Inet4Address) {
            val a = bytes[0]
            val b = bytes[1]
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 2 || b == 168)) return false
            if (a == 100 && b in 64..127) return false
            if (a == 198 && (b in 18..19 || b == 51 && bytes[2] == 100)) return false
            if (a == 203 && b == 0 && bytes[2] == 113) return false
        } else if (bytes.size == 16) {
            if ((bytes[0] and 0xfe) == 0xfc) return false
            if (bytes[0] == 0xfe && (bytes[1] and 0xc0) == 0x80) return false
            if (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8) return false
        }
        return true
    }
}
